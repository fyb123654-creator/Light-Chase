package com.lightchase.network;

import com.lightchase.contracts.CloudGame;
import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.InputFrame;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.field.ConfirmFieldSetup;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldIntentBody;
import com.lightchase.contracts.field.FieldIntentFrame;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldPoseBody;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.GameGateway;
import com.lightchase.contracts.GameGatewayListener;
import com.lightchase.contracts.Protocol;
import com.lightchase.contracts.RoomMember;
import com.lightchase.contracts.RoomSnapshot;
import com.lightchase.contracts.field.PointM;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.exceptions.WebsocketNotConnectedException;
import org.java_websocket.handshake.ServerHandshake;

/**
 * WebSocket transport and session lifecycle shared by CLASSIC and FIELD.
 */
public final class WebSocketClientGateway implements GameGateway {

    @FunctionalInterface
    public interface TimeSource {
        long now();
    }

    private final WireCodec codec = new WireCodec();
    private final TimeSource timeSource;
    private final long heartbeatIntervalMs;
    private final long suspectTimeoutMs;
    private final long disconnectTimeoutMs;
    private final long inputLeaseMs;
    private final long pulseIntervalMs;

    private WebSocketClient socket;
    private ScheduledExecutorService clock;
    private GameGatewayListener listener;
    private final ControlRequests requests = new ControlRequests(this::notifyControl);
    private final RoomStateTracker roomStates = new RoomStateTracker();
    private ConnectionOptions options;

    private String connectionState = "DISCONNECTED";
    private boolean closed = false;

    private long seq;
    private long requestSeq;
    private long lastServerSeq;

    // CLASSIC input state (per-match).
    private long inputSeq;
    private long dropSeq;
    private InputFrame currentFrame = InputFrame.ZERO;
    private boolean sampledMoving, sampledInteracting, sampledDropping;
    private boolean movementNeedsNeutral, interactionNeedsRelease, dropNeedsRelease;
    private boolean inputLeaseExpired;
    private long lastInput;
    private long lastSend;

    // FIELD pose & intent state. poseSeq is monotonic across the entire connection.
    private long poseSeq;
    private Boolean lastSentPoseTracking;
    private long fieldIntentSeq;
    private long fieldDropSeq;
    private boolean fieldIntentHeld;
    private boolean lastFieldDropPressed;
    private long lastFieldIntentSendAt;

    // A trail replaces the entire preview. Never replay motion, poses or control actions.
    private FieldDrawPreview pendingPreview;
    private long lastPacket;
    private long lastHeartbeat;

    private boolean welcomed;
    private boolean suspect;
    private boolean running;

    private String matchId;
    private String resultId;
    private MatchResult acceptedResult;
    private boolean resultConflictReported;
    private String playerId;
    private Role selfRole;
    private RoomSnapshot snapshotRoom;
    /** Room code the server allocated for a CREATE_ROOM connection. */
    private String createdRoomId;
    private long lastViewTick = -1;
    private boolean terminalViewReceived;

    private long fallbackNonce;
    private final Deque<Long> sentNonces = new ArrayDeque<>();

    public WebSocketClientGateway() {
        this(() -> System.nanoTime() / 1_000_000, 1000, 3000, 5000, 250, 50);
    }

