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
import com.lightchase.contracts.v2.PlayerView;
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

    private static RoomState awaitRoom(TestGatewayListener l, Predicate<RoomState> predicate) throws Exception {
        return awaitRoom(l, predicate, 4);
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
