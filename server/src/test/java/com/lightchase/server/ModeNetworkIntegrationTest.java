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
import com.lightchase.contracts.GameGatewayListener;
import com.lightchase.contracts.RoomMember;
import com.lightchase.contracts.RoomSnapshot;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.data.DataFiles;
import com.lightchase.game.V1EngineFactory;
import com.lightchase.network.WebSocketClientGateway;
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

    private static final class TestListener implements GameGatewayListener {
        volatile SessionInfo session;
        final BlockingQueue<ControlStatus> controls = new LinkedBlockingQueue<>();
        final BlockingQueue<RoomSnapshot> rooms = new LinkedBlockingQueue<>();
        final BlockingQueue<FieldDrawPreview> previews = new LinkedBlockingQueue<>();
        final BlockingQueue<PlayerView> classicViews = new LinkedBlockingQueue<>();
        final BlockingQueue<FieldSnapshot> fieldViews = new LinkedBlockingQueue<>();
        final BlockingQueue<MatchResult> results = new LinkedBlockingQueue<>();
        final List<GatewayError> errors = new ArrayList<>();
        final BlockingQueue<GatewayError> errorQueue = new LinkedBlockingQueue<>();

        @Override public void onSession(SessionInfo session) { this.session = session; }
        @Override public void onControl(ControlStatus status) { controls.add(status); }
        @Override public void onConnection(ConnectionStatus status) {}
        @Override public void onRoom(RoomSnapshot room) { rooms.add(room); }
        @Override public void onFieldDrawPreview(FieldDrawPreview preview) { previews.add(preview); }
        @Override public void onClassicView(PlayerView view) { classicViews.add(view); }
        @Override public void onFieldView(FieldSnapshot snapshot) { fieldViews.add(snapshot); }
        @Override public void onResult(MatchResult result) { results.add(result); }
        @Override public void onError(GatewayError error) { errors.add(error); errorQueue.add(error); }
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
    public void sharedSetupSynchronizesEditsAndConfirmsTheCurrentMapBeforeStarting() throws Exception {
        WebSocketClientGateway host = new WebSocketClientGateway();
        WebSocketClientGateway guest = new WebSocketClientGateway();
        TestListener hostL = new TestListener();
        TestListener guestL = new TestListener();
        try {
            RoomSnapshot setup = enterSharedSetup(host, guest, hostL, guestL);
            boolean hostDraws = setup.boundaryDrawerId().equals(hostL.session.playerId);
            WebSocketClientGateway drawer = hostDraws ? host : guest;
            WebSocketClientGateway wallEditor = hostDraws ? guest : host;
            TestListener drawerL = hostDraws ? hostL : guestL;
            TestListener wallEditorL = hostDraws ? guestL : hostL;
            long firstRevision = setup.fieldRevision();
            drawer.submitFieldDrawPreview(new FieldDrawPreview(
                    firstRevision, FieldPreviewStage.BOUNDARY, List.of(new PointM(1, 1))));
            drawer.confirmFieldSetup(firstRevision, true);
            assertControlError(drawerL, "CONFIRM_FIELD_SETUP", "NO_BOUNDARY");
            wallEditor.submitMap(firstRevision, sampleDraft);
            assertControlError(wallEditorL, "SUBMIT_FIELD_MAP", "NOT_BOUNDARY_DRAWER");
            FieldMapDraft invalid = new FieldMapDraft(
                    sampleDraft.schemaVersion(), "REJECT_ME", sampleDraft.boundary(), sampleDraft.walls(),
                    sampleDraft.starts(), sampleDraft.materials(), sampleDraft.exits());
            drawer.submitMap(firstRevision, invalid);
            assertControlError(drawerL, "SUBMIT_FIELD_MAP", "INVALID_FIELD_MAP");

            drawer.submitMap(firstRevision, sampleDraft);
            awaitControl(drawerL, "SUBMIT_FIELD_MAP");
            RoomSnapshot published = awaitMapRevision(hostL, guestL, firstRevision + 1);
            assertEquals(DEMO_HASH, published.fieldMap().mapHash());

            // Simulate the review pause so the sequence stays within the 10/s control budget.
            Thread.sleep(1050);
            host.confirmFieldSetup(published.fieldRevision(), true);
            awaitControl(hostL, "CONFIRM_FIELD_SETUP");
            awaitRoom(hostL, r -> Integer.valueOf(1).equals(r.confirmedCount()));
            awaitRoom(guestL, r -> Integer.valueOf(1).equals(r.confirmedCount()));
            host.confirmFieldSetup(published.fieldRevision(), false);
            awaitControl(hostL, "CONFIRM_FIELD_SETUP");
            awaitRoom(guestL, r -> Integer.valueOf(0).equals(r.confirmedCount()));
            host.confirmFieldSetup(published.fieldRevision(), true);
            awaitControl(hostL, "CONFIRM_FIELD_SETUP");

            FieldMapDraft withoutWalls = new FieldMapDraft(
                    sampleDraft.schemaVersion(), sampleDraft.referenceId(), sampleDraft.boundary(),
                    List.of(), sampleDraft.starts(), sampleDraft.materials(), sampleDraft.exits());
            guest.submitMap(published.fieldRevision(), withoutWalls);
            awaitControl(guestL, "SUBMIT_FIELD_MAP");
            RoomSnapshot edited = awaitMapRevision(hostL, guestL, published.fieldRevision() + 1);
            assertTrue(edited.fieldMap().map().walls().isEmpty());
            assertEquals(Integer.valueOf(0), edited.confirmedCount());
            host.confirmFieldSetup(published.fieldRevision(), true);
            assertControlError(hostL, "CONFIRM_FIELD_SETUP", "STALE_FIELD_MAP");
            host.submitMap(published.fieldRevision(), sampleDraft);
            assertControlError(hostL, "SUBMIT_FIELD_MAP", "STALE_FIELD_MAP");

            // The assigned drawer can clear and redraw while the room remains in setup.
            wallEditor.restartFieldDraw(edited.fieldRevision());
            assertControlError(wallEditorL, "RESTART_FIELD_DRAW", "INVALID_STAGE");
            drawer.restartFieldDraw(edited.fieldRevision());
            awaitControl(drawerL, "RESTART_FIELD_DRAW");
            RoomSnapshot cleared = awaitMapRevision(hostL, guestL, edited.fieldRevision() + 1);
            assertNull(cleared.fieldMap());
            assertEquals(setup.boundaryDrawerId(), cleared.boundaryDrawerId());
            drawer.submitMap(cleared.fieldRevision(), sampleDraft);
            awaitControl(drawerL, "SUBMIT_FIELD_MAP");
            RoomSnapshot latest = awaitMapRevision(hostL, guestL, cleared.fieldRevision() + 1);

            host.confirmFieldSetup(latest.fieldRevision(), true);
            awaitControl(hostL, "CONFIRM_FIELD_SETUP");
            guest.confirmFieldSetup(latest.fieldRevision(), true);
            awaitControl(guestL, "CONFIRM_FIELD_SETUP");
            RoomSnapshot confirmed = awaitRoom(hostL, r -> Integer.valueOf(2).equals(r.confirmedCount()));
            assertEquals(RoomPhase.LOBBY, confirmed.phase());
            awaitRoom(guestL, r -> Integer.valueOf(2).equals(r.confirmedCount()));

            RoomSnapshot countdown = awaitRoomWhilePosing(host, guest, hostL, guestL,
                    r -> r.phase() == RoomPhase.COUNTDOWN);
            assertEquals(Integer.valueOf(2), countdown.confirmedCount());
            RoomSnapshot running = awaitRoomWhilePosing(host, guest, hostL, guestL,
                    r -> r.phase() == RoomPhase.RUNNING);
            assertNotNull(running.matchId());
            assertEquals(latest.fieldRevision(), running.fieldRevision());
            assertTrue(hostL.previews.isEmpty() && guestL.previews.isEmpty());
        } finally {
            host.close();
            guest.close();
        }
    }

    @Test
    public void sharedSetupDiscardsMapAndAssignmentWhenTheBoundaryDrawerDisconnects() throws Exception {
        WebSocketClientGateway host = new WebSocketClientGateway();
        WebSocketClientGateway guest = new WebSocketClientGateway();
        TestListener hostL = new TestListener();
        TestListener guestL = new TestListener();
        try {
            RoomSnapshot setup = enterSharedSetup(host, guest, hostL, guestL);
            boolean hostDraws = setup.boundaryDrawerId().equals(hostL.session.playerId);
            WebSocketClientGateway drawer = hostDraws ? host : guest;
            WebSocketClientGateway remaining = hostDraws ? guest : host;
            TestListener drawerL = hostDraws ? hostL : guestL;
            TestListener remainingL = hostDraws ? guestL : hostL;
            drawer.submitMap(setup.fieldRevision(), sampleDraft);
            awaitControl(drawerL, "SUBMIT_FIELD_MAP");
            RoomSnapshot published = awaitMapRevision(hostL, guestL, setup.fieldRevision() + 1);
            remaining.confirmFieldSetup(published.fieldRevision(), true);
            awaitControl(remainingL, "CONFIRM_FIELD_SETUP");
            awaitRoom(remainingL, r -> Integer.valueOf(1).equals(r.confirmedCount()));
            drawer.close();
            RoomSnapshot reset = awaitRoom(remainingL, r -> r.players().size() == 1);
            assertEquals(published.fieldRevision() + 1, reset.fieldRevision());
            assertNull(reset.boundaryDrawerId());
            assertNull(reset.fieldMap());
            assertEquals(Integer.valueOf(0), reset.confirmedCount());
            assertFalse(reset.players().get(0).ready());
        } finally {
            host.close();
            guest.close();
        }
    }

    private RoomSnapshot enterSharedSetup(WebSocketClientGateway host, WebSocketClientGateway guest,
            TestListener hostL, TestListener guestL) throws Exception {
        ConnectionOptions options = new ConnectionOptions("127.0.0.1", server.getPort(), "SHARED",
                "test-shared", classicData.mapHash, classicData.configHash);
        host.connect(options, hostL);
        awaitRoom(hostL, r -> r.players().size() == 1);
        guest.connect(options, guestL);
        awaitRoom(hostL, r -> r.players().size() == 2);
        awaitRoom(guestL, r -> r.players().size() == 2);
        host.enableSharedFieldSetup();
        awaitControl(hostL, "SET_MODE");
        awaitRoom(hostL, RoomSnapshot::sharedFieldSetup);
        awaitRoom(guestL, RoomSnapshot::sharedFieldSetup);
        host.selectRole(Role.POLICE);
        awaitControl(hostL, "SELECT_ROLE");
        guest.selectRole(Role.THIEF);
        awaitControl(guestL, "SELECT_ROLE");
        host.setReady(true);
        guest.setReady(true);
        RoomSnapshot setup = awaitRoom(hostL, r -> r.boundaryDrawerId() != null);
        RoomSnapshot peerSetup = awaitRoom(guestL, r -> r.boundaryDrawerId() != null);
        assertEquals(setup.boundaryDrawerId(), peerSetup.boundaryDrawerId());
        assertEquals(Integer.valueOf(0), setup.confirmedCount());
        return setup;
    }

    private static RoomSnapshot awaitMapRevision(TestListener hostL, TestListener guestL, long revision)
            throws Exception {
        RoomSnapshot host = awaitRoom(hostL, r -> r.fieldRevision() == revision);
        RoomSnapshot guest = awaitRoom(guestL, r -> r.fieldRevision() == revision);
        assertEquals(host.fieldMap(), guest.fieldMap());
        assertEquals(host.confirmedCount(), guest.confirmedCount());
        return host;
    }

    private static void assertControlError(TestListener listener, String action, String error) throws Exception {
        assertEquals(error, awaitControlStatus(listener, action, ControlStatus.State.FAILED).errorCode);
    }

    @Test
    public void runsClassicAndFieldEndToEndAcrossTwoRealGateways() throws Exception {
        WebSocketClientGateway host = new WebSocketClientGateway();
        WebSocketClientGateway guest = new WebSocketClientGateway();
        TestListener hostL = new TestListener();
        TestListener guestL = new TestListener();
        try {
            ConnectionOptions opts = new ConnectionOptions(
                    "127.0.0.1", server.getPort(), "M1", "test-3.0",
                    classicData.mapHash, classicData.configHash);
            host.connect(opts, hostL);
            guest.connect(opts, guestL);

            RoomSnapshot hJoined = awaitRoom(hostL, r -> r.players().size() == 2);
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
            host.submitInput(new InputFrame(1, 0, false, false));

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
        WebSocketClientGateway police = new WebSocketClientGateway();
        WebSocketClientGateway thief = new WebSocketClientGateway();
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
            RoomSnapshot fieldLobby = awaitRoom(policeL, r -> r.mode() == GameMode.FIELD);
            awaitRoom(thiefL, r -> r.mode() == GameMode.FIELD);

            police.submitMap(fieldLobby.fieldRevision(), sampleDraft);
            awaitControl(policeL, "SUBMIT_FIELD_MAP");
            RoomSnapshot mapReady = awaitRoom(policeL, r -> r.fieldMap() != null);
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

            RoomSnapshot running = awaitRoom(policeL, r -> r.phase() == RoomPhase.RUNNING);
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
            RoomSnapshot afterReturn = awaitRoom(policeL,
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
    public void drawerCanSwitchToolsAndWithdrawBeforePeerConfirms() throws Exception {
        WebSocketClientGateway host = new WebSocketClientGateway();
        WebSocketClientGateway peer = new WebSocketClientGateway();
        TestListener a = new TestListener();
        TestListener b = new TestListener();
        try {
            ConnectionOptions opts = new ConnectionOptions("127.0.0.1", server.getPort(), "F3", "test-3.0",
                    classicData.mapHash, classicData.configHash);
            host.connect(opts, a);
            awaitRoom(a, r -> r.players().size() == 1);
            peer.connect(opts, b);
            awaitRoom(a, r -> r.players().size() == 2);
            awaitRoom(b, r -> r.players().size() == 2);
            host.setMode(GameMode.FIELD);
            awaitRoom(a, r -> r.mode() == GameMode.FIELD);
            awaitRoom(b, r -> r.mode() == GameMode.FIELD);
            host.selectRole(Role.POLICE);
            peer.selectRole(Role.THIEF);
            awaitRoom(a, r -> r.players().stream().allMatch(p -> p.role() != null));
            host.setReady(true);
            peer.setReady(true);
            RoomSnapshot start = awaitRoom(a, r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            peer.editFieldStage(start.fieldRevision(), FieldPreviewStage.WALL);
            assertControlError(b, "RESTART_FIELD_DRAW", "INVALID_STAGE");
            host.editFieldStage(start.fieldRevision(), FieldPreviewStage.WALL);
            awaitControl(a, "RESTART_FIELD_DRAW");
            RoomSnapshot walls = awaitRoom(b, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);
            host.editFieldStage(start.fieldRevision(), FieldPreviewStage.BOUNDARY);
            assertControlError(a, "RESTART_FIELD_DRAW", "STALE_FIELD_MAP");
            host.editFieldStage(walls.fieldRevision(), FieldPreviewStage.BOUNDARY);
            awaitControl(a, "RESTART_FIELD_DRAW");
            RoomSnapshot back = awaitRoom(b, r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING
                    && r.fieldRevision() > walls.fieldRevision());
            // Start the vote/withdraw cycle in a fresh 10-controls-per-second server window.
            Thread.sleep(1050);
            host.editFieldStage(back.fieldRevision(), FieldPreviewStage.WALL);
            awaitControl(a, "RESTART_FIELD_DRAW");
            awaitRoom(b, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);
            host.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(a, "CONFIRM_FIELD_SETUP");
            RoomSnapshot waiting = awaitRoom(b, r -> r.setupStage() == FieldSetupStage.WALL_CONFIRMING);
            host.editFieldStage(waiting.fieldRevision(), FieldPreviewStage.WALL);
            awaitControl(a, "RESTART_FIELD_DRAW");
            awaitRoom(b, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);
            peer.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            assertControlError(b, "CONFIRM_FIELD_SETUP", "INVALID_STAGE");
            host.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(a, "CONFIRM_FIELD_SETUP");
            awaitRoom(b, r -> r.setupStage() == FieldSetupStage.WALL_CONFIRMING);
            peer.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitRoom(b, r -> r.setupStage() == FieldSetupStage.READY);
        } finally {
            host.close();
            peer.close();
        }
    }

    @Test
    public void twoClientsCompleteBoundaryAndWallSetupConfirmationsToReady() throws Exception {
        WebSocketClientGateway c1 = new WebSocketClientGateway();
        WebSocketClientGateway c2 = new WebSocketClientGateway();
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
            RoomSnapshot fieldLobby = awaitRoom(l1, r -> r.mode() == GameMode.FIELD);
            awaitRoom(l2, r -> r.mode() == GameMode.FIELD);
            // Choosing the mode does not start a drawing pass: the players have not agreed yet.
            assertEquals(FieldSetupStage.NONE, fieldLobby.setupStage());
            assertNull(fieldLobby.setupDrawerId());

            c1.selectRole(Role.POLICE);
            c2.selectRole(Role.THIEF);
            awaitRoom(l1, r -> r.players().stream().allMatch(p -> p.role() != null));
            awaitRoom(l2, r -> r.players().stream().allMatch(p -> p.role() != null));

            c1.setReady(true);
            c2.setReady(true);
            RoomSnapshot start = awaitRoom(l1,
                    r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            awaitRoom(l2, r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            assertNotNull(start.setupDrawerId());
            assertEquals("the host walks the floor, because only the host may publish it",
                    l1.session.playerId, start.setupDrawerId());

            boolean c1DrawsBoundary = start.setupDrawerId().equals(l1.session.playerId);
            WebSocketClientGateway drawer = c1DrawsBoundary ? c1 : c2;
            WebSocketClientGateway other = c1DrawsBoundary ? c2 : c1;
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
            assertEquals(receivedBoundary, otherL.previews.poll(3, TimeUnit.SECONDS));

            other.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.BOUNDARY));
            awaitControl(otherL, "CONFIRM_FIELD_SETUP");
            RoomSnapshot wallDrawing = awaitRoom(drawerL, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);
            assertTrue(wallDrawing.fieldRevision() > start.fieldRevision());
            awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);

            // The drawer walks the walls and sends a live preview to the confirming peer.
            List<PointM> wallTrail = List.of(new PointM(1, 1), new PointM(1, 3));
            drawer.submitFieldDrawPreview(
                    new FieldDrawPreview(wallDrawing.fieldRevision(), FieldPreviewStage.WALL, wallTrail));
            FieldDrawPreview receivedWall = otherL.previews.poll(3, TimeUnit.SECONDS);
            assertNotNull(receivedWall);
            assertEquals(FieldPreviewStage.WALL, receivedWall.stage());
            assertEquals(wallTrail, receivedWall.trail());

            // Only the drawer may end the wall pass.
            other.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            assertNotNull(awaitControlStatus(otherL, "CONFIRM_FIELD_SETUP", ControlStatus.State.FAILED));

            drawer.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(drawerL, "CONFIRM_FIELD_SETUP");
            awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.WALL_CONFIRMING);
            assertEquals(receivedWall, otherL.previews.poll(3, TimeUnit.SECONDS));

            // The peer can throw the confirmed walls away and redraw them.
            other.restartFieldDraw();
            awaitControl(otherL, "RESTART_FIELD_DRAW");
            awaitRoom(drawerL, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);
            FieldDrawPreview clearedWall = drawerL.previews.poll(3, TimeUnit.SECONDS);
            assertNotNull(clearedWall);
            assertEquals(FieldPreviewStage.WALL, clearedWall.stage());
            assertTrue(clearedWall.trail().isEmpty());

            // Complete the wall handshake -> READY with incremented fieldRevision and no map yet.
            drawer.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(drawerL, "CONFIRM_FIELD_SETUP");
            awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.WALL_CONFIRMING);

            other.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(otherL, "CONFIRM_FIELD_SETUP");
            RoomSnapshot ready = awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.READY);
            awaitRoom(drawerL, r -> r.setupStage() == FieldSetupStage.READY);
            assertTrue(ready.fieldRevision() > wallDrawing.fieldRevision());
            assertNull("the floor is published by the drawer, not by the confirmation handshake",
                    ready.fieldMap());

            // No map was published, so the room must not be able to start, but it can redraw.
            drawer.restartFieldDraw();
            awaitControl(drawerL, "RESTART_FIELD_DRAW");
            awaitRoom(otherL, r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
        } finally {
            c1.close();
            c2.close();
        }
    }

    /**
     * The whole field round on one room: roles, first READY, both drawing passes, the published
     * floor, the second READY, the countdown, the round itself and the result everybody can leave.
     *
     * <p>This is the chain the field mode had never actually walked end to end; each earlier test
     * stopped at the boundary of the next segment.
     */
    @Test
    public void twoClientsRunAWholeFieldRoundFromSetupToResult() throws Exception {
        WebSocketClientGateway police = new WebSocketClientGateway();
        WebSocketClientGateway thief = new WebSocketClientGateway();
        TestListener policeL = new TestListener();
        TestListener thiefL = new TestListener();
        try {
            ConnectionOptions opts = new ConnectionOptions(
                    "127.0.0.1", server.getPort(), "F5", "test-3.0",
                    classicData.mapHash, classicData.configHash);
            police.connect(opts, policeL);
            awaitRoom(policeL, r -> r.players().size() == 1);
            thief.connect(opts, thiefL);
            awaitRoom(policeL, r -> r.players().size() == 2);
            awaitRoom(thiefL, r -> r.players().size() == 2);

            police.setMode(GameMode.FIELD);
            awaitControl(policeL, "SET_MODE");
            awaitRoom(policeL, r -> r.mode() == GameMode.FIELD);
            awaitRoom(thiefL, r -> r.mode() == GameMode.FIELD);

            // 1. Roles, then the first READY agreement, which opens the boundary pass.
            police.selectRole(Role.POLICE);
            thief.selectRole(Role.THIEF);
            awaitRoom(policeL, r -> r.players().stream().allMatch(p -> p.role() != null));
            awaitRoom(thiefL, r -> r.players().stream().allMatch(p -> p.role() != null));
            police.setReady(true);
            thief.setReady(true);
            RoomSnapshot boundary = awaitRoom(policeL,
                    r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            awaitRoom(thiefL, r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            assertEquals(policeL.session.playerId, boundary.setupDrawerId());

            // 2. Drawer confirms the boundary, the peer accepts it.
            police.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.BOUNDARY));
            awaitControl(policeL, "CONFIRM_FIELD_SETUP");
            awaitRoom(thiefL, r -> r.setupStage() == FieldSetupStage.BOUNDARY_CONFIRMING);
            thief.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.BOUNDARY));
            awaitControl(thiefL, "CONFIRM_FIELD_SETUP");
            awaitRoom(policeL, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);
            awaitRoom(thiefL, r -> r.setupStage() == FieldSetupStage.WALL_DRAWING);

            // 3. Same handshake for the walls.
            police.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(policeL, "CONFIRM_FIELD_SETUP");
            awaitRoom(thiefL, r -> r.setupStage() == FieldSetupStage.WALL_CONFIRMING);
            thief.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.WALL));
            awaitControl(thiefL, "CONFIRM_FIELD_SETUP");
            RoomSnapshot accepted = awaitRoom(policeL, r -> r.setupStage() == FieldSetupStage.READY);
            awaitRoom(thiefL, r -> r.setupStage() == FieldSetupStage.READY);
            assertNull(accepted.fieldMap());

            // 4. The drawer publishes the assembled floor; both sides receive the same canonical map.
            police.submitMap(accepted.fieldRevision(), sampleDraft);
            awaitControl(policeL, "SUBMIT_FIELD_MAP");
            RoomSnapshot mapped = awaitRoom(policeL,
                    r -> r.fieldMap() != null && r.phase() == RoomPhase.LOBBY);
            awaitRoom(thiefL, r -> r.fieldMap() != null && DEMO_HASH.equals(r.fieldMap().mapHash()));
            assertEquals(DEMO_HASH, mapped.fieldMap().mapHash());
            assertEquals(2, mapped.fieldMap().geometry().wallBands().size());

            // 5. Second READY: the server only starts once both poses are fresh inside their zones.
            RoomSnapshot posing = awaitRoomWhilePosing(police, thief, policeL, thiefL,
                    r -> r.players().stream().allMatch(
                            p -> p.fieldReady() != null && p.fieldReady().inStartZone()));
            assertEquals(FieldSetupStage.READY, posing.setupStage());
            police.setReady(true);
            thief.setReady(true);

            RoomSnapshot running = awaitRoomWhilePosing(police, thief, policeL, thiefL,
                    r -> r.phase() == RoomPhase.RUNNING);
            assertNotNull(running.matchId());

            // 6. Both players are told the round exists before any result: tick 0 arrives reliably.
            assertNotNull(policeL.fieldViews.poll(3, TimeUnit.SECONDS));
            assertNotNull(thiefL.fieldViews.poll(3, TimeUnit.SECONDS));

            // 7. The stub engine ends the round at tick 10; both sides see the same result.
            MatchResult policeResult = policeL.results.poll(5, TimeUnit.SECONDS);
            MatchResult thiefResult = thiefL.results.poll(5, TimeUnit.SECONDS);
            assertNotNull(policeResult);
            assertNotNull(thiefResult);
            assertEquals(policeResult.resultId, thiefResult.resultId);
            assertEquals(ResultReason.TIMEOUT, policeResult.reason);
            awaitRoom(policeL, r -> r.phase() == RoomPhase.FINISHED);
            awaitRoom(thiefL, r -> r.phase() == RoomPhase.FINISHED);

            // 8. Leaving the result returns the room to a plain FIELD lobby: no floor, ready to
            //    walk the next one from a clean slate.
            police.returnToLobby();
            thief.returnToLobby();
            RoomSnapshot lobby = awaitRoom(policeL,
                    r -> r.phase() == RoomPhase.LOBBY && r.fieldMap() == null);
            awaitRoom(thiefL, r -> r.phase() == RoomPhase.LOBBY && r.fieldMap() == null);
            assertEquals(GameMode.FIELD, lobby.mode());
            assertEquals(FieldSetupStage.NONE, lobby.setupStage());
            assertNull(lobby.setupDrawerId());
            for (RoomMember p : lobby.players()) {
                assertFalse(p.ready());
            }
            assertTrue("Unexpected errors: " + policeL.errors + " / " + thiefL.errors,
                    policeL.errors.isEmpty() && thiefL.errors.isEmpty());
        } finally {
            police.close();
            thief.close();
        }
    }

    /**
     * The first READY agreement must survive the lobby's own bookkeeping.
     *
     * <p>There is no floor yet, so there is no start zone to stand in and no pose to be fresh. The
     * server used to re-check "is this player startable?" on every tick anyway and quietly cleared
     * READY, which made the button flash on and cancel itself before both players could agree.
     */
    @Test
    public void theFirstReadyAgreementSurvivesTheLobbyRefresh() throws Exception {
        WebSocketClientGateway c1 = new WebSocketClientGateway();
        WebSocketClientGateway c2 = new WebSocketClientGateway();
        TestListener l1 = new TestListener();
        TestListener l2 = new TestListener();
        try {
            ConnectionOptions opts = new ConnectionOptions(
                    "127.0.0.1", server.getPort(), "F6", "test-3.0",
                    classicData.mapHash, classicData.configHash);
            c1.connect(opts, l1);
            awaitRoom(l1, r -> r.players().size() == 1);
            c2.connect(opts, l2);
            awaitRoom(l1, r -> r.players().size() == 2);
            awaitRoom(l2, r -> r.players().size() == 2);

            c1.setMode(GameMode.FIELD);
            awaitControl(l1, "SET_MODE");
            awaitRoom(l1, r -> r.mode() == GameMode.FIELD);
            awaitRoom(l2, r -> r.mode() == GameMode.FIELD);

            c1.selectRole(Role.POLICE);
            c2.selectRole(Role.THIEF);
            awaitRoom(l1, r -> r.players().stream().allMatch(p -> p.role() != null));
            awaitRoom(l2, r -> r.players().stream().allMatch(p -> p.role() != null));

            c1.setReady(true);
            c2.setReady(true);
            awaitRoom(l1, r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            awaitRoom(l2, r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);

            // Let several lobby refresh ticks run with no pose and no map: READY must stay put.
            long until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1500);
            while (System.nanoTime() < until) {
                RoomSnapshot state = l1.rooms.poll(100, TimeUnit.MILLISECONDS);
                if (state != null) {
                    assertEquals("a floor-less lobby must stay in the drawing stage",
                            FieldSetupStage.BOUNDARY_DRAWING, state.setupStage());
                    for (RoomMember p : state.players()) {
                        assertTrue("READY was cleared without a map: " + state.players(),
                                p.ready());
                    }
                }
                RoomSnapshot peerState = l2.rooms.poll(20, TimeUnit.MILLISECONDS);
                if (peerState != null) {
                    assertEquals(FieldSetupStage.BOUNDARY_DRAWING, peerState.setupStage());
                    for (RoomMember p : peerState.players()) {
                        assertTrue("READY was cleared without a map: " + peerState.players(),
                                p.ready());
                    }
                }
            }
            assertTrue("Unexpected errors: " + l1.errors + " / " + l2.errors,
                    l1.errors.isEmpty() && l2.errors.isEmpty());
        } finally {
            c1.close();
            c2.close();
        }
    }

    @Test
    public void hostCreatesACodeAndStartsOnceTheGuestIsReady() throws Exception {
        WebSocketClientGateway host = new WebSocketClientGateway();
        WebSocketClientGateway guest = new WebSocketClientGateway();
        TestListener hostL = new TestListener();
        TestListener guestL = new TestListener();
        try {
            ConnectionOptions create = new ConnectionOptions("127.0.0.1", server.getPort(), "",
                    "test-code", classicData.mapHash, classicData.configHash,
                    GameMode.CLASSIC, true, false);
            host.connect(create, hostL);
            RoomSnapshot created = awaitRoom(hostL, r -> r.players().size() == 1);
            assertTrue("server should allocate a short code, got " + created.roomId(),
                    created.roomId().matches("[A-Z0-9]{4}"));
            assertEquals(hostL.session.playerId, created.hostPlayerId());
            assertEquals(GameMode.CLASSIC, created.mode());

            ConnectionOptions join = new ConnectionOptions("127.0.0.1", server.getPort(),
                    created.roomId(), "test-code", classicData.mapHash, classicData.configHash,
                    GameMode.CLASSIC, false, true);
            guest.connect(join, guestL);
            awaitRoom(hostL, r -> r.players().size() == 2);
            awaitRoom(guestL, r -> r.players().size() == 2);

            host.selectRole(Role.POLICE);
            guest.selectRole(Role.THIEF);
            awaitRoom(hostL, r -> r.players().stream().allMatch(p -> p.role() != null));
            guest.setReady(true);
            awaitControl(guestL, "SET_READY");
            RoomSnapshot waiting = awaitRoom(hostL, r -> r.players().stream()
                    .anyMatch(p -> p.playerId().equals(guestL.session.playerId) && p.ready()));
            assertEquals("the guest's ready alone must not start the room",
                    RoomPhase.LOBBY, waiting.phase());

            host.startMatch();
            awaitControl(hostL, "START_MATCH");
            assertEquals(RoomPhase.COUNTDOWN,
                    awaitRoom(hostL, r -> r.phase() == RoomPhase.COUNTDOWN).phase());
            awaitRoom(guestL, r -> r.phase() == RoomPhase.COUNTDOWN);
        } finally {
            host.close();
            guest.close();
        }
    }

    @Test
    public void hostStartOpensTheFieldSetupWithTheHostAsDrawer() throws Exception {
        WebSocketClientGateway host = new WebSocketClientGateway();
        WebSocketClientGateway guest = new WebSocketClientGateway();
        TestListener hostL = new TestListener();
        TestListener guestL = new TestListener();
        try {
            ConnectionOptions create = new ConnectionOptions("127.0.0.1", server.getPort(), "",
                    "test-field-code", classicData.mapHash, classicData.configHash,
                    GameMode.FIELD, true, false);
            host.connect(create, hostL);
            RoomSnapshot created = awaitRoom(hostL, r -> r.players().size() == 1);
            assertEquals(GameMode.FIELD, created.mode());

            ConnectionOptions join = new ConnectionOptions("127.0.0.1", server.getPort(),
                    created.roomId(), "test-field-code", classicData.mapHash, classicData.configHash,
                    GameMode.FIELD, false, true);
            guest.connect(join, guestL);
            awaitRoom(hostL, r -> r.players().size() == 2);
            awaitRoom(guestL, r -> r.players().size() == 2);

            host.selectRole(Role.POLICE);
            guest.selectRole(Role.THIEF);
            awaitRoom(hostL, r -> r.players().stream().allMatch(p -> p.role() != null));
            guest.setReady(true);
            awaitControl(guestL, "SET_READY");

            host.startMatch();
            awaitControl(hostL, "START_MATCH");
            RoomSnapshot setup = awaitRoom(hostL,
                    r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            assertEquals(hostL.session.playerId, setup.setupDrawerId());
            assertEquals(hostL.session.playerId, setup.hostPlayerId());
            RoomSnapshot guestSetup = awaitRoom(guestL,
                    r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            assertEquals(hostL.session.playerId, guestSetup.setupDrawerId());
        } finally {
            host.close();
            guest.close();
        }
    }

    @Test
    public void joiningAMissingCodeIsRejectedInsteadOfCreatingARoom() throws Exception {
        WebSocketClientGateway guest = new WebSocketClientGateway();
        TestListener guestL = new TestListener();
        try {
            ConnectionOptions join = new ConnectionOptions("127.0.0.1", server.getPort(), "NONE",
                    "test-code", classicData.mapHash, classicData.configHash,
                    GameMode.CLASSIC, false, true);
            guest.connect(join, guestL);
            GatewayError error = guestL.errorQueue.poll(5, TimeUnit.SECONDS);
            assertNotNull("a strict join into a missing room must fail", error);
            assertEquals("ROOM_NOT_FOUND", error.code);
        } finally {
            guest.close();
        }
    }

    private static RoomSnapshot awaitRoom(TestListener l, Predicate<RoomSnapshot> predicate) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < until) {
            RoomSnapshot state = l.rooms.poll(100, TimeUnit.MILLISECONDS);
            if (state != null && predicate.test(state)) return state;
        }
        fail("Expected RoomSnapshot condition not met; errors=" + l.errors);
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

    /** One room state from the listener that matches, or null without blocking. */
    private static RoomSnapshot takeRoom(TestListener l, Predicate<RoomSnapshot> predicate) {
        RoomSnapshot state;
        while ((state = l.rooms.poll()) != null) {
            if (predicate.test(state)) return state;
        }
        return null;
    }

    /**
     * Waits for a room condition while keeping both poses fresh.
     *
     * <p>A field round needs a live pose on every player until it starts: the server cancels the
     * countdown the moment a player's pose goes stale, so a test that stops standing still would
     * never reach RUNNING.
     */
    private static RoomSnapshot awaitRoomWhilePosing(
            WebSocketClientGateway police, WebSocketClientGateway thief,
            TestListener policeL, TestListener thiefL, Predicate<RoomSnapshot> predicate) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        RoomSnapshot fromPolice = null;
        RoomSnapshot fromThief = null;
        while (System.nanoTime() < until) {
            long now = System.nanoTime() / 1_000_000;
            police.submitFieldPose(new FieldPoseFrame(true, new PointM(-6, 4), now, 0.0, now));
            thief.submitFieldPose(new FieldPoseFrame(true, new PointM(6, 4), now, null, null));
            if (fromPolice == null) fromPolice = takeRoom(policeL, predicate);
            if (fromThief == null) fromThief = takeRoom(thiefL, predicate);
            if (fromPolice != null && fromThief != null) {
                assertEquals(fromPolice.matchId(), fromThief.matchId());
                return fromPolice;
            }
            Thread.sleep(80);
        }
        fail("Room condition not reached while posing; errors=" + policeL.errors + " / " + thiefL.errors);
        return null;
    }
}
