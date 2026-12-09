package com.lightchase.client.field;

import com.lightchase.contracts.field.PointMm;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Places the task points once the floor exists.
 *
 * <p>The host draws the room and the walls; where the loot and the drops go is not their decision,
 * so it is drawn from a seeded generator that keeps every point inside the room and out of the
 * walls. The same seed always produces the same floor, which is what makes a match reproducible
 * when something goes wrong in the field.
 */
public final class FieldMaterialSpawner {

    /** One task: pick up here, deliver there. */
    public static final class Site {
        public final PointMm pickup;
        public final PointMm delivery;

        Site(PointMm pickup, PointMm delivery) {
            this.pickup = pickup;
            this.delivery = delivery;
        }
    }

    private static final int ATTEMPTS = 400;

    private FieldMaterialSpawner() {
    }

    /**
     * @param ring       closed boundary, in millimetres
     * @param walls      wall segments to stay clear of
     * @param sites      how many pickup/delivery pairs
     * @param clearanceMm how far from the boundary and walls a point must sit
     * @param seed       fixed per match, so a report can be replayed
     */
    public static List<Site> generate(List<PointMm> ring, List<List<PointMm>> walls,
                                      int sites, int clearanceMm, long seed) {
        List<Site> out = new ArrayList<>();
        if (ring.size() < 3 || sites <= 0) {
            return out;
        }
        Random random = new Random(seed);
        List<PointMm> used = new ArrayList<>();

        for (int i = 0; i < sites; i++) {
            PointMm pickup = pick(ring, walls, random, clearanceMm, used);
            if (pickup == null) {
                break;
            }
            used.add(pickup);
            PointMm delivery = pick(ring, walls, random, clearanceMm, used);
            if (delivery == null) {
                break;
            }
            used.add(delivery);
            out.add(new Site(pickup, delivery));
        }
        return out;
    }

