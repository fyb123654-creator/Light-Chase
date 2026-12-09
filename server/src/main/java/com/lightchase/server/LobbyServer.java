package com.lightchase.server;

import com.google.gson.JsonObject;
import com.lightchase.contracts.*;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldGeometryService;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMapException;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldMatchEngineFactory;
import com.lightchase.contracts.field.FieldPoseBody;
import com.lightchase.contracts.field.FieldPreviewStage;
import com.lightchase.contracts.field.FieldReady;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSetupStage;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeProtocol;
import com.lightchase.contracts.field.ModeRoomPlayer;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.data.DataFiles;
import com.lightchase.game.V1EngineFactory;
import com.lightchase.network.FieldMapCanonicalizer;
import com.lightchase.network.ModeWireCodec;
import com.lightchase.network.WireCodec;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.java_websocket.WebSocket;
import org.java_websocket.exceptions.WebsocketNotConnectedException;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One logic thread owns lobby, countdown, fixed-step engine and transport inboxes. */
public final class LobbyServer extends WebSocketServer {
    private static final Logger log = LoggerFactory.getLogger(LobbyServer.class);
    private static final long HANDSHAKE_MS = 3000;
    private static final long SUSPECT_MS = 3000;
    private static final long DISCONNECT_MS = 5000;
    private static final long COUNTDOWN_BROADCAST_MS = 100;
    private static final long SESSION_SCAN_MS = 10;
    private static final int MAX_ROOMS = 8;
    private static final int MAX_CONTROL_RESULTS = 128;
    private static final int MAX_OUTBOUND_CONTROL = 64;
    private static final int MAX_INBOUND_MESSAGES = 128;
    private static final int MAX_PREVIEW_PER_SEC = 30;
    private static final long START_NS = System.nanoTime();

    /**
     * Wire protocol family, negotiated once per connection from the version field of its first
     * well-formed frame. A session keeps its family for the whole connection, so the same server
     * port can host legacy classic clients ({@link Protocol#VERSION} = 4) and dual/field clients
     * ({@link ModeProtocol#VERSION} = 3) at the same time.
     */
    enum ProtocolFamily {
        /** Legacy classic client: {@link Protocol#VERSION} envelopes, classic schemas and RoomState. */
        CLASSIC(Protocol.VERSION),
        /** Dual-mode field client: {@link ModeProtocol#VERSION} envelopes, mode schemas and ModeRoomState. */
        MODE(ModeProtocol.VERSION);

        final int version;

        ProtocolFamily(int version) {
            this.version = version;
        }
    }

    /**
     * Last-resort version sniff for a frame whose envelope failed strict decoding (for example a
     * duplicate key). It only picks the error-reply encoding, never trusts a body.
     */
    private static final Pattern FRAME_VERSION = Pattern.compile("\"v\"\\s*:\\s*(\\d{1,9})");

    /** Only transport admission uses atomics; session/game state stays on the logic thread. */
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

