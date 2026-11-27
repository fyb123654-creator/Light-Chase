package com.lightchase.server;

import com.google.gson.JsonObject;
import com.lightchase.contracts.*;
import com.lightchase.contracts.v2.ActionResult;
import com.lightchase.contracts.v2.InputBody;
import com.lightchase.contracts.v2.MatchEngineFactory;
import com.lightchase.contracts.v2.PlayerActionResult;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.Protocol;
import com.lightchase.contracts.v2.PublicEvent;
import com.lightchase.contracts.v2.UseItem;
import com.lightchase.data.V2DataFiles;
import com.lightchase.game.V2EngineFactory;
import com.lightchase.network.V2WireCodec;
import com.lightchase.network.WireCodec;
import org.java_websocket.WebSocket;
import org.java_websocket.exceptions.WebsocketNotConnectedException;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * v2 Lobby server operating on Protocol.VERSION = 2.
 * Drives V2MatchRuntime and V2WireCodec for R3 gameplay.
 */
public final class V2LobbyServer extends WebSocketServer {
    private static final Logger log = LoggerFactory.getLogger(V2LobbyServer.class);
    private static final long HANDSHAKE_MS = 3000;
    private static final long SUSPECT_MS = 3000;
    private static final long DISCONNECT_MS = 5000;
    private static final long COUNTDOWN_BROADCAST_MS = 100;
    private static final long SESSION_SCAN_MS = 10;
    private static final int MAX_ROOMS = 8;
    private static final int MAX_CONTROL_RESULTS = 128;
    private static final int MAX_OUTBOUND_CONTROL = 64;
    private static final int MAX_INBOUND_MESSAGES = 128;

    private static final class InboundAdmission {
        final AtomicInteger pending = new AtomicInteger();
        final AtomicBoolean overflowed = new AtomicBoolean();
    }

    private static final class OutboundMessage {
        final String type;
        final String requestId;
        final String matchId;
        final Object body;
        OutboundMessage(String type, String requestId, String matchId, Object body) {
            this.type = type;
            this.requestId = requestId;
            this.matchId = matchId;
            this.body = body;
        }
    }

    private final V2WireCodec codec = new V2WireCodec();
    private final V2DataFiles data;
    private final LongSupplier clock;
    private final MatchEngineFactory engineFactory;
    private final boolean automaticTimeouts;

