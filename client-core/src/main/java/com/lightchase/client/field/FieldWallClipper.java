package com.lightchase.client.field;

import com.lightchase.contracts.field.PointMm;

import java.util.ArrayList;
import java.util.List;

/**
 * Cuts wall segments to a boundary. A wall that pokes outside the floor is not a wall the match
 * can use, and the boundary is the authority on what is inside: the same rule the server applies
 * when it compiles the map.
 */
public final class FieldWallClipper {

    private FieldWallClipper() {
    }

    /** The part of the segment {@code a}-{@code b} that lies inside the ring, as 0..1 spans. */
    public static List<double[]> spansInside(PointMm a, PointMm b, List<PointMm> ring) {
        List<double[]> spans = new ArrayList<>();
        if (a == null || b == null || ring == null || ring.size() < 3) {
            return spans;
        }
        double ax = a.xMm();
        double ay = a.yMm();
        double bx = b.xMm();
        double by = b.yMm();
        double dx = bx - ax;
        double dy = by - ay;
        if (Math.hypot(dx, dy) < 1.0) {
            return spans;
        }

        List<Double> cuts = new ArrayList<>();
        cuts.add(0.0);
        cuts.add(1.0);
        for (int i = 0; i < ring.size(); i++) {
            PointMm p = ring.get(i);
            PointMm q = ring.get((i + 1) % ring.size());
            Double t = intersection(ax, ay, dx, dy, p.xMm(), p.yMm(), q.xMm(), q.yMm());
            if (t != null) {
                cuts.add(t);
            }
        }
        cuts.sort(Double::compare);
        for (int i = 0; i + 1 < cuts.size(); i++) {
            double t0 = cuts.get(i);
            double t1 = cuts.get(i + 1);
            if (t1 - t0 < 1e-9) {
                continue;
            }
            double mx = ax + dx * (t0 + t1) / 2.0;
            double my = ay + dy * (t0 + t1) / 2.0;
            if (inside(mx, my, ring)) {
                spans.add(new double[]{t0, t1});
            }
        }
        return spans;
    }

    /** The stretch of wall that survives, or null when nothing of it is inside the ring. */
    public static PointMm[] clip(PointMm a, PointMm b, List<PointMm> ring) {
        List<double[]> spans = spansInside(a, b, ring);
        if (spans.isEmpty()) {
            return null;
        }
        double best = 0;
        double[] widest = spans.get(0);
        for (double[] span : spans) {
            if (span[1] - span[0] > best) {
                best = span[1] - span[0];
                widest = span;
            }
        }
        return new PointMm[]{lerp(a, b, widest[0]), lerp(a, b, widest[1])};
    }

    private static PointMm lerp(PointMm a, PointMm b, double t) {
        return new PointMm((int) Math.round(a.xMm() + (b.xMm() - a.xMm()) * t),
                (int) Math.round(a.yMm() + (b.yMm() - a.yMm()) * t));
    }

    /** Where the infinite line a+t*d crosses p-q, as a 0..1 t, or null when parallel. */
    private static Double intersection(double ax, double ay, double dx, double dy,
                                       double px, double py, double qx, double qy) {
        double ex = qx - px;
        double ey = qy - py;
        double denom = dx * ey - dy * ex;
        if (Math.abs(denom) < 1e-9) {
            return null;
        }
        double t = ((px - ax) * ey - (py - ay) * ex) / denom;
        double u = ((px - ax) * dy - (py - ay) * dx) / denom;
        if (t <= 0.0 || t >= 1.0 || u < 0.0 || u > 1.0) {
            return null;
        }
        return t;
    }

    /** Even-odd test: a point is inside when a ray to the right crosses the ring an odd number of times. */
    public static boolean inside(double x, double y, List<PointMm> ring) {
        boolean inside = false;
        for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
            double xi = ring.get(i).xMm();
            double yi = ring.get(i).yMm();
            double xj = ring.get(j).xMm();
            double yj = ring.get(j).yMm();
            boolean crosses = (yi > y) != (yj > y)
                    && x < (xj - xi) * (y - yi) / (yj - yi) + xi;
            if (crosses) {
                inside = !inside;
            }
        }
        return inside;
    }
}
