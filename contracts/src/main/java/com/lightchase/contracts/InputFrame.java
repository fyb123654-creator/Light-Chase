package com.lightchase.contracts;

/** Continuous input frame. aimRad is police-only and null means "keep last angle". */
public final class InputFrame {
    public static final InputFrame ZERO = new InputFrame(0, 0, false, false);
    public final double moveX, moveY;
    public final Double aimRad;
    public final boolean interactHeld, dropPressed;

    /** Legacy constructor used by the base game and old tests. */
    public InputFrame(double x, double y, boolean held, boolean drop) {
        this(x, y, null, held, drop);
    }

    public InputFrame(double x, double y, Double aimRad, boolean held, boolean drop) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > 1 || Math.abs(y) > 1) {
            throw new IllegalArgumentException("Input must be finite and within [-1, 1]");
        }
        if (aimRad != null && (!Double.isFinite(aimRad)
                || aimRad < 0.0 || aimRad >= 2.0 * Math.PI)) {
            throw new IllegalArgumentException("aimRad must be finite and in [0, 2*pi)");
        }
        moveX = x;
        moveY = y;
        this.aimRad = aimRad;
        interactHeld = held;
        dropPressed = drop;
    }

    // Accessors keep the ported touch components source-compatible with the v2 prototype.
    public double moveX() { return moveX; }
    public double moveY() { return moveY; }
    public Double aimRad() { return aimRad; }
    public boolean interactHeld() { return interactHeld; }
    public boolean dropPressed() { return dropPressed; }
}
