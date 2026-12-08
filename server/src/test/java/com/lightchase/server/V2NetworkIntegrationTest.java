package com.lightchase.server;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.v2.ActionState;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.GatewayListener;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.Motion;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.PortalState;
import com.lightchase.contracts.v2.PublicEvent;
import com.lightchase.contracts.v2.PublicEventType;
import com.lightchase.data.V2DataFiles;
import com.lightchase.network.V2WebSocketClientGateway;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;

import static org.junit.Assert.*;

public class V2NetworkIntegrationTest {

    private V2LobbyServer server;
    private V2DataFiles data;
    private int port;

    private static final class TestGatewayListener implements GatewayListener {
        final BlockingQueue<RoomState> rooms = new LinkedBlockingQueue<>();
        final BlockingQueue<ControlStatus> controls = new LinkedBlockingQueue<>();
        final BlockingQueue<PlayerView> views = new LinkedBlockingQueue<>();
        final BlockingQueue<ActionStatus> actions = new LinkedBlockingQueue<>();
        final BlockingQueue<PublicEvent> events = new LinkedBlockingQueue<>();
        final BlockingQueue<MatchResult> results = new LinkedBlockingQueue<>();
        final List<GatewayError> errors = new CopyOnWriteArrayList<>();
        volatile SessionInfo session;

        @Override public void onSession(SessionInfo s) { session = s; }
        @Override public void onConnection(ConnectionStatus s) {}
        @Override public void onRoom(RoomState s) { if (s != null) rooms.add(s); }
        @Override public void onView(PlayerView s) { if (s != null) views.add(s); }
        @Override public void onResult(MatchResult s) { if (s != null) results.add(s); }
        @Override public void onError(GatewayError e) { if (e != null) errors.add(e); }
        @Override public void onAction(ActionStatus s) { if (s != null) actions.add(s); }
        @Override public void onEvent(PublicEvent e) { if (e != null) events.add(e); }
        @Override public void onControl(ControlStatus s) { if (s != null) controls.add(s); }
    }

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
    public void twoClientsCompleteFullV2LifecycleAndItemUsage() throws Exception {
        V2WebSocketClientGateway police = new V2WebSocketClientGateway();
        V2WebSocketClientGateway thief = new V2WebSocketClientGateway();

        TestGatewayListener policeListener = new TestGatewayListener();
        TestGatewayListener thiefListener = new TestGatewayListener();

        ConnectionOptions policeOptions = new ConnectionOptions("127.0.0.1", port, "ROOM1", "build1", data.mapHash, data.configHash);
        ConnectionOptions thiefOptions = new ConnectionOptions("127.0.0.1", port, "ROOM1", "build1", data.mapHash, data.configHash);

        try {
            police.connect(policeOptions, policeListener);
            awaitRoom(policeListener, r -> r.players.size() == 1);

            thief.connect(thiefOptions, thiefListener);
            awaitRoom(policeListener, r -> r.players.size() == 2);
            awaitRoom(thiefListener, r -> r.players.size() == 2);

            // Select roles
            police.selectRole(Role.POLICE);
            awaitControl(policeListener, "SELECT_ROLE");

            thief.selectRole(Role.THIEF);
            awaitControl(thiefListener, "SELECT_ROLE");

            // Both ready
            police.setReady(true);
            awaitControl(policeListener, "SET_READY");

            thief.setReady(true);
            awaitControl(thiefListener, "SET_READY");

            // Wait for countdown
            awaitRoom(policeListener, r -> r.phase == RoomPhase.COUNTDOWN);
            awaitRoom(thiefListener, r -> r.phase == RoomPhase.COUNTDOWN);

            // Wait for game to enter RUNNING phase (countdown takes 3s)
            RoomState pRunning = awaitRoom(policeListener, r -> r.phase == RoomPhase.RUNNING, 6);
            awaitRoom(thiefListener, r -> r.phase == RoomPhase.RUNNING, 6);
            assertNotNull(pRunning.matchId);

            // Wait for initial view (tick=0)
            PlayerView pv = policeListener.views.poll(5, TimeUnit.SECONDS);
            PlayerView tv = thiefListener.views.poll(5, TimeUnit.SECONDS);
            assertNotNull("Police view", pv);
            assertNotNull("Thief view", tv);

            // Verify role-based permissions and fields
            assertEquals(Role.POLICE, pv.role());
            assertNotNull(pv.self().aimRad());
            assertNotNull(pv.self().beam());
            assertNull(pv.thief()); // Police cannot see thief private state
            assertEquals(2, pv.inventory().size());
            assertEquals(2, pv.portals().size());

            assertEquals(Role.THIEF, tv.role());
            assertNotNull(tv.thief()); // Thief has thief private state
            assertNull(tv.self().aimRad());
            assertNull(tv.self().beam());

            // Continuous input: Police moves and aims independently
            police.submitInput(new InputFrame(1.0, 0.0, Math.PI, false, false));
            thief.submitInput(new InputFrame(0.0, 1.0, null, false, false));

            // Use item: Thief requests to use empty slot 0
            thief.useItem(0, "shield-1");

            // Thief should receive PENDING then FAILED with EMPTY_SLOT
            ActionStatus pending = thiefListener.actions.poll(3, TimeUnit.SECONDS);
            assertNotNull("Action PENDING received", pending);
            assertEquals(ActionState.PENDING, pending.state());

            ActionStatus result = thiefListener.actions.poll(3, TimeUnit.SECONDS);
            assertNotNull("Action result received", result);
            assertEquals(ActionState.FAILED, result.state());
            assertEquals("EMPTY_SLOT", result.code());

            // Finish match via leaveRoom
            police.leaveRoom();
            MatchResult pRes = policeListener.results.poll(5, TimeUnit.SECONDS);
            MatchResult tRes = thiefListener.results.poll(5, TimeUnit.SECONDS);
            assertNotNull(pRes);
            assertNotNull(tRes);

        } finally {
            police.close();
            thief.close();
        }
    }