    private final WireCodec codec = new WireCodec();
    private final ModeWireCodec modeCodec = new ModeWireCodec();
    /**
     * True when this server also hosts FIELD rooms and accepts the MODE protocol family.
     *
     * <p>Legacy classic-only construction keeps FIELD/RESTART/SET_MODE and the MODE envelope out,
     * preserving the v4 deployment contract for old callers and tests.
     */
    private final boolean fieldEnabled;
    private final DataFiles data;
    private final FieldRules fieldRules;
    private final FieldGeometryService fieldGeometry;
    private final FieldMatchEngineFactory fieldEngineFactory;
    private final LongSupplier clock;
    private final MatchEngineFactory engineFactory;
    private final boolean automaticTimeouts;
    // All session/room mutation and timeout checks execute on this one thread.
    private final ScheduledExecutorService logic = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "lightchase-lobby-logic");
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
        final long openedAt;
        final Map<String, ControlResult> results = new LinkedHashMap<>();
        final Map<String, WireCodec.Message> pendingLeaves = new LinkedHashMap<>();
        final FieldPoseTracker poseTracker = new FieldPoseTracker();
        /** Negotiated wire family; null until the first decodable frame (normally HELLO). */
        ProtocolFamily family;
        String roomId;
        Role role;
        FieldReady lastFieldReady;
        boolean welcomed, ready, departing, suspect, healthBroadcastPending;
        boolean returned, resultAcked;
        long lastGameOverSentAt;
        long inputWindowStart, controlWindowStart, previewWindowStart;
        int inputCount, controlCount, previewCount;
        Long inputViolationStart, controlViolationStart;
        final Deque<OutboundMessage> controlQueue = new ArrayDeque<>();
        OutboundMessage pendingSnapshot;
        String mapHash, configHash;
        int badMessages;
        long inSeq, outSeq, lastPacket;
        Long lastStaleReport;
        Long lastStaleInputReport;
        Long lastStaleMapReport;
        Long lastStalePoseReport;
        Long lastStaleMatchReport;
        Session(long now) {
            openedAt = lastPacket = now;
            inputWindowStart = controlWindowStart = previewWindowStart = now;
        }
    }

    /** JSON object equality ignores key order without conflating strings and numbers. */
    private static final class ControlResult {
        final String action, matchId, responseType;
        final JsonObject requestBody;
        final Object responseBody;
        ControlResult(WireCodec.Message request, String responseType, Object responseBody) {
            action = request.type;
            matchId = request.matchId;
            requestBody = request.body.deepCopy();
            this.responseType = responseType;
            this.responseBody = responseBody;
        }
        boolean matches(WireCodec.Message request) {
            return action.equals(request.type) && Objects.equals(matchId, request.matchId)
                    && requestBody.equals(request.body);
        }
    }

    private static final class Room {
        long revision;
        RoomPhase phase = RoomPhase.LOBBY;
        GameMode mode = GameMode.CLASSIC;
        /**
         * Wire family of the session that created the room. Rooms are family-homogeneous: a
         * classic session and a field/mode session never share one room, so a FIELD room also
         * cannot contain a session that is unable to speak the field schema.
         */
        ProtocolFamily protocolFamily;
        String hostPlayerId;
        long modeRevision;
        long fieldRevision;
        FieldMap fieldMap;
        FieldSetupStage setupStage = FieldSetupStage.NONE;
        String setupDrawerId;
        long countdownStartedAt, countdownBroadcastAt;
        int countdownRemainingMs;
        String matchId;
        MatchRuntime match;
        FieldMatchRuntime fieldMatch;
        MatchResult result;
        final List<WebSocket> members = new ArrayList<>();
    }

    public LobbyServer(InetSocketAddress address, DataFiles data) {
        this(address, data, LobbyServer::monotonicMs, true);
    }

    /**
     * Unified dual-protocol server: one listener/port accepts both the legacy classic family
     * ({@link Protocol#VERSION}) and the dual-mode field family ({@link ModeProtocol#VERSION}),
     * and hosts CLASSIC and FIELD rooms side by side.
     *
     * <p>The protocol family is negotiated per connection from its first frame; rooms are
     * family-homogeneous so a classic session never receives the mode schema.
     */
    public static LobbyServer dualMode(
            InetSocketAddress address,
            DataFiles classicData,
            FieldRules fieldRules,
            FieldGeometryService fieldGeometry,
            FieldMatchEngineFactory fieldEngineFactory) {
        return new LobbyServer(
                address,
                classicData,
                fieldRules,
                fieldGeometry,
                fieldEngineFactory,
                LobbyServer::monotonicMs,
                true,
                new V1EngineFactory());
    }

    private static long monotonicMs() {
        return Math.max(0L, (System.nanoTime() - START_NS) / 1_000_000L);
    }

    // Test-only dependency injection; never exposed as a protocol or player setting.
    LobbyServer(InetSocketAddress address, DataFiles data, LongSupplier clock, boolean automaticTimeouts) {
        this(address, data, clock, automaticTimeouts, new V1EngineFactory());
    }

    LobbyServer(InetSocketAddress address, DataFiles data, LongSupplier clock, boolean automaticTimeouts,
                MatchEngineFactory engineFactory) {
        this(address, data, false, null, null, null, clock, automaticTimeouts, engineFactory);
    }

    LobbyServer(
            InetSocketAddress address,
            DataFiles data,
            FieldRules fieldRules,
            FieldGeometryService fieldGeometry,
            FieldMatchEngineFactory fieldEngineFactory,
            LongSupplier clock,
            boolean automaticTimeouts,
            MatchEngineFactory engineFactory) {
        this(
                address,
                data,
                true,
                Objects.requireNonNull(fieldRules, "fieldRules"),
                Objects.requireNonNull(fieldGeometry, "fieldGeometry"),
                Objects.requireNonNull(fieldEngineFactory, "fieldEngineFactory"),
                clock,
                automaticTimeouts,
                engineFactory);
    }

    private LobbyServer(
            InetSocketAddress address,
            DataFiles data,
            boolean fieldEnabled,
            FieldRules fieldRules,
            FieldGeometryService fieldGeometry,
            FieldMatchEngineFactory fieldEngineFactory,
            LongSupplier clock,
            boolean automaticTimeouts,
            MatchEngineFactory engineFactory) {
        super(address);
        this.fieldEnabled = fieldEnabled;
        this.data = Objects.requireNonNull(data);
        this.fieldRules = fieldRules;
        this.fieldGeometry = fieldGeometry;
        this.fieldEngineFactory = fieldEngineFactory;
        this.clock = Objects.requireNonNull(clock);
        this.engineFactory = Objects.requireNonNull(engineFactory);
        this.automaticTimeouts = automaticTimeouts;
        setReuseAddr(true);
        setConnectionLostTimeout(0);
    }

    /** Family used for replies until the peer's first frame identifies it. */
    private ProtocolFamily fallbackFamily() {
        return fieldEnabled ? ProtocolFamily.MODE : ProtocolFamily.CLASSIC;
    }

    /** Family that encodes every reply for this session; known once its first frame decoded. */
    private ProtocolFamily replyFamily(Session session) {
        if (session != null && session.family != null) return session.family;
        return fallbackFamily();
    }

    private ProtocolFamily detectFamily(int version) {
        if (version == Protocol.VERSION) return ProtocolFamily.CLASSIC;
        if (version == ModeProtocol.VERSION && fieldEnabled) return ProtocolFamily.MODE;
        return null;
    }

    private String supportedVersions() {
        return fieldEnabled
                ? Protocol.VERSION + " (classic) or " + ModeProtocol.VERSION + " (dual-mode)"
                : Integer.toString(Protocol.VERSION);
    }

    private void validateClient(Session session, WireCodec.Message message) {
        if (session.family == ProtocolFamily.MODE) modeCodec.validateClient(message);
        else codec.validateClient(message);
    }

    /**
     * Recovers the wire family from a frame whose strict envelope decoding failed (for example a
     * duplicate key). Only the error reply encoding is chosen from it; the body stays untrusted.
     * Returns null when the text does not look like a supported frame.
     */
    private ProtocolFamily sniffFamily(String text) {
        if (text == null) return null;
        Matcher matcher = FRAME_VERSION.matcher(text);
        if (!matcher.find()) return null;
        try {
            return detectFamily(Integer.parseInt(matcher.group(1)));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public void awaitStart() throws Exception {
        if (!started.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Server startup timed out");
        if (startFailure != null) throw startFailure;
    }

    public void shutdown() throws InterruptedException {
        if (!stopping.compareAndSet(false, true)) return;
        log.info("[SHUTDOWN] Initiating LobbyServer graceful shutdown on port {}...", getPort());
        logic.shutdown();
        if (!logic.awaitTermination(2, TimeUnit.SECONDS)) {
            logic.shutdownNow();
        }
        stop(1000);
        inbound.clear();
        log.info("[SHUTDOWN] LobbyServer stopped, active connections closed, port released.");
    }

    @Override public void onOpen(WebSocket connection, ClientHandshake handshake) {
        inbound.put(connection, new InboundAdmission());
        String path = handshake.getResourceDescriptor();
        long openedAt = clock.getAsLong();
        dispatch(() -> {
            Session session = new Session(openedAt);
            sessions.put(connection, session);
            log.info("[CONNECT] Client transport connected from {}, totalSessions={}",
                    safeRemote(connection), sessions.size());
            if (!"/game".equals(path)) {
                fail(connection, session, null, "BAD_MESSAGE", "Use WebSocket path /game", true);
            }
        });
    }

    @Override public void onClose(WebSocket connection, int code, String reason, boolean remote) {
        inbound.remove(connection);
        dispatch(() -> {
            Session session = sessions.get(connection);
            String playerId = session != null ? session.playerId : "unknown";
            String roomId = session != null ? session.roomId : null;
            log.info("[DISCONNECT] Client disconnected: playerId={}, roomId={}, code={}, reason={}, remote={}",
                    playerId, roomId, code, reason, remote);
            disconnected(connection);
        });
    }

    @Override public void onMessage(WebSocket connection, String text) {
        // Oversize payloads must not be retained by the executor while its consumer is behind.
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

    private void receive(WebSocket connection, String text) {
        Session session = sessions.get(connection);
        if (session == null || expire(connection, session, clock.getAsLong())) return;
        WireCodec.Message message = null;
        try {
            // Envelope framing is shared by both families; the version field picks the family.
            message = codec.decode(text);
            if (session.family == null) {
                ProtocolFamily detected = detectFamily(message.v);
                if (detected == null) {
                    fail(connection, session, message, "VERSION_MISMATCH",
                            "Protocol version must be " + supportedVersions(), true);
                    return;
                }
                session.family = detected;
                log.info("[PROTOCOL] Session {} negotiated {} protocol version {}",
                        session.id, detected, detected.version);
            } else if (message.v != session.family.version) {
                fail(connection, session, message, "VERSION_MISMATCH",
                        "Protocol version must be " + session.family.version
                                + " for this " + session.family + " session", true);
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
            // A valid envelope consumes its sequence even when its body is rejected.
            // Liveness is refreshed only after semantic acceptance, not merely a valid body.
            session.inSeq = message.seq;
            validateClient(session, message);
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
            WireCodec.Message pending = session.pendingLeaves.get(message.requestId);
            if (pending != null) {
                if (!pending.type.equals(message.type) || !Objects.equals(pending.matchId, message.matchId)
                        || !pending.body.equals(message.body)) {
                    fail(connection, session, message, "REQUEST_ID_REUSED", "Request ID reused with different contents", false);
                } else {
                    validPacket(connection, session);
                }
                return; // First leave still waits for the next rule step, including its ACK.
            }
            if ("INPUT".equals(message.type)) {
                input(connection, session, message);
                return;
            }
            if (fieldEnabled && "FIELD_POSE".equals(message.type)) {
                fieldPose(connection, session, message);
                return;
            }
            if (fieldEnabled && "FIELD_INTENT".equals(message.type)) {
                fieldIntent(connection, session, message);
                return;
            }
            if (fieldEnabled && "FIELD_DRAW_PREVIEW".equals(message.type)) {
                fieldDrawPreview(connection, session, message);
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
            if (session.family == null) {
                // A malformed first frame still hints at its family, so the BAD_MESSAGE reply is
                // encoded in the version that client can actually read.
                session.family = sniffFamily(text);
            }
            malformed(connection, session, message, "MESSAGE_TOO_LARGE".equals(ex.getMessage()));
        } catch (RuntimeException ex) {
            // A server defect must not be misreported as malformed client input.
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
                    log.info("[HANDSHAKE] Handshake completed: sessionId={}, playerId={}, clientSeq={}",
                            session.id, session.playerId, message.seq);
                    reply(connection, session, message, "WELCOME", fields("sessionId", session.id,
                            "playerId", session.playerId, "protocolVersion", replyFamily(session).version,
                            "mapHash", data.mapHash, "configHash", data.configHash,
                            "heartbeatMs", 1000, "disconnectMs", DISCONNECT_MS));
                }
                break;
            case "JOIN_ROOM": join(connection, session, message); break;
            case "SELECT_ROLE": selectRole(connection, session, message); break;
            case "SET_READY": setReady(connection, session, message); break;
            case "SET_MODE":
                if (fieldEnabled) setMode(connection, session, message);
                else reject(connection, session, message, "INVALID_PHASE", "Action is unavailable in this phase", false);
                break;
            case "SUBMIT_FIELD_MAP":
                if (fieldEnabled) submitFieldMap(connection, session, message);
                else reject(connection, session, message, "INVALID_PHASE", "Action is unavailable in this phase", false);
                break;
            case "CONFIRM_FIELD_SETUP":
                if (fieldEnabled) confirmFieldSetup(connection, session, message);
                else reject(connection, session, message, "INVALID_PHASE", "Action is unavailable in this phase", false);
                break;
            case "RESTART_FIELD_DRAW":
                if (fieldEnabled) restartFieldDraw(connection, session, message);
                else reject(connection, session, message, "INVALID_PHASE", "Action is unavailable in this phase", false);
                break;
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
                }
                else {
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
        if (fieldEnabled && room.mode != GameMode.CLASSIC) {
            reject(connection, session, message, "WRONG_MODE", "Classic input requires CLASSIC mode", false);
            return;
        }
        if (!room.matchId.equals(message.matchId)) {
            reject(connection, session, message, "STALE_MATCH", "Input belongs to another match", false);
            return;
        }
        long now = clock.getAsLong();
        String error = room.match.input(session.playerId, WireCodec.integer(message.body, "inputSeq"),
                message.body.get("moveX").getAsDouble(), message.body.get("moveY").getAsDouble(),
                WireCodec.bool(message.body, "interactHeld"),
                message.body.get("dropId").isJsonNull() ? null : WireCodec.integer(message.body, "dropId"), now);
        if (error == null) { validPacket(connection, session); return; }
        if ("STALE_INPUT".equals(error)) {
            if (session.lastStaleInputReport != null && now - session.lastStaleInputReport < 1000) return;
            session.lastStaleInputReport = now;
        }
        reject(connection, session, message, error, "Input was not accepted", false);
    }

    private void fieldDrawPreview(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) return;
        Room room = rooms.get(session.roomId);
        if (room == null || room.mode != GameMode.FIELD || room.phase != RoomPhase.LOBBY) return;
        long now = clock.getAsLong();
        if (now - session.previewWindowStart >= 1000) {
            session.previewWindowStart = now;
            session.previewCount = 0;
        }
        session.previewCount++;
        if (session.previewCount > MAX_PREVIEW_PER_SEC) {
            return; // Silently drop excess preview packets; never close or return ERROR.
        }
        FieldDrawPreview preview = modeCodec.body(message, FieldDrawPreview.class);
        if (preview.fieldRevision() != room.fieldRevision) {
            return;
        }
        validPacket(connection, session);
        for (WebSocket peer : new ArrayList<>(room.members)) {
            if (peer == connection) continue;
            Session peerSession = sessions.get(peer);
            if (peerSession != null) {
                send(peer, peerSession, "FIELD_DRAW_PREVIEW", null, null, preview);
            }
        }
    }

    private void confirmFieldSetup(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (room.mode != GameMode.FIELD) {
            reject(connection, session, message, "WRONG_MODE", "Field setup requires FIELD mode", false);
            return;
        }
        if (room.phase != RoomPhase.LOBBY) {
            reject(connection, session, message, "INVALID_PHASE", "Field setup can only be confirmed in LOBBY", false);
            return;
        }
        if (room.members.size() != 2 || room.setupDrawerId == null) {
            reject(connection, session, message, "INVALID_STAGE", "Two players are required for field setup", false);
            return;
        }
        String stage = WireCodec.string(message.body, "stage");
        boolean isBoundaryDrawer = Objects.equals(session.playerId, room.setupDrawerId);
        switch (stage) {
            case "BOUNDARY" -> {
                if (room.setupStage == FieldSetupStage.BOUNDARY_DRAWING
                        || room.setupStage == FieldSetupStage.BOUNDARY_REVIEW) {
                    if (!isBoundaryDrawer) {
                        reject(connection, session, message, "INVALID_STAGE",
                                "Waiting for boundary drawer confirmation", false);
                        return;
                    }
                    room.setupStage = FieldSetupStage.BOUNDARY_CONFIRMING;
                } else if (room.setupStage == FieldSetupStage.BOUNDARY_CONFIRMING) {
                    if (isBoundaryDrawer) {
                        reject(connection, session, message, "INVALID_STAGE",
                                "Waiting for peer boundary confirmation", false);
                        return;
                    }
                    room.setupStage = FieldSetupStage.WALL_DRAWING;
                    room.fieldRevision++;
                } else {
                    reject(connection, session, message, "INVALID_STAGE",
                            "Cannot confirm BOUNDARY in stage " + room.setupStage, false);
                    return;
                }
            }
            case "WALL" -> {
                if (room.setupStage == FieldSetupStage.WALL_DRAWING
                        || room.setupStage == FieldSetupStage.WALL_REVIEW) {
                    if (!isBoundaryDrawer) {
                        reject(connection, session, message, "INVALID_STAGE",
                                "Waiting for the drawer to finish the walls", false);
                        return;
                    }
                    room.setupStage = FieldSetupStage.WALL_CONFIRMING;
                } else if (room.setupStage == FieldSetupStage.WALL_CONFIRMING) {
                    if (isBoundaryDrawer) {
                        reject(connection, session, message, "INVALID_STAGE",
                                "Waiting for peer wall confirmation", false);
                        return;
                    }
                    room.setupStage = FieldSetupStage.READY;
                    room.fieldRevision++;
                    clearPreparation(room);
                    if (room.fieldMap != null) {
                        FieldMapDraft canonical = FieldMapCanonicalizer.canonicalize(room.fieldMap.map());
                        String mapHash = FieldMapCanonicalizer.sha256Hex(canonical);
                        room.fieldMap = new FieldMap(canonical, mapHash, room.fieldMap.geometry());
                    }
                } else {
                    reject(connection, session, message, "INVALID_STAGE",
                            "Cannot confirm WALL in stage " + room.setupStage, false);
                    return;
                }
            }
            default -> {
                reject(connection, session, message, "INVALID_STAGE", "Unknown setup stage", false);
                return;
            }
        }
        room.revision++;
        ack(connection, session, message);
        broadcastRoom(session.roomId);
    }

    private void restartFieldDraw(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (room.mode != GameMode.FIELD) {
            reject(connection, session, message, "WRONG_MODE", "Field setup requires FIELD mode", false);
            return;
        }
        if (room.phase != RoomPhase.LOBBY) {
            reject(connection, session, message, "INVALID_PHASE", "Field setup can only be restarted in LOBBY", false);
            return;
        }
        switch (room.setupStage) {
            case BOUNDARY_DRAWING, BOUNDARY_REVIEW, BOUNDARY_CONFIRMING -> {
                room.setupStage = FieldSetupStage.BOUNDARY_DRAWING;
                clearDrawPreview(room, FieldPreviewStage.BOUNDARY);
            }
            case WALL_DRAWING, WALL_REVIEW, WALL_CONFIRMING -> {
                room.setupStage = FieldSetupStage.WALL_DRAWING;
                clearDrawPreview(room, FieldPreviewStage.WALL);
            }
            case READY -> {
                // Both passes were confirmed but no map has been published yet: the floor was
                // rejected on submit, so the only useful recovery is to walk it again.
                if (room.fieldMap != null) {
                    reject(connection, session, message, "INVALID_STAGE",
                            "The map is already accepted", false);
                    return;
                }
                room.setupStage = FieldSetupStage.BOUNDARY_DRAWING;
                clearDrawPreview(room, FieldPreviewStage.BOUNDARY);
            }
            default -> {
                reject(connection, session, message, "INVALID_STAGE",
                        "Cannot restart drawing in stage " + room.setupStage, false);
                return;
            }
        }
        room.revision++;
        ack(connection, session, message);
        broadcastRoom(session.roomId);
    }

    private void seedFieldSetupIfReady(Room room, boolean forceReseed) {
        if (!fieldEnabled || room.mode != GameMode.FIELD || room.phase != RoomPhase.LOBBY) {
            if (room.mode != GameMode.FIELD) {
                room.setupStage = FieldSetupStage.NONE;
                room.setupDrawerId = null;
            }
            return;
        }
        if (room.members.size() < 2) {
            room.setupStage = FieldSetupStage.NONE;
            room.setupDrawerId = null;
            return;
        }
        Session first = sessions.get(room.members.get(0));
        Session second = sessions.get(room.members.get(1));
        if (first == null || second == null
                || first.role == null || second.role == null || first.role == second.role
                || !first.ready || !second.ready) {
            if (room.setupStage == FieldSetupStage.NONE) {
                room.setupDrawerId = null;
            }
            return;
        }
        if (forceReseed || room.setupStage == FieldSetupStage.NONE
                || room.setupDrawerId == null || !hasMemberPlayer(room, room.setupDrawerId)) {
            Session picked = hostSession(room);
            room.setupDrawerId = picked != null ? picked.playerId : null;
            room.setupStage = room.setupDrawerId != null
                    ? FieldSetupStage.BOUNDARY_DRAWING
                    : FieldSetupStage.NONE;
        }
    }

    /**
     * The drawer is always the host.
     *
     * <p>Both drawing passes belong to the same phone because the map has to be built in one AR
     * frame: two phones have independent ARCore origins, so geometry walked on one cannot be placed
     * on a floor walked by the other. The map is also published with {@code SUBMIT_FIELD_MAP},
     * which only the host may send, so naming the host the drawer keeps the whole setup in the hands
     * that can finish it. The peer still confirms each pass, so nobody accepts a floor they did not
     * walk.
     */
    private Session hostSession(Room room) {
        for (WebSocket peer : room.members) {
            Session s = sessions.get(peer);
            if (s != null && Objects.equals(s.playerId, room.hostPlayerId)) {
                return s;
            }
        }
        return room.members.isEmpty() ? null : sessions.get(room.members.get(0));
    }

    private boolean hasMemberPlayer(Room room, String playerId) {
        if (playerId == null) return false;
        for (WebSocket peer : room.members) {
            Session s = sessions.get(peer);
            if (s != null && playerId.equals(s.playerId)) return true;
        }
        return false;
    }

    private void clearDrawPreview(Room room, FieldPreviewStage stage) {
        if (stage == null || room.members.isEmpty()) return;
        FieldDrawPreview clear = new FieldDrawPreview(room.fieldRevision, stage, List.of());
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session s = sessions.get(peer);
            if (s != null) {
                send(peer, s, "FIELD_DRAW_PREVIEW", null, null, clear);
            }
        }
    }

    private static FieldPreviewStage previewStageName(FieldSetupStage stage) {
        if (stage == null) return null;
        return switch (stage) {
            case BOUNDARY_DRAWING, BOUNDARY_REVIEW, BOUNDARY_CONFIRMING -> FieldPreviewStage.BOUNDARY;
            case WALL_DRAWING, WALL_REVIEW, WALL_CONFIRMING -> FieldPreviewStage.WALL;
            default -> null;
        };
    }

    private void fieldPose(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (room == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        if (room.mode != GameMode.FIELD) {
            reject(connection, session, message, "WRONG_MODE", "Field pose requires FIELD mode", false);
            return;
        }
        if (session.departing) {
            return;
        }
        long now = clock.getAsLong();
        if (room.phase == RoomPhase.FINISHED) {
            reject(connection, session, message, "INVALID_PHASE", "Match has finished", false);
            return;
        }
        if (room.phase == RoomPhase.RUNNING) {
            if (message.matchId == null) {
                // Per 02 §3.2 #4: quietly drop pre-match poses still in flight across transition.
                return;
            }
            if (!Objects.equals(room.matchId, message.matchId)) {
                reportRateLimitedError(connection, session, message, "STALE_MATCH", "Pose belongs to another match",
                        now, session.lastStaleMatchReport, ts -> session.lastStaleMatchReport = ts);
                return;
            }
        } else {
            if (message.matchId != null) {
                reject(connection, session, message, "INVALID_PHASE", "No running match", false);
                return;
            }
            if (room.fieldMap == null) {
                reject(connection, session, message, "FIELD_MAP_REQUIRED", "Submit a field map first", false);
                return;
            }
            if (session.role == null) {
                reject(connection, session, message, "ROLE_REQUIRED", "Select a role first", false);
                return;
            }
        }

        FieldPoseBody body = modeCodec.body(message, FieldPoseBody.class);
        if (body.modeRevision() != room.modeRevision || body.fieldRevision() != room.fieldRevision) {
            reportRateLimitedError(connection, session, message, "STALE_FIELD_MAP", "Pose revision does not match room",
                    now, session.lastStaleMapReport, ts -> session.lastStaleMapReport = ts);
            return;
        }

        if (room.phase == RoomPhase.RUNNING) {
            String err = room.fieldMatch.pose(session.playerId, body, now);
            if (err == null) {
                validPacket(connection, session);
                return;
            }
            if ("STALE_POSE".equals(err)) {
                reportRateLimitedError(connection, session, message, "STALE_POSE", "Pose sequence must increase",
                        now, session.lastStalePoseReport, ts -> session.lastStalePoseReport = ts);
                return;
            }
            reject(connection, session, message, err, "Field pose was not accepted", false);
            return;
        }

        String semanticError = FieldPoseTracker.validateBody(body, session.role);
        if (semanticError != null) {
            reject(connection, session, message, semanticError, "Field pose was not accepted", false);
            return;
        }
        if (body.poseSeq() <= session.poseTracker.lastPoseSeq()) {
            reportRateLimitedError(connection, session, message, "STALE_POSE", "Pose sequence must increase",
                    now, session.lastStalePoseReport, ts -> session.lastStalePoseReport = ts);
            return;
        }
        validPacket(connection, session);
        session.poseTracker.accept(body, now);

        FieldReady updated = session.poseTracker.evaluateReady(
                room.fieldMap, fieldRules, fieldGeometry, session.role, now);
        boolean readyChanged = !Objects.equals(session.lastFieldReady, updated);
        if (room.phase == RoomPhase.COUNTDOWN && !canStart(room, now)) {
            clearPreparation(room);
            room.revision++;
            broadcastRoom(session.roomId);
        } else {
            if (room.phase == RoomPhase.LOBBY && session.ready && !isFieldPlayerStartable(room, session, now)) {
                session.ready = false;
                readyChanged = true;
            }
            if (readyChanged) {
                room.revision++;
                broadcastRoom(session.roomId);
            }
        }
    }

    private void fieldIntent(WebSocket connection, Session session, WireCodec.Message message) {
        Room room = session.roomId == null ? null : rooms.get(session.roomId);
        if (room == null) {
            reject(connection, session, message, "INVALID_PHASE", "Intent requires a running match", false);
            return;
        }
        if (room.mode != GameMode.FIELD) {
            reject(connection, session, message, "WRONG_MODE", "Field intent requires FIELD mode", false);
            return;
        }
        if (room.phase != RoomPhase.RUNNING || room.fieldMatch == null) {
            reject(connection, session, message, "INVALID_PHASE", "Intent requires a running match", false);
            return;
        }
        long now = clock.getAsLong();
        if (!Objects.equals(room.matchId, message.matchId)) {
            reportRateLimitedError(connection, session, message, "STALE_MATCH", "Intent belongs to another match",
                    now, session.lastStaleMatchReport, ts -> session.lastStaleMatchReport = ts);
            return;
        }
        if (session.departing) {
            return;
        }
        com.lightchase.contracts.field.FieldIntentBody body =
                modeCodec.body(message, com.lightchase.contracts.field.FieldIntentBody.class);
        String error = room.fieldMatch.intent(
                session.playerId, body.intentSeq(), body.interactHeld(), body.dropId(), now);
        if (error == null) {
            validPacket(connection, session);
            return;
        }
        if ("STALE_INPUT".equals(error)) {
            if (session.lastStaleInputReport != null && now - session.lastStaleInputReport < 1000) return;
            session.lastStaleInputReport = now;
        }
        reject(connection, session, message, error, "Field intent was not accepted", false);
    }

    private void reportRateLimitedError(
            WebSocket connection,
            Session session,
            WireCodec.Message message,
            String code,
            String detail,
            long now,
            Long lastAt,
            java.util.function.LongConsumer recordAt) {
        if (lastAt != null && now - lastAt < 1000) return;
        recordAt.accept(now);
        reject(connection, session, message, code, detail, false);
    }

    private boolean checkRateLimit(WebSocket connection, Session session, WireCodec.Message message, long now) {
        if ("INPUT".equals(message.type)
                || (fieldEnabled && ("FIELD_POSE".equals(message.type) || "FIELD_INTENT".equals(message.type)))) {
            if (now - session.inputWindowStart >= 1000) {
                if (session.inputCount <= 60) session.inputViolationStart = null;
                session.inputWindowStart = now;
                session.inputCount = 0;
            }
            session.inputCount++;
            if (session.inputCount > 60) {
                if (session.inputViolationStart == null) session.inputViolationStart = now;
                boolean fatal = (now - session.inputViolationStart >= 3000);
                log.warn("[RATE_LIMIT] Client {} in roomId={} exceeded input rate limit (count={}), fatal={}",
                        session.playerId, session.roomId, session.inputCount, fatal);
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
                log.warn("[RATE_LIMIT] Client {} in roomId={} exceeded control rate limit (count={}), fatal={}",
                        session.playerId, session.roomId, session.controlCount, fatal);
                reject(connection, session, message, "RATE_LIMITED", "Control rate limit exceeded (max 10/s)", fatal);
                return false;
            }
        }
        return true;
    }

    private void resultAck(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            fail(connection, session, message, "INVALID_PHASE", "Not in a room", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (room == null) {
            fail(connection, session, message, "INVALID_PHASE", "Not in a room", false);
            return;
        }
        if (room.phase == RoomPhase.RUNNING) {
            if (!Objects.equals(room.matchId, message.matchId)) {
                fail(connection, session, message, "STALE_MATCH", "Result acknowledgement belongs to another match", false);
            } else {
                fail(connection, session, message, "INVALID_PHASE", "Match is still running", false);
            }
            return;
        }
        if (room.phase != RoomPhase.FINISHED) {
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
        if (room == null) {
            reject(connection, session, message, "INVALID_PHASE", "No running or finished match", false);
            return;
        }
        if (room.phase == RoomPhase.RUNNING) {
            if (!Objects.equals(room.matchId, message.matchId)) {
                reject(connection, session, message, "STALE_MATCH", "Request belongs to another match", false);
            } else {
                reject(connection, session, message, "INVALID_PHASE", "Match is still running", false);
            }
            return;
        }
        if (room.phase != RoomPhase.FINISHED) {
            reject(connection, session, message, "INVALID_PHASE", "No finished match in this room", false);
            return;
        }
        String resultId = WireCodec.string(message.body, "resultId");
        if (!Objects.equals(room.matchId, message.matchId) || room.result == null || !room.result.resultId.equals(resultId)) {
            reject(connection, session, message, "RESULT_MISMATCH", "Result does not match current match", false);
            return;
        }
        if (session.returned) {
            ack(connection, session, message);
            sendRoom(connection, session);
            return;
        }
        session.returned = true;
        session.resultAcked = true;
        log.info("[RETURN_LOBBY] Player {} returned in roomId={}, matchId={}",
                session.playerId, session.roomId, message.matchId);
        ack(connection, session, message);
        checkLobbyTransition(session.roomId, room);
    }

    private void checkLobbyTransition(String id, Room room) {
        if (room.phase != RoomPhase.FINISHED) return;
        if (room.members.isEmpty()) return;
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
            room.fieldMatch = null;
            room.result = null;
            // Clear readiness before anything looks at it again: the next round begins with the
            // players agreeing to start, not with a drawing pass they never asked for.
            for (WebSocket peer : room.members) {
                Session s = sessions.get(peer);
                if (s != null) {
                    s.ready = false;
                    s.returned = false;
                    s.resultAcked = false;
                    s.lastFieldReady = null;
                    if (fieldEnabled && room.mode == GameMode.FIELD) {
                        s.poseTracker.clearSample();
                    }
                }
            }
            if (fieldEnabled && room.mode == GameMode.FIELD) {
                room.fieldMap = null;
                room.fieldRevision++;
                // A finished round takes its floor with it: the next one is walked again, so the
                // room goes back to a plain FIELD lobby instead of asking for a map it lost.
                room.setupStage = FieldSetupStage.NONE;
                room.setupDrawerId = null;
                seedFieldSetupIfReady(room, false);
            }
            room.revision++;
            log.info("[STATE_TRANSITION] roomId={} phase transition: FINISHED -> LOBBY, all players returned, state reset, roles retained, revision={}",
                    id, room.revision);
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
            if (!session.roomId.equals(id)) reject(connection, session, message, "INVALID_PHASE", "Leave current room first", false);
            else {
                ack(connection, session, message);
                sendRoom(connection, session); // No revision change or peer broadcast on rejoin.
            }
        } else {
            Room room = rooms.get(id);
            if (room == null && rooms.size() >= MAX_ROOMS) {
                reject(connection, session, message, "SERVER_BUSY", "Maximum 8 rooms", true);
                return;
            }
            // Rooms are family-homogeneous: a classic client and a mode/field client never share
            // one room, so a session only ever needs its own codec, schema and state projection.
            if (room != null && room.protocolFamily != null && room.protocolFamily != session.family) {
                reject(connection, session, message, "INCOMPATIBLE_PROTOCOL",
                        "Room " + id + " uses the " + room.protocolFamily
                                + " protocol family; this session speaks " + session.family,
                        false);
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
                room.protocolFamily = session.family;
                room.hostPlayerId = session.playerId;
                rooms.put(id, room);
            } else if (room.hostPlayerId == null && room.members.isEmpty()) {
                room.protocolFamily = session.family;
                room.hostPlayerId = session.playerId;
            }
            room.members.add(connection);
            seedFieldSetupIfReady(room, false);
            room.revision++;
            session.roomId = id;
            session.poseTracker.clearSample();
            session.lastFieldReady = null;
            log.info("[ROOM] Player {} joined roomId={}, revision={}, members={}",
                    session.playerId, id, room.revision, room.members.size());
            ack(connection, session, message);
            broadcastRoom(id);
        }
    }

    private void setMode(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (room.phase != RoomPhase.LOBBY) {
            reject(connection, session, message, "INVALID_PHASE", "Mode can only be changed in LOBBY", false);
            return;
        }
        if (!Objects.equals(room.hostPlayerId, session.playerId)) {
            reject(connection, session, message, "NOT_ROOM_HOST", "Only the room host can change mode", false);
            return;
        }
        GameMode target = GameMode.valueOf(WireCodec.string(message.body, "mode"));
        // Defensive: only the MODE family is able to submit field setup and pose frames, so a
        // classic-family room must stay CLASSIC even if a forged message got this far.
        if (target == GameMode.FIELD && room.protocolFamily == ProtocolFamily.CLASSIC) {
            reject(connection, session, message, "INCOMPATIBLE_PROTOCOL",
                    "A classic protocol room cannot host FIELD matches", false);
            return;
        }
        if (room.mode == target) {
            ack(connection, session, message);
            sendRoom(connection, session);
            return;
        }
        room.mode = target;
        room.modeRevision++;
        room.fieldRevision++;
        room.fieldMap = null;
        clearPreparation(room);
        seedFieldSetupIfReady(room, true);
        for (WebSocket peer : room.members) {
            Session s = sessions.get(peer);
            if (s != null) {
                s.poseTracker.clearSample();
                s.lastFieldReady = null;
            }
        }
        room.revision++;
        ack(connection, session, message);
        broadcastRoom(session.roomId);
    }

    private void submitFieldMap(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        Room room = rooms.get(session.roomId);
        if (room.mode != GameMode.FIELD) {
            reject(connection, session, message, "WRONG_MODE", "Submitting a field map requires FIELD mode", false);
            return;
        }
        if (room.phase != RoomPhase.LOBBY) {
            reject(connection, session, message, "INVALID_PHASE", "Map can only be submitted in LOBBY", false);
            return;
        }
        if (!Objects.equals(room.hostPlayerId, session.playerId)) {
            reject(connection, session, message, "NOT_ROOM_HOST", "Only the room host can submit the field map", false);
            return;
        }
        ModeWireCodec.SubmitFieldMapBody body = modeCodec.body(message, ModeWireCodec.SubmitFieldMapBody.class);
        if (body.baseFieldRevision() != room.fieldRevision) {
            reject(connection, session, message, "STALE_FIELD_MAP", "Base field revision is stale", false);
            return;
        }
        FieldGeometry geometry;
        FieldMapDraft canonical;
        String mapHash;
        try {
            geometry = Objects.requireNonNull(
                    fieldGeometry.validateAndCompile(body.draft(), fieldRules),
                    "FieldGeometry");
            canonical = FieldMapCanonicalizer.canonicalize(body.draft());
            mapHash = FieldMapCanonicalizer.sha256Hex(canonical);
        } catch (FieldMapException ex) {
            reject(connection, session, message, "INVALID_FIELD_MAP", ex.path() + ": " + ex.getMessage(), false);
            return;
        } catch (IllegalArgumentException ex) {
            reject(connection, session, message, "INVALID_FIELD_MAP", ex.getMessage(), false);
            return;
        }
        room.fieldMap = new FieldMap(canonical, mapHash, geometry);
        room.fieldRevision++;
        room.setupStage = FieldSetupStage.READY;
        clearPreparation(room);
        for (WebSocket peer : room.members) {
            Session s = sessions.get(peer);
            if (s != null) {
                s.poseTracker.clearSample();
                s.lastFieldReady = null;
            }
        }
        room.revision++;
        ack(connection, session, message);
        broadcastRoom(session.roomId);
    }

    private void selectRole(WebSocket connection, Session session, WireCodec.Message message) {
        if (session.roomId == null) {
            reject(connection, session, message, "NOT_IN_ROOM", "Join first", false);
            return;
        }
        String roleName = WireCodec.nullableString(message.body, "role");
        Role role = roleName == null ? null : Role.valueOf(roleName);
        Room room = rooms.get(session.roomId);
        if (!lobbyPhase(connection, session, message, room)) return;
        if (role != null) {
            for (WebSocket peer : room.members) {
                if (peer != connection && sessions.get(peer).role == role) {
                    reject(connection, session, message, "ROLE_TAKEN", "Choose the other role", false);
                    return;
                }
            }
        }
        boolean changed = session.role != role;
        session.role = role;
        if (changed) {
            clearPreparation(room);
            if (fieldEnabled && room.mode == GameMode.FIELD) {
                session.poseTracker.clearSample();
                session.lastFieldReady = null;
            }
            room.revision++;
        }
        log.info("[ROOM] Player {} {} in roomId={}, revision={}",
                session.playerId, role == null ? "cleared role" : "selected role " + role,
                session.roomId, room.revision);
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
        long now = clock.getAsLong();
        // Before a field map exists READY means "ready to draw the room". The pose/start-zone
        // checks only apply to the second READY, when the map is present and a match can start.
        if (ready && fieldEnabled && room.mode == GameMode.FIELD && room.fieldMap != null) {
            FieldReady fr = session.poseTracker.evaluateReady(
                    room.fieldMap, fieldRules, fieldGeometry, session.role, now);
            if (fr.poseStatus() != PoseStatus.VALID) {
                reject(connection, session, message, "START_NOT_READY",
                        "Pose status is not VALID (" + fr.poseStatus() + ")", false);
                return;
            }
            if (!fr.inStartZone()) {
                reject(connection, session, message, "START_NOT_READY",
                        "Move into your start zone before preparing", false);
                return;
            }
            if (!fr.aimReady()) {
                reject(connection, session, message, "START_NOT_READY",
                        "Police aim direction is not ready", false);
                return;
            }
        }
        boolean changed = session.ready != ready;
        if (changed) {
            if (!ready) clearPreparation(room);
            else {
                session.ready = true;
                seedFieldSetupIfReady(room, false);
                if (canStart(room, now)) {
                    room.phase = RoomPhase.COUNTDOWN;
                    room.countdownStartedAt = room.countdownBroadcastAt = now;
                    room.countdownRemainingMs = countdownDurationMs(room);
                    log.info("[STATE_TRANSITION] roomId={} phase transition: LOBBY -> COUNTDOWN, durationMs={}, revision={}",
                            session.roomId, room.countdownRemainingMs, room.revision + 1);
                }
            }
            room.revision++;
        }
        log.info("[ROOM] Player {} set ready={} in roomId={}, revision={}",
                session.playerId, ready, session.roomId, room.revision);
        ack(connection, session, message);
        if (changed) broadcastRoom(session.roomId); else sendRoom(connection, session);
    }

    private boolean canStart(Room room, long now) {
        if (room.members.size() != 2) return false;
        Session first = sessions.get(room.members.get(0));
        Session second = sessions.get(room.members.get(1));
        boolean baseReady = first != null && second != null && first.ready && second.ready
                && first.role != null && second.role != null && first.role != second.role
                && data.mapHash.equals(first.mapHash) && data.mapHash.equals(second.mapHash)
                && data.configHash.equals(first.configHash) && data.configHash.equals(second.configHash);
        if (!baseReady) return false;
        if (fieldEnabled && room.mode == GameMode.FIELD) {
            if (room.fieldMap == null || first.suspect || second.suspect) return false;
            return isFieldPlayerStartable(room, first, now) && isFieldPlayerStartable(room, second, now);
        }
        return true;
    }

    private boolean isFieldPlayerStartable(Room room, Session s, long now) {
        FieldReady fr = s.poseTracker.evaluateReady(room.fieldMap, fieldRules, fieldGeometry, s.role, now);
        return fr.poseStatus() == PoseStatus.VALID && fr.inStartZone() && fr.aimReady();
    }

    private int countdownDurationMs(Room room) {
        if (fieldEnabled && room.mode == GameMode.FIELD) {
            return fieldRules.countdownMs();
        }
        return (data.rules.countdownTicks * 1000 + data.rules.tickRate - 1) / data.rules.tickRate;
    }

    private void clearPreparation(Room room) {
        if (room.phase == RoomPhase.COUNTDOWN) {
            log.info("[STATE_TRANSITION] Phase transition: COUNTDOWN -> LOBBY (preparation cancelled)");
        }
        room.phase = RoomPhase.LOBBY;
        room.countdownStartedAt = room.countdownBroadcastAt = 0;
        room.countdownRemainingMs = 0;
        for (WebSocket peer : room.members) {
            Session session = sessions.get(peer);
            if (session != null) session.ready = false;
        }
    }

    private void advanceCountdowns(long now) {
        for (Map.Entry<String, Room> entry : new ArrayList<>(rooms.entrySet())) {
            String id = entry.getKey();
            Room room = entry.getValue();
            if (room.phase != RoomPhase.COUNTDOWN) continue;
            // Socket closure can precede its queued onClose callback. Never start with that peer.
            for (WebSocket peer : new ArrayList<>(room.members)) {
                if (!peer.isOpen()) remove(peer);
            }
            if (rooms.get(id) != room || room.phase != RoomPhase.COUNTDOWN) continue;
            if (!canStart(room, now)) {
                clearPreparation(room);
                room.revision++;
                broadcastRoom(id);
                continue;
            }
            long elapsed = Math.max(0, now - room.countdownStartedAt);
            if (fieldEnabled && room.mode == GameMode.FIELD) {
                int durationMs = countdownDurationMs(room);
                if (elapsed >= durationMs) {
                    startMatch(id, room, now);
                } else if (now - room.countdownBroadcastAt >= COUNTDOWN_BROADCAST_MS) {
                    room.countdownRemainingMs = (int) Math.max(0L, durationMs - elapsed);
                    room.countdownBroadcastAt = room.countdownStartedAt
                            + elapsed / COUNTDOWN_BROADCAST_MS * COUNTDOWN_BROADCAST_MS;
                    room.revision++;
                    broadcastRoom(id);
                }
            } else {
                // 90 integer ticks at 30Hz, independently of the 100ms presentation cadence.
                long ticks = elapsed >= countdownDurationMs(room) ? data.rules.countdownTicks
                        : elapsed * data.rules.tickRate / 1000;
                if (ticks >= data.rules.countdownTicks) startMatch(id, room, now);
                else if (now - room.countdownBroadcastAt >= COUNTDOWN_BROADCAST_MS) {
                    room.countdownRemainingMs = (int) ((data.rules.countdownTicks - ticks) * 1000 / data.rules.tickRate);
                    // Keep deadlines anchored to the countdown, not to the last task's actual run time.
                    // A late update coalesces missed presentation slots without drifting future deadlines.
                    room.countdownBroadcastAt = room.countdownStartedAt
                            + elapsed / COUNTDOWN_BROADCAST_MS * COUNTDOWN_BROADCAST_MS;
                    room.revision++;
                    broadcastRoom(id);
                }
            }
        }
    }

    private void startMatch(String id, Room room, long now) {
        Session policeSession = null, thiefSession = null;
        for (WebSocket peer : room.members) {
            Session session = sessions.get(peer);
            if (session.role == Role.POLICE) policeSession = session;
            else thiefSession = session;
        }
        String police = policeSession.playerId;
        String thief = thiefSession.playerId;
        try {
            String matchId = UUID.randomUUID().toString();
            MatchInit init = new MatchInit(matchId, police, thief);
            if (fieldEnabled && room.mode == GameMode.FIELD) {
                FieldLivePose policeLive = policeSession.poseTracker.toLivePose(
                        room.fieldMap, fieldRules, fieldGeometry, Role.POLICE, now);
                FieldLivePose thiefLive = thiefSession.poseTracker.toLivePose(
                        room.fieldMap, fieldRules, fieldGeometry, Role.THIEF, now);
                FieldMatchEngine engine = Objects.requireNonNull(
                        fieldEngineFactory.create(room.fieldMap, fieldRules, room.fieldRevision, init, policeLive, thiefLive),
                        "FieldMatchEngine");
                room.fieldMatch = new FieldMatchRuntime(
                        engine, room.fieldMap, fieldRules, fieldGeometry, init,
                        policeSession.poseTracker, thiefSession.poseTracker, now);
                room.match = null;
            } else {
                room.match = new MatchRuntime(engineFactory.create(data.map, data.rules, init), init, data.rules.tickRate, now);
                room.fieldMatch = null;
            }
            room.matchId = matchId;
            room.phase = RoomPhase.RUNNING;
            room.countdownRemainingMs = 0;
            room.revision++;
            for (WebSocket peer : room.members) {
                Session session = sessions.get(peer);
                if (session != null) {
                    session.returned = false;
                    session.resultAcked = false;
                    session.lastFieldReady = null;
                }
            }
            log.info("[STATE_TRANSITION] roomId={} matchId={} phase transition: COUNTDOWN -> RUNNING, mode={}, police={}, thief={}, revision={}",
                    id, matchId, room.mode, police, thief, room.revision);
            broadcastRoom(id);
            if (fieldEnabled && room.mode == GameMode.FIELD) {
                // Per 02 §2.2: enqueue tick=0 initial snapshot reliably after RUNNING ROOM_STATE.
                sendFieldViews(room, now, true, false);
            } else {
                sendViews(room, now);
            }
        } catch (RuntimeException ex) {
            // Do not invent a game result if creation/projection failed. Isolate this room.
            log.error("[MATCH_ERROR] Match startup failed for roomId={}: {}", id, ex.getMessage(), ex);
            rooms.remove(id); // Suppress transient membership/lobby broadcasts during fatal teardown.
            for (WebSocket peer : new ArrayList<>(room.members)) {
                Session session = sessions.get(peer);
                if (session != null) fail(peer, session, null, "SERVER_ERROR", "Could not start match", true);
            }
        }
    }

    private void sendViews(Room room, long now) {
        if (fieldEnabled && room.mode == GameMode.FIELD) {
            sendFieldViews(room, now, false, false);
            return;
        }
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session session = sessions.get(peer);
            if (session != null) send(peer, session, "SNAPSHOT", null, room.matchId,
                    room.match.viewFor(session.playerId, now));
        }
    }

    private void sendFieldViews(Room room, long now, boolean reliable, boolean thiefOnly) {
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session session = sessions.get(peer);
            if (session == null) continue;
            if (thiefOnly && session.role != Role.THIEF) continue;
            Object body = room.fieldMatch.snapshotFor(session.playerId, now);
            if (reliable) {
                sendReliable(peer, session, "FIELD_SNAPSHOT", null, room.matchId, body);
            } else {
                send(peer, session, "FIELD_SNAPSHOT", null, room.matchId, body);
            }
        }
    }

    private void advanceMatches(long now) {
        for (Map.Entry<String, Room> entry : new ArrayList<>(rooms.entrySet())) {
            Room room = entry.getValue();
            if (room.phase != RoomPhase.RUNNING) continue;
            // Observe already-closed transports even when their onClose callback is still queued.
            for (WebSocket peer : new ArrayList<>(room.members)) {
                if (!peer.isOpen()) disconnected(peer);
            }
            try {
                if (fieldEnabled && room.mode == GameMode.FIELD) {
                    room.fieldMatch.pump(now, step -> {
                        if (step.result() != null) {
                            finishMatch(entry.getKey(), room, step.result(), now);
                        } else if (step.marksChanged() || step.tick() % 2 == 0) {
                            sendFieldViews(room, now, false, false);
                        } else if (step.policeBlipVisibilityChanged()) {
                            sendFieldViews(room, now, false, true);
                        }
                    });
                } else {
                    room.match.pump(now, step -> {
                        if (!step.ended) {
                            if (step.visibilityChanged || step.tick % 2 == 0) sendViews(room, now);
                        } else {
                            finishMatch(entry.getKey(), room, step.result, now);
                        }
                    });
                }
            } catch (RuntimeException ex) {
                log.error("[MATCH_ERROR] Match runtime error in roomId={}, matchId={}: {}", entry.getKey(), room.matchId, ex.getMessage(), ex);
                try {
                    MatchResult aborted = (fieldEnabled && room.mode == GameMode.FIELD)
                            ? room.fieldMatch.abort()
                            : room.match.abort();
                    finishMatch(entry.getKey(), room, aborted, now);
                }
                catch (RuntimeException abortFailure) {
                    // An unavailable engine cannot confirm any winner, including a fabricated abort.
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
        log.info("[STATE_TRANSITION] roomId={} matchId={} phase transition: RUNNING -> FINISHED, reason={}, winner={}, revision={}",
                id, room.matchId, result.reason, result.winner, room.revision);
        broadcastRoom(id);
        // A terminal snapshot is optional; a projection defect must not hide a confirmed result.
        try { sendViews(room, now); }
        catch (RuntimeException ex) { log.error("[PROJECTION_ERROR] Terminal projection failed in roomId={}, matchId={}: {}", id, room.matchId, ex.getMessage(), ex); }
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session session = sessions.get(peer);
            if (session != null) {
                session.pendingSnapshot = null; // Per 02 §4: GAME_OVER discards unsent snapshots.
                session.resultAcked = false;
                session.returned = false;
                session.lastGameOverSentAt = now;
                send(peer, session, "GAME_OVER", null, room.matchId, result);
            }
        }
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session session = sessions.get(peer);
            if (session == null) continue;
            if (session.departing) {
                for (WireCodec.Message request : session.pendingLeaves.values()) ack(peer, session, request);
                session.pendingLeaves.clear();
                close(peer, 1000, "MATCH_DEPARTURE");
            }
        }
    }

    private void ack(WebSocket connection, Session session, WireCodec.Message message) {
        reply(connection, session, message, "ACK", fields("action", message.type));
    }

    private void reply(WebSocket connection, Session session, WireCodec.Message request, String type, Object body) {
        if (request.requestId != null) {
            session.results.put(request.requestId, new ControlResult(request, type, body));
            if (session.results.size() > MAX_CONTROL_RESULTS) {
                session.results.remove(session.results.keySet().iterator().next());
            }
        }
        send(connection, session, type, request.requestId, request.matchId, body);
        if (!"ERROR".equals(type)) validPacket(connection, session);
    }

    private void reject(WebSocket connection, Session session, WireCodec.Message request,
                        String code, String message, boolean fatal) {
        log.warn("[CONTROLLED_ERROR] Rejection: code={}, message={}, fatal={}, seq={}, requestId={}, matchId={}, roomId={}",
                code, message, fatal, session != null ? session.inSeq : 0,
                request != null ? request.requestId : null, request != null ? request.matchId : null,
                session != null ? session.roomId : null);
        reply(connection, session, request, "ERROR", fields("code", code, "message", message, "fatal", fatal));
        if (fatal) close(connection, 1008, code);
    }

    private void fail(WebSocket connection, Session session, WireCodec.Message request,
                      String code, String message, boolean fatal) {
        // Malformed/stale/conflicting requests must not overwrite a cached control result.
        log.warn("[CONTROLLED_ERROR] Session error: code={}, message={}, fatal={}, seq={}, requestId={}, matchId={}, roomId={}",
                code, message, fatal, session != null ? session.inSeq : 0,
                request != null ? request.requestId : null, request != null ? request.matchId : null,
                session != null ? session.roomId : null);
        send(connection, session, "ERROR", request == null ? null : request.requestId,
                request == null ? null : request.matchId, fields("code", code, "message", message, "fatal", fatal));
        if (fatal) close(connection, 1008, code);
    }

    private void malformed(WebSocket connection, Session session, WireCodec.Message request, boolean tooLarge) {
        boolean fatal = tooLarge || ++session.badMessages >= 3;
        fail(connection, session, request, tooLarge ? "MESSAGE_TOO_LARGE" : "BAD_MESSAGE",
                "Invalid message or field", fatal);
    }

    private boolean isBuffered(WebSocket connection) {
        if (connection instanceof org.java_websocket.WebSocketImpl) {
            return ((org.java_websocket.WebSocketImpl) connection).outQueue.size() > 1;
        }
        try {
            return connection.hasBufferedData();
        } catch (UnsupportedOperationException | AbstractMethodError e) {
            return false;
        }
    }

    private int outboundQueueSize(WebSocket connection) {
        if (connection instanceof org.java_websocket.WebSocketImpl) {
            return ((org.java_websocket.WebSocketImpl) connection).outQueue.size();
        }
        try {
            java.lang.reflect.Method m = connection.getClass().getMethod("outboundQueueSize");
            return (Integer) m.invoke(connection);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void transmit(WebSocket connection, Session session, String type, String requestId, String matchId, Object body) {
        try {
            long nextSeq = session.outSeq + 1;
            // Replies always use the family this peer negotiated, so a classic client never
            // receives a mode envelope (or vice versa) from the shared listener.
            String frame = replyFamily(session) == ProtocolFamily.MODE
                    ? modeCodec.encodeServer(type, nextSeq, requestId, matchId, body)
                    : codec.encode(type, nextSeq, requestId, matchId, body);
            session.outSeq = nextSeq;
            connection.send(frame);
        } catch (WebsocketNotConnectedException ex) {
            disconnected(connection);
        }
    }

    private void drainOutbound(WebSocket connection, Session session) {
        if (!connection.isOpen()) {
            disconnected(connection);
            return;
        }
        if (!isBuffered(connection) && session.pendingSnapshot != null) {
            OutboundMessage snap = session.pendingSnapshot;
            session.pendingSnapshot = null;
            transmit(connection, session, snap.type, snap.requestId, snap.matchId, snap.body);
        }
    }

    private void sendReliable(WebSocket connection, Session session, String type, String requestId, String matchId, Object body) {
        if (!connection.isOpen()) { disconnected(connection); return; }
        drainOutbound(connection, session);
        if (outboundQueueSize(connection) >= MAX_OUTBOUND_CONTROL) {
            log.warn("[BACKPRESSURE] Outbound control queue overflow (>= {}) for playerId={}, closing connection",
                    MAX_OUTBOUND_CONTROL, session.playerId);
            close(connection, 1008, "OUTBOUND_QUEUE_OVERFLOW");
            return;
        }
        transmit(connection, session, type, requestId, matchId, body);
    }

    private void send(WebSocket connection, Session session, String type, String requestId, String matchId, Object body) {
        if (!connection.isOpen()) { disconnected(connection); return; }
        drainOutbound(connection, session);

        if ("SNAPSHOT".equals(type) || "FIELD_SNAPSHOT".equals(type)) {
            if (!isBuffered(connection) && session.pendingSnapshot == null) {
                transmit(connection, session, type, requestId, matchId, body);
            } else {
                session.pendingSnapshot = new OutboundMessage(type, requestId, matchId, body);
            }
        } else if ("FIELD_DRAW_PREVIEW".equals(type)
                && body instanceof FieldDrawPreview preview
                && !preview.trail().isEmpty()
                && isBuffered(connection)) {
            // Coalesce/skip buffered non-empty live preview frames rather than overflowing control queue.
            return;
        } else {
            if (outboundQueueSize(connection) >= MAX_OUTBOUND_CONTROL) {
                log.warn("[BACKPRESSURE] Outbound control queue overflow (>= {}) for playerId={}, closing connection",
                        MAX_OUTBOUND_CONTROL, session.playerId);
                close(connection, 1008, "OUTBOUND_QUEUE_OVERFLOW");
                return;
            }
            transmit(connection, session, type, requestId, matchId, body);
        }
    }

    private RoomState state(String id, Room room) {
        List<RoomPlayer> players = new ArrayList<>();
        for (WebSocket peer : room.members) {
            Session session = sessions.get(peer);
            players.add(new RoomPlayer(session.playerId, session.role, session.ready,
                    session.suspect ? "SUSPECT" : "CONNECTED", session.returned));
        }
        return new RoomState(id, room.revision, room.phase, data.map.mapId, data.mapHash,
                data.configHash, room.matchId, room.countdownRemainingMs, players);
    }

    private ModeRoomState modeState(String id, Room room, long now) {
        boolean inMatch = room.phase == RoomPhase.RUNNING || room.phase == RoomPhase.FINISHED;
        List<ModeRoomPlayer> players = new ArrayList<>();
        for (WebSocket peer : room.members) {
            Session session = sessions.get(peer);
            FieldReady fr = null;
            if (room.mode == GameMode.FIELD && session.role != null && !inMatch) {
                fr = session.poseTracker.evaluateReady(
                        room.fieldMap, fieldRules, fieldGeometry, session.role, now);
                session.lastFieldReady = fr;
            } else {
                session.lastFieldReady = null;
            }
            players.add(new ModeRoomPlayer(
                    session.playerId,
                    session.role,
                    session.ready,
                    session.suspect ? "SUSPECT" : "CONNECTED",
                    session.returned,
                    fr));
        }
        return new ModeRoomState(
                id,
                room.revision,
                room.phase,
                room.mode,
                room.hostPlayerId,
                room.modeRevision,
                room.fieldRevision,
                data.map.mapId,
                data.mapHash,
                data.configHash,
                room.mode == GameMode.FIELD ? room.fieldMap : null,
                room.mode == GameMode.FIELD ? fieldRules : null,
                room.matchId,
                room.countdownRemainingMs,
                players,
                room.mode == GameMode.FIELD ? room.setupStage : FieldSetupStage.NONE,
                room.mode == GameMode.FIELD ? room.setupDrawerId : null);
    }

    private void sendRoom(WebSocket connection, Session session) {
        if (session.healthBroadcastPending) flushHealth(session);
        Room room = rooms.get(session.roomId);
        if (room != null && sessions.containsKey(connection)) {
            // Project the shared room into the schema this session negotiated. Rooms are
            // family-homogeneous, so a classic session only ever sees classic rooms.
            Object body = replyFamily(session) == ProtocolFamily.MODE
                    ? modeState(session.roomId, room, clock.getAsLong())
                    : state(session.roomId, room);
            send(connection, session, "ROOM_STATE", null, null, body);
        }
    }

    private void broadcastRoom(String id) {
        Room room = rooms.get(id);
        if (room == null) return;
        for (WebSocket peer : room.members) {
            Session session = sessions.get(peer);
            if (session != null) session.healthBroadcastPending = false;
        }
        for (WebSocket peer : new ArrayList<>(room.members)) {
            Session session = sessions.get(peer);
            if (session != null) sendRoom(peer, session);
        }
    }

    private void close(WebSocket connection, int code, String reason) {
        connection.close(code, reason);
        disconnected(connection);
    }

    private void departure(Session session, DepartureReason reason) {
        Room room = rooms.get(session.roomId);
        if (room != null && room.phase == RoomPhase.RUNNING && !session.departing) {
            session.departing = true;
            if (fieldEnabled && room.mode == GameMode.FIELD && room.fieldMatch != null) {
                room.fieldMatch.depart(session.playerId, reason);
            } else if (room.match != null) {
                room.match.depart(session.playerId, reason);
            }
        }
    }

    private void disconnected(WebSocket connection) {
        Session session = sessions.get(connection);
        Room room = session == null ? null : rooms.get(session.roomId);
        if (room != null && room.phase == RoomPhase.RUNNING) departure(session, DepartureReason.DISCONNECT);
        else remove(connection);
    }

    private void remove(WebSocket connection) {
        Session session = sessions.remove(connection);
        if (session != null) session.healthBroadcastPending = false;
        if (session == null || session.roomId == null) return;
        Room room = rooms.get(session.roomId);
        if (room == null) return;
        room.members.remove(connection);
        log.info("[ROOM] Player {} left roomId={}, remainingMembers={}",
                session.playerId, session.roomId, room.members.size());
        if (room.members.isEmpty()) {
            rooms.remove(session.roomId);
            log.info("[ROOM] Room {} empty and destroyed", session.roomId);
            return;
        }
        boolean hostTransferred = false;
        if (Objects.equals(room.hostPlayerId, session.playerId)) {
            Session nextHost = sessions.get(room.members.get(0));
            room.hostPlayerId = nextHost != null ? nextHost.playerId : null;
            hostTransferred = true;
        }
        if (room.phase == RoomPhase.LOBBY || room.phase == RoomPhase.COUNTDOWN) {
            clearPreparation(room);
            FieldSetupStage previousSetup = room.setupStage;
            if (fieldEnabled && room.mode == GameMode.FIELD) {
                clearDrawPreview(room, previewStageName(previousSetup));
                if (hostTransferred) {
                    room.fieldMap = null;
                    room.fieldRevision++;
                    room.setupStage = FieldSetupStage.NONE;
                    room.setupDrawerId = null;
                    for (WebSocket peer : room.members) {
                        Session s = sessions.get(peer);
                        if (s != null) {
                            s.poseTracker.clearSample();
                            s.lastFieldReady = null;
                        }
                    }
                } else if (room.members.size() < 2
                        && (room.setupStage != FieldSetupStage.READY || room.fieldMap == null)) {
                    room.setupStage = FieldSetupStage.NONE;
                    room.setupDrawerId = null;
                } else if (Objects.equals(room.setupDrawerId, session.playerId)) {
                    room.setupDrawerId = room.hostPlayerId;
                }
            }
            room.revision++;
            broadcastRoom(session.roomId);
        } else if (room.phase == RoomPhase.FINISHED) {
            checkLobbyTransition(session.roomId, room);
        } else {
            room.revision++;
            broadcastRoom(session.roomId);
        }
    }

    private boolean expire(WebSocket connection, Session session, long now) {
        if (!session.welcomed && now - session.openedAt >= HANDSHAKE_MS) {
            log.warn("[HANDSHAKE_TIMEOUT] Session {} handshake timed out after {}ms", session.id, now - session.openedAt);
            fail(connection, session, null, "HANDSHAKE_TIMEOUT", "HELLO was not completed within 3 seconds", true);
            return true;
        }
        if (session.welcomed && !session.departing && now - session.lastPacket >= DISCONNECT_MS) {
            log.warn("[DISCONNECT_TIMEOUT] Session {} inactivity timeout after {}ms", session.id, now - session.lastPacket);
            close(connection, 1001, "DISCONNECT");
            return true;
        }
        if (session.welcomed && !session.departing && !session.suspect && now - session.lastPacket >= SUSPECT_MS) {
            session.suspect = true;
            if (fieldEnabled && session.roomId != null) {
                Room room = rooms.get(session.roomId);
                if (room != null && room.mode == GameMode.FIELD && room.phase == RoomPhase.LOBBY) {
                    if (room.setupStage == FieldSetupStage.BOUNDARY_CONFIRMING) {
                        room.setupStage = FieldSetupStage.BOUNDARY_DRAWING;
                        clearDrawPreview(room, FieldPreviewStage.BOUNDARY);
                    } else if (room.setupStage == FieldSetupStage.WALL_CONFIRMING) {
                        room.setupStage = FieldSetupStage.WALL_DRAWING;
                        clearDrawPreview(room, FieldPreviewStage.WALL);
                    }
                }
            }
            broadcastHealth(session);
        }
        return false;
    }

    private void validPacket(WebSocket connection, Session session) {
        if (sessions.get(connection) != session || !connection.isOpen()) return;
        session.lastPacket = clock.getAsLong();
        session.badMessages = 0;
        if (session.suspect) {
            session.suspect = false;
            Room room = rooms.get(session.roomId);
            if (room != null) {
                room.revision++;
                session.healthBroadcastPending = true;
            }
        }
    }

    private void flushHealth(Session session) {
        if (session.healthBroadcastPending) {
            session.healthBroadcastPending = false;
            broadcastRoom(session.roomId);
        }
    }

    private void broadcastHealth(Session session) {
        Room room = rooms.get(session.roomId);
        if (room != null) {
            room.revision++;
            broadcastRoom(session.roomId);
        }
    }

    private void advanceFinishedRooms(long now) {
        for (Map.Entry<String, Room> entry : new ArrayList<>(rooms.entrySet())) {
            Room room = entry.getValue();
            if (room.phase != RoomPhase.FINISHED) continue;
            for (WebSocket peer : new ArrayList<>(room.members)) {
                Session session = sessions.get(peer);
                if (session != null && !session.resultAcked && !session.departing) {
                    if (now - session.lastGameOverSentAt >= 1000) {
                        session.lastGameOverSentAt = now;
                        send(peer, session, "GAME_OVER", null, room.matchId, room.result);
                    }
                }
            }
        }
    }

    private void refreshFieldLobbyStates(long now) {
        if (!fieldEnabled) return;
        for (Map.Entry<String, Room> entries : new ArrayList<>(rooms.entrySet())) {
            String id = entries.getKey();
            Room room = entries.getValue();
            if (room.phase != RoomPhase.LOBBY || room.mode != GameMode.FIELD) continue;
            boolean changed = false;
            for (WebSocket peer : new ArrayList<>(room.members)) {
                Session s = sessions.get(peer);
                if (s == null || s.role == null) continue;
                FieldReady fr = s.poseTracker.evaluateReady(
                        room.fieldMap, fieldRules, fieldGeometry, s.role, now);
                if (!Objects.equals(s.lastFieldReady, fr)) {
                    changed = true;
                }
                // Only a published floor can invalidate a READY. Before the drawing pass the floor
                // does not exist yet, so there is no start zone to stand in and no pose to check:
                // clearing READY here would cancel the very agreement that opens the drawing pass,
                // which is exactly what "ready, then instantly not ready" looked like in the field.
                if (room.fieldMap != null && s.ready && !isFieldPlayerStartable(room, s, now)) {
                    s.ready = false;
                    changed = true;
                }
            }
            if (changed) {
                room.revision++;
                broadcastRoom(id);
            }
        }
    }

    private void expireSessions() {
        long now = clock.getAsLong();
        for (Map.Entry<WebSocket, Session> entry : new ArrayList<>(sessions.entrySet())) {
            drainOutbound(entry.getKey(), entry.getValue());
            if (sessions.containsKey(entry.getKey())) expire(entry.getKey(), entry.getValue(), now);
        }
        // Expire every session first, including a peer other than the sender, before deadline checks.
        refreshFieldLobbyStates(now);
        advanceCountdowns(now);
        advanceMatches(now);
        advanceFinishedRooms(now);
    }

    // Tests advance a fake monotonic clock and await this sweep, without sleeping.
    Future<?> checkTimeouts() { return logic.submit(this::expireSessions); }

    private void dispatchMessage(WebSocket connection, Runnable message) {
        InboundAdmission admission = inbound.get(connection);
        if (admission == null || stopping.get() || admission.overflowed.get()) return;
        if (admission.pending.incrementAndGet() > MAX_INBOUND_MESSAGES) {
            admission.pending.decrementAndGet();
            if (admission.overflowed.compareAndSet(false, true)) {
                log.warn("[INBOUND_OVERFLOW] Closing transport with more than {} pending messages", MAX_INBOUND_MESSAGES);
                // Do not wait behind the overloaded consumer. onClose queues normal Departure handling.
                connection.closeConnection(1008, "INBOUND_QUEUE_FULL");
            }
            return;
        }
        dispatch(() -> {
            try {
                // Overflow terminates the whole session; never replay its backlog after disconnect.
                if (!admission.overflowed.get()) message.run();
            } finally {
                admission.pending.decrementAndGet();
            }
        });
    }

    private void dispatch(Runnable event) {
        if (stopping.get()) return;
        try { logic.execute(event); }
        catch (RejectedExecutionException ex) { if (!stopping.get()) throw ex; }
    }

    @Override public void onError(WebSocket connection, Exception ex) {
        if (connection == null) {
            startFailure = ex;
            started.countDown();
            log.error("[STARTUP_ERROR] Server startup failed: {}", ex.getMessage(), ex);
        } else {
            log.error("[TRANSPORT_ERROR] WebSocket transport error: {}", ex.getMessage(), ex);
            dispatch(() -> {
                Session session = sessions.get(connection);
                if (session != null) fail(connection, session, null, "SERVER_ERROR", "Transport error", true);
            });
        }
    }

    @Override public void onStart() {
        if (automaticTimeouts && !stopping.get()) {
            // Scan faster than the broadcast cadence so millisecond rounding/early timer wakes
            // cannot defer a due update by another full 100ms scan. MatchRuntime independently
            // converts elapsed monotonic time into 30Hz steps; a scan is not a simulation tick.
            logic.scheduleAtFixedRate(this::expireSessions, SESSION_SCAN_MS, SESSION_SCAN_MS, TimeUnit.MILLISECONDS);
        }
        started.countDown();
        log.info("[STARTUP] LobbyServer started and listening on ws://0.0.0.0:{}/game, map={}, mapHash={}, configHash={}",
                getPort(), data.map.mapId, data.mapHash, data.configHash);
    }

    private static Map<String, Object> fields(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return Collections.unmodifiableMap(result);
    }

    private static String safeRemote(WebSocket connection) {
        if (connection == null) return "unknown";
        try {
            Object addr = connection.getRemoteSocketAddress();
            return addr != null ? addr.toString() : "unknown";
        } catch (Throwable ignored) {
            return "unknown";
        }
    }
}
