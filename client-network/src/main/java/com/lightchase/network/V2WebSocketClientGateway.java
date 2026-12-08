package com.lightchase.network;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.v2.ActionResult;
import com.lightchase.contracts.v2.ActionState;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.ClientGateway;
import com.lightchase.contracts.v2.GatewayListener;
import com.lightchase.contracts.v2.InputBody;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.Protocol;
import com.lightchase.contracts.v2.PublicEvent;
import com.lightchase.contracts.v2.UseItem;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;
import java.util.*;
import java.util.concurrent.*;

/**
 * Client-side network gateway implementing contracts.v2.ClientGateway.
 * Connects to v2 servers using Protocol.VERSION = 2 and V2WireCodec.
 */
public final class V2WebSocketClientGateway implements ClientGateway {

    @FunctionalInterface
    public interface TimeSource {
        long now();
    }

    private static final class PendingAction {
        final long actionId;
        final int slot;
        final String expectedItemId;
        final long startTime;
        PendingAction(long actionId, int slot, String expectedItemId, long startTime) {
            this.actionId = actionId;
            this.slot = slot;
            this.expectedItemId = expectedItemId;
            this.startTime = startTime;
        }
    }

    private final V2WireCodec codec = new V2WireCodec();
    private final TimeSource timeSource;
    private final long heartbeatIntervalMs;
    private final long suspectTimeoutMs;
    private final long disconnectTimeoutMs;
    private final long inputLeaseMs;
    private final long pulseIntervalMs;

    private WebSocketClient socket;
    private ScheduledExecutorService clock;
    private GatewayListener listener;
    private final ControlRequests requests = new ControlRequests(this::notifyControl);
    private final RoomStateTracker roomStates = new RoomStateTracker();
    private final Map<Long, PendingAction> pendingActions = new LinkedHashMap<>();
    private ConnectionOptions options;

    private String connectionState = "DISCONNECTED";
    private boolean closed = false;

    private long seq;
    private long requestSeq;
    private long actionSeq;
    private long lastServerSeq;
    private long inputSeq;
    private long dropSeq;

    private long lastPacket;
    private long lastInput;
    private long lastHeartbeat;
    private long lastSend;

    private boolean welcomed;
    private boolean suspect;
    private boolean running;
    private boolean inputLeaseExpired;

    private String matchId;
    private String resultId;
    private MatchResult acceptedResult;
    private boolean resultConflictReported;
    private String playerId;
    private RoomState snapshotRoom;
    private long lastViewTick = -1;
    private boolean terminalViewReceived;

    private InputFrame currentFrame = new InputFrame(0, 0, null, false, false);
    private boolean sampledMoving, sampledInteracting, sampledDropping;
    private boolean movementNeedsNeutral, interactionNeedsRelease, dropNeedsRelease;

    private final Deque<Long> sentNonces = new ArrayDeque<>();

    public V2WebSocketClientGateway() {
        this(() -> System.nanoTime() / 1_000_000, 1000, 3000, 5000, 250, 50);
    }

    V2WebSocketClientGateway(TimeSource timeSource,
                             long heartbeatIntervalMs,
                             long suspectTimeoutMs,
                             long disconnectTimeoutMs,
                             long inputLeaseMs,
                             long pulseIntervalMs) {
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.heartbeatIntervalMs = heartbeatIntervalMs;
        this.suspectTimeoutMs = suspectTimeoutMs;
        this.disconnectTimeoutMs = disconnectTimeoutMs;
        this.inputLeaseMs = inputLeaseMs;
        this.pulseIntervalMs = pulseIntervalMs;
    }

    private long now() {
        return timeSource.now();
    }