    WebSocketClientGateway(
            TimeSource timeSource,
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

    synchronized String getConnectionState() {
        return connectionState;
    }

    synchronized boolean isClosedState() {
        return closed;
    }

    @Override
    public synchronized void connect(ConnectionOptions o, GameGatewayListener l) {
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
        lastServerSeq = 0;
        inputSeq = 0;
        dropSeq = 0;
        poseSeq = 0;
        lastSentPoseTracking = null;
        fieldIntentSeq = 0;
        fieldDropSeq = 0;
        fieldIntentHeld = false;
        lastFieldDropPressed = false;
        lastFieldIntentSendAt = 0;

        matchId = null;
        resultId = null;
        acceptedResult = null;
        resultConflictReported = false;
        playerId = null;
        selfRole = null;
        snapshotRoom = null;
        pendingPreview = null;
        lastViewTick = -1;
        terminalViewReceived = false;
        roomStates.reset();
        createdRoomId = null;
        welcomed = false;
        suspect = false;
        running = false;
        inputLeaseExpired = false;
        currentFrame = InputFrame.ZERO;
        resetInputRecovery();
        fallbackNonce = 0;
        sentNonces.clear();

        long n = now();
        lastPacket = n;
        lastInput = n;
        lastHeartbeat = n;
        lastSend = n;

        boolean cloud = CloudGame.HOST.equals(o.host);
        if (cloud && o.port != CloudGame.PORT) {
            notifyError(new GatewayError("INVALID_ADDRESS", "Cloud connections require port 443", true, null));
            return;
        }
        URI uri = URI.create((o.port == 443 ? "wss://" : "ws://") + o.host + ":" + o.port + "/game");
        socket = new WebSocketClient(uri) {
            @Override
            public void onOpen(ServerHandshake h) {
                synchronized (WebSocketClientGateway.this) {
                    if (socket != this) return;
                    transitionState("HANDSHAKING", null);
                    sendControl("HELLO", map("clientBuild", o.clientBuild, "mapHash", o.mapHash, "configHash", o.configHash), null);
                }
            }

            @Override
            public void onMessage(String text) {
                synchronized (WebSocketClientGateway.this) {
                    if (socket == this) receive(text);
                }
            }

            @Override
            public void onClose(int code, String reason, boolean remote) {
                synchronized (WebSocketClientGateway.this) {
                    if (socket != this) return;
                    socket = null;
                    if (!closed) {
                        closed = true;
                        running = false;
                        currentFrame = InputFrame.ZERO;
                        inputLeaseExpired = false;
                        fieldIntentHeld = false;
                        stopClock();
                        requests.cancel();
                        notifySession(null);
                        transitionState("CLOSED", reason != null && !reason.isEmpty() ? reason : "Socket closed");
                    }
                }
            }

            @Override
            public void onError(Exception ex) {
                synchronized (WebSocketClientGateway.this) {
                    if (socket == this) {
                        notifyError(new GatewayError("CONNECTION_LOST", ex != null ? ex.getClass().getSimpleName() : "Socket error", true, null));
                    }
                }
            }
        };

        if (cloud) {
            try {
                socket.setSocketFactory(CloudTls.socketFactory());
            } catch (java.io.IOException | java.security.GeneralSecurityException e) {
                socket = null;
                notifyError(new GatewayError("CONNECTION_LOST", "Check the device clock and cloud certificate", false, null));
                return;
            }
        }
        if (pulseIntervalMs > 0) {
            clock = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "lightchase-client");
                t.setDaemon(true);
                return t;
            });
            clock.scheduleAtFixedRate(this::safePulse, pulseIntervalMs, pulseIntervalMs, TimeUnit.MILLISECONDS);
        }

        transitionState("CONNECTING", null);
        socket.connect();
    }

    private void safePulse() {
        try {
            pulse();
        } catch (RuntimeException ex) {
            notifyError(new GatewayError("CONNECTION_LOST", ex.getClass().getSimpleName(), true, null));
            close("Client pulse failure");
        }
    }

    synchronized void pulse() {
        if (closed || socket == null) return;
        long n = now();

        long timeout = !CloudGame.HOST.equals(options.host) ? disconnectTimeoutMs
                : snapshotRoom == null ? CloudGame.LOBBY_MS
                : CloudGame.inactivityMs(snapshotRoom.phase(), snapshotRoom.setupStage());
        if (requests.pulse(n, welcomed ? timeout : disconnectTimeoutMs)) {
            close("Control request timeout");
            return;
        }

        if (n - lastPacket >= timeout) {
            String reason = "No server response for " + timeout / 1000 + " seconds";
            notifyError(new GatewayError("CONNECTION_LOST", reason, true, null));
            close(reason);
            return;
        }

        if (!welcomed) return;

        if ("CONNECTED".equals(connectionState) && n - lastPacket >= suspectTimeoutMs && !suspect) {
            suspect = true;
            currentFrame = InputFrame.ZERO;
            movementNeedsNeutral = sampledMoving;
            interactionNeedsRelease = sampledInteracting;
            dropNeedsRelease = sampledDropping;
            fieldIntentHeld = false;
            transitionState("SUSPECT", "No recent server packets");
        }

        if (n - lastHeartbeat >= heartbeatIntervalMs) {
            long nonce = (n >= 0 && n <= WireCodec.MAX_SAFE_INTEGER) ? n : ++fallbackNonce;
            sentNonces.addLast(nonce);
            // A delayed PONG may still be valid after a 30-second drawing interruption.
            if (sentNonces.size() > (CloudGame.HOST.equals(options.host) ? 32 : 10)) sentNonces.removeFirst();
            send("HEARTBEAT", null, null, map("nonce", nonce));
            lastHeartbeat = n;
        }

        if (running && !suspect && snapshotRoom != null) {
            if (snapshotRoom.mode() == GameMode.CLASSIC) {
                if (n - lastInput >= inputLeaseMs) {
                    if (!inputLeaseExpired) {
                        inputLeaseExpired = true;
                        currentFrame = InputFrame.ZERO;
                        sendClassicInputInternal(null);
                        lastSend = n;
                    }
                } else if (n - lastSend >= pulseIntervalMs) {
                    sendClassicInputInternal(null);
                    lastSend = n;
                }
            } else if (snapshotRoom.mode() == GameMode.FIELD && selfRole == Role.THIEF) {
                // Per 02 §4: renew held FIELD_INTENT at 20Hz; send no empty frames when idle.
                if (fieldIntentHeld && n - lastFieldIntentSendAt >= pulseIntervalMs) {
                    sendFieldIntentInternal(true, null);
                    lastFieldIntentSendAt = n;
                }
            }
        }
    }

    private void receive(String text) {
        try {
            WireCodec.Message m = codec.decodeFrame(text);
            if (m.v != Protocol.VERSION) {
                notifyError(new GatewayError("VERSION_MISMATCH", "Server protocol version differs", false, m.requestId));
                close("Protocol version mismatch");
                return;
            }
            codec.validateServer(m);
            if (lastServerSeq == 0 && m.seq != 1) throw new IllegalArgumentException("INVALID_FIRST_SEQUENCE");
            if (m.seq <= lastServerSeq) return;
            lastServerSeq = m.seq;
            lastPacket = now();

            if (suspect || "SUSPECT".equals(connectionState)) {
                suspect = false;
                currentFrame = InputFrame.ZERO;
                inputLeaseExpired = false;
                lastSentPoseTracking = null;
                transitionState("CONNECTED", null);
            }

            switch (m.type) {
                case "WELCOME" -> handleWelcome(m);
                case "ROOM_STATE" -> handleRoomState(m);
                case "FIELD_DRAW_PREVIEW" -> handleDrawPreview(m);
                case "SNAPSHOT" -> handleClassicSnapshot(m);
                case "FIELD_SNAPSHOT" -> handleFieldSnapshot(m);
                case "GAME_OVER" -> handleGameOver(m);
                case "ERROR" -> {
                    boolean fatal = WireCodec.bool(m.body, "fatal");
                    requests.complete(m.requestId, null, WireCodec.string(m.body, "code"));
                    notifyError(new GatewayError(
                            WireCodec.string(m.body, "code"),
                            WireCodec.string(m.body, "message"),
                            !fatal,
                            m.requestId));
                    if (fatal) close("Server reported fatal error: " + WireCodec.string(m.body, "code"));
                }
                case "ACK" -> requests.complete(m.requestId, WireCodec.string(m.body, "action"), null);
                case "PONG" -> {
                    long pongNonce = WireCodec.integer(m.body, "nonce");
                    if (!sentNonces.remove(pongNonce)) {
                        throw new IllegalArgumentException("INVALID_PONG_NONCE");
                    }
                }
                default -> {
                    notifyError(new GatewayError("BAD_MESSAGE", "Unknown server message", false, null));
                    close("Unknown message type");
                }
            }
            if (pendingPreview != null && !suspect) {
                FieldDrawPreview latest = pendingPreview;
                pendingPreview = null;
                if (snapshotRoom != null && Objects.equals(playerId, snapshotRoom.setupDrawerId())) {
                    // Re-check the revision and phase after applying the incoming room update.
                    submitFieldDrawPreview(latest);
                }
            }
        } catch (RuntimeException ex) {
            notifyError(new GatewayError("BAD_MESSAGE", "Invalid server message", false, null));
            close("Malformed server message");
        }
    }

    private void handleWelcome(WireCodec.Message m) {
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
        if (WireCodec.integer(m.body, "protocolVersion") != Protocol.VERSION
                || WireCodec.integer(m.body, "heartbeatMs") != 1000
                || WireCodec.integer(m.body, "disconnectMs") != (CloudGame.HOST.equals(options.host) ? CloudGame.LOBBY_MS : 5000)) {
            throw new IllegalArgumentException("INVALID_WELCOME");
        }
        playerId = WireCodec.string(m.body, "playerId");
        notifySession(new SessionInfo(WireCodec.string(m.body, "sessionId"), playerId));
        requests.complete(m.requestId, "HELLO", null);
        welcomed = true;
        transitionState("JOINING", null);
        if (options.createRoom) {
            sendControl("CREATE_ROOM", map("gameMode", options.gameMode.name()), null);
        } else if (options.joinExisting) {
            sendControl("JOIN_ROOM", map("roomId", options.roomId.trim().toUpperCase(Locale.ROOT),
                    "gameMode", options.gameMode.name(), "create", false), null);
        } else {
            sendControl("JOIN_ROOM", map("roomId", options.roomId.trim().toUpperCase(Locale.ROOT),
                    "gameMode", options.gameMode.name()), null);
        }
    }

    private void handleRoomState(WireCodec.Message m) {
        RoomSnapshot room = codec.body(m, RoomSnapshot.class);
        if (options.createRoom && createdRoomId == null) {
            // The server allocated the code; every later snapshot must keep using it.
            createdRoomId = room.roomId();
        }
        String expectedRoomId = options.createRoom ? createdRoomId : options.roomId;
        if (!roomStates.accept(room, m.body, options, playerId, expectedRoomId)) return;

        Role nextRole = findRole(room, playerId);
        if (snapshotRoom == null
                || snapshotRoom.modeRevision() != room.modeRevision()
                || snapshotRoom.fieldRevision() != room.fieldRevision()
                || selfRole != nextRole) {
            lastSentPoseTracking = null;
        }
        selfRole = nextRole;
        running = (room.phase() == RoomPhase.RUNNING);

        if (!Objects.equals(matchId, room.matchId())) {
            lastViewTick = -1;
            terminalViewReceived = false;
            inputSeq = 0;
            dropSeq = 0;
            fieldIntentSeq = 0;
            fieldDropSeq = 0;
            fieldIntentHeld = false;
            lastFieldDropPressed = false;
            currentFrame = InputFrame.ZERO;
            resetInputRecovery();
            inputLeaseExpired = false;
        }
        if (!Objects.equals(matchId, room.matchId()) || room.phase() != RoomPhase.FINISHED) {
            resultId = null;
            acceptedResult = null;
            resultConflictReported = false;
        }
        matchId = room.matchId();
        snapshotRoom = room;
        transitionState("CONNECTED", null);
        notifyRoom(room);
    }

    private void handleDrawPreview(WireCodec.Message m) {
        if (snapshotRoom == null
                || snapshotRoom.mode() != GameMode.FIELD
                || snapshotRoom.phase() != RoomPhase.LOBBY) {
            return;
        }
        FieldDrawPreview preview = codec.body(m, FieldDrawPreview.class);
        if (preview.fieldRevision() != snapshotRoom.fieldRevision()) {
            return;
        }
        notifyDrawPreview(preview);
    }

    private void handleClassicSnapshot(WireCodec.Message m) {
        if (resultId == null && snapshotRoom != null
                && snapshotRoom.mode() == GameMode.CLASSIC
                && Objects.equals(matchId, m.matchId)
                && (snapshotRoom.phase() == RoomPhase.RUNNING || snapshotRoom.phase() == RoomPhase.FINISHED)) {
            PlayerView view = codec.body(m, PlayerView.class);
            SnapshotValidator.validate(view, playerId, snapshotRoom);
            boolean terminal = snapshotRoom.phase() == RoomPhase.FINISHED;
            if (view.tick < lastViewTick || (view.tick == lastViewTick && !terminal)
                    || (terminal && terminalViewReceived)) return;
            lastViewTick = view.tick;
            if (terminal) terminalViewReceived = true;
            notifyClassicView(view);
        }
    }

    private void handleFieldSnapshot(WireCodec.Message m) {
        if (resultId == null && snapshotRoom != null
                && snapshotRoom.mode() == GameMode.FIELD
                && Objects.equals(matchId, m.matchId)
                && (snapshotRoom.phase() == RoomPhase.RUNNING || snapshotRoom.phase() == RoomPhase.FINISHED)) {
            FieldSnapshot snap = codec.body(m, FieldSnapshot.class);
            FieldSnapshotValidator.validate(snap, playerId, snapshotRoom);
            long tick = snap.view().tick();
            boolean terminal = snapshotRoom.phase() == RoomPhase.FINISHED;
            if (tick < lastViewTick || (tick == lastViewTick && !terminal)
                    || (terminal && terminalViewReceived)) return;
            lastViewTick = tick;
            if (terminal) terminalViewReceived = true;
            notifyFieldView(snap);
        }
    }

    private void handleGameOver(WireCodec.Message m) {
        if (!Objects.equals(matchId, m.matchId)) return;
        MatchResult result = codec.body(m, MatchResult.class);
        if (acceptedResult != null) {
            if (!sameResult(acceptedResult, result)) {
                if (!resultConflictReported) {
                    resultConflictReported = true;
                    notifyError(new GatewayError(
                            "RESULT_MISMATCH",
                            "Conflicting game result ignored; first result retained",
                            true,
                            null));
                }
                return;
            }
            send("RESULT_ACK", null, matchId, map("resultId", acceptedResult.resultId));
            return;
        }
        int maxTicks = (snapshotRoom != null && snapshotRoom.mode() == GameMode.FIELD && snapshotRoom.fieldRules() != null)
                ? snapshotRoom.fieldRules().durationTicks()
                : 5400;
        int maxMarks = (snapshotRoom != null && snapshotRoom.mode() == GameMode.FIELD && snapshotRoom.fieldRules() != null)
                ? snapshotRoom.fieldRules().maxMarks()
                : 3;
        if (!Objects.equals(matchId, result.matchId) || result.resultId.trim().isEmpty()
                || result.elapsedTicks < 0 || result.elapsedTicks > maxTicks
                || result.finalTick < 0 || result.finalTick > maxTicks
                || result.marks < 0 || result.marks > maxMarks
                || result.deliveredCount < 0 || result.deliveredCount > 3) {
            throw new IllegalArgumentException("INVALID_RESULT");
        }
        roomStates.finish(matchId);
        running = false;
        currentFrame = InputFrame.ZERO;
        inputLeaseExpired = false;
        fieldIntentHeld = false;
        acceptedResult = result;
        resultId = result.resultId;
        send("RESULT_ACK", null, matchId, map("resultId", resultId));
        notifyResult(result);
    }

    @Override
    public synchronized void setMode(GameMode mode) {
        if (mode == null) return;
        sendControl("SET_MODE", map("mode", mode.name()), null);
    }

    @Override
    public synchronized void enableSharedFieldSetup() {
        sendControl("SET_MODE", map("mode", GameMode.FIELD.name(), "sharedFieldSetup", true), null);
    }

    @Override
    public synchronized void submitMap(long baseFieldRevision, FieldMapDraft draft) {
        if (draft == null) return;
        sendControl("SUBMIT_FIELD_MAP", new WireCodec.SubmitFieldMapBody(baseFieldRevision, draft), null);
    }

    @Override
    public synchronized void submitFieldDrawPreview(FieldDrawPreview preview) {
        if (preview == null || preview.stage() == null || preview.trail().size() > 40
                || closed || socket == null || !socket.isOpen()) return;
        for (PointM pt : preview.trail()) {
            if (pt == null || !Double.isFinite(pt.x()) || !Double.isFinite(pt.y())) return;
        }
        if (snapshotRoom == null
                || snapshotRoom.mode() != GameMode.FIELD
                || snapshotRoom.sharedFieldSetup()
                || snapshotRoom.phase() != RoomPhase.LOBBY) {
            return;
        }
        if (preview.fieldRevision() != snapshotRoom.fieldRevision()) {
            return;
        }
        if (suspect) {
            pendingPreview = preview;
            return;
        }
        pendingPreview = null;
        send("FIELD_DRAW_PREVIEW", null, null, preview);
    }

    @Override
    public synchronized void confirmFieldSetup(ConfirmFieldSetup confirmation) {
        if (confirmation == null || confirmation.stage() == null) return;
        sendControl("CONFIRM_FIELD_SETUP", map("stage", confirmation.stage().name()), null);
    }

    @Override
    public synchronized void confirmFieldSetup(long fieldRevision, boolean confirmed) {
        sendControl("CONFIRM_FIELD_SETUP", map("fieldRevision", fieldRevision, "confirmed", confirmed), null);
    }

    @Override
    public synchronized void restartFieldDraw() {
        sendControl("RESTART_FIELD_DRAW", map(), null);
    }

    @Override
    public synchronized void restartFieldDraw(long baseFieldRevision) {
        sendControl("RESTART_FIELD_DRAW", map("baseFieldRevision", baseFieldRevision), null);
    }

    @Override
    public synchronized void selectRole(Role role) {
        sendControl("SELECT_ROLE", map("role", role == null ? null : role.name()), null);
    }

    @Override
    public synchronized void setReady(boolean ready) {
        sendControl("SET_READY", map("ready", ready), null);
    }

    @Override
    public synchronized void startMatch() {
        sendControl("START_MATCH", map(), null);
    }

    @Override
    public synchronized void submitFieldPose(FieldPoseFrame frame) {
        if (frame == null || suspect || closed || socket == null || !socket.isOpen()) return;
        if (snapshotRoom == null || snapshotRoom.mode() != GameMode.FIELD
                || snapshotRoom.fieldMap() == null || selfRole == null
                || snapshotRoom.phase() == RoomPhase.FINISHED) {
            return;
        }
        if (!frame.tracking()) {
            if (Boolean.FALSE.equals(lastSentPoseTracking)) {
                return;
            }
            lastSentPoseTracking = Boolean.FALSE;
            FieldPoseBody body = new FieldPoseBody(
                    snapshotRoom.modeRevision(),
                    snapshotRoom.fieldRevision(),
                    ++poseSeq,
                    false,
                    null,
                    null,
                    null,
                    null);
            send("FIELD_POSE", null, running ? matchId : null, body);
            return;
        }

        PointM pos = frame.position();
        Long posAt = frame.positionSampleAtMs();
        if (pos == null || posAt == null || !Double.isFinite(pos.x()) || !Double.isFinite(pos.y())) {
            return;
        }
        long n = now();
        int posAgeMs = clampAgeMs(n - posAt);

        Double aimRad = null;
        Integer aimAgeMs = null;
        if (selfRole == Role.POLICE && frame.aimRad() != null && frame.aimSampleAtMs() != null
                && Double.isFinite(frame.aimRad())) {
            aimRad = frame.aimRad();
            aimAgeMs = clampAgeMs(n - frame.aimSampleAtMs());
        }

        lastSentPoseTracking = Boolean.TRUE;
        FieldPoseBody body = new FieldPoseBody(
                snapshotRoom.modeRevision(),
                snapshotRoom.fieldRevision(),
                ++poseSeq,
                true,
                pos,
                posAgeMs,
                aimRad,
                aimAgeMs);
        send("FIELD_POSE", null, running ? matchId : null, body);
    }

    @Override
    public synchronized void submitFieldIntent(FieldIntentFrame frame) {
        if (frame == null) return;
        if (!running || suspect || snapshotRoom == null
                || snapshotRoom.mode() != GameMode.FIELD || selfRole != Role.THIEF) {
            lastFieldDropPressed = frame.dropPressed();
            if (!frame.interactHeld()) fieldIntentHeld = false;
            return;
        }
        boolean heldChanged = (fieldIntentHeld != frame.interactHeld());
        boolean dropRising = frame.dropPressed() && !lastFieldDropPressed;
        lastFieldDropPressed = frame.dropPressed();
        fieldIntentHeld = frame.interactHeld();

        if (dropRising) {
            sendFieldIntentInternal(fieldIntentHeld, ++fieldDropSeq);
            lastFieldIntentSendAt = now();
        } else if (heldChanged) {
            sendFieldIntentInternal(fieldIntentHeld, null);
            lastFieldIntentSendAt = now();
        }
    }

    @Override
    public synchronized void submitInput(InputFrame f) {
        if (f == null) return;
        if (snapshotRoom != null && snapshotRoom.mode() != GameMode.CLASSIC) return;
        sampledMoving = f.moveX != 0 || f.moveY != 0;
        sampledInteracting = f.interactHeld;
        sampledDropping = f.dropPressed;
        if (suspect) {
            movementNeedsNeutral = sampledMoving;
            interactionNeedsRelease = sampledInteracting;
            dropNeedsRelease = sampledDropping;
            currentFrame = InputFrame.ZERO;
            return;
        }
        if (!sampledMoving) movementNeedsNeutral = false;
        if (!sampledInteracting) interactionNeedsRelease = false;
        if (!sampledDropping) dropNeedsRelease = false;
        long n = now();
        lastInput = n;

        boolean held = f.interactHeld && !interactionNeedsRelease;
        boolean edge = (currentFrame.interactHeld != held);
        boolean drop = f.dropPressed && !dropNeedsRelease;

        currentFrame = new InputFrame(
                movementNeedsNeutral ? 0 : f.moveX,
                movementNeedsNeutral ? 0 : f.moveY,
                held,
                false);
        inputLeaseExpired = false;

        if (running && !suspect && (snapshotRoom == null || snapshotRoom.mode() == GameMode.CLASSIC)) {
            if (drop) {
                sendClassicInputInternal(++dropSeq);
                lastSend = n;
            } else if (edge) {
                sendClassicInputInternal(null);
                lastSend = n;
            }
        }
    }

    @Override
    public synchronized void returnToLobby() {
        if (socket == null || !socket.isOpen()) {
            sendControl("RETURN_LOBBY", map("resultId", resultId), matchId);
            return;
        }
        if (resultId == null) {
            if (listener != null) {
                String id = "r-" + (++requestSeq);
                requests.begin(id, "RETURN_LOBBY", now());
                requests.complete(id, "RETURN_LOBBY", "INVALID_PHASE");
                notifyError(new GatewayError("INVALID_PHASE", "Cannot return to lobby without match result", true, id));
            }
            return;
        }
        sendControl("RETURN_LOBBY", map("resultId", resultId), matchId);
    }

    @Override
    public synchronized void leaveRoom() {
        sendControl("LEAVE_ROOM", map("reason", "QUIT"), null);
    }

    @Override
    public void background() {
        synchronized (this) {
            currentFrame = InputFrame.ZERO;
            fieldIntentHeld = false;
            sendControl("LEAVE_ROOM", map("reason", "BACKGROUND"), null);
        }
        close("Application entered background");
    }

    @Override
    public void close() {
        close("Closed locally");
    }

    void close(String reason) {
        WebSocketClient old;
        synchronized (this) {
            if (closed || "CLOSED".equals(connectionState)) return;
            closed = true;
            transitionState("CLOSED", reason);
            running = false;
            currentFrame = InputFrame.ZERO;
            inputLeaseExpired = false;
            fieldIntentHeld = false;
            stopClock();
            old = socket;
            socket = null;
            requests.cancel();
            notifySession(null);
        }
        // Close socket outside the gateway monitor to avoid AB-BA lock inversion with Java-WebSocket's onClose.
        if (old != null) {
            try {
                old.close();
            } catch (Throwable ignored) {}
        }
    }

    private void sendClassicInputInternal(Long dropId) {
        send("INPUT", null, matchId, map(
                "inputSeq", ++inputSeq,
                "moveX", currentFrame.moveX,
                "moveY", currentFrame.moveY,
                "interactHeld", currentFrame.interactHeld,
                "dropId", dropId));
    }

    private void sendFieldIntentInternal(boolean held, Long dropId) {
        send("FIELD_INTENT", null, matchId, new FieldIntentBody(++fieldIntentSeq, held, dropId));
    }

    private void resetInputRecovery() {
        sampledMoving = sampledInteracting = sampledDropping = false;
        movementNeedsNeutral = interactionNeedsRelease = dropNeedsRelease = false;
    }

    private static int clampAgeMs(long raw) {
        if (raw <= 0L) return 0;
        if (raw >= 5000L) return 5000;
        return (int) raw;
    }

    private static Role findRole(RoomSnapshot room, String playerId) {
        if (playerId == null) return null;
        for (RoomMember p : room.players()) {
            if (playerId.equals(p.playerId())) return p.role();
        }
        return null;
    }

    private static boolean sameResult(MatchResult first, MatchResult next) {
        return Objects.equals(first.resultId, next.resultId)
                && Objects.equals(first.matchId, next.matchId)
                && first.winner == next.winner
                && first.reason == next.reason
                && Objects.equals(first.departedPlayerId, next.departedPlayerId)
                && first.elapsedTicks == next.elapsedTicks
                && first.marks == next.marks
                && first.deliveredCount == next.deliveredCount
                && first.finalTick == next.finalTick;
    }

    private void stopClock() {
        if (clock != null) {
            clock.shutdownNow();
            clock = null;
        }
    }

    private void transitionState(String newState, String reason) {
        if (Objects.equals(this.connectionState, newState)) return;
        this.connectionState = newState;
        notifyConnection(new ConnectionStatus(newState, reason));
    }

    private void sendControl(String type, Object body, String match) {
        if (listener == null) return;
        String id = "r-" + (++requestSeq);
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
        long nextSeq = seq + 1;
        String text = codec.encodeClient(type, nextSeq, request, match, body);
        seq = nextSeq;
        try {
            socket.send(text);
        } catch (WebsocketNotConnectedException ex) {
            if (request != null) {
                requests.complete(request, type, "NOT_CONNECTED");
                notifyError(new GatewayError("NOT_CONNECTED", "Socket is not open", true, request));
            }
            close("Socket closed during send");
        }
    }

    private void notifySession(SessionInfo s) {
        if (listener != null) {
            try { listener.onSession(s); } catch (Throwable ignored) {}
        }
    }

    private void notifyControl(ControlStatus s) {
        if (listener != null) {
            try { listener.onControl(s); } catch (Throwable ignored) {}
        }
    }

    private void notifyConnection(ConnectionStatus s) {
        if (listener != null) {
            try { listener.onConnection(s); } catch (Throwable ignored) {}
        }
    }

    private void notifyRoom(RoomSnapshot s) {
        if (listener != null) {
            try { listener.onRoom(s); } catch (Throwable ignored) {}
        }
    }

    private void notifyDrawPreview(FieldDrawPreview p) {
        if (listener != null) {
            try { listener.onFieldDrawPreview(p); } catch (Throwable ignored) {}
        }
    }

    private void notifyClassicView(PlayerView s) {
        if (listener != null) {
            try { listener.onClassicView(s); } catch (Throwable ignored) {}
        }
    }

    private void notifyFieldView(FieldSnapshot s) {
        if (listener != null) {
            try { listener.onFieldView(s); } catch (Throwable ignored) {}
        }
    }

    private void notifyResult(MatchResult s) {
        if (listener != null) {
            try { listener.onResult(s); } catch (Throwable ignored) {}
        }
    }

    private void notifyError(GatewayError e) {
        if (listener != null) {
            try { listener.onError(e); } catch (Throwable ignored) {}
        }
    }

    long getPoseSeq() {
        return poseSeq;
    }

    long getFieldIntentSeq() {
        return fieldIntentSeq;
    }

    long getFieldDropSeq() {
        return fieldDropSeq;
    }

    private static Map<String, Object> map(Object... fields) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < fields.length; i += 2) {
            out.put((String) fields[i], fields[i + 1]);
        }
        return out;
    }
}
