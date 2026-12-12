package com.lightchase.client;

/**
 * The white wash that plays on a button press: it fills to white, then falls back on its own.
 * Reaching white is what sends the request, so the state machine reports that moment instead of
 * running actions itself.
 *
 * <p>Ten slots, numbered by the caller: 0 JOIN, 1 BACK TO LOBBY, 2 SCENARIO, 3 MODE, 4..6 the
 * connection fields, 8 CREATE and 9 QUIT.
 */
final class PressWash {

    /** Seconds to fill; the fall back uses the same duration played backwards. */
    static final float UP = 0.20f;
    static final float DOWN = 0.20f;

    private static final float PULSE_SECONDS = 0.45f;

    private final float[] level;
    private final boolean[] filling;
    private final boolean[] falling;

    private int pulseId = -1;
    private float pulseT;
    private int settled = -1;

    PressWash(int slots) {
        level = new float[slots];
        filling = new boolean[slots];
        falling = new boolean[slots];
    }

    boolean pending(int id) {
        return filling[id];
    }

    /** Starts the fill for a slot; a slot already filling is left alone. */
    void start(int id) {
        if (filling[id]) {
            return;
        }
        filling[id] = true;
        falling[id] = false;
        level[id] = 0f;
    }

    /** 0..1 wash strength: 1 means the slab has gone fully white. */
    float alphaOf(int id) {
        return UiAnim.smooth(Math.min(1f, level[id]));
    }

    /** 0..1 envelope of the short pulse a secondary action plays when it is tapped. */
    float pulseOf(int id) {
        if (pulseId != id) {
            return 0f;
        }
        return (float) Math.sin(Math.PI * Math.min(1f, pulseT / PULSE_SECONDS));
    }

    /** True while any press is in flight, in either direction. */
    boolean busy() {
        for (int i = 0; i < level.length; i++) {
            if (filling[i] || falling[i]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Advances every slot by one frame.
     *
     * @return the slot that has just reached white, or -1; the caller sends the request there
     */
    int update(float dt) {
        int reached = -1;
        for (int i = 0; i < level.length; i++) {
            if (filling[i]) {
                level[i] = Math.min(1f, level[i] + dt / UP);
                if (level[i] >= 1f) {
                    // Reaching white sends the request; the return trip is the same wash played
                    // backwards, and the room may answer while it runs.
                    filling[i] = false;
                    falling[i] = true;
                    if (reached < 0) {
                        reached = i;
                    }
                }
            } else if (falling[i]) {
                level[i] = Math.max(0f, level[i] - dt / DOWN);
                if (level[i] <= 0f) {
                    level[i] = 0f;
                    falling[i] = false;
                    settled = i;
                }
            }
        }
        if (pulseId >= 0) {
            pulseT += dt;
            if (pulseT > PULSE_SECONDS + 0.05f) {
                pulseId = -1;
            }
        }
        return reached;
    }

    /** The slot whose fall back has just finished since the last call, or -1. */
    int takeSettled() {
        int id = settled;
        settled = -1;
        return id;
    }

    /** Fires the short pulse on a slot, replacing any pulse already running. */
    void pulse(int id) {
        pulseId = id;
        pulseT = 0f;
    }

    /** Drops every press in flight, for a from-scratch reset. */
    void reset() {
        for (int i = 0; i < level.length; i++) {
            level[i] = 0f;
            filling[i] = false;
            falling[i] = false;
        }
        pulseId = -1;
        pulseT = 0f;
        settled = -1;
    }
}