    @Override
    public synchronized void connect(ConnectionOptions o, GatewayListener l) {
        if (l == null) return;
        if (socket != null && !"CLOSED".equals(connectionState)) {
            try {
                l.onError(new GatewayError("ALREADY_CONNECTED", "Already connecting or connected", true, null));
            } catch (Throwable ignored) {}
            return;
        }

        this.listener = l;
        this.options = o;
        this.closed = false;

        notifySession(null);

        if (o == null || o.host == null || !o.host.matches("[A-Za-z0-9.-]+") || o.port < 1 || o.port > 65535) {
            notifyError(new GatewayError("INVALID_ADDRESS", "Enter an IPv4 address or DNS host and valid port", true, null));
            return;
        }

        seq = 0;
        requestSeq = 0;
        actionSeq = 0;
        lastServerSeq = 0;
        inputSeq = 0;
        dropSeq = 0;
        matchId = null;
        resultId = null;
        acceptedResult = null;
        resultConflictReported = false;
        playerId = null;
        snapshotRoom = null;
        lastViewTick = -1;
        terminalViewReceived = false;
        roomStates.reset();
        pendingActions.clear();
        welcomed = false;
        suspect = false;
        running = false;
        inputLeaseExpired = false;
        currentFrame = new InputFrame(0, 0, null, false, false);
        resetInputRecovery();
        sentNonces.clear();

        long n = now();
        lastPacket = n;
        lastInput = n;
        lastHeartbeat = n;
        lastSend = n;

        URI uri = URI.create("ws://" + o.host + ":" + o.port + "/game");
        socket = new WebSocketClient(uri) {
            @Override
            public void onOpen(ServerHandshake h) {
                synchronized (V2WebSocketClientGateway.this) {
                    if (socket != this) return;
                    transitionState("HANDSHAKING", null);
                    sendControl("HELLO", map("clientBuild", o.clientBuild, "mapHash", o.mapHash, "configHash", o.configHash), null);
                }
            }

            @Override
            public void onMessage(String text) {
                synchronized (V2WebSocketClientGateway.this) {
                    if (socket == this) receive(text);
                }
            }

            @Override
            public void onClose(int code, String reason, boolean remote) {
                synchronized (V2WebSocketClientGateway.this) {
                    if (socket != this) return;
                    socket = null;
                    if (!closed) {
                        closed = true;
                        running = false;
                        currentFrame = new InputFrame(0, 0, null, false, false);
                        inputLeaseExpired = false;
                        stopClock();
                        requests.cancel();
                        cancelPendingActions();
                        notifySession(null);
                        transitionState("CLOSED", reason != null && !reason.isEmpty() ? reason : "Socket closed");
                    }
                }
            }

            @Override
            public void onError(Exception ex) {
                synchronized (V2WebSocketClientGateway.this) {
                    if (socket == this) {
                        notifyError(new GatewayError("CONNECTION_LOST", ex != null ? ex.getClass().getSimpleName() : "Socket error", true, null));
                    }
                }
            }
        };

        if (pulseIntervalMs > 0) {
            clock = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "lightchase-v2-client");
                t.setDaemon(true);
                return t;
            });
            clock.scheduleAtFixedRate(this::pulse, pulseIntervalMs, pulseIntervalMs, TimeUnit.MILLISECONDS);
        }

        transitionState("CONNECTING", null);
        socket.connect();
    }

    synchronized void pulse() {
        if (closed || socket == null) return;
        long n = now();

        if (requests.pulse(n)) {
            close("Control request timeout");
            return;
        }

        // Check action timeouts (5 seconds)
        for (Long id : new ArrayList<>(pendingActions.keySet())) {
            PendingAction pa = pendingActions.get(id);
            if (pa != null && n - pa.startTime >= 5000) {
                pendingActions.remove(id);
                notifyAction(new ActionStatus(matchId, pa.actionId, pa.slot, pa.expectedItemId,
                        ActionState.TIMED_OUT, "ACTION_TIMEOUT", null));
                close("Action timeout");
                return;
            }
        }

        if (n - lastPacket >= disconnectTimeoutMs) {
            notifyError(new GatewayError("CONNECTION_LOST", "No server response for 5 seconds", true, null));
            close("No server response for 5 seconds");
            return;
        }

        if (!welcomed) return;

        if ("CONNECTED".equals(connectionState) && n - lastPacket >= suspectTimeoutMs && !suspect) {
            suspect = true;
            currentFrame = new InputFrame(0, 0, null, false, false);
            movementNeedsNeutral = sampledMoving;
            interactionNeedsRelease = sampledInteracting;
            dropNeedsRelease = sampledDropping;
            transitionState("SUSPECT", "No recent server packets");
        }

        if (n - lastHeartbeat >= heartbeatIntervalMs) {
            long nonce = n;
            sentNonces.addLast(nonce);
            if (sentNonces.size() > 10) sentNonces.removeFirst();
            send("HEARTBEAT", null, null, map("nonce", nonce));
            lastHeartbeat = n;
        }

        if (running && !suspect) {
            if (n - lastInput >= inputLeaseMs) {
                if (!inputLeaseExpired) {
                    inputLeaseExpired = true;
                    currentFrame = new InputFrame(0, 0, null, false, false);
                    sendInput(null);
                    lastSend = n;
                }
            } else {
                if (n - lastSend >= pulseIntervalMs) {
                    sendInput(null);
                    lastSend = n;
                }
            }
        }
    }

    private void receive(String text) {
        try {
            WireCodec.Message m = codec.decodeServer(text);
            if (lastServerSeq == 0 && m.seq != 1) throw new IllegalArgumentException("INVALID_FIRST_SEQUENCE");
            if (m.seq <= lastServerSeq) return;
            lastServerSeq = m.seq;
            lastPacket = now();

            if (suspect || "SUSPECT".equals(connectionState)) {
                suspect = false;
                currentFrame = new InputFrame(0, 0, null, false, false);
                inputLeaseExpired = false;
                transitionState("CONNECTED", null);
            }

            switch (m.type) {
                case "WELCOME":
                    if (welcomed || !"HANDSHAKING".equals(connectionState)
                            || !requests.isPending(m.requestId, "HELLO")) {
                        throw new IllegalArgumentException("UNEXPECTED_WELCOME");
                    }
                    if (requests.pulse(now())) {
                        close("Control request timeout");
                        return;
                    }
                    if (!options.mapHash.equals(WireCodec.string(m.body, "mapHash"))) {
                        notifyError(new GatewayError("MAP_MISMATCH", "Server map hash differs", false, m.requestId));
                        close("Map hash mismatch");
                        return;
                    }
                    if (!options.configHash.equals(WireCodec.string(m.body, "configHash"))) {
                        notifyError(new GatewayError("CONFIG_MISMATCH", "Server resource hashes differ", false, m.requestId));
                        close("Config hash mismatch");
                        return;
                    }
                    WireCodec.exactFields(m.body, "sessionId", "playerId", "protocolVersion", "mapHash", "configHash", "heartbeatMs", "disconnectMs");
                    if (WireCodec.integer(m.body, "protocolVersion") != Protocol.VERSION
                            || WireCodec.integer(m.body, "heartbeatMs") != 1000
                            || WireCodec.integer(m.body, "disconnectMs") != 5000) {
                        throw new IllegalArgumentException("INVALID_WELCOME");
                    }
                    playerId = WireCodec.string(m.body, "playerId");
                    notifySession(new SessionInfo(WireCodec.string(m.body, "sessionId"), playerId));
                    requests.complete(m.requestId, "HELLO", null);
                    welcomed = true;
                    transitionState("JOINING", null);
                    sendControl("JOIN_ROOM", map("roomId", options.roomId.trim().toUpperCase(Locale.ROOT)), null);
                    break;
                case "ROOM_STATE":
                    RoomState room = codec.body(m, RoomState.class);
                    if (!roomStates.accept(room, m.body, options, playerId)) break;
                    running = (room.phase == RoomPhase.RUNNING);
                    if (!Objects.equals(matchId, room.matchId)) {
                        lastViewTick = -1;
                        terminalViewReceived = false;
                        inputSeq = 0;
                        dropSeq = 0;
                        actionSeq = 0;
                        cancelPendingActions();
                        currentFrame = new InputFrame(0, 0, null, false, false);
                        resetInputRecovery();
                        inputLeaseExpired = false;
                    }
                    if (!Objects.equals(matchId, room.matchId) || room.phase != RoomPhase.FINISHED) {
                        resultId = null;
                        acceptedResult = null;
                        resultConflictReported = false;
                    }
                    matchId = room.matchId;
                    snapshotRoom = room;
                    transitionState("CONNECTED", null);
                    notifyRoom(room);
                    break;
                case "SNAPSHOT":
                    if (resultId == null && snapshotRoom != null && Objects.equals(matchId, m.matchId)
                            && (snapshotRoom.phase == RoomPhase.RUNNING || snapshotRoom.phase == RoomPhase.FINISHED)) {
                        PlayerView view = codec.body(m, PlayerView.class);
                        boolean terminal = snapshotRoom.phase == RoomPhase.FINISHED;
                        if (view.tick() < lastViewTick || (view.tick() == lastViewTick && !terminal)
                                || (terminal && terminalViewReceived)) break;
                        lastViewTick = view.tick();
                        if (terminal) terminalViewReceived = true;
                        notifyView(view);
                    }
                    break;
                case "ACTION_RESULT":
                    if (Objects.equals(matchId, m.matchId)) {
                        ActionResult ar = codec.body(m, ActionResult.class);
                        PendingAction pa = pendingActions.remove(ar.actionId());
                        if (pa != null) {
                            ActionState state = ar.success() ? ActionState.SUCCEEDED : ActionState.FAILED;
                            notifyAction(new ActionStatus(matchId, ar.actionId(), ar.slot(), ar.expectedItemId(),
                                    state, ar.code(), ar.appliedTick()));
                        }
                    }
                    break;
                case "PUBLIC_EVENT":
                    if (Objects.equals(matchId, m.matchId)) {
                        notifyEvent(codec.body(m, PublicEvent.class));
                    }
                    break;
                case "GAME_OVER":
                    if (Objects.equals(matchId, m.matchId)) {
                        MatchResult result = codec.body(m, MatchResult.class);
                        if (acceptedResult != null) {
                            if (!sameResult(acceptedResult, result)) {
                                if (!resultConflictReported) {
                                    resultConflictReported = true;
                                    notifyError(new GatewayError("RESULT_MISMATCH",
                                            "Conflicting game result ignored; first result retained", true, null));
                                }
                                break;
                            }
                            send("RESULT_ACK", null, matchId, map("resultId", acceptedResult.resultId));
                            break;
                        }
                        if (!Objects.equals(matchId, result.matchId) || result.resultId.trim().isEmpty()
                                || result.elapsedTicks < 0 || result.elapsedTicks > 5400
                                || result.marks < 0 || result.marks > 3
                                || result.deliveredCount < 0 || result.deliveredCount > 3) {
                            throw new IllegalArgumentException("INVALID_RESULT");
                        }
                        roomStates.finish(matchId);
                        running = false;
                        cancelPendingActions();
                        currentFrame = new InputFrame(0, 0, null, false, false);
                        inputLeaseExpired = false;
                        acceptedResult = result;
                        resultId = result.resultId;
                        send("RESULT_ACK", null, matchId, map("resultId", resultId));
                        notifyResult(result);
                    }
                    break;
                case "ERROR":
                    WireCodec.exactFields(m.body, "code", "message", "fatal");
                    boolean fatal = WireCodec.bool(m.body, "fatal");
                    if (m.requestId != null && m.requestId.startsWith("a:")) {
                        try {
                            long aId = Long.parseLong(m.requestId.substring(2));
                            PendingAction pa = pendingActions.remove(aId);
                            if (pa != null) {
                                notifyAction(new ActionStatus(matchId, pa.actionId, pa.slot, pa.expectedItemId,
                                        ActionState.FAILED, WireCodec.string(m.body, "code"), null));
                            }
                        } catch (NumberFormatException ignored) {}
                    } else {
                        requests.complete(m.requestId, null, WireCodec.string(m.body, "code"));
                    }
                    notifyError(new GatewayError(WireCodec.string(m.body, "code"), WireCodec.string(m.body, "message"), !fatal, m.requestId));
                    if (fatal) close("Server reported fatal error: " + WireCodec.string(m.body, "code"));
                    break;
                case "ACK":
                    WireCodec.exactFields(m.body, "action");
                    requests.complete(m.requestId, WireCodec.string(m.body, "action"), null);
                    break;
                case "PONG":
                    WireCodec.exactFields(m.body, "nonce", "serverTimeMs");
                    long pongNonce = WireCodec.integer(m.body, "nonce");
                    WireCodec.integer(m.body, "serverTimeMs");
                    if (!sentNonces.remove(pongNonce)) {
                        throw new IllegalArgumentException("INVALID_PONG_NONCE");
                    }
                    break;
                default:
                    notifyError(new GatewayError("BAD_MESSAGE", "Unknown server message", false, null));
                    close("Unknown message type");
            }
        } catch (RuntimeException ex) {
            notifyError(new GatewayError("BAD_MESSAGE", "Invalid server message", false, null));
            close("Malformed server message");
        }
    }

    @Override
    public synchronized void selectRole(Role r) {
        if (r == null) return;
        sendControl("SELECT_ROLE", map("role", r.name()), null);
    }

    @Override
    public synchronized void setReady(boolean r) {
        sendControl("SET_READY", map("ready", r), null);
    }

    @Override
    public synchronized void submitInput(InputFrame f) {
        if (f == null) return;
        sampledMoving = f.moveX() != 0 || f.moveY() != 0;
        sampledInteracting = f.interactHeld();
        sampledDropping = f.dropPressed();
        if (suspect) {
            movementNeedsNeutral = sampledMoving;
            interactionNeedsRelease = sampledInteracting;
            dropNeedsRelease = sampledDropping;
            currentFrame = new InputFrame(0, 0, null, false, false);
            return;
        }
        if (!sampledMoving) movementNeedsNeutral = false;
        if (!sampledInteracting) interactionNeedsRelease = false;
        if (!sampledDropping) dropNeedsRelease = false;
        long n = now();
        lastInput = n;

        boolean held = f.interactHeld() && !interactionNeedsRelease;
        boolean edge = (currentFrame.interactHeld() != held);
        boolean drop = f.dropPressed() && !dropNeedsRelease;

        double mx = movementNeedsNeutral ? 0 : f.moveX();
        double my = movementNeedsNeutral ? 0 : f.moveY();
        Double aim = f.aimRad();

        currentFrame = new InputFrame(mx, my, aim, held, false);
        inputLeaseExpired = false;

        if (running && !suspect) {
            if (drop) {
                long allocatedDropId = ++dropSeq;
                sendInput(allocatedDropId);
                lastSend = n;
            } else if (edge) {
                sendInput(null);
                lastSend = n;
            } else if (n - lastSend >= 33) {
                // The render loop also feeds packets while the pulse scheduler is quiet. This keeps
                // the server lease and the 5 s disconnect timer alive even if a scheduled pulse is
                // delayed by the platform.
                sendInput(null);
                lastSend = n;
            }
        }
    }

    @Override
    public synchronized void useItem(int slot, String expectedItemId) {
        if (!running || suspect || !"CONNECTED".equals(connectionState) || matchId == null) {
            notifyError(new GatewayError("INVALID_PHASE", "Cannot use item when not in running match", true, null));
            return;
        }
        if (slot < 0 || slot > 1 || expectedItemId == null || expectedItemId.trim().isEmpty() || expectedItemId.length() > 64) {
            notifyError(new GatewayError("INVALID_INPUT", "Invalid slot or expectedItemId", true, null));
            return;
        }
        for (PendingAction p : pendingActions.values()) {
            if (p.slot == slot) {
                return;
            }
        }
        long id = ++actionSeq;
        PendingAction pa = new PendingAction(id, slot, expectedItemId, now());
        pendingActions.put(id, pa);
        notifyAction(new ActionStatus(matchId, id, slot, expectedItemId, ActionState.PENDING, null, null));
        send("USE_ITEM", "a:" + id, matchId, new UseItem(id, slot, expectedItemId));
    }

    @Override
    public synchronized void returnToLobby() {
        if (matchId == null || resultId == null) {
            notifyError(new GatewayError("INVALID_PHASE", "Cannot return to lobby before match is finished", true, null));
            return;
        }
        sendControl("RETURN_LOBBY", map("resultId", resultId), matchId);
    }

    @Override
    public synchronized void leaveRoom() {
        sendControl("LEAVE_ROOM", map("reason", "QUIT"), null);
    }

    @Override
    public synchronized void background() {
        if (!closed) close("Application sent to background");
    }

    @Override
    public synchronized void close() {
        close("Normal closure");
    }

    private void close(String reason) {
        if (closed && socket == null) return;
        closed = true;
        running = false;
        currentFrame = new InputFrame(0, 0, null, false, false);
        inputLeaseExpired = false;
        stopClock();
        requests.cancel();
        cancelPendingActions();
        if (socket != null) {
            WebSocketClient s = socket;
            socket = null;
            try {
                s.close(1000, reason);
            } catch (Throwable ignored) {}
        }
        notifySession(null);
        transitionState("CLOSED", reason);
    }

    private void cancelPendingActions() {
        for (PendingAction pa : new ArrayList<>(pendingActions.values())) {
            notifyAction(new ActionStatus(matchId, pa.actionId, pa.slot, pa.expectedItemId,
                    ActionState.CANCELLED, "CONNECTION_CLOSED", null));
        }
        pendingActions.clear();
    }

    private void stopClock() {
        if (clock != null) {
            clock.shutdownNow();
            clock = null;
        }
    }

    private void resetInputRecovery() {
        sampledMoving = false;
        sampledInteracting = false;
        sampledDropping = false;
        movementNeedsNeutral = false;
        interactionNeedsRelease = false;
        dropNeedsRelease = false;
    }

    private void transitionState(String nextState, String reason) {
        connectionState = nextState;
        notifyConnection(new ConnectionStatus(nextState, reason));
    }

    private void sendInput(Long dropId) {
        if (socket == null || !socket.isOpen() || matchId == null) return;
        long currentSeq = ++inputSeq;
        InputBody body = new InputBody(currentSeq, currentFrame.moveX(), currentFrame.moveY(), currentFrame.aimRad(), currentFrame.interactHeld(), dropId);
        send("INPUT", null, matchId, body);
    }

    private void sendControl(String type, Object body, String match) {
        String id = "c:" + (++requestSeq);
        requests.begin(id, type, now());
        if (socket == null || !socket.isOpen()) {
            requests.complete(id, type, "NOT_CONNECTED");
            notifyError(new GatewayError("NOT_CONNECTED", "Socket is not open", true, id));
            return;
        }
        send(type, id, match, body);
    }

    private void send(String type, String request, String match, Object body) {
        if (socket == null || !socket.isOpen()) {
            if (request != null) {
                notifyError(new GatewayError("NOT_CONNECTED", "Socket is not open", true, request));
            }
            return;
        }
        socket.send(codec.encodeClient(type, ++seq, request, match, body));
    }

    private void notifySession(SessionInfo s) {
        if (listener != null) {
            try {
                listener.onSession(s);
            } catch (Throwable ignored) {}
        }
    }

    private void notifyControl(ControlStatus s) {
        if (listener != null) {
            try {
                listener.onControl(s);
            } catch (Throwable ignored) {}
        }
    }

    private void notifyConnection(ConnectionStatus s) {
        if (listener != null) {
            try {
                listener.onConnection(s);
            } catch (Throwable ignored) {}
        }
    }

    private void notifyRoom(RoomState s) {
        if (listener != null) {
            try {
                listener.onRoom(s);
            } catch (Throwable ignored) {}
        }
    }

    private void notifyView(PlayerView s) {
        if (listener != null) {
            try {
                listener.onView(s);
            } catch (Throwable ignored) {}
        }
    }

    private void notifyResult(MatchResult s) {
        if (listener != null) {
            try {
                listener.onResult(s);
            } catch (Throwable ignored) {}
        }
    }

    private void notifyError(GatewayError e) {
        if (listener != null) {
            try {
                listener.onError(e);
            } catch (Throwable ignored) {}
        }
    }

    private void notifyAction(ActionStatus s) {
        if (listener != null) {
            try {
                listener.onAction(s);
            } catch (Throwable ignored) {}
        }
    }

    private void notifyEvent(PublicEvent e) {
        if (listener != null) {
            try {
                listener.onEvent(e);
            } catch (Throwable ignored) {}
        }
    }

    public String getConnectionState() {
        return connectionState;
    }

    public boolean isClosedState() {
        return closed;
    }

    public long getInputSeq() {
        return inputSeq;
    }

    public long getDropSeq() {
        return dropSeq;
    }

    public long getActionSeq() {
        return actionSeq;
    }

    private static boolean sameResult(MatchResult a, MatchResult b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return Objects.equals(a.matchId, b.matchId) && Objects.equals(a.resultId, b.resultId)
                && a.winner == b.winner && a.reason == b.reason
                && a.elapsedTicks == b.elapsedTicks && a.marks == b.marks && a.deliveredCount == b.deliveredCount;
    }

    private static Map<String, Object> map(Object... fields) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) {
            out.put((String) fields[i], fields[i + 1]);
        }
        return out;
    }
}
