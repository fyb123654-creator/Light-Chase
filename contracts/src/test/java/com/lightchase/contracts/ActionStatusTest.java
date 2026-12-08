package com.lightchase.contracts;

import org.junit.Test;
import static org.junit.Assert.*;

public class ActionStatusTest {
    @Test
    public void pendingAndTerminalConstraintsEnforced() {
        ActionStatus pending = new ActionStatus("m1", 1, 0, "S1", ActionState.PENDING, null, null);
        assertEquals(ActionState.PENDING, pending.state);
        assertNull(pending.code);
        assertNull(pending.appliedTick);

        ActionStatus ok = new ActionStatus("m1", 1, 0, "S1", ActionState.SUCCEEDED, "OK", 42L);
        assertEquals(42L, ok.appliedTick.longValue());

        ActionStatus failedError = new ActionStatus("m1", 2, 1, "B1", ActionState.FAILED, "STALE_MATCH", null);
        assertNull(failedError.appliedTick);

        ActionStatus timedOut = new ActionStatus("m1", 3, 0, "S1", ActionState.TIMED_OUT, "ACTION_TIMEOUT", null);
        assertEquals("ACTION_TIMEOUT", timedOut.code);
    }

    @Test(expected = IllegalArgumentException.class)
    public void pendingRejectsCode() {
        new ActionStatus("m1", 1, 0, "S1", ActionState.PENDING, "OK", null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void succeededRequiresAppliedTick() {
        new ActionStatus("m1", 1, 0, "S1", ActionState.SUCCEEDED, "OK", null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void slotMustBeZeroOrOne() {
        new ActionStatus("m1", 1, 2, "S1", ActionState.PENDING, null, null);
    }
}
