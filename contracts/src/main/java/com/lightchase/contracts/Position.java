package com.lightchase.contracts;

/** Immutable map position used by portal definitions and transit views. */
public final class Position {
    public final double x;
    public final double y;

    public Position(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Position must be finite");
        }
        this.x = x;
        this.y = y;
    }
}
