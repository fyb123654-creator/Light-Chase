package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The drawn beam must answer exactly the question the authority asks. */
public class FieldSectorTest {

    private static final double HALF = Math.toRadians(30);
    private static final double RANGE = 12.0;

    @Test
    public void aTargetStraightAheadIsInside() {
        assertTrue(FieldSector.contains(0, 0, 0, RANGE, HALF, 5, 0));
    }

    @Test
    public void aTargetBehindIsOutside() {
        assertFalse(FieldSector.contains(0, 0, 0, RANGE, HALF, -5, 0));
    }

    @Test
    public void aTargetBeyondTheRangeIsOutside() {
        assertFalse(FieldSector.contains(0, 0, 0, RANGE, HALF, 12.5, 0));
    }

    @Test
    public void theEdgeOfTheConeCountsAsInside() {
        double edge = RANGE * Math.cos(HALF);
        double y = RANGE * Math.sin(HALF);
        assertTrue(FieldSector.contains(0, 0, 0, RANGE, HALF, edge * 0.5, y * 0.5));
    }

    @Test
    public void justOutsideTheHalfAngleIsRefused() {
        double bearing = HALF + Math.toRadians(2);
        assertFalse(FieldSector.contains(0, 0, 0, RANGE, HALF,
                Math.cos(bearing) * 5, Math.sin(bearing) * 5));
    }

    @Test
    public void theShortestDifferenceCrossesZeroWithoutWrappingTheWrongWay() {
        double nearZero = Math.toRadians(1);
        double nearFull = Math.toRadians(359);

        assertEquals(Math.toRadians(2), Math.abs(FieldSector.shortestDiff(nearZero, nearFull)), 1e-9);
        assertTrue("a heading of 359 must still see a target at 1 degree",
                FieldSector.contains(0, 0, nearFull, RANGE, HALF,
                        Math.cos(nearZero) * 5, Math.sin(nearZero) * 5));
    }

    @Test
    public void theFanStartsAtTheApexAndEndsOnTheArc() {
        float[] fan = FieldSector.fan(1, 2, 0, 4, HALF, 8);

        assertEquals(1f, fan[0], 1e-6f);
        assertEquals(2f, fan[1], 1e-6f);
        assertEquals((8 + 2) * 2, fan.length);
        float lastX = fan[fan.length - 2];
        float lastY = fan[fan.length - 1];
        assertEquals(4 * Math.cos(HALF), lastX - 1, 1e-4);
        assertEquals(4 * Math.sin(HALF), lastY - 2, 1e-4);
    }
}
