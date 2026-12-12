package com.lightchase.network;

import com.lightchase.contracts.CloudGame;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.FieldSetupStage;
import org.junit.Test;
import static org.junit.Assert.*;

public class CloudConnectionTest {
    @Test public void cloudPinIsBundledAndValid() throws Exception {
        assertNotNull(CloudTls.socketFactory());
    }

    @Test public void cloudTimeoutsFollowPhaseAndDrawingState() {
        assertEquals(20000, CloudGame.inactivityMs(RoomPhase.LOBBY, FieldSetupStage.NONE));
        assertEquals(30000, CloudGame.inactivityMs(RoomPhase.LOBBY, FieldSetupStage.WALL_DRAWING));
        assertEquals(30000, CloudGame.inactivityMs(RoomPhase.LOBBY, FieldSetupStage.BOUNDARY_CONFIRMING));
        assertEquals(20000, CloudGame.inactivityMs(RoomPhase.LOBBY, FieldSetupStage.READY));
        assertEquals(10000, CloudGame.inactivityMs(RoomPhase.RUNNING, FieldSetupStage.READY));
    }

    @Test public void pendingControlCanSurviveBriefOutage() {
        ControlRequests requests = new ControlRequests(status -> {});
        requests.begin("r", "SET_READY", 0);
        assertFalse(requests.pulse(5000, CloudGame.LOBBY_MS));
        assertTrue(requests.pulse(20000, CloudGame.LOBBY_MS));
    }
}
