package com.lightchase.client;

import com.lightchase.contracts.*;
import com.lightchase.data.DataFiles;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class FakeGatewayTest {

    private static class Listener implements GatewayListener {
        PlayerView view;
        String state;
        SessionInfo session;
        ControlStatus control;
        GatewayError error;
        RoomState room;
        MatchResult result;
        int results;

        public void onSession(SessionInfo session) { this.session = session; }
        final java.util.List<String> controlLog = new java.util.ArrayList<>();
        public void onControl(ControlStatus status) { control = status; controlLog.add(status.action + ':' + status.state); }
        public void onConnection(ConnectionStatus s) { state = s.state; }
        public void onRoom(RoomState s) {
            assertNotNull("room update must never precede the session", session);
            assertEquals(session.playerId, s.players.get(0).playerId);
            room = s;
        }
        public void onView(PlayerView s) { view = s; }
        public void onResult(MatchResult s) { result = s; results++; }
        public void onError(GatewayError e) { error = e; }
    }


    /**
     * Walks to a point the way a player does: around the walls.
     *
     * <p>A straight line is not enough here - the test-room has an interior block between the
     * materials and the deliveries - so the route comes from a breadth-first search over the wall
     * grid, and the walker follows it cell centre by cell centre.
     */
    private static void walkTo(FakeGateway g, Listener l, DataFiles data, double tx, double ty) {
        List<double[]> route = route(data, l.view.self.x, l.view.self.y, tx, ty);
        for (double[] waypoint : route) {
            for (int i = 0; i < 200; i++) {
                double dx = waypoint[0] - l.view.self.x;
                double dy = waypoint[1] - l.view.self.y;
                double d = Math.hypot(dx, dy);
                if (d < 0.15) break;
                g.submitInput(new InputFrame(dx / d, dy / d, false, false));
                g.advance(0.05f);
            }
        }
        g.submitInput(new InputFrame(0, 0, false, false));
        g.advance(0.05f);
    }

    /** Cell-centre waypoints from one point to another, avoiding the map's wall cells. */
    private static List<double[]> route(DataFiles data, double fromX, double fromY,
                                        double toX, double toY) {
        int w = data.map.width;
        int h = data.map.height;
        java.util.Set<Integer> blocked = new java.util.HashSet<>();
        for (com.lightchase.contracts.WallCell wall : data.map.walls) {
            blocked.add(wall.col * 1000 + wall.row);
        }
        int sx = (int) fromX;
        int sy = (int) fromY;
        int gx = (int) toX;
        int gy = (int) toY;
        int[][] prev = new int[w * h][];
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        queue.add(new int[]{sx, sy});
        prev[sy * w + sx] = new int[]{-1, -1};
        int[] stepX = {1, -1, 0, 0};
        int[] stepY = {0, 0, 1, -1};
        while (!queue.isEmpty()) {
            int[] cell = queue.poll();
            if (cell[0] == gx && cell[1] == gy) break;
            for (int k = 0; k < 4; k++) {
                int nx = cell[0] + stepX[k];
                int ny = cell[1] + stepY[k];
                if (nx < 1 || ny < 1 || nx >= w - 1 || ny >= h - 1) continue;
                if (blocked.contains(nx * 1000 + ny)) continue;
                if (prev[ny * w + nx] != null) continue;
                prev[ny * w + nx] = new int[]{cell[0], cell[1]};
                queue.add(new int[]{nx, ny});
            }
        }
        List<double[]> out = new ArrayList<>();
        if (prev[gy * w + gx] == null) return out;
        java.util.ArrayDeque<int[]> rev = new java.util.ArrayDeque<>();
        int cx = gx;
        int cy = gy;
        while (cx != -1) {
            rev.push(new int[]{cx, cy});
            int[] p = prev[cy * w + cx];
            cx = p[0];
            cy = p[1];
        }
        rev.poll();   // the cell we are standing in
        while (!rev.isEmpty()) {
            int[] cell = rev.poll();
            out.add(new double[]{cell[0] + 0.5, cell[1] + 0.5});
        }
        return out;
    }

    private static FakeGateway fixture(DataFiles data, Listener listener) {
        FakeGateway g = new FakeGateway();
        g.configure(data);
        g.connect(new ConnectionOptions("offline", 8080, "DEMO", "test", data.mapHash, data.configHash), listener);
        return g;
    }

    @Test public void theResultWinnerFollowsTheContractForEveryReason() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        assertEquals(Role.THIEF, g.winnerFor(ResultReason.ESCAPED));
        assertEquals(Role.POLICE, g.winnerFor(ResultReason.CAPTURED));
        assertEquals(Role.POLICE, g.winnerFor(ResultReason.TIMEOUT));
        assertNull("both left: nobody won", g.winnerFor(ResultReason.BOTH_LEFT));
        assertNull("server abort must not award a win", g.winnerFor(ResultReason.SERVER_ABORTED));

        // A departure always hands the win to the other side, whichever role leaves.
        for (ResultReason leaving : new ResultReason[]{
                ResultReason.QUIT, ResultReason.BACKGROUND, ResultReason.DISCONNECT}) {
            assertEquals("thief leaving", Role.POLICE, g.winnerFor(leaving));
            g.selectRole(Role.POLICE);
            assertEquals("police leaving", Role.THIEF, g.winnerFor(leaving));
            g.selectRole(Role.THIEF);
        }
    }

    @Test public void leavingARunningMatchSettlesItBeforeDroppingTheSession() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        g.setReady(true);
        g.advance(3.2f);
        assertEquals(RoomPhase.RUNNING, l.room.phase);

        g.leaveRoom();

        assertEquals("leaving mid-match must produce a result", 1, l.results);
        assertEquals(ResultReason.QUIT, l.result.reason);
        assertEquals("a quitting thief hands the win to the police", Role.POLICE, l.result.winner);
        assertNull("the session is dropped only after the result", l.session);
        assertEquals(ConnectionStates.CLOSED, l.state);
    }

    @Test public void theWinnerOfADepartureIsTheOtherSideWhicheverRoleLeaves() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        g.selectRole(Role.POLICE);
        g.setReady(true);
        g.advance(3.2f);

        g.leaveRoom();

        assertEquals(ResultReason.QUIT, l.result.reason);
        assertEquals("a quitting police officer hands the win to the thief", Role.THIEF, l.result.winner);
    }

    @Test public void leavingTheLobbyNeverProducesAResult() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        assertEquals(RoomPhase.LOBBY, l.room.phase);

        g.leaveRoom();

        assertEquals("no match, no result", 0, l.results);
        assertNull(l.session);
    }

    @Test public void connectReportsSessionThenRoom() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        assertEquals("CONNECTED", l.state);
        assertNotNull(l.session);
        assertNotNull(l.room);
        assertEquals(RoomPhase.LOBBY, l.room.phase);
        assertEquals(0, l.room.countdownRemainingMs);
        assertEquals(2, l.room.players.size());
        assertEquals(Role.THIEF, l.room.players.get(0).role);
        assertEquals(Role.POLICE, l.room.players.get(1).role);
    }

    @Test public void readyRunsCountdownBeforeTheFirstView() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.setReady(true);
        assertEquals(ControlStatus.State.SUCCEEDED, l.control.state);
        assertEquals(RoomPhase.COUNTDOWN, g.phase());
        assertTrue(l.room.countdownRemainingMs > 0);
        assertNull("no match view may be delivered during the countdown", l.view);

        g.advance(1.0f);
        assertEquals(RoomPhase.COUNTDOWN, g.phase());
        assertNull(l.view);

        g.advance(2.5f);
        assertEquals(RoomPhase.RUNNING, g.phase());
        assertNotNull(l.view);
        // The fixture plays a shortened demo, so the view must report that clock and not the rule's
        // 5400 ticks: the HUD reads this field, and a demo that ends at 12 s may not promise 180.
        assertEquals(Math.round((FakeGateway.DEMO_MATCH_SECONDS - 0.0) * d.rules.tickRate),
                l.view.remainingTicks, 2);
    }

    @Test public void unreadyCancelsTheCountdownAndRestoresTheLobby() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.setReady(true);
        g.advance(1.0f);
        g.setReady(false);
        assertEquals(RoomPhase.LOBBY, g.phase());
        assertEquals(0, l.room.countdownRemainingMs);
        assertFalse(l.room.players.get(0).ready);
    }

    @Test public void backgroundClearsInputAndStopsFixture() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.setReady(true);
        g.advance(3.2f);
        g.submitInput(new InputFrame(1, 0, true, true));
        g.advance(0.1f);
        double x = l.view.self.x;

        g.background();
        g.advance(1);

        assertNull(l.session);
        // Contract §12.1: backgrounding is best effort; the request may end as CANCELLED.
        assertEquals(ControlStatus.State.CANCELLED, l.control.state);
        assertEquals("CLOSED", l.state);
        assertEquals(0, g.lastInput().moveX, 0);
        assertFalse(g.lastInput().interactHeld);
        assertEquals(x, l.view.self.x, 0);
    }

    @Test public void onlyLeaveRoomAcknowledgesLeavingAndOnlyForTheAskingPlayer() {
        DataFiles d = DataFiles.bundled();

        // leaveRoom(): PENDING then a terminal ACK, exactly like the real gateway.
        Listener l1 = new Listener();
        FakeGateway g1 = fixture(d, l1);
        g1.setReady(true);
        g1.advance(3.2f);
        l1.controlLog.clear();   // only the leaving sequence matters here
        g1.leaveRoom();
        assertEquals(java.util.Arrays.asList(
                "LEAVE_ROOM:PENDING", "LEAVE_ROOM:SUCCEEDED"), l1.controlLog);

        // background(): best effort, so the request ends as CANCELLED rather than SUCCEEDED.
        Listener l2 = new Listener();
        FakeGateway g2 = fixture(d, l2);
        g2.background();
        assertEquals(java.util.Collections.singletonList("LEAVE_ROOM:CANCELLED"), l2.controlLog);

        // close(): used by dispose(), mode switches and error paths. It must not invent a control
        // event the player never triggered.
        Listener l3 = new Listener();
        FakeGateway g3 = fixture(d, l3);
        g3.close();
        assertTrue("close must not fabricate a control event, saw " + l3.controlLog, l3.controlLog.isEmpty());
    }

    @Test public void policeFixtureDoesNotExposeThiefPrivateState() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.selectRole(Role.POLICE);
        g.setReady(true);
        g.advance(3.2f);

        assertNotNull(l.view);
        assertNull("police must not receive thief private state", l.view.thief);
        assertNull("the thief starts outside the flashlight's range", l.view.opponent);
    }

    @Test public void thiefFixtureReportsOnlyGroundMaterialsAsGroundTruth() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.setReady(true);
        g.advance(3.2f);

        assertNotNull(l.view.thief);
        assertEquals(d.map.materials.size(), l.view.thief.groundMaterials.size());
        assertEquals(3, l.view.originStatus.size());
        for (OriginStatus s : l.view.originStatus) assertFalse(s.everPicked);
    }

    @Test public void opponentDisappearsWhenItLeavesTheThiefViewRectangle() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.setReady(true);
        g.advance(3.2f);
        assertNull("the police starts outside the thief's view", l.view.opponent);

        walkTo(g, l, d, 9.5, 8.5);
        assertNotNull("the police appears inside the rectangle", l.view.opponent);
        assertEquals(d.map.spawns.get(Role.POLICE).headingRad, l.view.opponent.headingRad, 1e-9);

        walkTo(g, l, d, 14.5, 8.5);
        assertNull("outside the rectangle the opponent must be null, not a stale position", l.view.opponent);
    }

    @Test public void offlinePoliceKeepsItsLastMovementDirectionAfterStopping() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        g.selectRole(Role.POLICE);
        g.setReady(true);
        g.advance(3.2f);
        g.submitInput(new InputFrame(0, 1, false, false));
        g.advance(0.1f);
        assertEquals(Math.PI / 2.0, l.view.self.headingRad, 1e-9);

        g.submitInput(InputFrame.ZERO);
        g.advance(0.1f);
        assertEquals(Math.PI / 2.0, l.view.self.headingRad, 1e-9);
    }

    private static void advanceFor(FakeGateway g, double seconds) {
        int steps = (int) Math.round(seconds * 10);
        for (int i = 0; i < steps; i++) g.advance(0.1f);
    }

    @Test public void policeWinScriptMarksThenCaptures() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        g.useScenario(FakeGateway.Scenario.POLICE_WIN);
        g.setReady(true);
        g.advance(3.2f);
        assertEquals("no marks at the start", 0, l.view.marks);

        advanceFor(g, 2.5);
        assertEquals(1, l.view.marks);
        assertEquals(Protection.INVISIBLE, l.view.thief.protection);
        assertTrue("invisible remaining must count down", l.view.thief.protectionRemainingTicks > 0);

        advanceFor(g, 1.2);
        assertEquals("after 1.5 s the thief becomes immune", Protection.IMMUNE, l.view.thief.protection);
        assertTrue(l.view.thief.protectionRemainingTicks > 0);

        advanceFor(g, 1.0);
        assertEquals(Protection.NORMAL, l.view.thief.protection);
        assertEquals(0, l.view.thief.protectionRemainingTicks);
        assertEquals("marks do not accumulate during protection", 1, l.view.marks);

        advanceFor(g, 1.5);
        assertEquals(2, l.view.marks);

        advanceFor(g, 5.0);
        assertEquals(1, l.results);
        assertEquals(ResultReason.CAPTURED, l.result.reason);
        assertEquals(Role.POLICE, l.result.winner);
        assertEquals("the third mark is the one that ends the match", 3, l.result.marks);
    }

    @Test public void thiefWinScriptDeliversThenEscapes() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        g.useScenario(FakeGateway.Scenario.THIEF_WIN);
        g.setReady(true);
        g.advance(3.2f);

        advanceFor(g, 2.5);
        assertNotNull("a pickup target must be offered", l.view.thief.interaction.active);
        assertEquals(InteractionType.PICKUP, l.view.thief.interaction.active.type);
        assertTrue("progress accumulates", l.view.thief.interaction.progressTicks > 0);
        assertNull("not carried yet", l.view.thief.carriedMaterialId);

        advanceFor(g, 1.0);
        assertEquals("M1", l.view.thief.carriedMaterialId);
        assertEquals("a carried material leaves the ground", 2, l.view.thief.groundMaterials.size());

        advanceFor(g, 1.0);
        assertEquals(InteractionType.DELIVER, l.view.thief.interaction.active.type);

        // Land mid-segment: accumulated 0.1 s steps are not exact, so never assert on a boundary.
        advanceFor(g, 2.0);
        assertEquals(1, l.view.deliveredCount);
        assertFalse("exits stay shut before the third delivery", l.view.exitsOpen);
        assertEquals(InteractionType.DELIVER, l.view.thief.interaction.active.type);

        advanceFor(g, 1.0);
        assertEquals(2, l.view.deliveredCount);

        advanceFor(g, 2.0);
        assertEquals(3, l.view.deliveredCount);
        assertTrue("the third delivery opens the exits", l.view.exitsOpen);
        assertEquals("nothing left on the ground", 0, l.view.thief.groundMaterials.size());
        assertEquals(InteractionType.ESCAPE, l.view.thief.interaction.active.type);

        advanceFor(g, 2.0);
        assertEquals(1, l.results);
        assertEquals(ResultReason.ESCAPED, l.result.reason);
        assertEquals(Role.THIEF, l.result.winner);
    }

    @Test public void protectedThiefIsHiddenFromThePoliceRole() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        g.useScenario(FakeGateway.Scenario.POLICE_WIN);
        g.selectRole(Role.POLICE);
        g.setReady(true);
        g.advance(3.2f);

        advanceFor(g, 2.5);
        assertEquals(Protection.INVISIBLE, g.protection());
        assertNull("an invisible thief must not be visible", l.view.opponent);

        advanceFor(g, 1.2);
        assertEquals(Protection.IMMUNE, g.protection());
        assertNull("the immune thief is still hidden", l.view.opponent);
        assertNull("police never receives thief private state", l.view.thief);
    }

    @Test public void matchEndsExactlyOnceAndReturnsToTheLobby() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.setReady(true);
        g.advance(3.2f);
        // Run past the demo's own length rather than a hardcoded 20 seconds.
        int steps = (int) Math.ceil(FakeGateway.DEMO_MATCH_SECONDS / 0.1) + 20;
        for (int i = 0; i < steps && g.phase() == RoomPhase.RUNNING; i++) g.advance(0.1f);

        assertEquals(RoomPhase.FINISHED, g.phase());
        assertEquals(1, l.results);
        assertNotNull(l.result);
        assertEquals(ResultReason.TIMEOUT, l.result.reason);
        assertEquals(Role.POLICE, l.result.winner);
        assertEquals(RoomPhase.FINISHED, l.room.phase);

        g.returnToLobby();
        assertEquals(RoomPhase.LOBBY, g.phase());
        assertEquals(0, l.room.countdownRemainingMs);
        assertNull("a new lobby must not carry the previous match id", l.room.matchId);
        assertFalse(l.room.players.get(0).ready);

        g.setReady(true);
        g.advance(3.2f);
        assertEquals(RoomPhase.RUNNING, g.phase());
        assertEquals(0, l.view.tick);
        assertEquals(0, l.view.marks);
        assertEquals(0.0, l.view.markProgress, 0.0);
    }

    @Test public void policeWinScriptEmitsRisingAndDecayingMarkProgress() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        g.useScenario(FakeGateway.Scenario.POLICE_WIN);

        g.setReady(true);
        g.advance(3.2f);
        assertEquals(RoomPhase.RUNNING, g.phase());

        for (int i = 0; i < 8; i++) g.advance(0.1f); // t = 0.8s
        double rising = l.view.markProgress;
        assertTrue("scripted police win should expose rising markProgress", rising > 0.3);

        for (int i = 0; i < 3; i++) g.advance(0.1f); // t = 1.1s (decay phase)
        double decayed = l.view.markProgress;
        assertTrue("scripted decay should lower markProgress without dropping straight to zero",
                decayed > 0.0 && decayed < rising);
    }

    @Test public void theThiefCanPickUpAndDeliverByHoldingTheActionButton() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);
        g.setReady(true);
        g.advance(4.2f);
        g.selectRole(Role.THIEF);
        assertEquals(RoomPhase.RUNNING, g.phase());

        // Thief spawns at (20.5, 8.5); M3 lies at (18.5, 4.5).
        double dx = 18.5 - 20.5;
        double dy = 4.5 - 8.5;
        double len = Math.hypot(dx, dy);
        walkTo(g, l, d, 18.5, 4.5);
        // Rules: a candidate is only offered while standing still ("MOVING" clears it), so take
        // one tick with no input before asking for one.
        g.submitInput(new InputFrame(0, 0, false, false));
        g.advance(0.05f);
        assertNotNull("standing on a material must offer a pickup (engine says "
                + l.view.thief.interaction.blockedReason + " at "
                + l.view.self.x + "," + l.view.self.y + ")",
                l.view.thief.interaction.candidate);
        assertEquals(InteractionType.PICKUP, l.view.thief.interaction.candidate.type);

        for (int i = 0; i < 40 && l.view.thief.carriedMaterialId == null; i++) {
            g.submitInput(new InputFrame(0, 0, true, false));
            g.advance(0.05f);
        }
        assertEquals("holding the button must pick the material up", "M3",
                l.view.thief.carriedMaterialId);

        // Now walk to D3 (5.5, 11.5) and hold again to deliver.
        double toX = 5.5 - 18.5;
        double toY = 11.5 - 4.5;
        double toLen = Math.hypot(toX, toY);
        // Walk until we are close, not until a candidate appears: the engine offers none while moving.
        walkTo(g, l, d, 5.5, 11.5);
        // The police beam can catch the thief on the way: being marked cancels the interaction
        // (and grants a short protection window), so stand still until it has passed.
        for (int i = 0; i < 120; i++) {
            if (l.view.thief.interaction.candidate != null) break;
            g.submitInput(new InputFrame(0, 0, false, false));
            g.advance(0.05f);
        }
        assertNotNull("standing on the drop point must offer a delivery (engine says "
                + l.view.thief.interaction.blockedReason + " at " + l.view.self.x + ","
                + l.view.self.y + " carrying " + l.view.thief.carriedMaterialId
                + " marks " + l.view.marks + " protection " + l.view.thief.protection + ")",
                l.view.thief.interaction.candidate);
        assertEquals(InteractionType.DELIVER, l.view.thief.interaction.candidate.type);

        for (int i = 0; i < 40 && l.view.thief.carriedMaterialId != null; i++) {
            g.submitInput(new InputFrame(0, 0, true, false));
            g.advance(0.05f);
        }
        assertNull("delivering must empty the hand", l.view.thief.carriedMaterialId);
        assertEquals(1, l.view.deliveredCount);
        // The rules grant no protection for delivering: invisibility/immunity come from being
        // marked. The old fixture invented this, and the engine corrected it.
        assertEquals(Protection.NORMAL, l.view.thief.protection);
    }

    @Test public void connectFailureIsReportedWithoutASession() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = new FakeGateway();
        g.configure(d);
        g.useScenario(FakeGateway.Scenario.CONNECT_FAIL);
        g.connect(new ConnectionOptions("offline", 8080, "DEMO", "test", d.mapHash, d.configHash), l);

        assertEquals(ConnectionStates.DISCONNECTED, l.state);
        assertNull(l.session);
        assertNotNull(l.error);
        assertEquals("CONNECT_TIMEOUT", l.error.code);
        assertNull(l.room);
    }

    @Test public void roomFullIsReportedAfterTheSession() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = new FakeGateway();
        g.configure(d);
        g.useScenario(FakeGateway.Scenario.ROOM_FULL);
        g.connect(new ConnectionOptions("offline", 8080, "DEMO", "test", d.mapHash, d.configHash), l);

        assertNotNull(l.session);
        assertNotNull(l.error);
        assertEquals("ROOM_FULL", l.error.code);
        assertFalse(l.error.recoverable);
        assertNull(l.room);
    }

    @Test public void roleConflictAndInvalidPhaseUseContractErrorCodes() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.useScenario(FakeGateway.Scenario.ROLE_TAKEN);
        g.selectRole(Role.POLICE);
        assertEquals(ControlStatus.State.FAILED, l.control.state);
        assertEquals("ROLE_TAKEN", l.control.errorCode);
        assertEquals("a rejected role change must not alter the role", Role.THIEF, g.selfRole());

        g.useScenario(FakeGateway.Scenario.INVALID_PHASE);
        g.setReady(true);
        assertEquals(ControlStatus.State.FAILED, l.control.state);
        assertEquals("INVALID_PHASE", l.control.errorCode);
        assertEquals(RoomPhase.LOBBY, g.phase());
    }

    @Test public void clearingRoleCancelsSelectionAndCountdownAndRequiresRoleBeforeReady() {
        DataFiles d = DataFiles.bundled();
        Listener l = new Listener();
        FakeGateway g = fixture(d, l);

        g.selectRole(Role.POLICE);
        g.setReady(true);
        assertEquals(RoomPhase.COUNTDOWN, g.phase());

        g.selectRole(null);
        assertEquals(ControlStatus.State.SUCCEEDED, l.control.state);
        assertNull(g.selfRole());
        assertNull(l.room.players.get(0).role);
        assertFalse(g.ready());
        assertEquals(RoomPhase.LOBBY, g.phase());

        g.setReady(true);
        assertEquals(ControlStatus.State.FAILED, l.control.state);
        assertEquals("ROLE_REQUIRED", l.control.errorCode);
        assertFalse(g.ready());
    }
}
