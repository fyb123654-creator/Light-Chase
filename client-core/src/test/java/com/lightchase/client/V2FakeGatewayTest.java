package com.lightchase.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.v2.ActionState;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.GatewayListener;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.ItemType;
import com.lightchase.contracts.v2.PlayerView;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** The scripted gateway: it must replay a shared snapshot and answer uses by instance id. */
public class V2FakeGatewayTest {

    /** Collects everything the gateway pushes, so a test can assert on the traffic. */
    private static final class Recorder implements GatewayListener {
        final List<PlayerView> views = new ArrayList<>();
        final List<ActionStatus> actions = new ArrayList<>();
        final List<RoomPhase> phases = new ArrayList<>();

        @Override public void onSession(com.lightchase.contracts.SessionInfo session) { }
        @Override public void onControl(com.lightchase.contracts.ControlStatus status) { }
        @Override public void onConnection(com.lightchase.contracts.ConnectionStatus status) { }
        @Override public void onResult(com.lightchase.contracts.MatchResult result) { }
        @Override public void onError(com.lightchase.contracts.GatewayError error) { }

        @Override public void onRoom(com.lightchase.contracts.RoomState state) {
            phases.add(state.phase);
        }

        @Override public void onView(PlayerView view) {
            views.add(view);
        }

        @Override public void onAction(ActionStatus status) {
            actions.add(status);
        }
    }

    private static ConnectionOptions options() {
        return new ConnectionOptions("127.0.0.1", 8080, "DEMO", "test", "hash", "hash");
    }

    @Test
    public void theSeedViewShowsTwoIdenticalItems() {
        V2FakeGateway gateway = V2FakeGateway.twoShields();
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.selectRole(Role.THIEF);
        gateway.setReady(true);

        PlayerView view = recorder.views.get(recorder.views.size() - 1);
        assertEquals(2, view.inventory().size());
        assertEquals("S1", view.inventory().get(0).itemId());
        assertEquals("S2", view.inventory().get(1).itemId());
        assertEquals(ItemType.SHIELD, view.inventory().get(0).type());
        assertTrue(recorder.phases.contains(RoomPhase.COUNTDOWN));
        assertTrue(recorder.phases.contains(RoomPhase.RUNNING));
    }

    @Test
    public void usingTheSecondSlotSendsThatInstanceAndEmptiesIt() {
        V2FakeGateway gateway = V2FakeGateway.twoShields();
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.setReady(true);

        gateway.useItem(1, "S2");

        assertEquals(1, gateway.uses().size());
        assertEquals(1, gateway.uses().get(0).slot());
        assertEquals("S2", gateway.uses().get(0).expectedItemId());

        ActionStatus settled = recorder.actions.get(recorder.actions.size() - 1);
        assertEquals(ActionState.SUCCEEDED, settled.state());

        PlayerView after = recorder.views.get(recorder.views.size() - 1);
        assertEquals("one shield is left", 1, after.inventory().size());
        assertEquals("S1", after.inventory().get(0).itemId());
    }

    @Test
    public void aWrongInstanceIdFailsAndKeepsTheSlot() {
        V2FakeGateway gateway = V2FakeGateway.twoShields();
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.setReady(true);

        gateway.useItem(0, "S2");           // S2 is in the other slot

        assertTrue(gateway.uses().isEmpty());
        ActionStatus settled = recorder.actions.get(recorder.actions.size() - 1);
        assertEquals(ActionState.FAILED, settled.state());
        assertEquals("ITEM_MISMATCH", settled.code());

        PlayerView after = recorder.views.get(recorder.views.size() - 1);
        assertEquals(2, after.inventory().size());
    }

    @Test
    public void aSubmittedFrameCarriesBothIndependentValues() {
        V2FakeGateway gateway = V2FakeGateway.twoShields();
        gateway.connect(options(), new Recorder());

        DualStick stick = new DualStick();
        stick.aimTo(0f, 1f);
        stick.moveTo(-1f, 0f);
        InputFrame frame = stick.frame(false, false);
        gateway.submitInput(frame);

        InputFrame last = gateway.lastInput();
        assertNotNull(last);
        assertEquals(-1f, last.moveX(), 1e-6f);
        assertEquals(Math.PI / 2, last.aimRad(), 1e-6);
    }

    @Test
    public void slotsMirrorTheViewTheGatewaySends() {
        V2FakeGateway gateway = V2FakeGateway.twoShields();
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.setReady(true);

        ItemSlots slots = new ItemSlots();
        slots.apply(recorder.views.get(recorder.views.size() - 1).inventory());
        assertEquals("S2", slots.press(1));
        gateway.useItem(1, "S2");

        slots.apply(recorder.views.get(recorder.views.size() - 1).inventory());
        assertTrue(slots.empty(1));
        assertEquals("S1", slots.itemId(0));
    }
}
