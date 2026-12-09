package com.lightchase.server;

import static org.junit.Assert.*;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.GatewayListener;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeGatewayListener;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.data.DataFiles;
import com.lightchase.network.ModeWebSocketClientGateway;
import com.lightchase.network.WebSocketClientGateway;
import com.lightchase.network.WireCodec;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Phase 3A acceptance: a single {@link LobbyServer} on a single port serves the legacy classic
 * protocol family (v4) and the dual-mode FIELD protocol family (v3) at the same time.
 *
 * <p>Each session negotiates its family from its first frame; replies carry the negotiated
 * version and schema. Rooms stay family-homogeneous so a classic client never receives the mode
 * room schema and a mode/field client never shares a room with a classic client.
 */
public class SinglePortDualProtocolTest {
    private DataFiles data;
    private LobbyServer server;
    private final List<Runnable> cleanup = new ArrayList<>();

    @Before
    public void start() throws Exception {
        data = DataFiles.bundled();
        // Exactly the production wiring used by ServerMain: classic data + bundled field rules,
        // geometry and engine factory, no reflection and no second port.
        server = ServerMain.createServer(new InetSocketAddress("127.0.0.1", 0));
        server.start();
        server.awaitStart();
    }

    @After
    public void stop() throws Exception {
        for (Runnable task : cleanup) {
            try {
                task.run();
            } catch (RuntimeException ignored) {
                // Closing an already-closed test client must not mask the test result.
            }
        }
        if (server != null) server.shutdown();
    }

    private static final class ClassicListener implements GatewayListener {
        final BlockingQueue<RoomState> rooms = new LinkedBlockingQueue<>();
        final BlockingQueue<GatewayError> errors = new LinkedBlockingQueue<>();
        volatile SessionInfo session;

        @Override public void onSession(SessionInfo session) { this.session = session; }
        @Override public void onControl(ControlStatus status) {}
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoom(RoomState state) { rooms.add(state); }
        @Override public void onView(PlayerView view) {}
        @Override public void onResult(MatchResult result) {}
        @Override public void onError(GatewayError error) { errors.add(error); }
    }

    private static final class ModeListener implements ModeGatewayListener {
        final BlockingQueue<ModeRoomState> rooms = new LinkedBlockingQueue<>();
        final BlockingQueue<GatewayError> errors = new LinkedBlockingQueue<>();
        volatile SessionInfo session;

        @Override public void onSession(SessionInfo session) { this.session = session; }
        @Override public void onControl(ControlStatus status) {}
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoom(ModeRoomState room) { rooms.add(room); }
        @Override public void onClassicView(PlayerView view) {}
        @Override public void onFieldView(FieldSnapshot snapshot) {}
        @Override public void onFieldDrawPreview(FieldDrawPreview preview) {}
        @Override public void onResult(MatchResult result) {}
        @Override public void onError(GatewayError error) { errors.add(error); }
    }

    /** Minimal raw classic client used to prove a v4 session can be refused a mode-family room. */
    private static final class RawClassicClient extends WebSocketClient {
        private final WireCodec codec = new WireCodec();
        final BlockingQueue<WireCodec.Message> inbound = new LinkedBlockingQueue<>();
        long seq;

        RawClassicClient(int port) {
            super(URI.create("ws://127.0.0.1:" + port + "/game"));
        }

        @Override public void onOpen(ServerHandshake handshake) {}
        @Override public void onMessage(String text) { inbound.add(codec.decodeServer(text)); }
        @Override public void onClose(int code, String reason, boolean remote) {}
        @Override public void onError(Exception ex) {}

        void sendControl(String type, String requestId, Object body) {
            send(codec.encode(type, ++seq, requestId, null, body));
        }

        void sendRaw(String text) {
            send(text);
        }

