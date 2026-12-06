package com.lightchase.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The page-change curtain: one swap per cycle, and the timings it promises. */
public class CurtainTest {

    private static final float DT = 1f / 60f;

    @Test
    public void idleCurtainIsTransparentAndIdle() {
        Curtain curtain = new Curtain();
        assertFalse(curtain.busy());
        assertEquals(0f, curtain.alpha(), 1e-6f);
        assertFalse(curtain.update(DT));
    }

    @Test
    public void theSwapHappensExactlyOncePerCycle() {
        Curtain curtain = new Curtain();
        curtain.arm(false);
        assertTrue(curtain.busy());

        int swaps = 0;
        for (int frame = 0; frame < 300 && curtain.busy(); frame++) {
            if (curtain.update(DT)) swaps++;
        }
        assertEquals(1, swaps);
        assertFalse("the curtain must end idle", curtain.busy());
    }

    @Test
    public void alphaRisesHoldsThenFalls() {
        Curtain curtain = new Curtain();
        curtain.arm(false);

        float previous = 0f;
        boolean sawPeak = false;
        for (int frame = 0; frame < 300 && curtain.busy(); frame++) {
            float a = curtain.alpha();
            boolean justReachedPeak = !sawPeak && a >= 0.999f;
            if (justReachedPeak) {
                sawPeak = true;
            } else if (sawPeak) {
                assertTrue("after the peak it may only get lighter", a <= previous + 0.01f);
            } else {
                assertTrue("alpha must not dip while sinking", a >= previous - 1e-6f);
            }
            previous = a;
            curtain.update(DT);
        }
        assertTrue("the curtain never reached full opacity", sawPeak);
    }

    @Test
    public void anArmedCurtainIgnoresASecondArm() {
        Curtain curtain = new Curtain();
        curtain.arm(false);
        for (int frame = 0; frame < 5; frame++) curtain.update(DT);
        curtain.arm(true);          // must not restart or shorten the cycle
        int swaps = 0;
        for (int frame = 0; frame < 300 && curtain.busy(); frame++) {
            if (curtain.update(DT)) swaps++;
        }
        assertEquals(1, swaps);
    }

    @Test
    public void countdownCycleIsShorterThanAPageChange() {
        assertEquals(true, framesUntilLifted(true) < framesUntilLifted(false));
    }

    @Test
    public void resetStopsACycleInProgress() {
        Curtain curtain = new Curtain();
        curtain.arm(false);
        curtain.update(DT);
        curtain.reset();
        assertFalse(curtain.busy());
        assertEquals(0f, curtain.alpha(), 1e-6f);
    }

    private static int framesUntilLifted(boolean countdown) {
        Curtain curtain = new Curtain();
        curtain.arm(countdown);
        int frames = 0;
        while (curtain.busy() && frames < 1000) {
            curtain.update(DT);
            frames++;
        }
        return frames;
    }
}
