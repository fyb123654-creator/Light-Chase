package com.lightchase.server;

import static org.junit.Assert.*;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.InputFrame;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.ConfirmFieldSetup;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldIntentFrame;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldMatchEngineFactory;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.FieldPreviewStage;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldSetupStage;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.MaterialOrigin;
import com.lightchase.contracts.field.ModeGatewayListener;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.data.DataFiles;
import com.lightchase.game.V1EngineFactory;
import com.lightchase.network.ModeWebSocketClientGateway;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class ModeNetworkIntegrationTest {
    private static final String DEMO_HASH =
            "390d54b45cd2e7de0c081494210b8b90a6649a26d90d0919a734edb28fdf5f1b";

    private DataFiles classicData;
    private FieldRules fieldRules;
    private FieldMapDraft sampleDraft;
    private LobbyServer server;

    private static final class TestListener implements ModeGatewayListener {
        volatile SessionInfo session;
        final BlockingQueue<ControlStatus> controls = new LinkedBlockingQueue<>();
        final BlockingQueue<ModeRoomState> rooms = new LinkedBlockingQueue<>();
        final BlockingQueue<FieldDrawPreview> previews = new LinkedBlockingQueue<>();
        final BlockingQueue<PlayerView> classicViews = new LinkedBlockingQueue<>();
        final BlockingQueue<FieldSnapshot> fieldViews = new LinkedBlockingQueue<>();
        final BlockingQueue<MatchResult> results = new LinkedBlockingQueue<>();
        final List<GatewayError> errors = new ArrayList<>();

        @Override public void onSession(SessionInfo session) { this.session = session; }
        @Override public void onControl(ControlStatus status) { controls.add(status); }
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoom(ModeRoomState room) { rooms.add(room); }
        @Override public void onFieldDrawPreview(FieldDrawPreview preview) { previews.add(preview); }
        @Override public void onClassicView(PlayerView view) { classicViews.add(view); }
        @Override public void onFieldView(FieldSnapshot snapshot) { fieldViews.add(snapshot); }
        @Override public void onResult(MatchResult result) { results.add(result); }
        @Override public void onError(GatewayError error) { errors.add(error); }
    }

    /** Fake FieldMatchEngine emitting valid role-isolated views and concluding with TIMEOUT at tick 4 (with 7200 elapsedTicks). */
    private static final class StubFieldEngine implements FieldMatchEngine {
        private final FieldMap map;
        private final FieldRules rules;
        private final long fieldRevision;
        private final MatchInit init;
        private long tick;
        private boolean ended;

        StubFieldEngine(FieldMap map, FieldRules rules, long fieldRevision, MatchInit init) {
            this.map = map;
            this.rules = rules;
            this.fieldRevision = fieldRevision;
            this.init = init;
        }

        @Override
        public FieldStepResult step(FieldStepInput input) {
            tick = input.tick();
            if (!input.departures().isEmpty()) {
                ended = true;
                String leaver = input.departures().get(0).playerId;
                Role winner = leaver.equals(init.policePlayerId) ? Role.THIEF : Role.POLICE;
                return new FieldStepResult(tick, false, false,
                        new MatchResult(init.matchId + ":result", init.matchId, winner,
                                ResultReason.QUIT, leaver,
                                (int) tick, 0, 0, tick));
            }
            if (tick >= 10L) {
                ended = true;
                return new FieldStepResult(tick, false, false,
                        new MatchResult(init.matchId + ":result", init.matchId, Role.POLICE,
                                ResultReason.TIMEOUT, null, rules.durationTicks(), 1, 2, rules.durationTicks()));
            }
            return new FieldStepResult(tick, false, tick == 2L, null);
        }

        @Override
        public FieldPlayerView viewFor(String playerId) {
            boolean police = playerId.equals(init.policePlayerId);
            return new FieldPlayerView(
                    init.matchId,
                    tick,
                    fieldRevision,
                    map.mapHash(),
                    police ? Role.POLICE : Role.THIEF,
                    Math.max(0, rules.durationTicks() - (int) tick),
                    0,
                    0,
                    false,
                    new FieldSelf(playerId, new PointM(police ? -2 : 2, 4), PoseStatus.VALID,
                            police ? 0.0 : null, police ? AimStatus.VALID : AimStatus.NOT_APPLICABLE),
                    police ? null : new PoliceBlip(new PointM(-2, 4)),
                    police ? new FieldBeam(0, rules.beamMarkTicks()) : null,
                    List.of(new MaterialOrigin("M1", false), new MaterialOrigin("M2", false), new MaterialOrigin("M3", false)),
                    police ? null : new FieldThief(null, Protection.NORMAL, 0, List.of(), List.of(),
                            new FieldInteraction(null, null, 0, rules.interactionTicks(), false, FieldBlock.NO_TARGET)));
        }

        @Override
        public MatchResult abort() {
            ended = true;
            return new MatchResult(init.matchId + ":result", init.matchId, null,
                    ResultReason.SERVER_ABORTED, null, (int) tick, 0, 0, tick);
        }
    }

    @Before
    public void setUp() throws Exception {
        classicData = DataFiles.bundled();
        fieldRules = new FieldRules(
                30, 7200, 300, 12.0, 0.5235987755982988, 45, 3, 45, 30,
                12.0, 1.5, 30, 1.5, 500, 250, 300, 100, 1200, 50000,
                24, 32, 12, 100, 300);
        sampleDraft = FieldTestFixtures.bundledSampleDraft();

        FieldMatchEngineFactory factory = (map, rules, rev, init, p, t) -> new StubFieldEngine(map, rules, rev, init);
        server = LobbyServer.dualMode(
                new InetSocketAddress("127.0.0.1", 0),
                classicData,
                fieldRules,
                new FieldTestFixtures.FakeFieldGeometryService(),
                factory);
        server.start();
        server.awaitStart();
    }

    @After
    public void tearDown() throws Exception {
        if (server != null) {
            server.shutdown();
        }
    }

    @Test
    public void runsClassicAndFieldEndToEndAcrossTwoRealGateways() throws Exception {
        ModeWebSocketClientGateway host = new ModeWebSocketClientGateway();
        ModeWebSocketClientGateway guest = new ModeWebSocketClientGateway();
        TestListener hostL = new TestListener();
        TestListener guestL = new TestListener();
        try {
            ConnectionOptions opts = new ConnectionOptions(
                    "127.0.0.1", server.getPort(), "M1", "test-3.0",
                    classicData.mapHash, classicData.configHash);
            host.connect(opts, hostL);
            guest.connect(opts, guestL);

            ModeRoomState hJoined = awaitRoom(hostL, r -> r.players().size() == 2);
            awaitRoom(guestL, r -> r.players().size() == 2);
            assertEquals(GameMode.CLASSIC, hJoined.mode());

            // 1. Run CLASSIC quick regression on v3 dual-mode server.
            host.selectRole(Role.POLICE);
            guest.selectRole(Role.THIEF);
            awaitRoom(hostL, r -> r.players().stream().allMatch(p -> p.role() != null));
            awaitRoom(guestL, r -> r.players().stream().allMatch(p -> p.role() != null));

            host.setReady(true);
            guest.setReady(true);
            awaitRoom(hostL, r -> r.phase() == RoomPhase.RUNNING);
            awaitRoom(guestL, r -> r.phase() == RoomPhase.RUNNING);

            assertNotNull(hostL.classicViews.poll(3, TimeUnit.SECONDS));
            assertNotNull(guestL.classicViews.poll(3, TimeUnit.SECONDS));
            host.submitClassicInput(new InputFrame(1, 0, false, false));

            guest.leaveRoom();
            MatchResult classicResult = hostL.results.poll(4, TimeUnit.SECONDS);
            assertNotNull(classicResult);
            assertEquals(Role.POLICE, classicResult.winner);
            assertEquals(ResultReason.QUIT, classicResult.reason);
        } finally {
            host.close();
            guest.close();
        }

        // 2. Full FIELD lifecycle in room F2 with real gateways and stub FieldMatchEngine.
        ModeWebSocketClientGateway police = new ModeWebSocketClientGateway();
        ModeWebSocketClientGateway thief = new ModeWebSocketClientGateway();
        TestListener policeL = new TestListener();
        TestListener thiefL = new TestListener();
        try {
            ConnectionOptions fieldOpts = new ConnectionOptions(
                    "127.0.0.1", server.getPort(), "F2", "test-3.0",
                    classicData.mapHash, classicData.configHash);
            police.connect(fieldOpts, policeL);
            awaitRoom(policeL, r -> r.players().size() == 1);

            thief.connect(fieldOpts, thiefL);
            awaitRoom(policeL, r -> r.players().size() == 2);
            awaitRoom(thiefL, r -> r.players().size() == 2);

            police.setMode(GameMode.FIELD);
            awaitControl(policeL, "SET_MODE");
            ModeRoomState fieldLobby = awaitRoom(policeL, r -> r.mode() == GameMode.FIELD);
            awaitRoom(thiefL, r -> r.mode() == GameMode.FIELD);

            police.submitMap(fieldLobby.fieldRevision(), sampleDraft);
            awaitControl(policeL, "SUBMIT_FIELD_MAP");
            ModeRoomState mapReady = awaitRoom(policeL, r -> r.fieldMap() != null);
            assertEquals(DEMO_HASH, mapReady.fieldMap().mapHash());
            awaitRoom(thiefL, r -> r.fieldMap() != null && DEMO_HASH.equals(r.fieldMap().mapHash()));

            police.selectRole(Role.POLICE);
            thief.selectRole(Role.THIEF);
            awaitRoom(policeL, r -> r.players().stream().allMatch(p -> p.role() != null));
            awaitRoom(thiefL, r -> r.players().stream().allMatch(p -> p.role() != null));

            // Keep poses fresh inside start zones until RUNNING.
            long now = System.nanoTime() / 1_000_000;
            police.submitFieldPose(new FieldPoseFrame(true, new PointM(-6, 4), now, 0.0, now));
            thief.submitFieldPose(new FieldPoseFrame(true, new PointM(6, 4), now, null, null));

            awaitRoom(policeL, r -> r.players().stream().allMatch(
                    p -> p.fieldReady() != null && p.fieldReady().inStartZone() && p.fieldReady().aimReady()));

            police.setReady(true);
            thief.setReady(true);

            ModeRoomState running = awaitRoom(policeL, r -> r.phase() == RoomPhase.RUNNING);
            awaitRoom(thiefL, r -> r.phase() == RoomPhase.RUNNING);
            assertNotNull(running.matchId());

            // Verify tick=0 FIELD_SNAPSHOT arrives reliably and preserves role isolation.
            FieldSnapshot p0 = policeL.fieldViews.poll(3, TimeUnit.SECONDS);
            FieldSnapshot t0 = thiefL.fieldViews.poll(3, TimeUnit.SECONDS);
            assertNotNull(p0);
            assertNotNull(t0);
            assertEquals(0L, p0.view().tick());
            assertEquals(0L, t0.view().tick());
            assertEquals(Role.POLICE, p0.view().role());
            assertNull(p0.view().thief());
            assertNull(p0.view().policeBlip());
            assertEquals(Role.THIEF, t0.view().role());
            assertNotNull(t0.view().policeBlip());

            // Send running intent + pose frames, observe ackIntentSeq, then release before match ends.
            long matchNow = System.nanoTime() / 1_000_000;
            police.submitFieldPose(new FieldPoseFrame(true, new PointM(-2, 4), matchNow, 0.25, matchNow));
            thief.submitFieldPose(new FieldPoseFrame(true, new PointM(2, 4), matchNow, null, null));
            thief.submitFieldIntent(new FieldIntentFrame(true, true));

            FieldSnapshot ackedSnap = awaitFieldView(thiefL, s -> s.ackIntentSeq() >= 1L);
            assertNotNull(ackedSnap);
            thief.submitFieldIntent(new FieldIntentFrame(false, false));

            // Stub engine finishes at tick 10 with 7200 ticks timeout (>5400 classic cap).
            MatchResult pRes = policeL.results.poll(5, TimeUnit.SECONDS);
            MatchResult tRes = thiefL.results.poll(5, TimeUnit.SECONDS);
            assertNotNull(pRes);
            assertNotNull(tRes);
            assertEquals(7200, pRes.elapsedTicks);
            assertEquals(7200L, pRes.finalTick);
            assertEquals(ResultReason.TIMEOUT, pRes.reason);

            // Both return to lobby -> returns to FIELD LOBBY with fieldMap cleared and fieldRevision incremented.
            awaitRoom(policeL, r -> r.phase() == RoomPhase.FINISHED);
            awaitRoom(thiefL, r -> r.phase() == RoomPhase.FINISHED);

            police.returnToLobby();
            thief.returnToLobby();
            ModeRoomState afterReturn = awaitRoom(policeL,
                    r -> r.phase() == RoomPhase.LOBBY && r.fieldMap() == null && r.fieldRevision() > mapReady.fieldRevision());
            assertEquals(GameMode.FIELD, afterReturn.mode());
            awaitRoom(thiefL, r -> r.phase() == RoomPhase.LOBBY && r.fieldMap() == null);
            assertTrue("Unexpected errors: " + policeL.errors + " / " + thiefL.errors,
                    policeL.errors.isEmpty() && thiefL.errors.isEmpty());
        } finally {
            police.close();
            thief.close();
        }
    }

    @Test
    public void twoClientsCompleteBoundaryAndWallSetupConfirmationsToReady() throws Exception {
        ModeWebSocketClientGateway c1 = new ModeWebSocketClientGateway();
        ModeWebSocketClientGateway c2 = new ModeWebSocketClientGateway();
        TestListener l1 = new TestListener();
        TestListener l2 = new TestListener();
        try {
            ConnectionOptions opts = new ConnectionOptions(
                    "127.0.0.1", server.getPort(), "F3", "test-3.0",
                    classicData.mapHash, classicData.configHash);
            c1.connect(opts, l1);
            awaitRoom(l1, r -> r.players().size() == 1);
            c2.connect(opts, l2);
            awaitRoom(l1, r -> r.players().size() == 2);
            awaitRoom(l2, r -> r.players().size() == 2);

            c1.setMode(GameMode.FIELD);
            awaitControl(l1, "SET_MODE");
            c1.selectRole(Role.POLICE);
            c2.selectRole(Role.THIEF);
            awaitRoom(l1, r -> r.mode() == GameMode.FIELD && r.players().stream().allMatch(p -> p.role() != null));
            awaitRoom(l2, r -> r.mode() == GameMode.FIELD && r.players().stream().allMatch(p -> p.role() != null));

            c1.setReady(true);
            c2.setReady(true);
            ModeRoomState start = awaitRoom(l1,
                    r -> r.mode() == GameMode.FIELD && r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            awaitRoom(l2, r -> r.mode() == GameMode.FIELD && r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            assertNotNull(start.setupDrawerId());

            boolean c1DrawsBoundary = start.setupDrawerId().equals(l1.session.playerId);
            ModeWebSocketClientGateway drawer = c1DrawsBoundary ? c1 : c2;
            ModeWebSocketClientGateway other = c1DrawsBoundary ? c2 : c1;
            TestListener drawerL = c1DrawsBoundary ? l1 : l2;
            TestListener otherL = c1DrawsBoundary ? l2 : l1;

            // Illegal early confirm by non-drawer fails cleanly without disconnecting.
            other.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.BOUNDARY));
            ControlStatus failedEarly = awaitControlStatus(otherL, "CONFIRM_FIELD_SETUP", ControlStatus.State.FAILED);
            assertNotNull(failedEarly);

            // Live boundary preview relayed to peer only.
            List<PointM> boundaryTrail = List.of(new PointM(0, 0), new PointM(4, 0), new PointM(4, 4));
            drawer.submitFieldDrawPreview(
                    new FieldDrawPreview(start.fieldRevision(), FieldPreviewStage.BOUNDARY, boundaryTrail));
            FieldDrawPreview receivedBoundary = otherL.previews.poll(3, TimeUnit.SECONDS);
            assertNotNull(receivedBoundary);
            assertEquals(FieldPreviewStage.BOUNDARY, receivedBoundary.stage());
            assertEquals(boundaryTrail, receivedBoundary.trail());
            assertNull(drawerL.previews.poll(80, TimeUnit.MILLISECONDS));

            // Boundary handshake: drawer -> BOUNDARY_CONFIRMING -> other -> WALL_DRAWING.
            drawer.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.BOUNDARY));
            awaitControl(drawerL, "CONFIRM_FIELD_SETUP");
            awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.BOUNDARY_CONFIRMING);

            other.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.BOUNDARY));
            awaitControl(otherL, "CONFIRM_FIELD_SETUP");
            ModeRoomState wallDrawing = awaitRoom(drawerL, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);
            assertTrue(wallDrawing.fieldRevision() > start.fieldRevision());
            awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);

            // Other player draws walls and sends live preview to boundary drawer.
            List<PointM> wallTrail = List.of(new PointM(1, 1), new PointM(1, 3));
            other.submitFieldDrawPreview(
                    new FieldDrawPreview(wallDrawing.fieldRevision(), FieldPreviewStage.WALL, wallTrail));
            FieldDrawPreview receivedWall = drawerL.previews.poll(3, TimeUnit.SECONDS);
            assertNotNull(receivedWall);
            assertEquals(FieldPreviewStage.WALL, receivedWall.stage());
            assertEquals(wallTrail, receivedWall.trail());

            // Wall drawer confirms -> WALL_CONFIRMING -> drawer restarts -> WALL_DRAWING + empty preview.
            other.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(otherL, "CONFIRM_FIELD_SETUP");
            awaitRoom(drawerL, r -> r.setupStage() == FieldSetupStage.WALL_CONFIRMING);

            drawer.restartFieldDraw();
            awaitControl(drawerL, "RESTART_FIELD_DRAW");
            awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);
            FieldDrawPreview clearedWall = otherL.previews.poll(3, TimeUnit.SECONDS);
            assertNotNull(clearedWall);
            assertEquals(FieldPreviewStage.WALL, clearedWall.stage());
            assertTrue(clearedWall.trail().isEmpty());

            // Complete wall handshake -> READY with incremented fieldRevision.
            other.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(otherL, "CONFIRM_FIELD_SETUP");
            awaitRoom(drawerL, r -> r.setupStage() == FieldSetupStage.WALL_CONFIRMING);

            drawer.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(drawerL, "CONFIRM_FIELD_SETUP");
            ModeRoomState ready = awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.READY);
            awaitRoom(drawerL, r -> r.setupStage() == FieldSetupStage.READY);
            assertTrue(ready.fieldRevision() > wallDrawing.fieldRevision());
        } finally {
            c1.close();
            c2.close();
        }
    }

    private static ModeRoomState awaitRoom(TestListener l, Predicate<ModeRoomState> predicate) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < until) {
            ModeRoomState state = l.rooms.poll(100, TimeUnit.MILLISECONDS);
            if (state != null && predicate.test(state)) return state;
        }
        fail("Expected ModeRoomState condition not met; errors=" + l.errors);
        return null;
    }

    private static FieldSnapshot awaitFieldView(TestListener l, Predicate<FieldSnapshot> predicate) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < until) {
            FieldSnapshot snap = l.fieldViews.poll(100, TimeUnit.MILLISECONDS);
            if (snap != null && predicate.test(snap)) return snap;
        }
        fail("Expected FieldSnapshot condition not met; errors=" + l.errors);
        return null;
    }

    private static void awaitControl(TestListener l, String action) throws Exception {
        awaitControlStatus(l, action, ControlStatus.State.SUCCEEDED);
    }

    private static ControlStatus awaitControlStatus(TestListener l, String action, ControlStatus.State expected)
            throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < until) {
            ControlStatus status = l.controls.poll(100, TimeUnit.MILLISECONDS);
            if (status != null && action.equals(status.action) && status.state == expected) {
                return status;
            }
        }
        fail("Expected " + expected + " ACK for " + action + "; errors=" + l.errors);
        return null;
    }
}
