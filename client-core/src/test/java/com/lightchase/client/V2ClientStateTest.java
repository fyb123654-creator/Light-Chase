package com.lightchase.client;

import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomPlayer;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.v2.ActionState;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.EffectView;
import com.lightchase.contracts.v2.ActorPose;
import com.lightchase.contracts.v2.EffectType;
import com.lightchase.contracts.v2.GroundCard;
import com.lightchase.contracts.v2.GroundItem;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.InteractionBlock;
import com.lightchase.contracts.v2.InteractionView;
import com.lightchase.contracts.v2.ItemInstance;
import com.lightchase.contracts.v2.ItemType;
import com.lightchase.contracts.v2.Motion;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.PortalState;
import com.lightchase.contracts.v2.Position;
import com.lightchase.contracts.v2.ThiefPrivate;
import com.lightchase.contracts.v2.TransitView;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class V2ClientStateTest {

    private static final String MATCH = "m-v2";

    private static V2ClientState state() {
        V2ClientState state = new V2ClientState();
        state.onSession(new SessionInfo("s-1", "p-thief"));
        state.onConnection(new ConnectionStatus(ConnectionStates.CONNECTED, null));
        return state;
    }

    private static RoomState room(RoomPhase phase, String matchId, Role selfRole, Role otherRole) {
        return new RoomState("DEMO", 1, phase, "extension-v2", "map", "config", matchId, 0,
                List.of(new RoomPlayer("p-thief", selfRole, true, "CONNECTED", false),
                        new RoomPlayer("p-police", otherRole, false, "CONNECTED", false)));
    }

    private static PlayerView view(long tick, Role role, List<ItemInstance> inventory,
                                   List<TransitView> transits) {
        boolean thief = role == Role.THIEF;
        ThiefPrivate thiefPrivate = thief
                ? new ThiefPrivate(null, Protection.NORMAL, 0, 0, 0, List.of(), List.of(), null)
                : null;
        return new PlayerView(MATCH, tick, 1000L, tick, role, 5400, 0, 0, false,
                new ActorPose("p-" + role.name().toLowerCase(), 20.5, 8.5, 0, null, null, Motion.GROUND),
                null, List.of(), thiefPrivate, inventory, List.of(),
                new InteractionView(null, null, 0, 0, false, InteractionBlock.NONE),
                List.of(new GroundItem("I-T-SHIELD1", ItemType.SHIELD, Role.THIEF, 18.5, 7.5)),
                List.of(new GroundCard("C2", "P2", 6.5, 9.5)),
                List.of(new PortalState("P2", true, 1)), transits);
    }

    private static List<ItemInstance> items(ItemInstance... values) {
        return List.of(values);
    }

    private static void enterMatch(V2ClientState state, Role role) {
        state.onRoom(room(RoomPhase.RUNNING, MATCH, role, role == Role.POLICE ? Role.THIEF : Role.POLICE));
        state.onView(view(1, role, items(new ItemInstance("S1", ItemType.SHIELD)), List.of()));
    }

    @Test
    public void stageFollowsRoomPhaseAndResult() {
        V2ClientState state = state();
        assertEquals(V2ClientState.Stage.CONNECT, state.stage());

        state.onRoom(room(RoomPhase.LOBBY, null, null, null));
        assertEquals(V2ClientState.Stage.LOBBY, state.stage());

        state.onRoom(room(RoomPhase.COUNTDOWN, null, Role.THIEF, Role.POLICE));
        assertEquals(V2ClientState.Stage.LOBBY, state.stage());

        state.onRoom(room(RoomPhase.RUNNING, MATCH, Role.THIEF, Role.POLICE));
        assertEquals(V2ClientState.Stage.MATCH, state.stage());

        state.onResult(new MatchResult("m-v2:r", MATCH, Role.THIEF, ResultReason.ESCAPED,
                null, 100, 0, 3, 100));
        assertEquals(V2ClientState.Stage.RESULT, state.stage());

        state.onRoom(room(RoomPhase.FINISHED, MATCH, Role.THIEF, Role.POLICE));
        assertEquals(V2ClientState.Stage.RESULT, state.stage());
    }

    @Test
    public void roleComesFromWhateverArrivesFirst() {
        V2ClientState state = state();
        state.onRoom(room(RoomPhase.LOBBY, null, Role.POLICE, Role.THIEF));
        assertEquals(Role.POLICE, state.role());
        assertEquals("p-thief", state.selfPlayer().playerId);
        assertEquals("p-police", state.opponentPlayer().playerId);

        state.onView(view(3, Role.THIEF, List.of(), List.of()));
        assertEquals(Role.THIEF, state.role());
    }

    @Test
    public void inventoryMirrorsNewestViewAndOlderTicksAreIgnored() {
        V2ClientState state = state();
        enterMatch(state, Role.THIEF);
        assertEquals("S1", state.slots().itemId(0));

        state.onView(view(0, Role.THIEF, items(new ItemInstance("OLD", ItemType.SPEED_BOOST)), List.of()));
        assertEquals("S1", state.slots().itemId(0));
        assertEquals("S1", state.inventory().get(0).itemId());
    }

    @Test
    public void slotPressIsSingleFlightAndSuccessResolvesOnAction() {
        V2ClientState state = state();
        enterMatch(state, Role.THIEF);

        assertEquals("S1", state.itemIdForSlot(0));
        assertNull("already pending", state.itemIdForSlot(0));
        assertTrue(state.slots().pending(0));

        state.onAction(new ActionStatus(MATCH, 1, 0, "S1", ActionState.PENDING, null, null));
        assertTrue(state.slots().pending(0));

        state.onAction(new ActionStatus(MATCH, 1, 0, "S1", ActionState.SUCCEEDED, null, 5L));
        assertFalse(state.slots().pending(0));

        state.onView(view(2, Role.THIEF, items(), List.of()));
        assertTrue(state.slots().empty(0));
    }

    @Test
    public void failedActionReleasesTheSlotAndReportsTheCode() {
        V2ClientState state = state();
        enterMatch(state, Role.THIEF);
        assertEquals("S1", state.itemIdForSlot(0));

        state.onAction(new ActionStatus(MATCH, 1, 0, "S1", ActionState.FAILED,
                "ITEM_MISMATCH", 5L));
        assertFalse(state.slots().pending(0));
        assertEquals("ITEM ITEM MISMATCH", state.notice());
        assertEquals("S1", state.slots().itemId(0));
    }

    @Test
    public void eachTransitIsAnnouncedExactlyOnce() {
        V2ClientState state = state();
        enterMatch(state, Role.POLICE);
        assertNull(state.consumeTransitCue());

        TransitView first = new TransitView("T1", "P2", "p-thief",
                new Position(5.5, 10.5), new Position(19.5, 9.5), 5, 35);
        state.onView(view(2, Role.POLICE, List.of(), List.of(first)));
        assertEquals("T1", state.consumeTransitCue());
        assertNull("same transit does not cue again", state.consumeTransitCue());

        state.onView(view(3, Role.POLICE, List.of(), List.of(first)));
        assertNull(state.consumeTransitCue());

        TransitView second = new TransitView("T2", "P1", "p-thief",
                new Position(20.5, 5.5), new Position(5.5, 9.5), 40, 70);
        state.onView(view(4, Role.POLICE, List.of(), List.of(second)));
        assertEquals("T2", state.consumeTransitCue());
    }

    @Test
    public void thiefNeverSendsAnAimAngle() {
        V2ClientState state = state();
        enterMatch(state, Role.THIEF);
        InputFrame frame = state.frame(0.5, -0.5, 1.2, true, false);
        assertNull(frame.aimRad());
        assertEquals(0.5, frame.moveX(), 1e-9);
        assertEquals(-0.5, frame.moveY(), 1e-9);
        assertTrue(frame.interactHeld());

        state.onRoom(room(RoomPhase.RUNNING, MATCH, Role.POLICE, Role.THIEF));
        state.onView(view(2, Role.POLICE, List.of(), List.of()));
        InputFrame police = state.frame(0, 0, 2.5, false, true);
        assertEquals(2.5, police.aimRad(), 1e-9);
        assertTrue(police.dropPressed());
    }

    @Test
    public void moveValuesAreClampedToTheContractRange() {
        V2ClientState state = state();
        enterMatch(state, Role.THIEF);
        InputFrame frame = state.frame(9, -9, null, false, false);
        assertEquals(1.0, frame.moveX(), 1e-9);
        assertEquals(-1.0, frame.moveY(), 1e-9);
    }

    @Test
    public void aNewMatchIdClearsOldViewAndInventory() {
        V2ClientState state = state();
        enterMatch(state, Role.THIEF);
        assertNotNullView(state);

        state.onRoom(room(RoomPhase.RUNNING, "m-next", Role.THIEF, Role.POLICE));
        assertNull(state.view());
        assertTrue(state.slots().empty(0));
    }

    @Test
    public void fatalErrorDropsTheSession() {
        V2ClientState state = state();
        state.onError(new GatewayError("VERSION_MISMATCH", "wrong server", false, null));
        assertEquals(V2ClientState.Stage.CONNECT, state.stage());
        assertNull(state.session());
        assertTrue(state.error().contains("VERSION_MISMATCH"));
    }

    @Test
    public void resetForgetsEverything() {
        V2ClientState state = state();
        enterMatch(state, Role.THIEF);
        state.reset();
        assertEquals(V2ClientState.Stage.CONNECT, state.stage());
        assertNull(state.room());
        assertNull(state.view());
        assertTrue(state.slots().empty(0));
    }

    private static void assertNotNullView(V2ClientState state) {
        org.junit.Assert.assertNotNull(state.view());
    }

    @Test
    public void effectsAreCarriedThroughTheView() {
        V2ClientState state = state();
        List<EffectView> effects = List.of(new EffectView(EffectType.SHIELD, 900));
        PlayerView withEffects = new PlayerView(MATCH, 7, 0, 7, Role.THIEF, 5400, 0, 0, false,
                new ActorPose("p-thief", 1, 2, 0, null, null, Motion.GROUND), null, List.of(),
                new ThiefPrivate(null, Protection.NORMAL, 0, 0, 0, List.of(), List.of(), null),
                List.of(), effects, new InteractionView(null, null, 0, 0, false, InteractionBlock.NONE),
                List.of(), List.of(), List.of(), List.of());
        state.onRoom(room(RoomPhase.RUNNING, MATCH, Role.THIEF, Role.POLICE));
        state.onView(withEffects);
        assertEquals(EffectType.SHIELD, state.view().effects().get(0).type());
    }
}
