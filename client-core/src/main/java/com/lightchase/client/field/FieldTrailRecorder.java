package com.lightchase.client.field;

import com.lightchase.contracts.field.PointMm;

import java.util.ArrayList;
import java.util.List;

/**
 * The boundary a player draws by walking it.
 *
 * <p>The trail arrives as a stream of positions that are noisy, unevenly spaced and partly
 * redundant. A wall built from those would be a wobbly polygon with hundreds of corners, so the
 * recorder keeps the shape and throws away the noise: it drops points the player barely moved past,
 * simplifies the path while staying inside a tolerance, smooths the remaining corners, and finally
 * closes the ring between the last step and the first.
 *
 * <p>Everything is millimetres, the same units the rules use, so nothing has to be rescaled later.
 */
public final class FieldTrailRecorder {

    private final List<PointMm> raw = new ArrayList<>();
    private final double minStepMm;

    /**
     * @param minStepMm positions closer together than this are treated as one; below it a person
     *                  standing still would add a point every frame and make a wall out of a breath
     */
    public FieldTrailRecorder(double minStepMm) {
        this.minStepMm = Math.max(1, minStepMm);
    }

    /** Adds a walked position. Returns false when it was too close to the previous one. */
    public boolean add(PointMm point) {
        if (point == null) {
            return false;
        }
        if (!raw.isEmpty()) {
            PointMm last = raw.get(raw.size() - 1);
            double step = Math.hypot(point.xMm() - last.xMm(), point.yMm() - last.yMm());
            if (step < minStepMm) {
                return false;
            }
        }
        raw.add(point);
        return true;
    }

    public List<PointMm> trail() {
        return List.copyOf(raw);
    }

    public int size() {
        return raw.size();
    }

    public void clear() {
        raw.clear();
    }

    /** True when the player has come back to where they started, within {@code radiusMm}. */
    public boolean backAtStart(double radiusMm) {
        if (raw.size() < 3) {
            return false;
        }
        PointMm first = raw.get(0);
        PointMm last = raw.get(raw.size() - 1);
        return Math.hypot(last.xMm() - first.xMm(), last.yMm() - first.yMm()) <= radiusMm;
    }

    /**
     * The finished boundary: simplified, smoothed and closed.
     *
     * @param toleranceMm how far the simplified path may stray from the walked one
     * @param smoothPasses how many averaging passes to run; 1 or 2 is enough at walking accuracy
     * @return the ring, or an empty list when there is not enough walked path to make one
     */
    public List<PointMm> boundary(int toleranceMm, int smoothPasses) {
        if (raw.size() < 4) {
            return List.of();
        }
        List<PointMm> simplified = douglasPeucker(raw, Math.max(1, toleranceMm));
        List<PointMm> smoothed = smooth(simplified, smoothPasses);
        return close(smoothed, Math.max(1, toleranceMm));
    }

    /** Ramer-Douglas-Peucker: keeps the corners that carry the shape, drops the ones that do not. */
    static List<PointMm> douglasPeucker(List<PointMm> points, double toleranceMm) {
        if (points.size() < 3) {
            return List.copyOf(points);
        }
        boolean[] keep = new boolean[points.size()];
        keep[0] = true;
        keep[points.size() - 1] = true;
        simplifyBetween(points, 0, points.size() - 1, toleranceMm, keep);

        List<PointMm> out = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            if (keep[i]) {
                out.add(points.get(i));
            }
        }
        return out;
    }

    private static void simplifyBetween(List<PointMm> points, int first, int last,
                                        double toleranceMm, boolean[] keep) {
        if (last <= first + 1) {
            return;
        }
        double worst = 0;
        int worstIndex = -1;
        for (int i = first + 1; i < last; i++) {
            double d = FieldMaterialSpawner.distanceToSegmentMm(points.get(i),
                    points.get(first), points.get(last));
            if (d > worst) {
                worst = d;
                worstIndex = i;
            }
        }
        if (worstIndex >= 0 && worst > toleranceMm) {
            keep[worstIndex] = true;
            simplifyBetween(points, first, worstIndex, toleranceMm, keep);
            simplifyBetween(points, worstIndex, last, toleranceMm, keep);
        }
    }

    /** A gentle average, so the remaining corners stop looking like a staircase. */
    static List<PointMm> smooth(List<PointMm> points, int passes) {
        List<PointMm> current = new ArrayList<>(points);
        for (int pass = 0; pass < passes; pass++) {
            if (current.size() < 3) {
                return current;
            }
            List<PointMm> next = new ArrayList<>(current.size());
            next.add(current.get(0));                     // the ends must not move
            for (int i = 1; i < current.size() - 1; i++) {
                int x = (current.get(i - 1).xMm() + 2 * current.get(i).xMm()
                        + current.get(i + 1).xMm()) / 4;
                int y = (current.get(i - 1).yMm() + 2 * current.get(i).yMm()
                        + current.get(i + 1).yMm()) / 4;
                next.add(new PointMm(x, y));
            }
            next.add(current.get(current.size() - 1));
            current = next;
        }
        return current;
    }

    /**
     * Joins the last point back to the first when the player stopped a little short of it, so the
     * ring closes without a visible notch.
     */
    static List<PointMm> close(List<PointMm> points, double toleranceMm) {
        List<PointMm> ring = new ArrayList<>(points);
        if (ring.size() < 3) {
            return List.of();
        }
        PointMm first = ring.get(0);
        PointMm last = ring.get(ring.size() - 1);
        if (Math.hypot(last.xMm() - first.xMm(), last.yMm() - first.yMm()) <= toleranceMm) {
            ring.remove(ring.size() - 1);                 // the walk came home; do not double the corner
        }
        return ring.size() >= 3 ? List.copyOf(ring) : List.of();
    }
}
