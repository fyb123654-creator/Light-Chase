package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** A hold fires once, and only when the bar actually filled. */
public class HoldBarTest {

    @Test
    public void aFullHoldFiresExactlyOnce() {
        HoldBar bar = new HoldBar(1000);

        for (int i = 0; i < 10; i++) {
            bar.press(100);
        }

        assertTrue("ten frames of one hundred milliseconds is one second", bar.complete());
        assertTrue(bar.consumeFired());
        assertFalse("the same hold must not fire twice", bar.consumeFired());
    }

    @Test
    public void lettingGoEarlyMakesTheBarFallBack() {
        HoldBar bar = new HoldBar(1000);
        bar.press(600);
        bar.release();

        assertEquals("the bar starts falling from where it was", 0.6f, bar.progress01(), 1e-6);
        assertFalse(bar.complete());

        bar.settle(100);                       // a quarter of a second empties it
        assertEquals(0.2f, bar.progress01(), 1e-6);
        bar.settle(100);
        assertEquals(0f, bar.progress01(), 1e-6);
    }

    @Test
    public void aHeldBarDoesNotFallWhileTheFingerIsDown() {
        HoldBar bar = new HoldBar(1000);
        bar.press(400);
        bar.settle(200);

        assertEquals(0.4f, bar.progress01(), 1e-6);
    }

    @Test
    public void theBarNeverOvershoots() {
        HoldBar bar = new HoldBar(500);
        bar.press(5000);

        assertEquals(1f, bar.progress01(), 1e-6);
        assertTrue(bar.consumeFired());
    }

    @Test
    public void progressIsAFractionOfTheRequiredTime() {
        HoldBar bar = new HoldBar(2000);
        bar.press(500);

        assertEquals(0.25f, bar.progress01(), 1e-6);
        assertTrue(bar.pressing());
        assertFalse(bar.complete());
    }

    @Test
    public void aZeroOrNegativeStepChangesNothing() {
        HoldBar bar = new HoldBar(300);
        bar.press(0);
        bar.press(-50);

        assertEquals(0f, bar.progress01(), 1e-6);
    }
}
