package com.lightchase.server;

import com.lightchase.contracts.*;
import com.lightchase.data.DataFiles;
import com.lightchase.game.V1EngineFactory;
import com.lightchase.network.WebSocketClientGateway;
import com.lightchase.network.WireCodec;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.junit.After;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

import static org.junit.Assert.*;

/** CREATE_ROOM / ROOM_INFO over the real lobby, keeping the classic JOIN_ROOM wire intact. */
public class CreateRoomNetworkTest {
    private static final String CLIENT_BUILD = "TEST_ONLY";

    private final WireCodec codec = new WireCodec();
    private final DataFiles data = DataFiles.bundled();
    private final List<RawClient> clients = new ArrayList<>();
    private final List<WebSocketClientGateway> gateways = new ArrayList<>();
    private LobbyServer server;

    @After
    public void stop() throws Exception {
        for (WebSocketClientGateway gateway : gateways) {
            try { gateway.close(); } catch (Throwable ignored) {}
        }
        for (RawClient client : clients) client.close();
        if (server != null) server.shutdown();
    }

    // ------------------------------------------------------------------ lobby

    @Test
    public void createRoomGeneratesSixDigitNumberAndSetsCreatorAsHost() throws Exception {
        startDefault();
        RawClient a = hello(), b = hello();
        RoomInfo first = createRoom(a, GameMode.CLASSIC);
        RoomInfo second = createRoom(b, GameMode.REAL_WORLD);

        assertTrue("room number must be exactly six digits: " + first.roomId, first.roomId.matches("\\d{6}"));
        assertTrue("room number must be exactly six digits: " + second.roomId, second.roomId.matches("\\d{6}"));
        assertNotEquals("concurrent room numbers must be unique", first.roomId, second.roomId);
        assertEquals(GameMode.CLASSIC, first.mode);
        assertEquals(GameMode.REAL_WORLD, second.mode);
        assertEquals(a.playerId, first.hostPlayerId);
        assertEquals(b.playerId, second.hostPlayerId);
    }

    @Test
    public void joiningCreatedRoomReceivesItsModeAndHost() throws Exception {
        startDefault();
        RawClient host = hello();
        RoomInfo room = createRoom(host, GameMode.REAL_WORLD);

        RawClient joiner = hello();
        send(joiner, "JOIN_ROOM", "join", fields("roomId", room.roomId));
        WireCodec.Message ack = take(joiner, "ACK");
        assertEquals("JOIN_ROOM", WireCodec.string(ack.body, "action"));
        RoomInfo joined = codec.body(take(joiner, "ROOM_INFO"), RoomInfo.class);
        assertEquals(room.roomId, joined.roomId);
        assertEquals(GameMode.REAL_WORLD, joined.mode);
        assertEquals(host.playerId, joined.hostPlayerId);
        RoomState joinerState = codec.body(take(joiner, "ROOM_STATE"), RoomState.class);
        assertEquals(room.roomId, joinerState.roomId);
        assertEquals(2, joinerState.players.size());

        RoomState hostState = codec.body(take(host, "ROOM_STATE"), RoomState.class);
        assertEquals(2, hostState.players.size());
        assertEquals(room.roomId, hostState.roomId);
        assertTrue(host.incoming.isEmpty());
    }

    @Test
    public void classicJoinRoomWireIsUnchanged() throws Exception {
        startDefault();
        RawClient a = hello(), b = hello();
        send(a, "JOIN_ROOM", "join", fields("roomId", "TEST"));
        assertEquals("JOIN_ROOM", WireCodec.string(take(a, "ACK").body, "action"));
        RoomState created = codec.body(take(a, "ROOM_STATE"), RoomState.class);
        assertEquals("TEST", created.roomId);
        assertEquals(1, created.players.size());
        assertTrue("classic room creation must not emit ROOM_INFO", a.incoming.isEmpty());

        send(b, "JOIN_ROOM", "join", fields("roomId", "TEST"));
        assertEquals("JOIN_ROOM", WireCodec.string(take(b, "ACK").body, "action"));
        RoomState joined = codec.body(take(b, "ROOM_STATE"), RoomState.class);
        assertEquals(2, joined.players.size());
        assertTrue("classic JOIN_ROOM must not emit ROOM_INFO", b.incoming.isEmpty());

        RoomState broadcast = codec.body(take(a, "ROOM_STATE"), RoomState.class);
        assertEquals(2, broadcast.players.size());
        assertTrue(a.incoming.isEmpty());
    }

