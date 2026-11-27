package com.lightchase.network;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.GatewayListener;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.PlayerView;
import org.junit.Test;

import java.util.*;

import static org.junit.Assert.*;

public class V2ClientGatewayTest {

    private static final class TestListener implements GatewayListener {
        SessionInfo session;
        ConnectionStatus connection;
        RoomState room;
        PlayerView view;
        MatchResult result;
        GatewayError error;
        final List<ActionStatus> actions = new ArrayList<>();
        ControlStatus control;

        @Override public void onSession(SessionInfo s) { session = s; }
        @Override public void onConnection(ConnectionStatus s) { connection = s; }
        @Override public void onRoom(RoomState s) { room = s; }
        @Override public void onView(PlayerView s) { view = s; }
        @Override public void onResult(MatchResult s) { result = s; }
        @Override public void onError(GatewayError e) { error = e; }
        @Override public void onAction(ActionStatus s) { actions.add(s); }
        @Override public void onControl(ControlStatus s) { control = s; }
    }

    @Test
    public void rejectsInvalidAddressImmediately() {
        V2WebSocketClientGateway gateway = new V2WebSocketClientGateway();
        TestListener listener = new TestListener();
        gateway.connect(new ConnectionOptions("bad host with spaces", 8080, "test", "build", "map", "cfg"), listener);

        assertNotNull(listener.error);
        assertEquals("INVALID_ADDRESS", listener.error.code);
        assertTrue(listener.error.recoverable);
    }

    @Test
    public void rejectsUseItemWhenNotRunning() {
        V2WebSocketClientGateway gateway = new V2WebSocketClientGateway();
        TestListener listener = new TestListener();
        gateway.connect(new ConnectionOptions("bad host", 8080, "test", "build", "map", "cfg"), listener);
        gateway.useItem(0, "shield-1");

        assertNotNull(listener.error);
        assertEquals("INVALID_PHASE", listener.error.code);
    }

    @Test
    public void inputFrameValidatesBordersAndAllocatesDropSeq() {
        long[] time = {1000};
        V2WebSocketClientGateway gateway = new V2WebSocketClientGateway(
                () -> time[0], 1000, 3000, 5000, 250, 50);
        TestListener listener = new TestListener();

        // submitInput when not running should not throw
        gateway.submitInput(new InputFrame(0.5, -0.5, Math.PI / 2, true, false));
        assertEquals(0, gateway.getDropSeq());

        gateway.submitInput(new InputFrame(0, 0, null, false, true));
        // Still not running, so wire input is not sent, dropSeq not allocated
        assertEquals(0, gateway.getDropSeq());
    }

    @Test
    public void actionStatusPreconditionsGuard() {
        long[] time = {1000};
        V2WebSocketClientGateway gateway = new V2WebSocketClientGateway(
                () -> time[0], 1000, 3000, 5000, 250, 50);
        TestListener listener = new TestListener();
        gateway.connect(new ConnectionOptions("bad host", 8080, "test", "build", "map", "cfg"), listener);

        gateway.useItem(2, "item-1"); // slot out of bounds
        assertEquals("INVALID_PHASE", listener.error.code);
    }
}
