package com.lightchase.game.field;

import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PointMm;
import java.util.ArrayList;
import java.util.List;

/**
 * Planar predicates for the field map. All gameplay geometry runs in continuous metres with a
 * 1 micrometre tolerance; derived wall-band endpoints are never re-quantised.
 */
final class FieldPlanar {

    /** Numeric tolerance for contact tests (1e-6 m). */
    static final double EPS = 1e-6;
    private static final double TWO_PI = Math.PI * 2.0;

    private FieldPlanar() {
    }

    static PointM meters(PointMm point) {
        return new PointM(point.xMm() / 1000.0, point.yMm() / 1000.0);
    }

    static double distance(PointM a, PointM b) {
        return Math.hypot(b.x() - a.x(), b.y() - a.y());
    }

    /** Canonical field angle in [0, 2*PI). */
    static double normalizeAngle(double radians) {
        double value = radians % TWO_PI;
        if (value < 0.0) {
            value += TWO_PI;
        }
        if (value >= TWO_PI) {
            value -= TWO_PI;
        }
        return value;
    }

    /** Shortest absolute angle between a field aim and a target direction. */
    static double angleDelta(double aimRad, double targetRad) {
        double delta = targetRad - aimRad;
        return Math.abs(Math.atan2(Math.sin(delta), Math.cos(delta)));
    }

    /**
     * Point-in-polygon with the closed boundary counting as inside: a point is inside when it
     * lies on an edge, otherwise the even-odd ray rule decides.
     */
    static boolean pointInPolygon(List<PointMm> polygon, PointM point) {
        int size = polygon.size();
        for (int i = 0; i < size; i++) {
            PointM a = meters(polygon.get(i));
            PointM b = meters(polygon.get((i + 1) % size));
            if (pointOnSegment(a, b, point)) {
                return true;
            }
        }
        boolean inside = false;
        for (int i = 0, j = size - 1; i < size; j = i++) {
            double xi = polygon.get(i).xMm() / 1000.0;
            double yi = polygon.get(i).yMm() / 1000.0;
            double xj = polygon.get(j).xMm() / 1000.0;
            double yj = polygon.get(j).yMm() / 1000.0;
            if ((yi > point.y()) != (yj > point.y())) {
                double crossingX = (xj - xi) * (point.y() - yi) / (yj - yi) + xi;
                if (point.x() < crossingX) {
                    inside = !inside;
                }
            }
        }
        return inside;
    }

    private static boolean pointOnSegment(PointM a, PointM b, PointM point) {
        double dx = b.x() - a.x();
        double dy = b.y() - a.y();
        double lengthSq = dx * dx + dy * dy;
        if (lengthSq == 0.0) {
            return distance(a, point) <= EPS;
        }
        double t = ((point.x() - a.x()) * dx + (point.y() - a.y()) * dy) / lengthSq;
        if (t < -EPS || t > 1.0 + EPS) {
            return false;
        }
        double projectedX = a.x() + t * dx;
        double projectedY = a.y() + t * dy;
        return Math.hypot(point.x() - projectedX, point.y() - projectedY) <= EPS;
    }

