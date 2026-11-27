package com.lightchase.server;

import com.google.gson.JsonObject;
import com.lightchase.contracts.*;
import com.lightchase.contracts.v2.*;
import com.lightchase.data.V2DataFiles;
import com.lightchase.network.V2WireCodec;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class V2LobbyServerTest {

    private V2LobbyServer server;
    private V2DataFiles data;
    private int port;
    private final V2WireCodec codec = new V2WireCodec();

    @Before
    public void setUp() throws Exception {
        data = V2DataFiles.bundled();
        server = new V2LobbyServer(new InetSocketAddress("127.0.0.1", 0), data);
        server.start();
        server.awaitStart();
        port = server.getPort();
    }

    @After
    public void tearDown() throws Exception {
        if (server != null) {
            server.shutdown();
        }
    }

    @Test
    public void rejectsVersion1ClientWithVersionMismatch() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> response = new AtomicReference<>();

        WebSocketClient client = new WebSocketClient(URI.create("ws://127.0.0.1:" + port + "/game")) {
            @Override public void onOpen(ServerHandshake h) {
                // Send raw v=1 envelope
                JsonObject m = new JsonObject();
                m.addProperty("v", 1);
                m.addProperty("type", "HELLO");
                m.addProperty("seq", 1);
                m.add("requestId", com.google.gson.JsonNull.INSTANCE);
                m.add("matchId", com.google.gson.JsonNull.INSTANCE);
                JsonObject b = new JsonObject();
                b.addProperty("clientBuild", "test");
                b.addProperty("mapHash", data.mapHash);
                b.addProperty("configHash", data.configHash);
                m.add("body", b);
                send(m.toString());
            }
            @Override public void onMessage(String text) {
                response.set(text);
                latch.countDown();
            }
            @Override public void onClose(int code, String reason, boolean remote) { latch.countDown(); }
            @Override public void onError(Exception ex) { latch.countDown(); }
        };

        client.connect();
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        client.close();

        assertNotNull(response.get());
        assertTrue(response.get().contains("VERSION_MISMATCH"));
    }

    @Test
    public void rejectsMismatchedMapHash() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> response = new AtomicReference<>();

        WebSocketClient client = new WebSocketClient(URI.create("ws://127.0.0.1:" + port + "/game")) {
            @Override public void onOpen(ServerHandshake h) {
                Map<String, Object> body = new HashMap<>();
                body.put("clientBuild", "test");
                body.put("mapHash", "bad-map-hash");
                body.put("configHash", data.configHash);
                send(codec.encodeClient("HELLO", 1, "c:1", null, body));
            }
            @Override public void onMessage(String text) {
                response.set(text);
                latch.countDown();
            }
            @Override public void onClose(int code, String reason, boolean remote) { latch.countDown(); }
            @Override public void onError(Exception ex) { latch.countDown(); }
        };

        client.connect();
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        client.close();

        assertNotNull(response.get());
        assertTrue(response.get().contains("MAP_MISMATCH"));
    }

    @Test
    public void acceptsValidHandshakeAndReturnsProtocolVersion2() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> response = new AtomicReference<>();

        WebSocketClient client = new WebSocketClient(URI.create("ws://127.0.0.1:" + port + "/game")) {
            @Override public void onOpen(ServerHandshake h) {
                Map<String, Object> body = new HashMap<>();
                body.put("clientBuild", "test");
                body.put("mapHash", data.mapHash);
                body.put("configHash", data.configHash);
                send(codec.encodeClient("HELLO", 1, "c:1", null, body));
            }
            @Override public void onMessage(String text) {
                response.set(text);
                latch.countDown();
            }
            @Override public void onClose(int code, String reason, boolean remote) { latch.countDown(); }
            @Override public void onError(Exception ex) { latch.countDown(); }
        };

        client.connect();
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        client.close();

        assertNotNull(response.get());
        assertTrue(response.get().contains("WELCOME"));
        assertTrue(response.get().contains("\"protocolVersion\":2") || response.get().contains("\"protocolVersion\": 2"));
    }
}
