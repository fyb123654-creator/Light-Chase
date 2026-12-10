package com.lightchase.server;

import com.lightchase.contracts.*;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.data.DataFiles;
import com.lightchase.network.WebSocketClientGateway;
import com.lightchase.network.WireCodec;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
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
import static org.junit.Assert.*;

public class UnifiedProtocolTest {
    private final DataFiles data = DataFiles.bundled();
    private final WireCodec codec = new WireCodec();
    private final List<WebSocketClientGateway> clients = new ArrayList<>();
    private LobbyServer server;

    @Before public void start() throws Exception {
        server = ServerMain.createServer(new InetSocketAddress("127.0.0.1", 0));
        server.start();
        server.awaitStart();
    }

    @After public void stop() throws Exception {
        for (WebSocketClientGateway client : clients) client.close();
        if (server != null) server.shutdown();
    }

    @Test public void bothModesShareOnePortAndGuestsFollowTheRoomMode() throws Exception {
        Recorder classic = connect("CL01", GameMode.CLASSIC);
        RoomSnapshot classicRoom = classic.awaitRoom(room -> room.players().size() == 1);
        assertEquals(GameMode.CLASSIC, classicRoom.mode());
        assertEquals(data.mapHash, classicRoom.classicMapHash());
        assertEquals(data.configHash, classicRoom.classicConfigHash());
        assertNull(classicRoom.fieldRules());

        Recorder field = connect("FD01", GameMode.FIELD);
        RoomSnapshot fieldRoom = field.awaitRoom(room -> room.players().size() == 1);
        assertEquals(GameMode.FIELD, fieldRoom.mode());
        assertNotNull(fieldRoom.fieldRules());
        assertEquals(7200, fieldRoom.fieldRules().durationTicks());
        assertEquals(field.playerId, fieldRoom.hostPlayerId());

        Recorder fieldGuest = connect("FD01", GameMode.CLASSIC);
        assertEquals(GameMode.FIELD, fieldGuest.awaitRoom(room -> room.players().size() == 2).mode());
        Recorder classicGuest = connect("CL01", GameMode.FIELD);
        assertEquals(GameMode.CLASSIC, classicGuest.awaitRoom(room -> room.players().size() == 2).mode());

        assertTrue(classic.errors.isEmpty());
        assertTrue(field.errors.isEmpty());
        assertTrue(fieldGuest.errors.isEmpty());
        assertTrue(classicGuest.errors.isEmpty());
    }

    @Test public void bothOldVersionsAreRejectedWithTheSameCurrentEnvelope() throws Exception {
        expectVersionRejection(3, false);
        expectVersionRejection(4, false);
        expectVersionRejection(4, true);
    }

    private void expectVersionRejection(int oldVersion, boolean afterWelcome) throws Exception {
        BlockingQueue<WireCodec.Message> frames = new LinkedBlockingQueue<>();
        WebSocketClient peer = new WebSocketClient(URI.create("ws://127.0.0.1:" + server.getPort() + "/game")) {
            @Override public void onOpen(ServerHandshake handshake) {}
            @Override public void onMessage(String text) { frames.add(codec.decodeServer(text)); }
            @Override public void onClose(int code, String reason, boolean remote) {}
            @Override public void onError(Exception error) {}
        };
        try {
            assertTrue(peer.connectBlocking(5, TimeUnit.SECONDS));
            String hello = codec.encodeClient("HELLO", 1, "hello", null,
                    Map.of("clientBuild", "test", "mapHash", data.mapHash, "configHash", data.configHash));
            if (afterWelcome) {
                peer.send(hello);
                WireCodec.Message welcome = frames.poll(5, TimeUnit.SECONDS);
                assertNotNull(welcome);
                assertEquals("WELCOME", welcome.type);
            }
            String frame = afterWelcome
                    ? codec.encodeClient("JOIN_ROOM", 2, "join", null, Map.of("roomId", "TEST"))
                    : hello;
            peer.send(frame.replace("\"v\":" + Protocol.VERSION, "\"v\":" + oldVersion));
            WireCodec.Message error = frames.poll(5, TimeUnit.SECONDS);
            assertNotNull(error);
            assertEquals(Protocol.VERSION, error.v);
            assertEquals("ERROR", error.type);
            assertEquals("VERSION_MISMATCH", WireCodec.string(error.body, "code"));
            assertTrue(WireCodec.bool(error.body, "fatal"));
        } finally {
            peer.close();
        }
    }

    private Recorder connect(String roomId, GameMode requestedMode) {
        WebSocketClientGateway client = new WebSocketClientGateway();
        clients.add(client);
        Recorder recorder = new Recorder();
        client.connect(new ConnectionOptions("127.0.0.1", server.getPort(), roomId, "test",
                data.mapHash, data.configHash, requestedMode), recorder);
        return recorder;
    }

    private static final class Recorder implements GameGatewayListener {
        final BlockingQueue<RoomSnapshot> rooms = new LinkedBlockingQueue<>();
        final List<String> errors = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile String playerId;

        @Override public void onSession(SessionInfo session) {
            playerId = session == null ? null : session.playerId;
        }

        @Override public void onControl(ControlStatus status) {}
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoom(RoomSnapshot room) { rooms.add(room); }
        @Override public void onClassicView(PlayerView view) {}
        @Override public void onFieldView(FieldSnapshot snapshot) {}
        @Override public void onResult(MatchResult result) {}
        @Override public void onError(GatewayError error) { errors.add(error.code); }

        RoomSnapshot awaitRoom(Predicate<RoomSnapshot> expected) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            long remaining;
            while ((remaining = deadline - System.nanoTime()) > 0) {
                RoomSnapshot room = rooms.poll(remaining, TimeUnit.NANOSECONDS);
                if (room != null && expected.test(room)) return room;
            }
            throw new AssertionError("Missing room snapshot; gateway errors=" + errors);
        }
    }
}