    /**
     * True when the whole closed segment stays inside the polygon or on its boundary. Used to
     * validate wall centre lines, so it also accepts a wall drawn along the outer boundary and
     * rejects any part that leaves a concave boundary.
     */
    static boolean segmentInsideOrOnBoundary(List<PointMm> polygon, PointM from, PointM to) {
        double rx = to.x() - from.x();
        double ry = to.y() - from.y();
        double lengthSq = rx * rx + ry * ry;
        if (lengthSq <= EPS * EPS) {
            return pointInPolygon(polygon, from);
        }
        double length = Math.sqrt(lengthSq);
        List<Double> params = new ArrayList<>();
        params.add(0.0);
        params.add(1.0);
        int size = polygon.size();
        for (int i = 0; i < size; i++) {
            PointM c = meters(polygon.get(i));
            PointM d = meters(polygon.get((i + 1) % size));
            double sx = d.x() - c.x();
            double sy = d.y() - c.y();
            double denom = rx * sy - ry * sx;
            double qx = c.x() - from.x();
            double qy = c.y() - from.y();
            if (Math.abs(denom) > 1e-12) {
                double t = (qx * sy - qy * sx) / denom;
                double u = (qx * ry - qy * rx) / denom;
                if (t >= -EPS && t <= 1.0 + EPS && u >= -EPS && u <= 1.0 + EPS) {
                    params.add(clamp01(t));
                }
            } else {
                double cross = qx * ry - qy * rx;
                if (Math.abs(cross) <= EPS * length) {
                    double tc = (qx * rx + qy * ry) / lengthSq;
                    double td = ((d.x() - from.x()) * rx + (d.y() - from.y()) * ry) / lengthSq;
                    double low = Math.min(tc, td);
                    double high = Math.max(tc, td);
                    if (high >= 0.0 && low <= 1.0) {
                        params.add(clamp01(Math.max(low, 0.0)));
                        params.add(clamp01(Math.min(high, 1.0)));
                    }
                }
            }
        }
        params.sort(Double::compareTo);
        double previous = params.get(0);
        for (int i = 1; i < params.size(); i++) {
            double current = params.get(i);
            if (current - previous <= 1e-9) {
                previous = current;
                continue;
            }
            double mid = (previous + current) / 2.0;
            PointM sample = new PointM(from.x() + mid * rx, from.y() + mid * ry);
            if (!pointInPolygon(polygon, sample)) {
                return false;
            }
            previous = current;
        }
        return true;
    }

    static boolean pointInBand(OpaqueBand band, PointM point) {
        double[] local = toBandLocal(band, point);
        double length = bandLength(band);
        return local[0] >= -EPS
                && local[0] <= length + EPS
                && Math.abs(local[1]) <= band.halfWidthM() + EPS;
    }

    static boolean pointInAnyBand(List<OpaqueBand> bands, PointM point) {
        for (OpaqueBand band : bands) {
            if (pointInBand(band, point)) {
                return true;
            }
        }
        return false;
    }

    static boolean segmentBlocked(List<OpaqueBand> bands, PointM from, PointM to) {
        for (OpaqueBand band : bands) {
            if (segmentHitsBand(band, from, to)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Closed segment versus the finite flat-ended band rectangle. Touching a band edge, corner
     * or door jamb counts as blocked, matching the "can see through the door, not the jamb"
     * contract.
     */
    static boolean segmentHitsBand(OpaqueBand band, PointM from, PointM to) {
        double length = bandLength(band);
        double[] start = toBandLocal(band, from);
        double[] end = toBandLocal(band, to);
        if (length <= EPS) {
            return Math.abs(start[1]) <= band.halfWidthM() + EPS;
        }
        double enter = 0.0;
        double leave = 1.0;
        double[][] axes = {
            {start[0], end[0] - start[0], 0.0, length},
            {start[1], end[1] - start[1], -band.halfWidthM(), band.halfWidthM()}
        };
        for (double[] axis : axes) {
            double startValue = axis[0];
            double delta = axis[1];
            double low = axis[2];
            double high = axis[3];
            if (Math.abs(delta) <= 1e-12) {
                if (startValue < low - EPS || startValue > high + EPS) {
                    return false;
                }
                continue;
            }
            double tLow = (low - startValue) / delta;
            double tHigh = (high - startValue) / delta;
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

    private static double[] toBandLocal(OpaqueBand band, PointM point) {
        double ax = band.a().x();
        double ay = band.a().y();
        double bx = band.b().x();
        double by = band.b().y();
        double dx = bx - ax;
        double dy = by - ay;
        double length = Math.hypot(dx, dy);
        if (length <= EPS) {
            return new double[] {0.0, Math.hypot(point.x() - ax, point.y() - ay)};
        }
        double ux = dx / length;
        double uy = dy / length;
        double px = point.x() - ax;
        double py = point.y() - ay;
        return new double[] {px * ux + py * uy, -px * uy + py * ux};
    }

    private static double bandLength(OpaqueBand band) {
        return Math.hypot(band.b().x() - band.a().x(), band.b().y() - band.a().y());
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
