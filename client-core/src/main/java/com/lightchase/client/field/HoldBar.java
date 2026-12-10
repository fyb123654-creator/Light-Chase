package com.lightchase.client.field;

/**
 * A button that only fires when it has been held long enough.
 *
 * <p>Every destructive or irreversible action in a field round is a hold: starting a drawing, ending
 * one, confirming a wall. A tap is too easy to do by accident with a phone in one hand and a
 * reference sheet in the other, so the same rule applies everywhere: the bar has to fill.
 *
 * <p>The bar is fed elapsed time rather than reading a clock, so it behaves the same at any frame
 * rate and can be checked without one.
 */
public final class HoldBar {

    private final long requiredMs;
    private long heldMs;
    private boolean fired;
    private boolean pressing;

    public HoldBar(long requiredMs) {
        this.requiredMs = Math.max(1, requiredMs);
    }

    public void press(long deltaMs) {
        if (fired || deltaMs <= 0) {
            return;
        }
        pressing = true;
        heldMs = Math.min(requiredMs, heldMs + deltaMs);
        if (heldMs >= requiredMs) {
            fired = true;
        }
    }

    /**
     * Letting go before the bar is full makes it fall back, and it does so over a few frames so the
     * player can see that the press did not take.
     */
    public void release() {
        pressing = false;
    }

    /** Falls back towards zero; call it every frame with the frame time. */
    public void settle(long deltaMs) {
        if (pressing || fired || deltaMs <= 0) {
            return;
        }
        heldMs = Math.max(0, heldMs - deltaMs * 4);      // a quarter of a second to empty
    }

    /** True exactly once, on the frame the bar filled. */
    public boolean consumeFired() {
        if (!fired) {
            return false;
        }
        fired = false;
        heldMs = 0;
        pressing = false;
        return true;
    }

    /** 0..1, for the progress ring. */
    public float progress01() {
        return heldMs / (float) requiredMs;
    }

    public boolean complete() {
        return fired;
    }

    public boolean pressing() {
        return pressing;
    }

    public long requiredMs() {
        return requiredMs;
    }

    public void reset() {
        heldMs = 0;
        fired = false;
        pressing = false;
    }
}
