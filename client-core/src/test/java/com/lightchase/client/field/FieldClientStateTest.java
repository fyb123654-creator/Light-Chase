package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.Protection;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.FieldTarget;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PoseStatus;

import org.junit.Test;

import java.util.List;

/** Frame acceptance and the handful of derived values the field screen shows. */
public class FieldClientStateTest {

    private static final String MATCH = "m-field-1";

    private static ModeRoomState room(GameMode mode, long fieldRevision, String matchId, String host) {
        return new ModeRoomState("R1", 3, RoomPhase.RUNNING, mode, host, 1, fieldRevision,
                "classic", "h1", "h2", null, rules(), matchId, 0, List.of());
    }

    private static FieldRules rules() {
        return TestRules.basic();
    }

    private static FieldPlayerView view(String matchId, long tick, long revision, Role role,
                                        PoliceBlip blip, FieldInteraction interaction,
                                        PoseStatus pose, FieldBeam beam) {
        FieldSelf self = new FieldSelf("p-thief", new PointM(2.0, 3.0), pose, null, AimStatus.NOT_APPLICABLE);
        FieldThief thief = role == Role.THIEF
                ? new FieldThief(null, Protection.NORMAL, 0, List.of(), List.of(), interaction)
                : null;
        return new FieldPlayerView(matchId, tick, revision, "map-hash", role, 600, 1, 0, false,
                self, blip, beam, List.of(), thief);
    }

    @Test
    public void aSnapshotOfAnotherMatchIsDropped() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));

        assertFalse(state.applySnapshot(new FieldSnapshot(0, 0,
                view("other-match", 10, 4, Role.THIEF, null, null, PoseStatus.VALID, null))));
        assertNull(state.view());
    }

    @Test
    public void aSnapshotOfAnOlderMapRevisionIsDropped() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));

        assertFalse(state.applySnapshot(new FieldSnapshot(0, 0,
                view(MATCH, 10, 3, Role.THIEF, null, null, PoseStatus.VALID, null))));
    }

    @Test
    public void anOlderTickNeverReplacesANewerOne() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));

        assertTrue(state.applySnapshot(new FieldSnapshot(0, 0,
                view(MATCH, 20, 4, Role.THIEF, null, null, PoseStatus.VALID, null))));
        assertFalse(state.applySnapshot(new FieldSnapshot(0, 0,
                view(MATCH, 19, 4, Role.THIEF, null, null, PoseStatus.VALID, null))));
        assertEquals(20, state.view().tick());
    }

    @Test
    public void switchingTheModeBackToClassicDropsTheFrame() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));
        state.applySnapshot(new FieldSnapshot(0, 0,
                view(MATCH, 20, 4, Role.THIEF, null, null, PoseStatus.VALID, null)));

        state.applyRoom(room(GameMode.CLASSIC, 4, MATCH, "p-host"));

        assertFalse(state.isField());
        assertNull(state.view());
    }

    @Test
    public void thePoliceMarkerDisappearsTheMomentTheServerStopsSendingIt() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));
        state.applySnapshot(new FieldSnapshot(0, 0, view(MATCH, 10, 4, Role.THIEF,
                new PoliceBlip(new PointM(5.0, 5.0)), null, PoseStatus.VALID, null)));
        assertTrue(state.policeBlip() != null);

        state.applySnapshot(new FieldSnapshot(0, 0, view(MATCH, 11, 4, Role.THIEF,
                null, null, PoseStatus.VALID, null)));

        assertNull("a stale marker would show the police through a wall", state.policeBlip());
    }

    @Test
    public void anInvalidPoseHidesThePlayersOwnMarker() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));
        state.applySnapshot(new FieldSnapshot(0, 0, view(MATCH, 10, 4, Role.THIEF,
                null, null, PoseStatus.TRACKING_LOST, null)));

        assertNull(state.selfPosition());
    }

    @Test
    public void theHoldButtonReadsTheActiveTargetThenTheCandidate() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));

        FieldInteraction candidateOnly = new FieldInteraction(
                new FieldTarget(InteractionType.PICKUP, "M1"), null, 0, 30, false, FieldBlock.NONE);
        state.applySnapshot(new FieldSnapshot(0, 0, view(MATCH, 10, 4, Role.THIEF,
                null, candidateOnly, PoseStatus.VALID, null)));
        assertEquals("PICK UP", state.interactionLabel());

        FieldInteraction active = new FieldInteraction(
                new FieldTarget(InteractionType.DELIVER, "D2"),
                new FieldTarget(InteractionType.DELIVER, "D2"), 12, 30, false, FieldBlock.NONE);
        state.applySnapshot(new FieldSnapshot(0, 0, view(MATCH, 11, 4, Role.THIEF,
                null, active, PoseStatus.VALID, null)));
        assertEquals("DELIVER", state.interactionLabel());
    }

    @Test
    public void aBlockedInteractionShowsTheReason() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));
        FieldInteraction blocked = new FieldInteraction(null, null, 0, 30, false,
                FieldBlock.POSE_UNAVAILABLE);
        state.applySnapshot(new FieldSnapshot(0, 0, view(MATCH, 10, 4, Role.THIEF,
                null, blocked, PoseStatus.VALID, null)));

        assertEquals("POSE_UNAVAILABLE", state.interactionLabel());
    }

    @Test
    public void theBeamProgressIsReadFromTheServerNotComputedLocally() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-host"));
        state.applySnapshot(new FieldSnapshot(0, 0, view(MATCH, 10, 4, Role.POLICE,
                null, null, PoseStatus.VALID, new FieldBeam(22, 45))));

        assertEquals(22 / 45.0, state.beamProgress01(), 1e-9);
    }

    @Test
    public void theHostIsDecidedByPlayerIdNotByRole() {
        FieldClientState state = new FieldClientState();
        state.applyRoom(room(GameMode.FIELD, 4, MATCH, "p-thief"));
        state.applySnapshot(new FieldSnapshot(0, 0, view(MATCH, 10, 4, Role.THIEF,
                null, null, PoseStatus.VALID, null)));

        assertTrue("the thief can be the host", state.amHost());
    }
}