    @Test
    public void thiefPicksUpCardUnlocksAndTransitsPortalEndToEnd() throws Exception {
        V2WebSocketClientGateway police = new V2WebSocketClientGateway();
        V2WebSocketClientGateway thief = new V2WebSocketClientGateway();

        TestGatewayListener policeListener = new TestGatewayListener();
        TestGatewayListener thiefListener = new TestGatewayListener();

        ConnectionOptions policeOptions = new ConnectionOptions("127.0.0.1", port, "ROOM2", "build1", data.mapHash, data.configHash);
        ConnectionOptions thiefOptions = new ConnectionOptions("127.0.0.1", port, "ROOM2", "build1", data.mapHash, data.configHash);

        try {
            police.connect(policeOptions, policeListener);
            awaitRoom(policeListener, r -> r.players.size() == 1);

            thief.connect(thiefOptions, thiefListener);
            awaitRoom(policeListener, r -> r.players.size() == 2);
            awaitRoom(thiefListener, r -> r.players.size() == 2);

            police.selectRole(Role.POLICE);
            awaitControl(policeListener, "SELECT_ROLE");
            thief.selectRole(Role.THIEF);
            awaitControl(thiefListener, "SELECT_ROLE");

            police.setReady(true);
            awaitControl(policeListener, "SET_READY");
            thief.setReady(true);
            awaitControl(thiefListener, "SET_READY");

            RoomState running = awaitRoom(thiefListener, r -> r.phase == RoomPhase.RUNNING, 8);
            String matchId = running.matchId;
            assertNotNull(matchId);

            // Wait for initial tick=0 view
            awaitView(thiefListener, v -> v.self() != null, 5);
            awaitView(policeListener, v -> v.self() != null, 5);

            // 1. Move thief south from (20.5, 8.5) toward card C1 at (20.5, 6.5)
            driveUntilView(thief, new InputFrame(0.0, -1.0, null, false, false),
                    thiefListener, v -> v.self().y() <= 6.8, 5);

            // 2. Stop and hold interact to pick up card C1
            PlayerView tvWithCard = driveUntilView(thief, new InputFrame(0.0, 0.0, null, true, false),
                    thiefListener, v -> v.thief() != null && v.thief().card() != null, 5);
            assertEquals("C1", tvWithCard.thief().card().cardId());
            assertEquals("P1", tvWithCard.thief().card().portalId());

            // Police should see C1 removed from public groundCards
            awaitView(policeListener,
                    v -> v.groundCards().stream().noneMatch(c -> "C1".equals(c.cardId())), 5);

            // 3. Release interact and move south toward P1 entry at (20.5, 5.5)
            driveUntilView(thief, new InputFrame(0.0, -1.0, null, false, false),
                    thiefListener, v -> v.self().y() <= 5.8, 5);

            // 4. Stop and hold interact to unlock portal P1
            PlayerView tvUnlocked = driveUntilView(thief, new InputFrame(0.0, 0.0, null, true, false),
                    thiefListener,
                    v -> v.portals().stream().anyMatch(p -> "P1".equals(p.portalId()) && p.unlocked() && p.revision() == 1),
                    5);
            assertNull(tvUnlocked.thief().card());

            awaitView(policeListener,
                    v -> v.portals().stream().anyMatch(p -> "P1".equals(p.portalId()) && p.unlocked() && p.revision() == 1),
                    5);

            // 5. Release and re-press interact to enter unlocked portal P1
            driveUntilView(thief, new InputFrame(0.0, 0.0, null, false, false),
                    thiefListener, v -> !v.interaction().requiresRelease(), 5);
            driveUntilView(thief, new InputFrame(0.0, 0.0, null, true, false),
                    thiefListener, v -> v.self().motion() == Motion.TRANSIT && !v.transits().isEmpty(), 5);

            // Both clients must receive PUBLIC_EVENT (PORTAL_STARTED) via onEvent
            PublicEvent thiefEvent = thiefListener.events.poll(5, TimeUnit.SECONDS);
            PublicEvent policeEvent = policeListener.events.poll(5, TimeUnit.SECONDS);
            assertNotNull("Thief received PUBLIC_EVENT", thiefEvent);
            assertNotNull("Police received PUBLIC_EVENT", policeEvent);
            assertEquals(PublicEventType.PORTAL_STARTED, thiefEvent.type());
            assertEquals(PublicEventType.PORTAL_STARTED, policeEvent.type());
            assertEquals("P1", thiefEvent.portalId());
            assertEquals("P1", policeEvent.portalId());
            assertEquals(matchId, thiefEvent.matchId());
            assertEquals(matchId, policeEvent.matchId());
            assertEquals(thiefEvent.transitId(), policeEvent.transitId());

            // Both clients observe active TransitView; thief is TRANSIT, police sees no opponent
            PlayerView tvTransit = awaitView(thiefListener,
                    v -> v.self().motion() == Motion.TRANSIT && !v.transits().isEmpty(), 5);
            assertEquals(thiefEvent.transitId(), tvTransit.transits().get(0).transitId());

            PlayerView pvTransit = awaitView(policeListener,
                    v -> !v.transits().isEmpty(), 5);
            assertEquals(thiefEvent.transitId(), pvTransit.transits().get(0).transitId());
            assertNull(pvTransit.opponent());

            // 6. Release interact and verify landing at P1 exit (5.5, 9.5)
            thief.submitInput(new InputFrame(0.0, 0.0, null, false, false));
            PlayerView tvLanded = awaitView(thiefListener,
                    v -> v.self().motion() == Motion.GROUND && v.transits().isEmpty()
                            && Math.hypot(v.self().x() - 5.5, v.self().y() - 9.5) < 0.2,
                    5);
            assertEquals(Motion.GROUND, tvLanded.self().motion());
        } finally {
            police.close();
            thief.close();
        }
    }

