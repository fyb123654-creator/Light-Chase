package com.lightchase.server;

import com.lightchase.contracts.*;
import com.lightchase.data.DataFiles;
import com.lightchase.game.V1EngineFactory;
import com.lightchase.network.WebSocketClientGateway;
import com.lightchase.network.WireCodec;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.junit.*;
import static org.junit.Assert.*;

/** Full end-to-end v2 classic network verification over real WebSockets, LobbyServer, and V1EngineFactory. */
public class ClassicNetworkIntegrationTest {
    private final DataFiles data = DataFiles.bundledExtension();
    private final AtomicLong clock = new AtomicLong(1000);
    private LobbyServer server;
    private WebSocketClientGateway policeGw;
    private WebSocketClientGateway thiefGw;

    private static final class ClientState implements GatewayListener {
        final BlockingQueue<RoomState> rooms = new LinkedBlockingQueue<>();
        final BlockingQueue<ActionStatus> actions = new LinkedBlockingQueue<>();
        final BlockingQueue<PublicEvent> events = new LinkedBlockingQueue<>();
        final BlockingQueue<GatewayError> errors = new LinkedBlockingQueue<>();
        final BlockingQueue<ControlStatus> controls = new LinkedBlockingQueue<>();
        volatile RoomState latestRoom;
        volatile PlayerView latestView;
        volatile MatchResult latestResult;

        @Override public void onSession(SessionInfo session) {}
        @Override public void onControl(ControlStatus status) { controls.add(status); }
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoom(RoomState state) { latestRoom = state; rooms.add(state); }
        @Override public void onView(PlayerView view) { latestView = view; }
        @Override public void onResult(MatchResult result) { latestResult = result; }
        @Override public void onAction(ActionStatus status) { actions.add(status); }
        @Override public void onEvent(PublicEvent event) { events.add(event); }
        @Override public void onError(GatewayError error) { errors.add(error); }
    }

    @Before
    public void setUp() throws Exception {
        server = new LobbyServer(new InetSocketAddress("127.0.0.1", 0), data, clock::get, false, new V1EngineFactory());
        server.start();
        server.awaitStart();
    }

    @After
    public void tearDown() throws Exception {
        if (policeGw != null) policeGw.close();
        if (thiefGw != null) thiefGw.close();
        if (server != null) server.shutdown();
    }

