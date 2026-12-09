package com.lightchase.network;

import com.lightchase.contracts.*;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.Assert.*;

/** CREATE_ROOM / ROOM_INFO handling in the single production gateway, against a protocol fake peer. */
public class CreateRoomGatewayTest {
    private static final String MAP_HASH = "map-hash-v1";
    private static final String CONFIG_HASH = "config-hash-v1";

    private ClientGatewayHealthTest.MockPeerServer server;
    private final List<WebSocketClientGateway> gateways = new CopyOnWriteArrayList<>();

    @Before
    public void startServer() throws Exception {
        server = new ClientGatewayHealthTest.MockPeerServer();
        server.start();
        assertTrue("Server failed to start", server.started.await(5, TimeUnit.SECONDS));
    }

    @After
    public void stopServer() throws Exception {
        for (WebSocketClientGateway gateway : gateways) {
            try { gateway.close(); } catch (Throwable ignored) {}
        }
        if (server != null) server.stop(1000);
    }

    private WebSocketClientGateway newGateway() {
        WebSocketClientGateway gateway = new WebSocketClientGateway(
                () -> 10_000, 1000, 3000, 5000, 250, 0);
        gateways.add(gateway);
        return gateway;
    }

    private ConnectionOptions options(String roomId) {
        return new ConnectionOptions("127.0.0.1", server.getPort(), roomId, "test-build", MAP_HASH, CONFIG_HASH);
    }

    private static WireCodec.Message awaitMessage(WireCodec.Message message) {
        assertNotNull("Expected a client message", message);
        return message;
    }

    @Test
    public void createRoomUsesServerGeneratedNumberAndMode() throws Exception {
        WebSocketClientGateway gateway = newGateway();
        Recording listener = new Recording();
        // The mode is chosen before connecting, so the server creates instead of joining a fixed ID.
        gateway.createRoom(GameMode.REAL_WORLD);
        gateway.connect(options("TEST"), listener);

        WireCodec.Message hello = awaitMessage(server.pollMessage(5, TimeUnit.SECONDS));
        assertEquals("HELLO", hello.type);
        server.sendWelcome(hello.requestId, MAP_HASH, CONFIG_HASH);

        WireCodec.Message create = awaitMessage(server.pollMessage(5, TimeUnit.SECONDS));
        assertEquals("CREATE_ROOM", create.type);
        assertEquals("REAL_WORLD", WireCodec.string(create.body, "mode"));
        assertNotNull(create.requestId);
        assertNull(create.matchId);
        assertNull("CREATE_ROOM replaces the automatic JOIN_ROOM",
                server.pollMessage(200, TimeUnit.MILLISECONDS));

        server.sendAck(create.requestId, "CREATE_ROOM");
        server.sendRoomInfo("654321", GameMode.REAL_WORLD, "p-1");
        server.sendRoomState("654321", 1, RoomPhase.LOBBY, null,
                Collections.singletonList(new RoomPlayer("p-1", null, false, "CONNECTED", false)));

        RoomInfo info = awaitInfo(listener);
        assertEquals("654321", info.roomId);
        assertEquals(GameMode.REAL_WORLD, info.mode);
        assertEquals("p-1", info.hostPlayerId);
        RoomState room = awaitRoom(listener);
        assertEquals("654321", room.roomId);
        assertEquals(1, room.players.size());
        assertEquals("654321", gateway.getExpectedRoomId());
        assertNotNull(gateway.getRoomInfo());
        assertEquals(GameMode.REAL_WORLD, gateway.getRoomInfo().mode);
        ControlStatus ack = awaitControl(listener, "CREATE_ROOM");
        assertEquals(ControlStatus.State.SUCCEEDED, ack.state);
        assertTrue("Unexpected gateway errors: " + listener.errors, listener.errors.isEmpty());
    }

    @Test
    public void joiningExistingRoomAcceptsRoomInfoBeforeRoomState() throws Exception {
        WebSocketClientGateway gateway = newGateway();
        Recording listener = new Recording();
        gateway.connect(options("TEST"), listener);

        WireCodec.Message hello = awaitMessage(server.pollMessage(5, TimeUnit.SECONDS));
        assertEquals("HELLO", hello.type);
        server.sendWelcome(hello.requestId, MAP_HASH, CONFIG_HASH);
        WireCodec.Message join = awaitMessage(server.pollMessage(5, TimeUnit.SECONDS));
        assertEquals("JOIN_ROOM", join.type);
        assertEquals("TEST", WireCodec.string(join.body, "roomId"));

        server.sendAck(join.requestId, "JOIN_ROOM");
        server.sendRoomInfo("TEST", GameMode.CLASSIC, "host-9");
        server.sendRoomState("TEST", 1, RoomPhase.LOBBY, null,
                Collections.singletonList(new RoomPlayer("p-1", null, false, "CONNECTED", false)));

        RoomInfo info = awaitInfo(listener);
        assertEquals("TEST", info.roomId);
        assertEquals(GameMode.CLASSIC, info.mode);
        assertEquals("host-9", info.hostPlayerId);
        RoomState room = awaitRoom(listener);
        assertEquals("TEST", room.roomId);
        assertTrue("Unexpected gateway errors: " + listener.errors, listener.errors.isEmpty());
    }