    private static RoomState awaitRoom(TestGatewayListener l, Predicate<RoomState> predicate) throws Exception {
        return awaitRoom(l, predicate, 8);
    }

    private static PlayerView awaitView(TestGatewayListener l, Predicate<PlayerView> predicate, int timeoutSeconds) throws Exception {
        return driveUntilView(null, null, l, predicate, timeoutSeconds);
    }

    private static PlayerView driveUntilView(V2WebSocketClientGateway driver, InputFrame frame,
                                             TestGatewayListener l, Predicate<PlayerView> predicate, int timeoutSeconds) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < until) {
            if (driver != null && frame != null) {
                driver.submitInput(frame);
            }
            PlayerView view = l.views.poll(50, TimeUnit.MILLISECONDS);
            if (view != null && predicate.test(view)) return view;
        }
        fail("Expected view condition not met; errors=" + l.errors);
        return null;
    }

    private static RoomState awaitRoom(TestGatewayListener l, Predicate<RoomState> predicate, int timeoutSeconds) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (System.nanoTime() < until) {
            RoomState state = l.rooms.poll(100, TimeUnit.MILLISECONDS);
            if (state != null && predicate.test(state)) return state;
        }
        fail("Expected room condition not met; errors=" + l.errors);
        return null;
    }

    private static void awaitControl(TestGatewayListener l, String action) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < until) {
            ControlStatus status = l.controls.poll(100, TimeUnit.MILLISECONDS);
            if (status != null && action.equals(status.action)) return;
        }
        fail("Expected " + action + " ACK; errors=" + l.errors);
    }
}