    @Test
    public void aimSeparationItemUseAndPortalTransitPropagateAcrossBothClients() throws Exception {
        ClientState police = new ClientState();
        ClientState thief = new ClientState();
        policeGw = new WebSocketClientGateway();
        thiefGw = new WebSocketClientGateway();

        policeGw.connect(new ConnectionOptions("127.0.0.1", server.getPort(), "EXT1", "EXT_TEST",
                data.mapHash, data.configHash), police);
        thiefGw.connect(new ConnectionOptions("127.0.0.1", server.getPort(), "EXT1", "EXT_TEST",
                data.mapHash, data.configHash), thief);

        await(() -> police.latestRoom != null && thief.latestRoom != null && thief.latestRoom.players.size() == 2);
        policeGw.selectRole(Role.POLICE);
        thiefGw.selectRole(Role.THIEF);
        await(() -> hasRoles(police.latestRoom) && hasRoles(thief.latestRoom));

        policeGw.setReady(true);
        thiefGw.setReady(true);
        await(() -> police.latestRoom.phase == RoomPhase.COUNTDOWN);

        clock.addAndGet(3000);
        server.checkTimeouts().get(3, TimeUnit.SECONDS);
        await(() -> police.latestView != null && thief.latestView != null);
        String matchId = police.latestView.matchId;

        // 1. Police moves right and aims left (pi); thief sees police aimRad once visible or self stays null aim.
        policeGw.submitInput(new InputFrame(1.0, 0.0, Math.PI, false, false));
        await(() -> {
            stepTicksNoThrow(1);
            return police.latestView.self.x > 3.5
                    && police.latestView.self.aimRad != null
                    && Math.abs(police.latestView.self.aimRad - Math.PI) < 1e-6;
        });
        assertTrue(police.latestView.self.x > 3.5);
        assertEquals(Math.PI, police.latestView.self.aimRad, 1e-6);
        assertNull(thief.latestView.self.aimRad);
        assertNull(thief.latestView.self.beam);

        // Release police movement & aimRad=null -> last aimRad (pi) stays active in engine view.
        long aimBaseTick = police.latestView.tick;
        policeGw.submitInput(new InputFrame(0.0, 0.0, null, false, false));
        stepTicks(6);
        await(() -> police.latestView.tick >= aimBaseTick + 4);
        assertEquals(Math.PI, police.latestView.self.aimRad, 1e-6);

        // 2. Test USE_ITEM on empty slot: gateway emits PENDING then FAILED (EMPTY_SLOT) without touching onControl.
        police.controls.clear();
        thief.controls.clear();
        thiefGw.useItem(0, "I-T-SHIELD1");
        ActionStatus pending = thief.actions.poll(3, TimeUnit.SECONDS);
        assertNotNull(pending);
        assertEquals(ActionState.PENDING, pending.state);
        assertEquals(1, pending.actionId);

        stepTicks(2);
        ActionStatus emptyFail = thief.actions.poll(3, TimeUnit.SECONDS);
        assertNotNull(emptyFail);
        assertEquals(ActionState.FAILED, emptyFail.state);
        assertEquals("EMPTY_SLOT", emptyFail.code);
        assertNotNull(emptyFail.appliedTick);
        assertTrue(thief.controls.isEmpty());

        // 3. Move thief to I-T-SHIELD1 at (18.5, 7.5) from (20.5, 8.5): walk, pick up, use shield!
        moveThiefTo(thief, 18.5, 7.5);
        holdThiefUntil(() -> thief.latestView.inventory.get(0) != null);
        ItemInstance shield = thief.latestView.inventory.get(0);
        assertEquals("I-T-SHIELD1", shield.itemId);
        assertEquals(ItemType.SHIELD, shield.type);
        // Ground item disappeared on both police and thief snapshots.
        await(() -> police.latestView.groundItems.stream().noneMatch(g -> "I-T-SHIELD1".equals(g.itemId)));

        // Wrong expectedItemId fails with ITEM_INSTANCE_MISMATCH without consuming slot 0.
        thiefGw.useItem(0, "stale-item-id");
        assertEquals(ActionState.PENDING, thief.actions.poll(3, TimeUnit.SECONDS).state);
        stepTicks(2);
        ActionStatus mismatch = thief.actions.poll(3, TimeUnit.SECONDS);
        assertNotNull(mismatch);
        assertEquals(ActionState.FAILED, mismatch.state);
        assertEquals("ITEM_INSTANCE_MISMATCH", mismatch.code);
        assertNotNull(thief.latestView.inventory.get(0));

        // Use the picked-up shield through the real gateway and server!
        thiefGw.useItem(0, shield.itemId);
        assertEquals(ActionState.PENDING, thief.actions.poll(3, TimeUnit.SECONDS).state);
        stepTicks(2);
        ActionStatus shieldOk = thief.actions.poll(3, TimeUnit.SECONDS);
        assertNotNull(shieldOk);
        assertEquals(ActionState.SUCCEEDED, shieldOk.state);
        assertEquals("OK", shieldOk.code);
        await(() -> thief.latestView.thief.protection == Protection.INVISIBLE);
        assertNull(thief.latestView.inventory.get(0));

        // Wait for shield (90 ticks) to expire so thief can interact with card & portal.
        thiefGw.submitInput(new InputFrame(0, 0, null, false, false));
        stepTicks(data.rules.shieldTicks + 4);
        await(() -> thief.latestView.thief.protection == Protection.NORMAL);

        // 4. Walk thief to C1 at (20.5, 6.5), pick up C1, unlock P1 at (20.5, 5.5), release, enter P1!
        moveThiefTo(thief, 20.5, 6.5);
        holdThiefUntil(() -> thief.latestView.thief.card != null);
        assertEquals("C1", thief.latestView.thief.card.cardId);

        thiefGw.submitInput(new InputFrame(0, 0, null, false, false));
        stepTicks(2);
        moveThiefTo(thief, 20.5, 5.5);

        // Unlock P1 (portalUnlockTicks = 15)
        holdThiefUntil(() -> portalUnlocked(thief.latestView, "P1"));
        assertNull(thief.latestView.thief.card);
        await(() -> portalUnlocked(police.latestView, "P1"));
        assertTrue(thief.latestView.interaction.requiresRelease);

        // Release and re-press to enter P1 (portalEnterTicks = 15) -> PUBLIC_EVENT & TRANSIT!
        thiefGw.submitInput(new InputFrame(0, 0, null, false, false));
        stepTicks(3);
        holdThiefUntil(() -> thief.latestView.self.motion == Motion.TRANSIT);

        PublicEvent policeEv = police.events.poll(3, TimeUnit.SECONDS);
        PublicEvent thiefEv = thief.events.poll(3, TimeUnit.SECONDS);
        assertNotNull(policeEv);
        assertNotNull(thiefEv);
        assertEquals(PublicEventType.PORTAL_STARTED, policeEv.type);
        assertEquals("P1", policeEv.portalId);
        assertEquals(policeEv.eventId, thiefEv.eventId);
        assertEquals(matchId, policeEv.matchId);
        assertEquals(1, police.latestView.transits.size());
        assertEquals(1, thief.latestView.transits.size());
        assertNull(police.latestView.opponent);

        // Land at exit (5.5, 9.5) after transitTicks=30.
        stepTicks(data.rules.transitTicks + 2);
        await(() -> thief.latestView.self.motion == Motion.GROUND);
        assertEquals(5.5, thief.latestView.self.x, 0.2);
        assertEquals(9.5, thief.latestView.self.y, 0.2);
        assertTrue(thief.latestView.transits.isEmpty());
        assertTrue(police.latestView.transits.isEmpty());
        assertTrue(police.errors.isEmpty());
        assertTrue(thief.errors.isEmpty());
    }