    @Test
    public void createRoomIsRejectedWhileAlreadyInARoom() throws Exception {
        startDefault();
        RawClient a = hello();
        send(a, "JOIN_ROOM", "join", fields("roomId", "TEST"));
        take(a, "ACK");
        take(a, "ROOM_STATE");

        send(a, "CREATE_ROOM", "create-now", fields("mode", "REAL_WORLD"));
        WireCodec.Message error = take(a, "ERROR");
        assertEquals("INVALID_PHASE", WireCodec.string(error.body, "code"));
        assertEquals("create-now", error.requestId);
        assertFalse(WireCodec.bool(error.body, "fatal"));
        assertTrue(a.isOpen());
    }

    @Test
    public void roomNumberCollisionIsRetried() throws Exception {
        Queue<Integer> numbers = new LinkedList<>(Arrays.asList(111111, 111111, 222222));
        startWithRoomNumbers(() -> numbers.isEmpty() ? 333333 : numbers.remove());
        RawClient a = hello(), b = hello();
        RoomInfo first = createRoom(a, GameMode.CLASSIC);
        RoomInfo second = createRoom(b, GameMode.REAL_WORLD);
        assertEquals("111111", first.roomId);
        assertEquals("222222", second.roomId);
        assertEquals(GameMode.REAL_WORLD, second.mode);
    }

    @Test
    public void createRoomWithUnknownModeIsRejectedAndConnectionRecovers() throws Exception {
        startDefault();
        RawClient a = hello();
        send(a, "CREATE_ROOM", "bad-mode", fields("mode", "FIELD"));
        WireCodec.Message error = take(a, "ERROR");
        assertEquals("BAD_MESSAGE", WireCodec.string(error.body, "code"));
        assertFalse(WireCodec.bool(error.body, "fatal"));
        assertTrue(a.isOpen());

        RoomInfo room = createRoom(a, GameMode.CLASSIC);
        assertTrue(room.roomId.matches("\\d{6}"));
    }

