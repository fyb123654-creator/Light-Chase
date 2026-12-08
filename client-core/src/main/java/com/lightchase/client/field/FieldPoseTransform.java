package com.lightchase.client.field;

import com.lightchase.contracts.field.PointM;

/**
 * Turns what the phone measures into the floor plan's own coordinates.
 *
 * <p>ARCore reports metres in its own session frame; the floor plan is in the printed reference
 * image's frame. They differ by the spot the host stood on when they started and by the yaw of the
 * reference image on the floor, so a raw pose is meaningless until both are applied.
 *
 * <p>Everything here is arithmetic on numbers the platform already produced, which is why it can be
 * checked without a phone: the platform classes only supply the two inputs.
 */
public final class FieldPoseTransform {

    private final double originX;
    private final double originY;
    private final double yawRad;

    /**
     * @param originX metres from the reference image along the floor's x axis
     * @param originY metres from the reference image along the floor's y axis
     * @param yawRad  how far the phone's x axis is rotated from the floor's x axis, counter clockwise
     */
    public FieldPoseTransform(double originX, double originY, double yawRad) {
        this.originX = originX;
        this.originY = originY;
        this.yawRad = yawRad;
    }

    /** A transform that maps the session frame straight onto the floor. */
    public static FieldPoseTransform identity() {
        return new FieldPoseTransform(0, 0, 0);
    }

    /** The point on the floor, in metres, of a session-frame position. */
    public PointM position(double sessionX, double sessionY) {
        double cos = Math.cos(yawRad);
        double sin = Math.sin(yawRad);
        return new PointM(originX + sessionX * cos - sessionY * sin,
                originY + sessionX * sin + sessionY * cos);
    }

    /** A session-frame bearing, in the floor's frame, wrapped into [0, 2π). */
    public double heading(double sessionHeadingRad) {
        double h = (sessionHeadingRad + yawRad) % (Math.PI * 2);
        return h < 0 ? h + Math.PI * 2 : h;
    }

    /**
     * Fits the transform from a calibration: the phone stood at {@code hostPoint} facing
     * {@code hostHeading}, and the session frame said {@code sessionX, sessionY, sessionHeading}.
     *
     * <p>This is the on-site step in the plan: the host puts the phone on a known spot, points it
     * along a known edge, and taps once.
     */
    public static FieldPoseTransform fromCalibration(PointM hostPoint, double hostHeading,
                                                     double sessionX, double sessionY,
                                                     double sessionHeading) {
        double yaw = hostHeading - sessionHeading;
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        // Undo the rotation so the measured point lands on the host's spot.
        double rotatedX = sessionX * cos - sessionY * sin;
        double rotatedY = sessionX * sin + sessionY * cos;
        return new FieldPoseTransform(hostPoint.x() - rotatedX, hostPoint.y() - rotatedY, yaw);
    }
}
