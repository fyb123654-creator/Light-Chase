package com.lightchase.game.core;

import com.lightchase.contracts.Protection;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ProtectionTrackerTest {

    @Test
    public void invisibleThenImmuneThenNormal() {
        ProtectionTracker tracker = new ProtectionTracker();
        tracker.afterMark(10L, 45, 30);

        assertEquals(Protection.INVISIBLE, tracker.protection());
        assertEquals(45, tracker.remainingTicks(10L));
        assertEquals(0, tracker.remainingTicks(55L));

        assertFalse(tracker.refresh(54L));
        assertEquals(Protection.INVISIBLE, tracker.protection());

        assertFalse(tracker.refresh(55L));
        assertEquals(Protection.IMMUNE, tracker.protection());
        assertEquals(30, tracker.remainingTicks(55L));

        assertTrue(tracker.refresh(85L));
        assertEquals(Protection.NORMAL, tracker.protection());
        assertEquals(0, tracker.remainingTicks(85L));
    }

    @Test
    public void zeroLengthInvisibilityStillGivesImmunity() {
        ProtectionTracker tracker = new ProtectionTracker();
        tracker.afterMark(10L, 0, 30);

        assertEquals(Protection.IMMUNE, tracker.protection());
        assertEquals(10L, tracker.invisibleUntilTick());
        assertEquals(40L, tracker.immuneUntilTick());
        assertEquals(30, tracker.remainingTicks(10L));
    }

    @Test
    public void zeroLengthBothPhasesStayNormal() {
        ProtectionTracker tracker = new ProtectionTracker();
        tracker.afterMark(10L, 0, 0);

        assertEquals(Protection.NORMAL, tracker.protection());
        assertEquals(0, tracker.remainingTicks(10L));
    }

    @Test
    public void resetClearsBothDeadlines() {
        ProtectionTracker tracker = new ProtectionTracker();
        tracker.afterMark(10L, 45, 30);
        tracker.reset();

        assertEquals(Protection.NORMAL, tracker.protection());
        assertEquals(0L, tracker.invisibleUntilTick());
        assertEquals(0L, tracker.immuneUntilTick());
    }

    @Test
    public void refreshWhileNormalIsANoOp() {
        ProtectionTracker tracker = new ProtectionTracker();

        assertFalse(tracker.refresh(100L));
        assertEquals(Protection.NORMAL, tracker.protection());
        assertEquals(0, tracker.remainingTicks(100L));
    }
}
