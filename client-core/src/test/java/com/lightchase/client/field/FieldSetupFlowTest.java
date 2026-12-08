package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Who draws the floor, who waits, and when the round can start. */
public class FieldSetupFlowTest {

    @Test
    public void theHostDrawsWhenThereIsNoFloorYet() {
        assertEquals(FieldSetupFlow.Stage.DRAW_FLOOR, FieldSetupFlow.stage(true, false));
    }

    @Test
    public void aGuestWaitsUntilTheHostSubmits() {
        assertEquals(FieldSetupFlow.Stage.WAITING_FOR_HOST, FieldSetupFlow.stage(false, false));
    }

    @Test
    public void anAcceptedFloorMakesBothSidesReady() {
        assertEquals(FieldSetupFlow.Stage.READY, FieldSetupFlow.stage(true, true));
        assertEquals(FieldSetupFlow.Stage.READY, FieldSetupFlow.stage(false, true));
    }

    @Test
    public void onlyTheHostWithACleanDraftMaySubmit() {
        assertTrue(FieldSetupFlow.canSubmit(FieldSetupFlow.Stage.DRAW_FLOOR, null));
        assertFalse("a refused draft is not handed to the server",
                FieldSetupFlow.canSubmit(FieldSetupFlow.Stage.DRAW_FLOOR, "DOOR_TOO_NARROW"));
        assertFalse("a guest never submits the host's floor",
                FieldSetupFlow.canSubmit(FieldSetupFlow.Stage.WAITING_FOR_HOST, null));
        assertFalse("there is nothing left to submit once it is accepted",
                FieldSetupFlow.canSubmit(FieldSetupFlow.Stage.READY, null));
    }

    @Test
    public void everyStageSaysSomethingToThePlayer() {
        for (FieldSetupFlow.Stage stage : FieldSetupFlow.Stage.values()) {
            assertFalse(stage.name(), FieldSetupFlow.status(stage).isEmpty());
        }
    }
}