    private final ScheduledExecutorService logic = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "lightchase-v2-lobby-logic");
        thread.setDaemon(true);
        return thread;
    });

    private final Map<WebSocket, Session> sessions = new LinkedHashMap<>();
    private final ConcurrentMap<WebSocket, InboundAdmission> inbound = new ConcurrentHashMap<>();
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    private final CountDownLatch started = new CountDownLatch(1);
    private final AtomicBoolean stopping = new AtomicBoolean();
    private volatile Exception startFailure;

    private static final class Session {
        final String id = UUID.randomUUID().toString();
        final String playerId = UUID.randomUUID().toString();
        long connectedAt;
        long lastPacket;
        long lastHeartbeat;
        long inSeq;
        long outSeq;
        boolean welcomed;
        String mapHash;
        String configHash;
        String roomId;
        Role role;
        boolean ready;
        boolean departing;
        boolean returned;
        boolean resultAcked;
        Long lastGameOverSentAt;
        Long lastStaleReport;
        Long lastStaleInputReport;
        final Map<String, ControlResult> results = new LinkedHashMap<>();
        final Map<String, WireCodec.Message> pendingLeaves = new LinkedHashMap<>();
        long controlWindowStart;
        int controlCount;
        Long controlViolationStart;
        long inputWindowStart;
        int inputCount;
        Long inputViolationStart;
        final Queue<OutboundMessage> pendingOutbound = new ArrayDeque<>();
    }

    private static final class Room {
        RoomPhase phase = RoomPhase.LOBBY;
        long revision;
        String matchId;
        V2MatchRuntime match;
        MatchResult result;
        long countdownStartedAt;
        long countdownBroadcastAt;
        int countdownRemainingMs;
        final Set<WebSocket> members = new LinkedHashSet<>();
    }

    private static final class ControlResult {
        final String requestType;
        final String matchId;
        final JsonObject requestBody;
        final String responseType;
        final Object responseBody;
        ControlResult(String requestType, String matchId, JsonObject requestBody, String responseType, Object responseBody) {
            this.requestType = requestType;
            this.matchId = matchId;
            this.requestBody = requestBody;
            this.responseType = responseType;
            this.responseBody = responseBody;
        }
        boolean matches(WireCodec.Message message) {
            return requestType.equals(message.type)
                    && Objects.equals(matchId, message.matchId)
                    && Objects.equals(requestBody, message.body);
        }
    }

    public V2LobbyServer(InetSocketAddress address, V2DataFiles data) {
        this(address, data, new V2EngineFactory(), System::currentTimeMillis, true);
    }

    public V2LobbyServer(InetSocketAddress address, V2DataFiles data, MatchEngineFactory engineFactory, LongSupplier clock, boolean automaticTimeouts) {
        super(address);
        this.data = Objects.requireNonNull(data, "data");
        this.engineFactory = Objects.requireNonNull(engineFactory, "engineFactory");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.automaticTimeouts = automaticTimeouts;
        setReuseAddr(true);
        setTcpNoDelay(true);
    }

    public void awaitStart() throws InterruptedException {
        started.await();
        if (startFailure != null) {
            throw new IllegalStateException("V2LobbyServer failed to start", startFailure);
        }
    }

    public void shutdown() throws InterruptedException {
        stopping.set(true);
        logic.shutdown();
        logic.awaitTermination(3, TimeUnit.SECONDS);
        stop();
    }

    @Override public void onStart() {
        started.countDown();
        if (automaticTimeouts) {
            logic.scheduleAtFixedRate(this::tick, SESSION_SCAN_MS, SESSION_SCAN_MS, TimeUnit.MILLISECONDS);
        }
    }

    @Override public void onOpen(WebSocket connection, ClientHandshake handshake) {
        inbound.put(connection, new InboundAdmission());
        dispatch(() -> {
            long now = clock.getAsLong();
            Session session = new Session();
            session.connectedAt = now;
            session.lastPacket = now;
            session.lastHeartbeat = now;
            sessions.put(connection, session);
        });
    }

    @Override public void onClose(WebSocket connection, int code, String reason, boolean remote) {
        inbound.remove(connection);
        dispatch(() -> {
            Session session = sessions.get(connection);
            String pId = session != null ? session.playerId : "unknown";
            String rId = session != null ? session.roomId : null;
            log.info("[DISCONNECT] Client disconnected: playerId={}, roomId={}, code={}, reason={}", pId, rId, code, reason);
            disconnected(connection);
        });
    }

    @Override public void onMessage(WebSocket connection, String text) {
        if (text != null && (text.length() > WireCodec.MAX_BYTES
                || text.getBytes(StandardCharsets.UTF_8).length > WireCodec.MAX_BYTES)) {
            dispatchMessage(connection, () -> {
                Session session = sessions.get(connection);
                if (session != null && !expire(connection, session, clock.getAsLong())) {
                    malformed(connection, session, null, true);
                }
            });
            return;
        }
        dispatchMessage(connection, () -> receive(connection, text));
    }

    @Override public void onMessage(WebSocket connection, ByteBuffer bytes) {
        int size = bytes.remaining();
        dispatchMessage(connection, () -> {
            Session session = sessions.get(connection);
            if (session != null && !expire(connection, session, clock.getAsLong())) {
                malformed(connection, session, null, size > WireCodec.MAX_BYTES);
            }
        });
    }

    @Override public void onError(WebSocket connection, Exception ex) {
        if (connection == null) {
            startFailure = ex;
            started.countDown();
        }
    }

    private void receive(WebSocket connection, String text) {
        Session session = sessions.get(connection);
        if (session == null || expire(connection, session, clock.getAsLong())) return;
        WireCodec.Message message = null;
        try {
            message = codec.decodeClient(text);
            if (message.v != Protocol.VERSION) {
                fail(connection, session, message, "VERSION_MISMATCH", "Protocol version must be 2", true);
                return;
            }
            if (!session.welcomed && !"HELLO".equals(message.type)) {
                fail(connection, session, message, "HANDSHAKE_REQUIRED", "Send HELLO first", true);
                return;
            }
            if (session.inSeq == 0 && message.seq != 1) {
                throw new IllegalArgumentException("BAD_MESSAGE");
            }
            if (message.seq <= session.inSeq) {
                long now = clock.getAsLong();
                if (session.lastStaleReport == null || now - session.lastStaleReport >= 1000) {
                    session.lastStaleReport = now;
                    fail(connection, session, message, "STALE_MESSAGE", "Sequence must increase", false);
                }
                return;
            }
            session.inSeq = message.seq;
            long now = clock.getAsLong();
            if (!checkRateLimit(connection, session, message, now)) return;

            ControlResult cached = session.results.get(message.requestId);
            if (cached != null) {
                if (!cached.matches(message)) {
                    fail(connection, session, message, "REQUEST_ID_REUSED", "Request ID reused with different contents", false);
                } else {
                    send(connection, session, cached.responseType, message.requestId, cached.matchId, cached.responseBody);
                    if (!"ERROR".equals(cached.responseType)) validPacket(connection, session);
                    if ("JOIN_ROOM".equals(message.type) && "ACK".equals(cached.responseType)) sendRoom(connection, session);
                    if ("RETURN_LOBBY".equals(message.type) && "ACK".equals(cached.responseType)) sendRoom(connection, session);
                }
                return;
            }

            if ("INPUT".equals(message.type)) {
                input(connection, session, message);
                return;
            }
            if ("USE_ITEM".equals(message.type)) {
                useItem(connection, session, message);
                return;
            }
            if ("RESULT_ACK".equals(message.type)) {
                resultAck(connection, session, message);
                return;
            }
            if ("RETURN_LOBBY".equals(message.type)) {
                returnLobby(connection, session, message);
                return;
            }
            if (message.matchId != null) {
                reject(connection, session, message, "INVALID_PHASE", "No running or finished match", false);
                return;
            }
            handle(connection, session, message);
        } catch (IllegalArgumentException ex) {
            if ("VERSION_MISMATCH".equals(ex.getMessage())) {
                fail(connection, session, null, "VERSION_MISMATCH", "Protocol version must be 2", true);
            } else {
                malformed(connection, session, message, "MESSAGE_TOO_LARGE".equals(ex.getMessage()));
            }
        } catch (RuntimeException ex) {
            log.error("[SESSION_ERROR] Unexpected error in session: {}", ex.getMessage(), ex);
            fail(connection, session, message, "SERVER_ERROR", "Server could not process this session", true);
        } finally {
            flushHealth(session);
        }
    }

    private void handle(WebSocket connection, Session session, WireCodec.Message message) {
        switch (message.type) {
            case "HELLO":
                if (session.welcomed) {
                    reject(connection, session, message, "INVALID_PHASE", "Already handshaken", false);
                } else if (!data.mapHash.equals(WireCodec.string(message.body, "mapHash"))) {
                    reject(connection, session, message, "MAP_MISMATCH", "Map hash differs", true);
                } else if (!data.configHash.equals(WireCodec.string(message.body, "configHash"))) {
                    reject(connection, session, message, "CONFIG_MISMATCH", "Rule hash differs", true);
                } else {
                    session.welcomed = true;
                    session.mapHash = data.mapHash;
                    session.configHash = data.configHash;
                    reply(connection, session, message, "WELCOME", fields("sessionId", session.id,
                            "playerId", session.playerId, "protocolVersion", Protocol.VERSION,
                            "mapHash", data.mapHash, "configHash", data.configHash,
                            "heartbeatMs", 1000, "disconnectMs", DISCONNECT_MS));
                }
                break;
            case "JOIN_ROOM": join(connection, session, message); break;
            case "SELECT_ROLE": selectRole(connection, session, message); break;
            case "SET_READY": setReady(connection, session, message); break;
            case "HEARTBEAT":
                validPacket(connection, session);
                flushHealth(session);
                send(connection, session, "PONG", null, null,
                        fields("nonce", WireCodec.integer(message.body, "nonce"), "serverTimeMs", clock.getAsLong()));
                break;
            case "LEAVE_ROOM":
                if (session.roomId == null) reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
                else if (rooms.get(session.roomId).phase == RoomPhase.RUNNING) {
                    validPacket(connection, session);
                    session.pendingLeaves.put(message.requestId, message);
                    departure(session, DepartureReason.valueOf(WireCodec.string(message.body, "reason")));
                } else {
                    ack(connection, session, message);
                    close(connection, 1000, WireCodec.string(message.body, "reason"));
                }
                break;
            default:
                reject(connection, session, message, "INVALID_PHASE", "Action is unavailable in this phase", false);
        }
    }

    private void input(WebSocket connection, Session session, WireCodec.Message message) {
        Room room = rooms.get(session.roomId);
        if (room == null || room.phase != RoomPhase.RUNNING) {
            reject(connection, session, message, "INVALID_PHASE", "Input requires a running match", false);
            return;
        }
        if (!room.matchId.equals(message.matchId)) {
            reject(connection, session, message, "STALE_MATCH", "Input belongs to another match", false);
            return;
        }
        InputBody body = codec.body(message, InputBody.class);
        long now = clock.getAsLong();
        String error = room.match.input(session.playerId, body.inputSeq(),
                body.moveX(), body.moveY(), body.aimRad(), body.interactHeld(), body.dropId(), now);
        if (error == null) {
            validPacket(connection, session);
            return;
        }
        if ("STALE_INPUT".equals(error)) {
            if (session.lastStaleInputReport != null && now - session.lastStaleInputReport < 1000) return;
            session.lastStaleInputReport = now;
        }
        reject(connection, session, message, error, "Input was not accepted", false);
    }

    private void useItem(WebSocket connection, Session session, WireCodec.Message message) {
        Room room = rooms.get(session.roomId);
        if (room == null || room.phase != RoomPhase.RUNNING) {
            reject(connection, session, message, "INVALID_PHASE", "Item usage requires a running match", false);
            return;
        }
        if (!room.matchId.equals(message.matchId)) {
            reject(connection, session, message, "STALE_MATCH", "Action belongs to another match", false);
            return;
        }
        UseItem use = codec.body(message, UseItem.class);
        Object res = room.match.action(session.playerId, use.actionId(), use.slot(), use.expectedItemId());
        if (res instanceof ActionResult ar) {
            validPacket(connection, session);
            send(connection, session, "ACTION_RESULT", message.requestId, room.matchId, ar);
            return;
        }
        if (res instanceof String err) {
            if ("PENDING_MERGED".equals(err)) {
                validPacket(connection, session);
                return;
            }
            reject(connection, session, message, err, "Action rejected", false);
            return;
        }
        validPacket(connection, session);
    }

    private void resultAck(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            fail(connection, session, message, "INVALID_PHASE", "Not in a room", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (room == null || room.phase != RoomPhase.FINISHED) {
            fail(connection, session, message, "INVALID_PHASE", "No finished match in this room", false);
            return;
        }
        String resultId = WireCodec.string(message.body, "resultId");
        if (!Objects.equals(room.matchId, message.matchId) || room.result == null || !room.result.resultId.equals(resultId)) {
            fail(connection, session, message, "RESULT_MISMATCH", "Result confirmation does not match current match", false);
            return;
        }
        session.resultAcked = true;
        validPacket(connection, session);
    }

    private void returnLobby(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "INVALID_PHASE", "No running or finished match", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (room == null || room.phase != RoomPhase.FINISHED) {
            reject(connection, session, message, "INVALID_PHASE", "No finished match in this room", false);
            return;
        }
        if (session.returned) {
            ack(connection, session, message);
            sendRoom(connection, session);
            return;
        }
        session.returned = true;
        session.resultAcked = true;
        ack(connection, session, message);
        checkLobbyTransition(session.roomId, room);
    }

    private void checkLobbyTransition(String id, Room room) {
        if (room.phase != RoomPhase.FINISHED || room.members.isEmpty()) return;
        boolean allReturned = true;
        for (WebSocket peer : room.members) {
            Session s = sessions.get(peer);
            if (s != null && !s.returned) {
                allReturned = false;
                break;
            }
        }
        if (allReturned) {
            room.phase = RoomPhase.LOBBY;
            room.matchId = null;
            room.match = null;
            room.result = null;
            for (WebSocket peer : room.members) {
                Session s = sessions.get(peer);
                if (s != null) {
                    s.ready = false;
                    s.returned = false;
                    s.resultAcked = false;
                }
            }
            room.revision++;
            broadcastRoom(id);
        } else {
            room.revision++;
            broadcastRoom(id);
        }
    }

    private void join(WebSocket connection, Session session, WireCodec.Message message) {
        String id = WireCodec.string(message.body, "roomId");
        if (!id.matches("[A-Z0-9]{1,8}")) {
            reject(connection, session, message, "INVALID_ROOM_ID", "Use 1-8 uppercase letters/digits", false);
        } else if (session.roomId != null) {
            if (!session.roomId.equals(id)) {
                reject(connection, session, message, "INVALID_PHASE", "Leave current room first", false);
            } else {
                ack(connection, session, message);
                sendRoom(connection, session);
            }
        } else {
            Room room = rooms.get(id);
            if (room == null && rooms.size() >= MAX_ROOMS) {
                reject(connection, session, message, "SERVER_BUSY", "Maximum 8 rooms", true);
                return;
            }
            if (room != null && room.members.size() >= 2) {
                reject(connection, session, message, "ROOM_FULL", "Room has two players", false);
                return;
            }
            if (room != null && room.phase != RoomPhase.LOBBY) {
                reject(connection, session, message, "ROOM_BUSY", "Room is not in the lobby", false);
                return;
            }
            if (room == null) {
                room = new Room();
                rooms.put(id, room);
            }
            room.members.add(connection);
            room.revision++;
            session.roomId = id;
            ack(connection, session, message);
            broadcastRoom(id);
        }
    }

    private void selectRole(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        Role role = Role.valueOf(WireCodec.string(message.body, "role"));
        Room room = rooms.get(session.roomId);
        if (!lobbyPhase(connection, session, message, room)) return;
        for (WebSocket peer : room.members) {
            if (peer != connection && sessions.get(peer).role == role) {
                reject(connection, session, message, "ROLE_TAKEN", "Choose the other role", false);
                return;
            }
        }
        boolean changed = session.role != role;
        session.role = role;
        if (changed) {
            clearPreparation(room);
            room.revision++;
        }
        ack(connection, session, message);
        if (changed) broadcastRoom(session.roomId); else sendRoom(connection, session);
    }

    private boolean lobbyPhase(WebSocket connection, Session session, WireCodec.Message message, Room room) {
        if (room.phase == RoomPhase.LOBBY || room.phase == RoomPhase.COUNTDOWN) return true;
        reject(connection, session, message, "INVALID_PHASE", "Preparation is only available before a match", false);
        return false;
    }

    private void setReady(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (!lobbyPhase(connection, session, message, room)) return;
        boolean ready = WireCodec.bool(message.body, "ready");
        if (ready && session.role == null) {
            reject(connection, session, message, "ROLE_REQUIRED", "Select a role before preparing", false);
            return;
        }
        boolean changed = session.ready != ready;
        if (changed) {
            if (!ready) clearPreparation(room);
            else {
                session.ready = true;
                if (canStart(room)) {
                    room.phase = RoomPhase.COUNTDOWN;
                    room.countdownStartedAt = room.countdownBroadcastAt = clock.getAsLong();
                    room.countdownRemainingMs = countdownDurationMs();
                }
            }
            room.revision++;
        }
        ack(connection, session, message);
        if (changed) broadcastRoom(session.roomId); else sendRoom(connection, session);
    }

    private void clearPreparation(Room room) {
        for (WebSocket peer : room.members) {
            Session s = sessions.get(peer);
            if (s != null) s.ready = false;
        }
        room.phase = RoomPhase.LOBBY;
        room.countdownRemainingMs = 0;
    }

    private boolean canStart(Room room) {
        if (room.members.size() != 2) return false;
        Session a = null, b = null;
        for (WebSocket peer : room.members) {
            Session s = sessions.get(peer);
            if (a == null) a = s; else b = s;
        }
        return a != null && b != null && a.ready && b.ready && a.role != null && b.role != null && a.role != b.role;
    }

    private int countdownDurationMs() {
        return 3000;
    }

    private void advanceCountdown(long now) {
        for (Map.Entry<String, Room> entry : new ArrayList<>(rooms.entrySet())) {
            Room room = entry.getValue();
            if (room.phase != RoomPhase.COUNTDOWN) continue;
            String id = entry.getKey();
            long elapsed = now - room.countdownStartedAt;
            int total = countdownDurationMs();
            if (elapsed >= total) {
                startMatch(id, room, now);
            } else if (now - room.countdownBroadcastAt >= COUNTDOWN_BROADCAST_MS) {
                room.countdownRemainingMs = (int) Math.max(0, total - elapsed);
                room.countdownBroadcastAt = room.countdownStartedAt + elapsed / COUNTDOWN_BROADCAST_MS * COUNTDOWN_BROADCAST_MS;
                room.revision++;
                broadcastRoom(id);
            }
        }
    }

    private void startMatch(String id, Room room, long now) {
        String police = null, thief = null;
        for (WebSocket peer : room.members) {
            Session session = sessions.get(peer);
            if (session.role == Role.POLICE) police = session.playerId;
            else thief = session.playerId;
        }
        try {
            String matchId = UUID.randomUUID().toString();
            MatchInit init = new MatchInit(matchId, police, thief);
            room.match = new V2MatchRuntime(engineFactory.create(data.map, data.rules, init), init, data.rules.tickRate(), now);
            room.matchId = matchId;
            room.phase = RoomPhase.RUNNING;
            room.countdownRemainingMs = 0;
            room.revision++;
            for (WebSocket peer : room.members) {
                Session session = sessions.get(peer);
                if (session != null) {
                    session.returned = false;
                    session.resultAcked = false;
                }
            }
            broadcastRoom(id);
            sendViews(room, now);
        } catch (RuntimeException ex) {
            log.error("[MATCH_ERROR] Match startup failed for roomId={}: {}", id, ex.getMessage(), ex);
            rooms.remove(id);
            for (WebSocket peer : new ArrayList<>(room.members)) {
                Session session = sessions.get(peer);
                if (session != null) fail(peer, session, null, "SERVER_ERROR", "Could not start match", true);
            }
        }
    }

    private void sendViews(Room room, long now) {
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session session = sessions.get(peer);
            if (session != null && room.match != null) {
                send(peer, session, "SNAPSHOT", null, room.matchId, room.match.viewFor(session.playerId, now));
            }
        }
    }

    private void advanceMatches(long now) {
        for (Map.Entry<String, Room> entry : new ArrayList<>(rooms.entrySet())) {
            Room room = entry.getValue();
            if (room.phase != RoomPhase.RUNNING || room.match == null) continue;
            for (WebSocket peer : new ArrayList<>(room.members)) {
                if (!peer.isOpen()) disconnected(peer);
            }
            try {
                room.match.pump(now, (step, views) -> {
                    for (PlayerActionResult ar : step.actionResults()) {
                        for (WebSocket peer : room.members) {
                            Session s = sessions.get(peer);
                            if (s != null && s.playerId.equals(ar.playerId())) {
                                send(peer, s, "ACTION_RESULT", "a:" + ar.result().actionId(), room.matchId, ar.result());
                                break;
                            }
                        }
                    }
                    for (PublicEvent pe : step.events()) {
                        for (WebSocket peer : room.members) {
                            Session s = sessions.get(peer);
                            if (s != null) {
                                send(peer, s, "PUBLIC_EVENT", null, room.matchId, pe);
                            }
                        }
                    }
                    if (step.ended()) {
                        finishMatch(entry.getKey(), room, step.result(), now);
                    } else if (step.visibilityChanged() || step.tick() % 2 == 0) {
                        for (WebSocket peer : room.members) {
                            Session s = sessions.get(peer);
                            if (s != null) {
                                PlayerView v = views.get(s.playerId);
                                if (v != null) send(peer, s, "SNAPSHOT", null, room.matchId, v);
                            }
                        }
                    }
                });
            } catch (RuntimeException ex) {
                log.error("[MATCH_ERROR] Match runtime error in roomId={}, matchId={}: {}", entry.getKey(), room.matchId, ex.getMessage(), ex);
                try {
                    finishMatch(entry.getKey(), room, room.match.abort(), now);
                } catch (RuntimeException abortFailure) {
                    rooms.remove(entry.getKey());
                    for (WebSocket peer : new ArrayList<>(room.members)) {
                        Session session = sessions.get(peer);
                        if (session != null) fail(peer, session, null, "SERVER_ERROR", "Match could not continue", true);
                    }
                }
            }
        }
    }

    private void finishMatch(String id, Room room, MatchResult result, long now) {
        if (room.phase != RoomPhase.RUNNING) return;
        room.result = result;
        room.phase = RoomPhase.FINISHED;
        room.revision++;
        broadcastRoom(id);
        try {
            sendViews(room, now);
        } catch (RuntimeException ex) {
            log.error("[PROJECTION_ERROR] Terminal projection failed in roomId={}: {}", id, ex.getMessage(), ex);
        }
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session session = sessions.get(peer);
            if (session != null) {
                session.resultAcked = false;
                session.returned = false;
                session.lastGameOverSentAt = now;
                send(peer, session, "GAME_OVER", null, room.matchId, result);
                if (session.departing) {
                    for (WireCodec.Message request : session.pendingLeaves.values()) ack(peer, session, request);
                    session.pendingLeaves.clear();
                    close(peer, 1000, "MATCH_DEPARTURE");
                }
            }
        }
    }

    private void departure(Session session, DepartureReason reason) {
        if (session.roomId == null) return;
        session.departing = true;
        Room room = rooms.get(session.roomId);
        if (room != null && room.match != null && room.phase == RoomPhase.RUNNING) {
            room.match.depart(session.playerId, reason);
        }
    }

    private void disconnected(WebSocket connection) {
        Session session = sessions.remove(connection);
        if (session == null) return;
        if (session.roomId != null) {
            Room room = rooms.get(session.roomId);
            if (room != null) {
                room.members.remove(connection);
                if (room.phase == RoomPhase.RUNNING) {
                    departure(session, DepartureReason.DISCONNECT);
                } else {
                    room.revision++;
                    if (room.members.isEmpty()) {
                        rooms.remove(session.roomId);
                    } else {
                        clearPreparation(room);
                        broadcastRoom(session.roomId);
                    }
                }
            }
        }
    }

    private boolean checkRateLimit(WebSocket connection, Session session, WireCodec.Message message, long now) {
        if ("INPUT".equals(message.type)) {
            if (now - session.inputWindowStart >= 1000) {
                if (session.inputCount <= 60) session.inputViolationStart = null;
                session.inputWindowStart = now;
                session.inputCount = 0;
            }
            session.inputCount++;
            if (session.inputCount > 60) {
                if (session.inputViolationStart == null) session.inputViolationStart = now;
                boolean fatal = (now - session.inputViolationStart >= 3000);
                reject(connection, session, message, "RATE_LIMITED", "Input rate limit exceeded (max 60/s)", fatal);
                return false;
            }
        } else if (message.requestId != null) {
            if (now - session.controlWindowStart >= 1000) {
                if (session.controlCount <= 10) session.controlViolationStart = null;
                session.controlWindowStart = now;
                session.controlCount = 0;
            }
            session.controlCount++;
            if (session.controlCount > 10) {
                if (session.controlViolationStart == null) session.controlViolationStart = now;
                boolean fatal = (now - session.controlViolationStart >= 3000);
                reject(connection, session, message, "RATE_LIMITED", "Control rate limit exceeded (max 10/s)", fatal);
                return false;
            }
        }
        return true;
    }

    private void tick() {
        dispatch(() -> {
            long now = clock.getAsLong();
            advanceCountdown(now);
            advanceMatches(now);
            for (Map.Entry<WebSocket, Session> entry : new ArrayList<>(sessions.entrySet())) {
                WebSocket conn = entry.getKey();
                Session s = entry.getValue();
                expire(conn, s, now);
            }
        });
    }

    private boolean expire(WebSocket connection, Session session, long now) {
        if (now - session.lastPacket >= DISCONNECT_MS) {
            close(connection, 1000, "Disconnect timeout");
            return true;
        }
        return false;
    }

    private void validPacket(WebSocket connection, Session session) {
        session.lastPacket = clock.getAsLong();
    }

    private void reply(WebSocket connection, Session session, WireCodec.Message message, String responseType, Object responseBody) {
        validPacket(connection, session);
        cacheResult(session, message, responseType, responseBody);
        send(connection, session, responseType, message.requestId, message.matchId, responseBody);
    }

    private void ack(WebSocket connection, Session session, WireCodec.Message message) {
        reply(connection, session, message, "ACK", fields("action", message.type));
    }

    private void reject(WebSocket connection, Session session, WireCodec.Message message, String code, String text, boolean fatal) {
        fail(connection, session, message, code, text, fatal);
    }

    private void fail(WebSocket connection, Session session, WireCodec.Message message, String code, String text, boolean fatal) {
        validPacket(connection, session);
        String reqId = message != null ? message.requestId : null;
        String mId = message != null ? message.matchId : null;
        Object body = fields("code", code, "message", text, "fatal", fatal);
        if (message != null && reqId != null) {
            cacheResult(session, message, "ERROR", body);
        }
        send(connection, session, "ERROR", reqId, mId, body);
        if (fatal) {
            close(connection, 1000, text);
        }
    }

    private void malformed(WebSocket connection, Session session, WireCodec.Message message, boolean large) {
        fail(connection, session, message, large ? "MESSAGE_TOO_LARGE" : "BAD_MESSAGE", "Invalid payload", true);
    }

    private void cacheResult(Session session, WireCodec.Message message, String responseType, Object responseBody) {
        if (message == null || message.requestId == null) return;
        session.results.put(message.requestId, new ControlResult(message.type, message.matchId, message.body, responseType, responseBody));
        while (session.results.size() > MAX_CONTROL_RESULTS) {
            Iterator<String> it = session.results.keySet().iterator();
            it.next();
            it.remove();
        }
    }

    private void broadcastRoom(String id) {
        Room room = rooms.get(id);
        if (room == null) return;
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session s = sessions.get(peer);
            if (s != null) sendRoom(peer, s);
        }
    }

    private void sendRoom(WebSocket connection, Session session) {
        Room room = rooms.get(session.roomId);
        if (room == null) return;
        List<RoomPlayer> playerList = new ArrayList<>();
        for (WebSocket peer : room.members) {
            Session s = sessions.get(peer);
            if (s != null) {
                playerList.add(new RoomPlayer(s.playerId, s.role, s.ready, "CONNECTED", s.returned));
            }
        }
        RoomState state = new RoomState(
                session.roomId, room.revision, room.phase, data.map.mapId(), data.mapHash, data.configHash,
                room.matchId, room.countdownRemainingMs, playerList
        );
        send(connection, session, "ROOM_STATE", null, null, state);
    }

    private void send(WebSocket connection, Session session, String type, String requestId, String matchId, Object body) {
        if (connection == null || !connection.isOpen()) return;
        try {
            session.outSeq++;
            String text = codec.encodeServer(type, session.outSeq, requestId, matchId, body);
            connection.send(text);
        } catch (WebsocketNotConnectedException ignored) {
        } catch (RuntimeException ex) {
            log.error("[SEND_ERROR] Failed to send {}: {}", type, ex.getMessage(), ex);
        }
    }

    private void close(WebSocket connection, int code, String reason) {
        try {
            connection.close(code, reason);
        } catch (Throwable ignored) {}
    }

    private void flushHealth(Session session) {}

    private void dispatch(Runnable task) {
        if (!stopping.get() && !logic.isShutdown()) {
            logic.execute(task);
        }
    }

    private void dispatchMessage(WebSocket connection, Runnable task) {
        InboundAdmission admission = inbound.get(connection);
        if (admission == null) return;
        if (admission.pending.incrementAndGet() > MAX_INBOUND_MESSAGES) {
            admission.pending.decrementAndGet();
            if (admission.overflowed.compareAndSet(false, true)) {
                dispatch(() -> {
                    Session session = sessions.get(connection);
                    if (session != null) {
                        fail(connection, session, null, "INBOUND_OVERFLOW", "Inbound queue full", true);
                    }
                });
            }
            return;
        }
        dispatch(() -> {
            try {
                task.run();
            } finally {
                admission.pending.decrementAndGet();
            }
        });
    }

    private static Map<String, Object> fields(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], pairs[i + 1]);
        }
        return out;
    }
}