    @Test
    public void rawWireUseItemRejectsStaleMatchInvalidPhaseAndCachesReplay() throws Exception {
        // Verify server-side USE_ITEM error paths directly over WebSocket.
        WireCodec codec = new WireCodec();
        BlockingQueue<WireCodec.Message> pMsgs = new LinkedBlockingQueue<>();
        BlockingQueue<WireCodec.Message> tMsgs = new LinkedBlockingQueue<>();
        WebSocketClient p = rawClient(pMsgs);
        WebSocketClient t = rawClient(tMsgs);
        try {
            assertTrue(p.connectBlocking(3, TimeUnit.SECONDS));
            assertTrue(t.connectBlocking(3, TimeUnit.SECONDS));
            long[] pSeq = {0};
            long[] tSeq = {0};
            p.send(codec.encode("HELLO", ++pSeq[0], "h1", null, Map.of(
                    "clientBuild", "RAW_TEST", "mapHash", data.mapHash, "configHash", data.configHash)));
            t.send(codec.encode("HELLO", ++tSeq[0], "h1", null, Map.of(
                    "clientBuild", "RAW_TEST", "mapHash", data.mapHash, "configHash", data.configHash)));
            take(pMsgs, "WELCOME");
            take(tMsgs, "WELCOME");
            p.send(codec.encode("JOIN_ROOM", ++pSeq[0], "j1", null, Map.of("roomId", "RAW1")));
            t.send(codec.encode("JOIN_ROOM", ++tSeq[0], "j1", null, Map.of("roomId", "RAW1")));
            take(pMsgs, "ACK");
            take(tMsgs, "ACK");
            p.send(codec.encode("SELECT_ROLE", ++pSeq[0], "r1", null, Map.of("role", "POLICE")));
            t.send(codec.encode("SELECT_ROLE", ++tSeq[0], "r1", null, Map.of("role", "THIEF")));
            take(pMsgs, "ACK");
            take(tMsgs, "ACK");

            // USE_ITEM in LOBBY -> INVALID_PHASE with matching a:1 requestId.
            t.send(codec.encode("USE_ITEM", ++tSeq[0], "a:1", "m-lobby",
                    Map.of("actionId", 1, "slot", 0, "expectedItemId", "S1")));
            WireCodec.Message phaseErr = take(tMsgs, "ERROR");
            assertEquals("a:1", phaseErr.requestId);
            assertEquals("INVALID_PHASE", WireCodec.string(phaseErr.body, "code"));

            p.send(codec.encode("SET_READY", ++pSeq[0], "rd1", null, Map.of("ready", true)));
            t.send(codec.encode("SET_READY", ++tSeq[0], "rd1", null, Map.of("ready", true)));
            take(pMsgs, "ACK");
            take(tMsgs, "ACK");
            clock.addAndGet(3000);
            server.checkTimeouts().get(3, TimeUnit.SECONDS);
            String matchId = take(tMsgs, "SNAPSHOT").matchId;
            take(pMsgs, "SNAPSHOT");

            // Stale match -> STALE_MATCH
            t.send(codec.encode("USE_ITEM", ++tSeq[0], "a:1", "wrong-match",
                    Map.of("actionId", 1, "slot", 0, "expectedItemId", "S1")));
            WireCodec.Message staleErr = take(tMsgs, "ERROR");
            assertEquals("a:1", staleErr.requestId);
            assertEquals("STALE_MATCH", WireCodec.string(staleErr.body, "code"));

            // Valid USE_ITEM -> ACTION_RESULT, then replay same actionId -> cached ACTION_RESULT, then mismatch -> ACTION_ID_REUSED.
            t.send(codec.encode("USE_ITEM", ++tSeq[0], "a:1", matchId,
                    Map.of("actionId", 1, "slot", 0, "expectedItemId", "S1")));
            stepTicks(1);
            WireCodec.Message res1 = take(tMsgs, "ACTION_RESULT");
            assertEquals("a:1", res1.requestId);
            assertEquals("EMPTY_SLOT", WireCodec.string(res1.body, "code"));

            t.send(codec.encode("USE_ITEM", ++tSeq[0], "a:1", matchId,
                    Map.of("actionId", 1, "slot", 0, "expectedItemId", "S1")));
            WireCodec.Message replay = take(tMsgs, "ACTION_RESULT");
            assertEquals(res1.body, replay.body);

            t.send(codec.encode("USE_ITEM", ++tSeq[0], "a:1", matchId,
                    Map.of("actionId", 1, "slot", 0, "expectedItemId", "S2")));
            WireCodec.Message reusedErr = take(tMsgs, "ERROR");
            assertEquals("a:1", reusedErr.requestId);
            assertEquals("ACTION_ID_REUSED", WireCodec.string(reusedErr.body, "code"));
        } finally {
            p.close();
            t.close();
        }
    }

