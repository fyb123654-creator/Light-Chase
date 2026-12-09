package com.lightchase.game.field;

import com.lightchase.game.core.MatchWorld;

import java.util.ArrayList;
import java.util.List;

/**
 * Metric field geometry behind the same {@link MatchWorld} contract the classic
 * grid uses. It deliberately contains no match rules, timing or task state.
 *
 * <p>Ported from the v3 prototype and adapted to main's field stack: the prototype
 * modelled every wall as a capsule (round caps of half the wall thickness), while the
 * field engine {@link FieldBandCompiler}/{@code FieldPlanar} models a validated wall as
 * a flat-ended opaque band, split at every door gap. A {@link Segment} handed to this
 * world is exactly one compiled band of the uniform {@link FieldRules#wallThicknessMm()},
 * so standing and sight blocking reproduce the legacy band predicates instead of
 * covering an extra half-thickness disc around every wall end/door jamb.
 *
 * <p>The numeric tolerance is {@link #EPS} = 1e-6 m, the same contact tolerance the
 * field geometry service uses ({@code FieldPlanar.EPS}); the v3 prototype used 1e-9.
 */
public final class FieldMatchWorld implements MatchWorld {
    /** Contact tolerance in metres, matching the field geometry service. */
    private static final double EPS = 1e-6;

    public record Point(double x, double y) {
    }

    public record Segment(Point a, Point b) {
    }

    /** One compiled opaque band: centre line a->b extruded to +/- halfWidth. */
    private record Band(double ax, double ay, double ux, double uy, double length,
                        double halfWidth) {
    }

    private final List<Point> boundary;
    private final List<Band> bands;

    public FieldMatchWorld(List<Point> boundary, List<Segment> walls, double wallThickness) {
        if (boundary == null || boundary.size() < 3) {
            throw new IllegalArgumentException("boundary must have at least three points");
        }
        if (walls == null) {
            throw new IllegalArgumentException("walls must not be null");
        }
        if (!Double.isFinite(wallThickness) || wallThickness <= 0) {
            throw new IllegalArgumentException("wallThickness must be positive");
        }
        this.boundary = List.copyOf(boundary);
        double halfWidth = wallThickness / 2.0;
        List<Band> compiled = new ArrayList<>(walls.size());
        for (Segment wall : walls) {
            if (wall == null || wall.a() == null || wall.b() == null) {
                throw new IllegalArgumentException("walls must not contain null segments");
            }
            double ax = wall.a().x();
            double ay = wall.a().y();
            double bx = wall.b().x();
            double by = wall.b().y();
            if (!Double.isFinite(ax) || !Double.isFinite(ay)
                    || !Double.isFinite(bx) || !Double.isFinite(by)) {
                throw new IllegalArgumentException("wall coordinates must be finite");
            }
            double dx = bx - ax;
            double dy = by - ay;
            double length = Math.hypot(dx, dy);
            double ux = length <= EPS ? 1.0 : dx / length;
            double uy = length <= EPS ? 0.0 : dy / length;
            compiled.add(new Band(ax, ay, ux, uy, length, halfWidth));
        }
        this.bands = List.copyOf(compiled);
    }

    /**
     * Standing rule: the map boundary is closed (a point on it is inside), while a
     * circle of {@code radius} must not overlap any opaque band. The field engine
     * classifies poses without a player radius; the shared bridge supplies a
     * micrometre radius, so this is the legacy point predicate in practice.
     */
    @Override
    public boolean canStand(double x, double y, double radius) {
        if (!Double.isFinite(x) || !Double.isFinite(y)
                || !Double.isFinite(radius) || radius < 0) {
            return false;
        }
        if (!insideBoundary(x, y)) {
            return false;
        }
        for (Band band : bands) {
            if (distanceToBand(band, x, y) <= radius + EPS) {
                return false;
            }
        }
        return true;
    }

    /**
     * Police beam: range and half-angle around the aim, then the same opaque band
     * occlusion the field engine uses. A beam that only touches a band edge counts as
     * blocked, matching the closed-band contract.
     */
    @Override
    public boolean inBeam(
            double policeX, double policeY, double policeHeadingRad,
            double thiefX, double thiefY, double range, double halfAngleRad) {
        double dx = thiefX - policeX;
        double dy = thiefY - policeY;
        double length = Math.hypot(dx, dy);
        if (length > range + EPS) {
            return false;
        }
        if (length > EPS) {
            double delta = Math.atan2(dy, dx) - policeHeadingRad;
            delta = Math.atan2(Math.sin(delta), Math.cos(delta));
            if (Math.abs(delta) > halfAngleRad + EPS) {
                return false;
            }
        }
        return !segmentBlocked(policeX, policeY, thiefX, thiefY);
    }

