package com.lightchase.client;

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
import com.lightchase.contracts.v2.Motion;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.PortalState;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class V2DemoGatewayTest {

    private static final class Recorder implements GatewayListener {
        final List<PlayerView> views = new ArrayList<>();
        final List<ActionStatus> actions = new ArrayList<>();
        final List<RoomState> rooms = new ArrayList<>();
        final List<ControlStatus> controls = new ArrayList<>();

        @Override public void onSession(SessionInfo session) { }
        @Override public void onConnection(ConnectionStatus status) { }
        @Override public void onResult(MatchResult result) { }
        @Override public void onError(GatewayError error) { }
        @Override public void onControl(ControlStatus status) { controls.add(status); }
        @Override public void onRoom(RoomState state) { rooms.add(state); }
        @Override public void onView(PlayerView view) { views.add(view); }
        @Override public void onAction(ActionStatus status) { actions.add(status); }

        RoomState lastRoom() { return rooms.get(rooms.size() - 1); }
        PlayerView lastView() { return views.get(views.size() - 1); }
    }

    private static ConnectionOptions options() {
        return new ConnectionOptions("127.0.0.1", 8080, "DEMO", "test", "hash", "hash");
    }

    private static Recorder startThief() {
        V2DemoGateway gateway = new V2DemoGateway();
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.selectRole(Role.THIEF);
        gateway.setReady(true);
        gateway.advance(V2DemoGateway.COUNTDOWN_MS);
        gateway.advance(1);
        return recorder;
    }

    @Test
    public void demoRunsLobbyThroughCountdownIntoARunningMatch() {
        V2DemoGateway gateway = new V2DemoGateway();
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        assertEquals(RoomPhase.LOBBY, recorder.lastRoom().phase);

        gateway.selectRole(Role.THIEF);
        gateway.setReady(true);
        assertEquals(RoomPhase.COUNTDOWN, recorder.lastRoom().phase);

        gateway.advance(V2DemoGateway.COUNTDOWN_MS);
        gateway.advance(1);
        assertEquals(RoomPhase.RUNNING, recorder.lastRoom().phase);
        assertEquals(V2DemoGateway.MATCH_ID, recorder.lastRoom().matchId);
        assertNotNull(recorder.lastView());
    }

    @Test
    public void theSeedViewContainsItemsCardsPortalsAndBothRoles() {
        Recorder recorder = startThief();
        PlayerView view = recorder.lastView();
        assertEquals(Role.THIEF, view.role());
        assertEquals(2, view.inventory().size());
        assertEquals(5, view.groundItems().size());
        assertEquals(2, view.groundCards().size());
        assertEquals(2, view.portals().size());
        assertNotNull("thief sees the police", view.opponent());
        assertNotNull("thief has the private block", view.thief());
    }

    @Test
    public void theStoryPicksTheCardUnlocksAndTransits() {
        Recorder recorder = startThief();
        V2DemoGateway gateway = new V2DemoGateway();
        // The recorder above belongs to another instance; run a fresh one with a known gateway.
        gateway = new V2DemoGateway();
        recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.selectRole(Role.THIEF);
        gateway.setReady(true);
        gateway.advance(V2DemoGateway.COUNTDOWN_MS);
        gateway.advance(1);

        gateway.advance(V2DemoGateway.CARD_AT_MS);
        assertEquals("C2", recorder.lastView().thief().card().cardId());
        assertEquals(1, recorder.lastView().groundCards().size());

        gateway.advance(3000);
        PortalState p2 = null;
        for (PortalState portal : recorder.lastView().portals()) {
            if (portal.portalId().equals("P2")) {
                p2 = portal;
            }
        }
        assertNotNull(p2);
        assertTrue(p2.unlocked());

        gateway.advance(2000);
        PlayerView transitView = recorder.lastView();
        assertEquals(1, transitView.transits().size());
        assertEquals(Motion.TRANSIT, transitView.self().motion());
        assertNull("the police opponent is hidden during the transit", transitView.opponent());

        gateway.advance(1000);
        PlayerView landed = recorder.lastView();
        assertTrue(landed.transits().isEmpty());
        assertEquals(19.5, landed.self().x(), 1e-6);
        assertEquals(9.5, landed.self().y(), 1e-6);
    }

    @Test
    public void usingAnItemConsumesTheSlotAndRegistersAnEffect() {
        V2DemoGateway gateway = new V2DemoGateway();
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.selectRole(Role.THIEF);
        gateway.setReady(true);
        gateway.advance(V2DemoGateway.COUNTDOWN_MS);
        gateway.advance(1);

        String itemId = recorder.lastView().inventory().get(0).itemId();
        gateway.useItem(0, itemId);

        ActionStatus settled = recorder.actions.get(recorder.actions.size() - 1);
        assertEquals(ActionState.SUCCEEDED, settled.state());
        assertEquals(1, recorder.lastView().inventory().size());
        assertFalse("a shield is active", recorder.lastView().effects().isEmpty());
    }

    @Test
    public void aWrongInstanceIdFailsWithoutConsuming() {
        V2DemoGateway gateway = new V2DemoGateway();
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.selectRole(Role.THIEF);
        gateway.setReady(true);
        gateway.advance(V2DemoGateway.COUNTDOWN_MS);
        gateway.advance(1);

        gateway.useItem(0, "not-the-item");
        ActionStatus settled = recorder.actions.get(recorder.actions.size() - 1);
        assertEquals(ActionState.FAILED, settled.state());
        assertEquals("ITEM_MISMATCH", settled.code());
        assertEquals(2, recorder.lastView().inventory().size());
    }
}