    /**
     * Places pairs whose two ends are neither next door nor across the building.
     *
     * <p>A pair that is too close makes the round a formality; one that is too far makes it a
     * different game on every floor size. The band is given in millimetres and the caller scales it
     * from the room, so a small room and a large one are both sensible.
     */
    public static List<Site> generate(List<PointMm> ring, List<List<PointMm>> walls,
                                      int sites, int clearanceMm,
                                      int minPairMm, int maxPairMm, long seed) {
        List<Site> out = new ArrayList<>();
        if (ring.size() < 3 || sites <= 0 || minPairMm > maxPairMm) {
            return out;
        }
        Random random = new Random(seed);
        List<PointMm> used = new ArrayList<>();

        for (int i = 0; i < sites; i++) {
            PointMm pickup = pick(ring, walls, random, clearanceMm, used);
            if (pickup == null) {
                break;
            }
            PointMm delivery = null;
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                PointMm candidate = pick(ring, walls, random, clearanceMm, used);
                if (candidate == null) {
                    break;
                }
                double apart = Math.hypot(candidate.xMm() - pickup.xMm(),
                        candidate.yMm() - pickup.yMm());
                if (apart >= minPairMm && apart <= maxPairMm) {
                    delivery = candidate;
                    break;
                }
            }
            if (delivery == null) {
                break;
            }
            used.add(pickup);
            used.add(delivery);
            out.add(new Site(pickup, delivery));
        }
        return out;
    }

    /**
     * The exits: inside the room, clear of the walls, and far from each other so the thief always
     * has two genuinely different directions to run in.
     */
    public static List<PointMm> exits(List<PointMm> ring, List<List<PointMm>> walls,
                                      int count, int clearanceMm, int minSeparationMm, long seed) {
        List<PointMm> out = new ArrayList<>();
        if (ring.size() < 3 || count <= 0) {
            return out;
        }
        Random random = new Random(seed);
        for (int i = 0; i < count; i++) {
            PointMm found = null;
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                PointMm candidate = pick(ring, walls, random, clearanceMm, List.of());
                if (candidate == null) {
                    break;
                }
                boolean farEnough = true;
                for (PointMm other : out) {
                    if (Math.hypot(candidate.xMm() - other.xMm(),
                            candidate.yMm() - other.yMm()) < minSeparationMm) {
                        farEnough = false;
                        break;
                    }
                }
                if (farEnough) {
                    found = candidate;
                    break;
                }
            }
            if (found == null) {
                break;
            }
            out.add(found);
        }
        return out;
    }

    /** The longest straight line the room allows; callers scale the bands from it. */
    public static double span(List<PointMm> ring) {
        double best = 0;
        for (PointMm a : ring) {
            for (PointMm b : ring) {
                best = Math.max(best, Math.hypot(a.xMm() - b.xMm(), a.yMm() - b.yMm()));
            }
        }
        return best;
    }

    private static PointMm pick(List<PointMm> ring, List<List<PointMm>> walls, Random random,
                                int clearanceMm, List<PointMm> used) {
        Bounds bounds = Bounds.of(ring);
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            PointMm candidate = new PointMm(
                    bounds.minX + random.nextInt(Math.max(1, bounds.maxX - bounds.minX)),
                    bounds.minY + random.nextInt(Math.max(1, bounds.maxY - bounds.minY)));
            if (!inside(ring, candidate)) {
                continue;
            }
            if (clearance(ring, candidate) < clearanceMm) {
                continue;
            }
            if (tooCloseToWall(walls, candidate, clearanceMm)) {
                continue;
            }
            if (tooCloseToAny(used, candidate, clearanceMm * 2)) {
                continue;
            }
            return candidate;
        }
        return null;
    }

    /** Ray casting: a point is inside when a ray to the right crosses an odd number of edges. */
    public static boolean inside(List<PointMm> ring, PointMm p) {
        boolean in = false;
        for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
            double xi = ring.get(i).xMm();
            double yi = ring.get(i).yMm();
            double xj = ring.get(j).xMm();
            double yj = ring.get(j).yMm();
            boolean crosses = (yi > p.yMm()) != (yj > p.yMm())
                    && p.xMm() < (xj - xi) * (p.yMm() - yi) / (yj - yi) + xi;
            if (crosses) {
                in = !in;
            }
        }
        return in;
    }

    /** Distance to the nearest boundary edge. */
    public static double clearance(List<PointMm> ring, PointMm p) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i < ring.size(); i++) {
            PointMm a = ring.get(i);
            PointMm b = ring.get((i + 1) % ring.size());
            best = Math.min(best, distanceToSegmentMm(p, a, b));
        }
        return best;
    }

    private static boolean tooCloseToWall(List<List<PointMm>> walls, PointMm p, int clearanceMm) {
        for (List<PointMm> wall : walls) {
            for (int i = 0; i + 1 < wall.size(); i++) {
                if (distanceToSegmentMm(p, wall.get(i), wall.get(i + 1)) < clearanceMm) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean tooCloseToAny(List<PointMm> used, PointMm p, int minimumMm) {
        for (PointMm other : used) {
            if (Math.hypot(p.xMm() - other.xMm(), p.yMm() - other.yMm()) < minimumMm) {
                return true;
            }
        }
        return false;
    }

    public static double distanceToSegmentMm(PointMm p, PointMm a, PointMm b) {
        double dx = b.xMm() - a.xMm();
        double dy = b.yMm() - a.yMm();
        double lengthSquared = dx * dx + dy * dy;
        if (lengthSquared == 0) {
            return Math.hypot(p.xMm() - a.xMm(), p.yMm() - a.yMm());
        }
        double t = ((p.xMm() - a.xMm()) * dx + (p.yMm() - a.yMm()) * dy) / lengthSquared;
        t = Math.max(0, Math.min(1, t));
        double x = a.xMm() + t * dx;
        double y = a.yMm() + t * dy;
        return Math.hypot(p.xMm() - x, p.yMm() - y);
    }

    /** Axis-aligned box of the ring. */
    private static final class Bounds {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;

        static Bounds of(List<PointMm> ring) {
            Bounds b = new Bounds();
            for (PointMm p : ring) {
                b.minX = Math.min(b.minX, p.xMm());
                b.minY = Math.min(b.minY, p.yMm());
                b.maxX = Math.max(b.maxX, p.xMm());
                b.maxY = Math.max(b.maxY, p.yMm());
            }
            return b;
        }
    }
}
