package com.lightchase.contracts;

/** One currently active effect and its exclusive end tick. */
public final class EffectView {
    public final EffectType type;
    public final long untilTick;

    public EffectView(EffectType type, long untilTick) {
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        if (untilTick < 0) {
            throw new IllegalArgumentException("untilTick must be >= 0");
        }
        this.type = type;
        this.untilTick = untilTick;
    }
}