    /**
     * Thief observation of the police. The legacy field engine only compares the Euclidean
     * distance between the two actors with {@code rules.observationRangeM()} (range only,
     * walls ignored); {@link FieldMatchBridge} maps that range to a square view of
     * {@code 2R x 2R}, whose inscribed circle of radius {@code min(halfWidth, halfHeight)} = R
     * is exactly the legacy observable area. The square corners therefore stay unobservable.
     * The classic grid world keeps its rectangular {@code inViewRect}.
     */
    @Override
    public boolean inViewRect(
            double thiefX, double thiefY,
            double policeX, double policeY,
            double halfWidth, double halfHeight) {
        double radius = Math.min(halfWidth, halfHeight);
        if (!Double.isFinite(radius) || radius < 0.0) {
            return false;
        }
        return Math.hypot(policeX - thiefX, policeY - thiefY) <= radius + EPS;
    }

    /**
     * Closed segment versus the flat opaque bands. Touching a band edge, corner or door
     * jamb counts as blocked, exactly like {@code FieldPlanar.segmentBlocked}.
     */
    @Override
    public boolean segmentBlocked(double x1, double y1, double x2, double y2) {
        if (!Double.isFinite(x1) || !Double.isFinite(y1)
                || !Double.isFinite(x2) || !Double.isFinite(y2)) {
            return true;
        }
        for (Band band : bands) {
            if (segmentHitsBand(band, x1, y1, x2, y2)) {
                return true;
            }
        }
        return false;
    }

    private boolean insideBoundary(double x, double y) {
        boolean inside = false;
        for (int i = 0, j = boundary.size() - 1; i < boundary.size(); j = i++) {
            Point a = boundary.get(j);
            Point b = boundary.get(i);
            if (onSegment(x, y, a, b)) {
                return true;
            }
            boolean crosses = (a.y() > y) != (b.y() > y)
                    && x < (b.x() - a.x()) * (y - a.y()) / (b.y() - a.y()) + a.x();
            if (crosses) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static boolean onSegment(double x, double y, Point a, Point b) {
        double dx = b.x() - a.x();
        double dy = b.y() - a.y();
        double length = Math.hypot(dx, dy);
        if (length <= EPS) {
            return Math.hypot(x - a.x(), y - a.y()) <= EPS;
        }
        double cross = dx * (y - a.y()) - dy * (x - a.x());
        if (Math.abs(cross) / length > EPS) {
            return false;
        }
        return x >= Math.min(a.x(), b.x()) - EPS && x <= Math.max(a.x(), b.x()) + EPS
                && y >= Math.min(a.y(), b.y()) - EPS && y <= Math.max(a.y(), b.y()) + EPS;
    }

    /** Distance from a point to the closed flat band rectangle. */
    private static double distanceToBand(Band band, double x, double y) {
        double px = x - band.ax();
        double py = y - band.ay();
        if (band.length() <= EPS) {
            return Math.max(0.0, Math.hypot(px, py) - band.halfWidth());
        }
        double along = px * band.ux() + py * band.uy();
        double normal = -px * band.uy() + py * band.ux();
        double clampedAlong = Math.max(0.0, Math.min(band.length(), along));
        double clampedNormal = Math.max(-band.halfWidth(), Math.min(band.halfWidth(), normal));
        return Math.hypot(along - clampedAlong, normal - clampedNormal);
    }

    /** Closed segment versus one flat band, in band-local coordinates. */
    private static boolean segmentHitsBand(Band band, double x1, double y1, double x2, double y2) {
        if (band.length() <= EPS) {
            return pointSegmentDistance(band.ax(), band.ay(), x1, y1, x2, y2)
                    <= band.halfWidth() + EPS;
        }
        double px1 = x1 - band.ax();
        double py1 = y1 - band.ay();
        double px2 = x2 - band.ax();
        double py2 = y2 - band.ay();
        double startAlong = px1 * band.ux() + py1 * band.uy();
        double startNormal = -px1 * band.uy() + py1 * band.ux();
        double endAlong = px2 * band.ux() + py2 * band.uy();
        double endNormal = -px2 * band.uy() + py2 * band.ux();

        double enter = 0.0;
        double leave = 1.0;
        double[] start = {startAlong, startNormal};
        double[] delta = {endAlong - startAlong, endNormal - startNormal};
        double[] low = {0.0, -band.halfWidth()};
        double[] high = {band.length(), band.halfWidth()};
        for (int axis = 0; axis < 2; axis++) {
            if (Math.abs(delta[axis]) <= 1e-12) {
                if (start[axis] < low[axis] - EPS || start[axis] > high[axis] + EPS) {
                    return false;
                }
                continue;
            }
            double tLow = (low[axis] - start[axis]) / delta[axis];
            double tHigh = (high[axis] - start[axis]) / delta[axis];
            if (tLow > tHigh) {
                double swap = tLow;
                tLow = tHigh;
                tHigh = swap;
            }
            enter = Math.max(enter, tLow);
            leave = Math.min(leave, tHigh);
            if (enter > leave + 1e-12) {
                return false;
            }
        }
        return true;
    }

    private static double pointSegmentDistance(double px, double py,
                                               double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double lengthSq = dx * dx + dy * dy;
        if (lengthSq <= EPS * EPS) {
            return Math.hypot(px - x1, py - y1);
        }
        double t = ((px - x1) * dx + (py - y1) * dy) / lengthSq;
        t = Math.max(0.0, Math.min(1.0, t));
        return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
    }
}
