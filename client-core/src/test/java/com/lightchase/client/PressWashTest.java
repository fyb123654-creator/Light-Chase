package com.lightchase.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The button wash: fills to white once, reports it, and falls back on its own. */
public class PressWashTest {

    private static final float DT = 1f / 60f;

    @Test
    public void idleWashIsTransparent() {
        PressWash wash = new PressWash(10);
        assertFalse(wash.busy());
        assertEquals(0f, wash.alphaOf(0), 1e-6f);
        assertEquals(-1, wash.update(DT));
    }

    @Test
    public void aPressReportsReachingWhiteExactlyOnce() {
        PressWash wash = new PressWash(10);
        wash.start(2);

        int reports = 0;
        int reportedId = -1;
        for (int frame = 0; frame < 200; frame++) {
            int id = wash.update(DT);
            if (id >= 0) {
                reports++;
                reportedId = id;
            }
        }
        assertEquals(1, reports);
        assertEquals(2, reportedId);
        assertFalse("the wash must settle", wash.busy());
        assertEquals(0f, wash.alphaOf(2), 1e-6f);
    }

    @Test
    public void theSettledSlotIsHandedOverOnce() {
        PressWash wash = new PressWash(10);
        wash.start(4);
        int settlеts = 0;
        int last = -1;
        for (int frame = 0; frame < 200; frame++) {
            wash.update(DT);
            int settled = wash.takeSettled();
            if (settled >= 0) {
                settlеts++;
                last = settled;
            }
        }
        assertEquals(1, settlеts);
        assertEquals(4, last);
    }

    @Test
    public void startingAnAlreadyFillingSlotDoesNotRestartIt() {
        PressWash wash = new PressWash(10);
        wash.start(1);
        for (int frame = 0; frame < 6; frame++) wash.update(DT);
        float midway = wash.alphaOf(1);
        wash.start(1);
        assertTrue("the fill must not jump back to zero", wash.alphaOf(1) >= midway - 1e-6f);
    }

    @Test
    public void theWashRisesThenFalls() {
        PressWash wash = new PressWash(10);
        wash.start(0);
        float previous = 0f;
        boolean peaked = false;
        for (int frame = 0; frame < 200 && wash.busy(); frame++) {
            float a = wash.alphaOf(0);
            if (!peaked && a >= 0.999f) {
                peaked = true;
            } else if (peaked) {
                assertTrue("after white it may only get lighter", a <= previous + 0.01f);
            } else {
                assertTrue("it must not dip while filling", a >= previous - 1e-6f);
            }
            previous = a;
            wash.update(DT);
        }
        assertTrue(peaked);
    }

    @Test
    public void resetDropsEveryPressInFlight() {
        PressWash wash = new PressWash(10);
        wash.start(3);
        wash.start(5);
        wash.update(DT);
        wash.reset();
        assertFalse(wash.busy());
        assertEquals(0f, wash.alphaOf(3), 1e-6f);
        assertEquals(0f, wash.alphaOf(5), 1e-6f);
    }

    @Test
    public void thePulseFadesOnItsOwn() {
        PressWash wash = new PressWash(10);
        wash.pulse(6);
        wash.update(DT);            // the envelope starts at zero on the frame of the tap
        assertTrue(wash.pulseOf(6) > 0f);
        assertEquals(0f, wash.pulseOf(7), 1e-6f);
        for (int frame = 0; frame < 60; frame++) wash.update(DT);
        assertEquals(0f, wash.pulseOf(6), 1e-6f);
    }
}
