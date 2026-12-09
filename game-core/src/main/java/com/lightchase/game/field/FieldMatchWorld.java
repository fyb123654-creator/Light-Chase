package com.lightchase.game.field;

import com.lightchase.game.core.MatchWorld;

import java.util.List;

/**
 * Metric field geometry behind the same {@link MatchWorld} contract the classic
 * grid uses. It deliberately contains no match rules, timing or task state.
 */
public final class FieldMatchWorld implements MatchWorld {
    private static final double EPS = 1e-9;

    public record Point(double x, double y) {
    }

    public record Segment(Point a, Point b) {
    }

    private final List<Point> boundary;
    private final List<Segment> walls;
    private final double wallHalfThickness;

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
        this.walls = List.copyOf(walls);
        this.wallHalfThickness = wallThickness / 2.0;
    }

    @Override
    public boolean canStand(double x, double y, double radius) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || radius < 0) {
            return false;
        }
        if (!insideBoundary(x, y)) {
            return false;
        }
        Point point = new Point(x, y);
        for (Segment wall : walls) {
            if (pointSegmentDistance(point, wall.a(), wall.b())
                    < wallHalfThickness + radius - EPS) {
                return false;
            }
        }
        return true;
    }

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

    @Override
    public boolean inViewRect(
            double thiefX, double thiefY,
            double policeX, double policeY,
            double halfWidth, double halfHeight) {
        return Math.abs(policeX - thiefX) <= halfWidth + EPS
                && Math.abs(policeY - thiefY) <= halfHeight + EPS;
    }

    @Override
    public boolean segmentBlocked(double x1, double y1, double x2, double y2) {
        Segment sight = new Segment(new Point(x1, y1), new Point(x2, y2));
        for (Segment wall : walls) {
            if (segmentDistance(sight.a(), sight.b(), wall.a(), wall.b())
                    <= wallHalfThickness + EPS) {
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
        double cross = (b.x() - a.x()) * (y - a.y()) - (b.y() - a.y()) * (x - a.x());
        if (Math.abs(cross) > EPS) {
            return false;
        }
        return x >= Math.min(a.x(), b.x()) - EPS && x <= Math.max(a.x(), b.x()) + EPS
                && y >= Math.min(a.y(), b.y()) - EPS && y <= Math.max(a.y(), b.y()) + EPS;
    }

    private static double segmentDistance(Point a, Point b, Point c, Point d) {
        if (segmentsIntersect(a, b, c, d)) {
            return 0.0;
        }
        return Math.min(
                Math.min(pointSegmentDistance(a, c, d), pointSegmentDistance(b, c, d)),
                Math.min(pointSegmentDistance(c, a, b), pointSegmentDistance(d, a, b)));
    }

    private static double pointSegmentDistance(Point p, Point a, Point b) {
        double dx = b.x() - a.x();
        double dy = b.y() - a.y();
        double lengthSq = dx * dx + dy * dy;
        if (lengthSq <= EPS) {
            return Math.hypot(p.x() - a.x(), p.y() - a.y());
        }
        double t = ((p.x() - a.x()) * dx + (p.y() - a.y()) * dy) / lengthSq;
        t = Math.max(0.0, Math.min(1.0, t));
        return Math.hypot(p.x() - (a.x() + t * dx), p.y() - (a.y() + t * dy));
    }

    private static boolean segmentsIntersect(Point a, Point b, Point c, Point d) {
        double o1 = cross(a, b, c);
        double o2 = cross(a, b, d);
        double o3 = cross(c, d, a);
        double o4 = cross(c, d, b);
        if (Math.abs(o1) <= EPS && onSegment(c.x(), c.y(), a, b)) return true;
        if (Math.abs(o2) <= EPS && onSegment(d.x(), d.y(), a, b)) return true;
        if (Math.abs(o3) <= EPS && onSegment(a.x(), a.y(), c, d)) return true;
        if (Math.abs(o4) <= EPS && onSegment(b.x(), b.y(), c, d)) return true;
        return (o1 > 0) != (o2 > 0) && (o3 > 0) != (o4 > 0);
    }

    private static double cross(Point a, Point b, Point p) {
        return (b.x() - a.x()) * (p.y() - a.y()) - (b.y() - a.y()) * (p.x() - a.x());
    }
}
