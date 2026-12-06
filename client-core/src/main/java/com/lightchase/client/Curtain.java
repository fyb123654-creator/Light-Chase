package com.lightchase.client;

/**
 * The page-change curtain: it sinks to opaque before a page swaps, holds long enough for the new
 * page's entrance to settle, and lifts again. Only a page change does this - a press is a personal
 * action whose result the player must see, while the curtain hides a change of scene.
 *
 * <p>The swap happens exactly once per cycle, on the frame the curtain becomes opaque; the caller
 * asks for it by checking {@link #update(float)}. Nothing else in here knows about pages.
 */
final class Curtain {

    /** It tops out below 1 so the switch itself never flashes the full white background. */
    static final float PEAK = 1f;

    private static final int IDLE = 0;
    private static final int SINKING = 1;
    private static final int HOLDING = 2;
    private static final int LIFTING = 3;

    private int phase = IDLE;
    private float sink;
    private float hold;
    private float lift;
    private float t;

    /** Drops the curtain if it is idle; a shorter cycle is used when entering a countdown. */
    void arm(boolean countdown) {
        if (phase != IDLE) {
            return;
        }
        sink = countdown ? 0.16f : 0.26f;
        hold = countdown ? 0.08f : 0.26f;
        lift = countdown ? 0.40f : 1.14f;
        phase = SINKING;
        t = 0f;
    }

    /**
     * Advances the curtain and reports whether the page may be swapped now.
     *
     * @return true on the single frame the curtain reached full opacity
     */
    boolean update(float dt) {
        switch (phase) {
            case SINKING:
                t += dt / sink;
                if (t >= 1f) {
                    phase = HOLDING;
                    t = 0f;
                    return true;
                }
                return false;
            case HOLDING:
                t += dt / hold;
                if (t >= 1f) {
                    phase = LIFTING;
                    t = 0f;
                }
                return false;
            case LIFTING:
                t += dt / lift;
                if (t >= 1f) {
                    phase = IDLE;
                    t = 0f;
                }
                return false;
            default:
                return false;
        }
    }

    /** Whether the curtain hides the screen, either fully or on its way in or out. */
    boolean busy() {
        return phase != IDLE;
    }

    /** 0..1 opacity of the cover for this frame. */
    float alpha() {
        switch (phase) {
            case SINKING:
                return PEAK * UiAnim.smooth(t);
            case HOLDING:
                return PEAK;
            case LIFTING:
                return PEAK * (1f - UiAnim.smooth(t));
            default:
                return 0f;
        }
    }

    /** Back to idle, for a from-scratch reset. */
    void reset() {
        phase = IDLE;
        t = 0f;
    }
}