    private WebSocketClient rawClient(BlockingQueue<WireCodec.Message> out) {
        WireCodec codec = new WireCodec();
        return new WebSocketClient(java.net.URI.create("ws://127.0.0.1:" + server.getPort() + "/game")) {
            @Override public void onOpen(ServerHandshake handshakedata) {}
            @Override public void onMessage(String message) { out.add(codec.decodeServer(message)); }
            @Override public void onClose(int code, String reason, boolean remote) {}
            @Override public void onError(Exception ex) {}
        };
    }

    private WireCodec.Message take(BlockingQueue<WireCodec.Message> q, String type) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < end) {
            WireCodec.Message m = q.poll(50, TimeUnit.MILLISECONDS);
            if (m != null && type.equals(m.type)) return m;
        }
        fail("Expected message type " + type);
        return null;
    }

    private void holdThiefUntil(BooleanSupplier cond) throws Exception {
        for (int i = 0; i < 40; i++) {
            if (cond.getAsBoolean()) return;
            thiefGw.submitInput(new InputFrame(0, 0, null, true, false));
            stepTicks(1);
        }
        assertTrue("Hold condition timed out", cond.getAsBoolean());
    }

    private void moveThiefTo(ClientState thief, double targetX, double targetY) throws Exception {
        for (int i = 0; i < 60; i++) {
            double dx = targetX - thief.latestView.self.x;
            double dy = targetY - thief.latestView.self.y;
            double dist = Math.hypot(dx, dy);
            if (dist <= 0.35) {
                thiefGw.submitInput(new InputFrame(0, 0, null, false, false));
                stepTicks(1);
                return;
            }
            double mx = Math.max(-1.0, Math.min(1.0, dx / Math.max(0.1, dist)));
            double my = Math.max(-1.0, Math.min(1.0, dy / Math.max(0.1, dist)));
            thiefGw.submitInput(new InputFrame(mx, my, null, false, false));
            stepTicks(1);
        }
        fail("Thief did not reach (" + targetX + ", " + targetY + "); at ("
                + thief.latestView.self.x + ", " + thief.latestView.self.y + ")");
    }

    private static boolean portalUnlocked(PlayerView view, String portalId) {
        for (PortalState p : view.portals) {
            if (portalId.equals(p.portalId)) return p.unlocked;
        }
        return false;
    }

    private static boolean hasRoles(RoomState room) {
        if (room == null || room.players.size() != 2) return false;
        return room.players.get(0).role != null && room.players.get(1).role != null;
    }

    private void stepTicks(int count) throws Exception {
        for (int i = 0; i < count; i++) {
            Thread.sleep(34);
            clock.addAndGet(34);
            server.checkTimeouts().get(3, TimeUnit.SECONDS);
        }
    }

    private void stepTicksNoThrow(int count) {
        try {
            stepTicks(count);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private void await(BooleanSupplier cond) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!cond.getAsBoolean() && System.nanoTime() < end) {
            Thread.sleep(5);
        }
        assertTrue("Condition timed out", cond.getAsBoolean());
    }
}