    @Test
    public void createRoomAfterWelcomeSendsCreateRoomOnOpenSocket() throws Exception {
        WebSocketClientGateway gateway = newGateway();
        Recording listener = new Recording();
        gateway.connect(options("TEST"), listener);

        WireCodec.Message hello = awaitMessage(server.pollMessage(5, TimeUnit.SECONDS));
        server.sendWelcome(hello.requestId, MAP_HASH, CONFIG_HASH);
        WireCodec.Message join = awaitMessage(server.pollMessage(5, TimeUnit.SECONDS));
        assertEquals("JOIN_ROOM", join.type);

        gateway.createRoom(GameMode.CLASSIC);
        WireCodec.Message create = awaitMessage(server.pollMessage(5, TimeUnit.SECONDS));
        assertEquals("CREATE_ROOM", create.type);
        assertEquals("CLASSIC", WireCodec.string(create.body, "mode"));
        assertNotNull(create.requestId);
    }

    @Test
    public void malformedRoomInfoIsRejectedAsBadMessage() throws Exception {
        WebSocketClientGateway gateway = newGateway();
        Recording listener = new Recording();
        gateway.connect(options("TEST"), listener);

        WireCodec.Message hello = awaitMessage(server.pollMessage(5, TimeUnit.SECONDS));
        server.sendWelcome(hello.requestId, MAP_HASH, CONFIG_HASH);
        assertNotNull(server.pollMessage(5, TimeUnit.SECONDS)); // JOIN_ROOM

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("roomId", "TEST");
        body.put("mode", "FIELD"); // not a GameMode value
        body.put("hostPlayerId", "host-9");
        server.sendRaw("ROOM_INFO", body);

        GatewayError error = awaitError(listener);
        assertEquals("BAD_MESSAGE", error.code);
        assertTrue(gateway.isClosedState());
    }

    private static final class Recording implements GatewayListener {
        final BlockingQueue<SessionInfo> sessions = new LinkedBlockingQueue<>();
        final BlockingQueue<ControlStatus> controls = new LinkedBlockingQueue<>();
        final BlockingQueue<RoomInfo> infos = new LinkedBlockingQueue<>();
        final BlockingQueue<RoomState> rooms = new LinkedBlockingQueue<>();
        final List<GatewayError> errors = new CopyOnWriteArrayList<>();
        final List<PlayerView> views = new CopyOnWriteArrayList<>();
        final List<MatchResult> results = new CopyOnWriteArrayList<>();

        @Override public void onSession(SessionInfo session) { if (session != null) sessions.add(session); }
        @Override public void onControl(ControlStatus status) { controls.add(status); }
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoomInfo(RoomInfo info) { infos.add(info); }
        @Override public void onRoom(RoomState state) { rooms.add(state); }
        @Override public void onView(PlayerView view) { views.add(view); }
        @Override public void onResult(MatchResult result) { results.add(result); }
        @Override public void onError(GatewayError error) { errors.add(error); }
    }

    private static RoomInfo awaitInfo(Recording listener) throws Exception {
        RoomInfo info = listener.infos.poll(5, TimeUnit.SECONDS);
        assertNotNull("Expected ROOM_INFO", info);
        return info;
    }

    private static RoomState awaitRoom(Recording listener) throws Exception {
        RoomState room = listener.rooms.poll(5, TimeUnit.SECONDS);
        assertNotNull("Expected ROOM_STATE", room);
        return room;
    }

    private static ControlStatus awaitControl(Recording listener, String action) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < until) {
            ControlStatus status = listener.controls.poll(100, TimeUnit.MILLISECONDS);
            if (status != null && action.equals(status.action)
                    && status.state != ControlStatus.State.PENDING
                    && status.state != ControlStatus.State.WAITING) {
                return status;
            }
        }
        fail("Expected " + action + " control result; errors=" + listener.errors);
        return null;
    }

    private static GatewayError awaitError(Recording listener) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < until) {
            if (!listener.errors.isEmpty()) return listener.errors.get(0);
            Thread.sleep(20);
        }
        fail("Expected a gateway error");
        return null;
    }
}
