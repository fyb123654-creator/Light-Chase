package com.lightchase.game.core;

import com.lightchase.contracts.Protection;

/**
 * Owns the post-mark protection window shared by classic and field matches.
 *
 * <p>The tracker only knows ticks and rule durations. It has no map, input or
 * match-result state, so both modes can use it without sharing their geometry.
 */
public final class ProtectionTracker {
    private Protection protection = Protection.NORMAL;
    private long invisibleUntilTick;
    private long immuneUntilTick;

    public Protection protection() {
        return protection;
    }

    public long invisibleUntilTick() {
        return invisibleUntilTick;
    }

    public long immuneUntilTick() {
        return immuneUntilTick;
    }

    /**
     * Advances the time window. Returns true when the protection changed from
     * INVISIBLE/IMMUNE back to NORMAL, which lets the caller clear a partial mark.
     */
    public boolean refresh(long atTick) {
        if (protection == Protection.NORMAL) {
            return false;
        }
        if (atTick >= immuneUntilTick) {
            reset();
            return true;
        }
        if (atTick >= invisibleUntilTick) {
            protection = Protection.IMMUNE;
        }
        return false;
    }

    /** Applies the protection window that follows a non-final mark. */
    public void afterMark(long markTick, int invisibleTicks, int immuneTicks) {
        if (invisibleTicks > 0) {
            protection = Protection.INVISIBLE;
            invisibleUntilTick = markTick + invisibleTicks;
            immuneUntilTick = invisibleUntilTick + immuneTicks;
        } else if (immuneTicks > 0) {
            protection = Protection.IMMUNE;
            invisibleUntilTick = markTick;
            immuneUntilTick = markTick + immuneTicks;
        } else {
            reset();
        }
    }

    /** Clears all protection, including after the final mark. */
    public void reset() {
        protection = Protection.NORMAL;
        invisibleUntilTick = 0L;
        immuneUntilTick = 0L;
    }

    public int remainingTicks(long tick) {
        if (protection == Protection.INVISIBLE) {
            return (int) Math.max(0L, invisibleUntilTick - tick);
        }
        if (protection == Protection.IMMUNE) {
            return (int) Math.max(0L, immuneUntilTick - tick);
        }
        return 0;
    }
}
