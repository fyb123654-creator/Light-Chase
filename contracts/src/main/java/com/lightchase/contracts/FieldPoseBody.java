package com.lightchase.contracts;

/** One pose sample from a real-world client. Invalid samples keep the last valid position. */
public final class FieldPoseBody {
    public final double x;
    public final double y;
    public final double headingRad;
    public final boolean valid;

    public FieldPoseBody(double x, double y, double headingRad, boolean valid) {
        this.x = x;
        this.y = y;
        this.headingRad = headingRad;
        this.valid = valid;
    }
}