    @Test
    public void createRoomRespectsRoomLimit() throws Exception {
        startDefault();
        for (int i = 0; i < 8; i++) {
            createRoom(hello(), GameMode.CLASSIC);
        }
        RawClient ninth = hello();
        send(ninth, "CREATE_ROOM", "create-again", fields("mode", "CLASSIC"));
        WireCodec.Message error = take(ninth, "ERROR");
        assertEquals("SERVER_BUSY", WireCodec.string(error.body, "code"));
        assertTrue(WireCodec.bool(error.body, "fatal"));
        assertTrue(ninth.closed.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void productionGatewayCreatesModeRoomAndSecondGatewayJoins() throws Exception {
        startDefault();
        GatewayRecording hostListener = new GatewayRecording();
        WebSocketClientGateway host = new WebSocketClientGateway();
        gateways.add(host);
        host.createRoom(GameMode.REAL_WORLD); // chosen before connecting: replaces the automatic JOIN_ROOM
        host.connect(options("000000"), hostListener);

        SessionInfo hostSession = hostListener.awaitSession();
        RoomInfo room = hostListener.awaitInfo();
        assertTrue("generated room number: " + room.roomId, room.roomId.matches("\\d{6}"));
        assertEquals(GameMode.REAL_WORLD, room.mode);
        assertEquals(hostSession.playerId, room.hostPlayerId);
        RoomState hostRoom = hostListener.awaitRoom(r -> r.roomId.equals(room.roomId));
        assertEquals(1, hostRoom.players.size());

        GatewayRecording joinerListener = new GatewayRecording();
        WebSocketClientGateway joiner = new WebSocketClientGateway();
        gateways.add(joiner);
        joiner.connect(options(room.roomId), joinerListener);

        RoomInfo joined = joinerListener.awaitInfo();
        assertEquals(room.roomId, joined.roomId);
        assertEquals(GameMode.REAL_WORLD, joined.mode);
        assertEquals(hostSession.playerId, joined.hostPlayerId);
        RoomState joinerRoom = joinerListener.awaitRoom(r -> r.players.size() == 2);
        assertEquals(room.roomId, joinerRoom.roomId);
        hostListener.awaitRoom(r -> r.players.size() == 2);

        assertTrue("host gateway errors: " + hostListener.errorCodes(), hostListener.errors.isEmpty());
        assertTrue("joiner gateway errors: " + joinerListener.errorCodes(), joinerListener.errors.isEmpty());
    }

    // ---------------------------------------------------------------- helpers

    private ConnectionOptions options(String roomId) {
        return new ConnectionOptions("127.0.0.1", server.getPort(), roomId, "junit", data.mapHash, data.configHash);
    }

    private void startDefault() throws Exception {
        server = new LobbyServer(new InetSocketAddress("127.0.0.1", 0), data);
        server.start();
        server.awaitStart();
    }

    private void startWithRoomNumbers(IntSupplier roomNumbers) throws Exception {
        server = new LobbyServer(new InetSocketAddress("127.0.0.1", 0), data,
                () -> System.nanoTime() / 1_000_000, false, new V1EngineFactory(), roomNumbers);
        server.start();
        server.awaitStart();
    }

    /** Asserts ACK + ROOM_INFO + ROOM_STATE order and returns the created room descriptor. */
    private RoomInfo createRoom(RawClient client, GameMode mode) throws Exception {
        send(client, "CREATE_ROOM", "create-" + client.seq, fields("mode", mode.name()));
        WireCodec.Message ack = take(client, "ACK");
        assertEquals("CREATE_ROOM", WireCodec.string(ack.body, "action"));
        RoomInfo info = codec.body(take(client, "ROOM_INFO"), RoomInfo.class);
        RoomState state = codec.body(take(client, "ROOM_STATE"), RoomState.class);
        assertEquals(info.roomId, state.roomId);
        assertEquals(RoomPhase.LOBBY, state.phase);
        assertEquals(1, state.players.size());
        assertEquals(client.playerId, state.players.get(0).playerId);
        assertEquals(client.playerId, info.hostPlayerId);
        assertEquals(mode, info.mode);
        return info;
    }

    private RawClient hello() throws Exception {
        RawClient client = new RawClient(URI.create("ws://127.0.0.1:" + server.getPort() + "/game"));
        clients.add(client);
        assertTrue(client.connectBlocking(5, TimeUnit.SECONDS));
        send(client, "HELLO", "hello", fields("clientBuild", CLIENT_BUILD,
                "mapHash", data.mapHash, "configHash", data.configHash));
        WireCodec.Message welcome = take(client, "WELCOME");
        client.playerId = WireCodec.string(welcome.body, "playerId");
        return client;
    }

    private void send(RawClient client, String type, String requestId, Object body) {
        client.send(codec.encode(type, ++client.seq, requestId, null, body));
    }

    private WireCodec.Message receive(RawClient client) throws Exception {
        String text = client.incoming.poll(5, TimeUnit.SECONDS);
        assertNotNull("Expected a server response", text);
        return codec.decodeServer(text);
    }

    private WireCodec.Message take(RawClient client, String type) throws Exception {
        WireCodec.Message message = receive(client);
        assertEquals(type, message.type);
        return message;
    }

    private static Map<String, Object> fields(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }

    private static final class RawClient extends WebSocketClient {
        final BlockingQueue<String> incoming = new LinkedBlockingQueue<>();
        final CountDownLatch closed = new CountDownLatch(1);
        volatile String playerId;
        long seq;

        RawClient(URI uri) { super(uri); }
        @Override public void onOpen(ServerHandshake handshake) {}
        @Override public void onMessage(String text) { incoming.add(text); }
        @Override public void onClose(int code, String reason, boolean remote) { closed.countDown(); }
        @Override public void onError(Exception ex) {}
    }

    private static final class GatewayRecording implements GatewayListener {
        final BlockingQueue<RoomInfo> infos = new LinkedBlockingQueue<>();
        final BlockingQueue<RoomState> rooms = new LinkedBlockingQueue<>();
        final BlockingQueue<SessionInfo> sessions = new LinkedBlockingQueue<>();
        final List<GatewayError> errors = new CopyOnWriteArrayList<>();

        @Override public void onSession(SessionInfo session) { if (session != null) sessions.add(session); }
        @Override public void onControl(ControlStatus status) {}
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoomInfo(RoomInfo info) { infos.add(info); }
        @Override public void onRoom(RoomState state) { rooms.add(state); }
        @Override public void onView(PlayerView view) {}
        @Override public void onResult(MatchResult result) {}
        @Override public void onError(GatewayError error) { errors.add(error); }

        SessionInfo awaitSession() throws Exception {
            SessionInfo session = sessions.poll(5, TimeUnit.SECONDS);
            assertNotNull("Expected onSession", session);
            return session;
        }

        RoomInfo awaitInfo() throws Exception {
            RoomInfo info = infos.poll(5, TimeUnit.SECONDS);
            assertNotNull("Expected ROOM_INFO; errors=" + errorCodes(), info);
            return info;
        }

        RoomState awaitRoom(Predicate<RoomState> predicate) throws Exception {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < until) {
                RoomState state = rooms.poll(100, TimeUnit.MILLISECONDS);
                if (state != null && predicate.test(state)) return state;
            }
            fail("Expected ROOM_STATE; errors=" + errorCodes());
            return null;
        }

        List<String> errorCodes() {
            List<String> codes = new ArrayList<>();
            for (GatewayError error : errors) codes.add(error.code);
            return codes;
        }
    }
}