        WireCodec.Message awaitType(String expected) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                WireCodec.Message message = inbound.poll(100, TimeUnit.MILLISECONDS);
                if (message != null && expected.equals(message.type)) return message;
            }
            fail("Timed out waiting for " + expected);
            return null;
        }
    }

    @Test
    public void onePortServesBothFamiliesAndKeepsRoomsFamilyHomogeneous() throws Exception {
        // 1. Legacy classic client (v4) completes HELLO + JOIN on the unified port.
        ClassicListener classicListener = new ClassicListener();
        WebSocketClientGateway classic = new WebSocketClientGateway();
        cleanup.add(classic::close);
        classic.connect(new ConnectionOptions("127.0.0.1", server.getPort(), "CL01", "classic-v4",
                data.mapHash, data.configHash), classicListener);
        RoomState classicRoom = awaitClassicRoom(classicListener, room -> room.players.size() == 1);
        assertEquals("CL01", classicRoom.roomId);
        assertEquals(RoomPhase.LOBBY, classicRoom.phase);
        assertEquals(data.mapHash, classicRoom.mapHash);
        assertEquals(data.configHash, classicRoom.configHash);
        assertNotNull(classicListener.session);

        // 2. Dual-mode/field client (v3) completes HELLO + JOIN on the same port and room state.
        ModeListener hostListener = new ModeListener();
        ModeWebSocketClientGateway host = new ModeWebSocketClientGateway();
        cleanup.add(host::close);
        host.connect(new ConnectionOptions("127.0.0.1", server.getPort(), "FD01", "mode-v3",
                data.mapHash, data.configHash), hostListener);
        ModeRoomState hostRoom = awaitModeRoom(hostListener, room -> room.players().size() == 1);
        assertEquals("FD01", hostRoom.roomId());
        assertEquals(GameMode.CLASSIC, hostRoom.mode());
        assertEquals(hostListener.session.playerId, hostRoom.hostPlayerId());

        // 3. The classic session keeps negotiating its own schema after the mode session joined.
        classic.selectRole(Role.POLICE);
        RoomState policed = awaitClassicRoom(classicListener,
                room -> room.players.stream().anyMatch(player -> player.role == Role.POLICE));
        assertEquals(1, policed.players.size());

        // 4. The dual-mode host turns FD01 into a FIELD room; a second v3 client joins it.
        host.setMode(GameMode.FIELD);
        ModeRoomState fieldLobby = awaitModeRoom(hostListener,
                room -> room.mode() == GameMode.FIELD);
        assertNull(fieldLobby.fieldMap());
        assertNotNull(fieldLobby.fieldRules());

        ModeListener guestListener = new ModeListener();
        ModeWebSocketClientGateway guest = new ModeWebSocketClientGateway();
        cleanup.add(guest::close);
        guest.connect(new ConnectionOptions("127.0.0.1", server.getPort(), "FD01", "mode-v3",
                data.mapHash, data.configHash), guestListener);
        ModeRoomState guestRoom = awaitModeRoom(guestListener, room -> room.players().size() == 2);
        assertEquals(GameMode.FIELD, guestRoom.mode());
        assertEquals(hostListener.session.playerId, guestRoom.hostPlayerId());

        // 5. No family ever produced VERSION_MISMATCH on the shared port.
        assertNoVersionMismatch(classicListener.errors);
        assertNoVersionMismatch(hostListener.errors);
        assertNoVersionMismatch(guestListener.errors);
    }

    @Test
    public void classicClientCannotJoinModeFamilyRoomAndModeClientCannotJoinClassicRoom() throws Exception {
        // Mode-family host creates a FIELD room.
        ModeListener modeListener = new ModeListener();
        ModeWebSocketClientGateway mode = new ModeWebSocketClientGateway();
        cleanup.add(mode::close);
        mode.connect(new ConnectionOptions("127.0.0.1", server.getPort(), "MX01", "mode-v3",
                data.mapHash, data.configHash), modeListener);
        awaitModeRoom(modeListener, room -> room.players().size() == 1);
        mode.setMode(GameMode.FIELD);
        awaitModeRoom(modeListener, room -> room.mode() == GameMode.FIELD);

        // A raw v4 classic client handshakes on the same port but is refused the mode-family room.
        RawClassicClient classic = new RawClassicClient(server.getPort());
        cleanup.add(classic::close);
        assertTrue(classic.connectBlocking(5, TimeUnit.SECONDS));
        classic.sendControl("HELLO", "hello", helloBody());
        assertEquals("WELCOME", classic.awaitType("WELCOME").type);
        classic.sendControl("JOIN_ROOM", "join-field", Map.of("roomId", "MX01"));
        WireCodec.Message refused = classic.awaitType("ERROR");
        assertEquals("INCOMPATIBLE_PROTOCOL", WireCodec.string(refused.body, "code"));
        assertFalse(WireCodec.bool(refused.body, "fatal"));

        // A classic-family room exists next door...
        ClassicListener classicListener = new ClassicListener();
        WebSocketClientGateway classicGateway = new WebSocketClientGateway();
        cleanup.add(classicGateway::close);
        classicGateway.connect(new ConnectionOptions("127.0.0.1", server.getPort(), "MX02",
                "classic-v4", data.mapHash, data.configHash), classicListener);
        awaitClassicRoom(classicListener, room -> room.players.size() == 1);

        // ...and a v3 mode client cannot join it either.
        ModeListener crossedListener = new ModeListener();
        ModeWebSocketClientGateway crossed = new ModeWebSocketClientGateway();
        cleanup.add(crossed::close);
        crossed.connect(new ConnectionOptions("127.0.0.1", server.getPort(), "MX02", "mode-v3",
                data.mapHash, data.configHash), crossedListener);
        GatewayError crossError = awaitError(crossedListener.errors, "INCOMPATIBLE_PROTOCOL");
        assertTrue(crossError.recoverable);
        assertNoVersionMismatch(modeListener.errors);
        assertNoVersionMismatch(classicListener.errors);
    }

    @Test
    public void sessionKeepsTheFamilyNegotiatedFromItsFirstFrame() throws Exception {
        RawClassicClient classic = new RawClassicClient(server.getPort());
        cleanup.add(classic::close);
        assertTrue(classic.connectBlocking(5, TimeUnit.SECONDS));

        // First frame is a v4 HELLO: the session is now a CLASSIC session.
        classic.sendControl("HELLO", "hello", helloBody());
        assertEquals("WELCOME", classic.awaitType("WELCOME").type);

        // Same connection then sends a v3 frame. The stored family pins the session, so the
        // server reports VERSION_MISMATCH instead of silently switching schema mid-session.
        classic.sendRaw("{\"v\":3,\"type\":\"JOIN_ROOM\",\"seq\":2,\"requestId\":\"wrong-family\","
                + "\"matchId\":null,\"body\":{\"roomId\":\"X1\"}}");
        WireCodec.Message mismatch = classic.awaitType("ERROR");
        assertEquals("VERSION_MISMATCH", WireCodec.string(mismatch.body, "code"));
        assertTrue(WireCodec.bool(mismatch.body, "fatal"));
        // The error reply still uses the negotiated classic envelope, readable by a v4 client.
        assertEquals(4, mismatch.v);
    }

    private Map<String, Object> helloBody() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("clientBuild", "raw-classic");
        body.put("mapHash", data.mapHash);
        body.put("configHash", data.configHash);
        return body;
    }

    private RoomState awaitClassicRoom(ClassicListener listener, Predicate<RoomState> condition)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            RoomState room = listener.rooms.poll(100, TimeUnit.MILLISECONDS);
            if (room != null && condition.test(room)) return room;
        }
        fail("Timed out waiting for classic ROOM_STATE; errors=" + listener.errors);
        return null;
    }

    private ModeRoomState awaitModeRoom(ModeListener listener, Predicate<ModeRoomState> condition)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            ModeRoomState room = listener.rooms.poll(100, TimeUnit.MILLISECONDS);
            if (room != null && condition.test(room)) return room;
        }
        fail("Timed out waiting for mode ROOM_STATE; errors=" + listener.errors);
        return null;
    }

    private GatewayError awaitError(BlockingQueue<GatewayError> errors, String code) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            GatewayError error = errors.poll(100, TimeUnit.MILLISECONDS);
            if (error != null && code.equals(error.code)) return error;
        }
        fail("Timed out waiting for error " + code);
        return null;
    }

    private void assertNoVersionMismatch(BlockingQueue<GatewayError> errors) {
        for (GatewayError error : errors) {
            assertNotEquals("Protocol family negotiation must not fail on the shared port",
                    "VERSION_MISMATCH", error.code);
        }
    }
}
