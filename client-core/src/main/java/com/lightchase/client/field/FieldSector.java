package com.lightchase.client.field;

/**
 * The police beam as a flat sector: apex at the player, {@code range} metres long, {@code halfAngle}
 * either side of the heading. It is the same shape the authority tests, so what the screen shows is
 * what the rules measure.
 *
 * <p>Angles are radians measured the same way the contract measures heading: counter clockwise
 * from +x, wrapped into [0, 2π). The shortest difference is used, so a heading of 359° and a target
 * at 1° are two degrees apart and not 358.
 */
public final class FieldSector {

    private FieldSector() {
    }

    /** Signed shortest difference between two angles, in (-π, π]. */
    public static double shortestDiff(double a, double b) {
        double d = (a - b) % (Math.PI * 2);
        if (d <= -Math.PI) {
            d += Math.PI * 2;
        }
        if (d > Math.PI) {
            d -= Math.PI * 2;
        }
        return d;
    }

    /** True when the point is inside the sector, borders included. */
    public static boolean contains(double originX, double originY, double heading,
                                   double rangeM, double halfAngleRad, double x, double y) {
        double dx = x - originX;
        double dy = y - originY;
        double distance = Math.hypot(dx, dy);
        if (distance > rangeM) {
            return false;
        }
        if (distance < 1e-9) {
            return true;                       // standing on the apex: always lit
        }
        double bearing = Math.atan2(dy, dx);
        return Math.abs(shortestDiff(bearing, heading)) <= halfAngleRad;
    }

    /**
     * The outline of the sector as a triangle fan: apex first, then the arc from
     * {@code heading - halfAngle} to {@code heading + halfAngle}.
     *
     * @param segments how many arc steps; 24 is smooth enough at phone sizes
     */
    public static float[] fan(double originX, double originY, double heading,
                              double rangeM, double halfAngleRad, int segments) {
        int steps = Math.max(2, segments);
        float[] points = new float[(steps + 2) * 2];
        points[0] = (float) originX;
        points[1] = (float) originY;
        for (int i = 0; i <= steps; i++) {
            double angle = heading - halfAngleRad + (2 * halfAngleRad) * i / steps;
            points[(i + 1) * 2] = (float) (originX + Math.cos(angle) * rangeM);
            points[(i + 1) * 2 + 1] = (float) (originY + Math.sin(angle) * rangeM);
        }
        return points;
    }
}
