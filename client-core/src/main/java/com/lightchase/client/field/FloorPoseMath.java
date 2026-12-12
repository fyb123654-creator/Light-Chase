package com.lightchase.client.field;

/**
 * Pure-JVM floor-plane coordinate helpers shared between Android ARCore tracking and unit tests.
 * ARCore local coordinates use right-handed meters where camera forward is {@code -Z} and right is
 * {@code +X}; this maps anchor-relative poses onto the 2D floor frame where {@code +Y} is forward.
 */
public final class FloorPoseMath {
    public static final double TWO_PI = Math.PI * 2.0;

    public record FloorPose(double x, double y, double headingRad) {}

    private FloorPoseMath() {}

    /** Rotation about world up that preserves the phone's horizontal forward direction. */
    public static double yawAboutUp(double forwardX, double forwardZ) {
        return Math.atan2(-forwardX, -forwardZ);
    }

    /** Close to vertical, the projected forward vector is too small for a stable heading. */
    public static boolean hasHorizontalHeading(double forwardX, double forwardZ) {
        return Math.hypot(forwardX, forwardZ) >= 0.1;
    }

    /**
     * Converts an anchor-relative translation ({@code relTx}, {@code relTz}) and camera forward
     * vector ({@code fwdX}, {@code fwdZ}) into 2D floor coordinates and heading in {@code [0, 2π)}.
     */
    public static FloorPose project(double relTx, double relTz, double fwdX, double fwdZ) {
        double x = relTx;
        double y = -relTz;
        double headingRad = wrap0To2Pi(Math.atan2(-fwdZ, fwdX));
        return new FloorPose(x, y, headingRad);
    }

    /** Wraps an arbitrary angle in radians into {@code [0, 2π)}. */
    public static double wrap0To2Pi(double rad) {
        if (!Double.isFinite(rad)) return 0.0;
        double wrapped = rad % TWO_PI;
        if (wrapped < 0.0) wrapped += TWO_PI;
        if (wrapped >= TWO_PI) wrapped -= TWO_PI;
        return wrapped == -0.0 ? 0.0 : wrapped;
    }
}
