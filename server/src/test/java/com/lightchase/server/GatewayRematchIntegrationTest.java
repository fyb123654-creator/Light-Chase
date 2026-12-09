package com.lightchase.server;

import com.lightchase.contracts.*;
import com.lightchase.data.DataFiles;
import com.lightchase.network.WebSocketClientGateway;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * End-to-end integration test driving two production {@link WebSocketClientGateway} instances
 * against {@link LobbyServer}: verifies markProgress visibility/decay on both clients and full
 * rematch flow after both players call {@code returnToLobby()}.
 */
public class GatewayRematchIntegrationTest {

    private static final class ClientPeer implements GatewayListener {
        final WebSocketClientGateway gateway = new WebSocketClientGateway();
        final List<GatewayError> errors = new CopyOnWriteArrayList<>();
        volatile SessionInfo session;
        volatile RoomState room;
        volatile PlayerView view;
        volatile MatchResult result;

        @Override public void onSession(SessionInfo session) { if (session != null) this.session = session; }
        @Override public void onControl(ControlStatus status) {}
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoom(RoomState room) { this.room = room; }
        @Override public void onView(PlayerView view) { this.view = view; }
        @Override public void onResult(MatchResult result) { this.result = result; }
        @Override public void onAction(ActionStatus status) {}
        @Override public void onEvent(PublicEvent event) {}
        @Override public void onError(GatewayError error) { errors.add(error); }
    }

    private static void await(LobbyServer server, BooleanSupplier condition, ClientPeer a, ClientPeer b)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            server.checkTimeouts().get(3, TimeUnit.SECONDS);
            Thread.sleep(5);
        }
        assertTrue("Timed out; policeErrors=" + a.errors + ", thiefErrors=" + b.errors,
                condition.getAsBoolean());
    }

    private static void stepInputs(LobbyServer server, AtomicLong now, ClientPeer police,
                                   ClientPeer thief, InputFrame policeFrame) throws Exception {
        police.gateway.submitInput(policeFrame);
        thief.gateway.submitInput(InputFrame.ZERO);
        Thread.sleep(55);
        now.addAndGet(100);
        server.checkTimeouts().get(3, TimeUnit.SECONDS);
    }

    @Test public void twoGatewaysCompleteMatchWithMarkProgressDecayAndStartNextRoundAfterReturnToLobby()
            throws Exception {
        AtomicLong now = new AtomicLong(1000);
        DataFiles data = DataFiles.bundled();
        LobbyServer server = new LobbyServer(new InetSocketAddress("127.0.0.1", 0), data, now::get, false);
        server.start();
        server.awaitStart();

        ClientPeer police = new ClientPeer();
        ClientPeer thief = new ClientPeer();
        try {
            ConnectionOptions opts = new ConnectionOptions(
                    "127.0.0.1", server.getPort(), "RE1", "s0", data.mapHash, data.configHash);
            police.gateway.connect(opts, police);
            thief.gateway.connect(opts, thief);
            await(server, () -> police.room != null && thief.room != null && police.room.players.size() == 2,
                    police, thief);

            police.gateway.selectRole(Role.POLICE);
            thief.gateway.selectRole(Role.THIEF);
            await(server, () -> police.room.players.stream().allMatch(p -> p.role != null), police, thief);

            police.gateway.setReady(true);
            thief.gateway.setReady(true);
            await(server, () -> police.room.phase == RoomPhase.COUNTDOWN
                    && thief.room.phase == RoomPhase.COUNTDOWN, police, thief);

            now.addAndGet(3000);
            await(server, () -> police.room.phase == RoomPhase.RUNNING
                    && thief.room.phase == RoomPhase.RUNNING
                    && police.view != null && thief.view != null, police, thief);
            String firstMatchId = police.room.matchId;
            assertNotNull(firstMatchId);
            assertEquals(0.0, police.view.markProgress, 0.0);
            assertEquals(0.0, thief.view.markProgress, 0.0);

            // Move police east toward thief spawn while aiming west, then shine beam onto thief.
            for (int i = 0; i < 65 && police.view.self.x < 17.2; i++) {
                stepInputs(server, now, police, thief, new InputFrame(1, 0, Math.PI, false, false));
            }
            for (int i = 0; i < 4; i++) {
                stepInputs(server, now, police, thief, new InputFrame(0, 0, 0.0, false, false));
            }
            await(server, () -> police.view.markProgress > 0.0 && thief.view.markProgress > 0.0,
                    police, thief);
            double litProgress = police.view.markProgress;
            assertEquals(litProgress, thief.view.markProgress, 1e-9);

            // Turn beam away so thief leaves the beam: markProgress must decay gradually rather than reset to 0.
            stepInputs(server, now, police, thief, new InputFrame(0, 0, Math.PI, false, false));
            await(server, () -> police.view.markProgress < litProgress && thief.view.markProgress < litProgress,
                    police, thief);
            assertTrue("progress must decay gradually on both views",
                    police.view.markProgress > 0.0 && thief.view.markProgress > 0.0);

            // Aim back until police lands 3 marks and captures thief.
            for (int i = 0; i < 150 && (police.result == null || thief.result == null); i++) {
                stepInputs(server, now, police, thief, new InputFrame(0, 0, 0.0, false, false));
            }
            await(server, () -> police.result != null && thief.result != null
                    && police.room.phase == RoomPhase.FINISHED
                    && thief.room.phase == RoomPhase.FINISHED, police, thief);
            assertEquals(ResultReason.CAPTURED, police.result.reason);
            assertEquals(Role.POLICE, police.result.winner);

            // First player returns to lobby: stays FINISHED with returned=true while waiting for opponent.
            police.gateway.returnToLobby();
            await(server, () -> police.room.players.stream()
                    .anyMatch(p -> p.playerId.equals(police.session.playerId) && p.returned), police, thief);
            assertEquals(RoomPhase.FINISHED, police.room.phase);

            // Second player returns to lobby: room transitions to LOBBY keeping both roles and ready=false.
            thief.gateway.returnToLobby();
            await(server, () -> police.room.phase == RoomPhase.LOBBY
                    && thief.room.phase == RoomPhase.LOBBY, police, thief);
            for (RoomPlayer p : police.room.players) {
                assertNotNull(p.role);
                assertFalse(p.ready);
                assertFalse(p.returned);
            }

            // Both players immediately ready up for round 2 without re-picking roles.
            police.gateway.setReady(true);
            thief.gateway.setReady(true);
            await(server, () -> police.room.phase == RoomPhase.COUNTDOWN
                    && thief.room.phase == RoomPhase.COUNTDOWN, police, thief);

            now.addAndGet(3000);
            await(server, () -> police.room.phase == RoomPhase.RUNNING
                    && thief.room.phase == RoomPhase.RUNNING
                    && !firstMatchId.equals(police.room.matchId)
                    && !firstMatchId.equals(police.view.matchId), police, thief);
            assertNotEquals(firstMatchId, police.room.matchId);
            assertEquals(police.room.matchId, police.view.matchId);
            assertEquals(0, police.view.marks);
            assertEquals(0.0, police.view.markProgress, 0.0);
            assertTrue(police.errors.isEmpty());
            assertTrue(thief.errors.isEmpty());
        } finally {
            police.gateway.close();
            thief.gateway.close();
            server.shutdown();
        }
    }
}
