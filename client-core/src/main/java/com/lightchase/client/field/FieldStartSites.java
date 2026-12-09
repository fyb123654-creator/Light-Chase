package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Where the two players start a field round.
 *
 * <p>The server needs exactly one POLICE and one THIEF start inside the floor and outside every wall
 * band, and it will not guess them: a map without starts cannot be submitted. The drawer has just
 * walked the room, so the two points can be derived from the floor they walked instead of being
 * tapped in.
 *
 * <p>The choice is deterministic - a scan of a fixed grid, keeping the pair that stands furthest
 * apart - so the same walk always yields the same starts. That matters because a map is built once
 * and then replayed by both phones; a random start would make a rejected submission impossible to
 * reproduce.
 */
public final class FieldStartSites {

    /** Below this the floor is too small to hold two separate starts. */
    private static final int MIN_SEPARATION_MM = 1500;

    private FieldStartSites() {
    }

    /**
     * @param ring         closed boundary in millimetres
     * @param walls        walls already walked; starts must keep clear of their opaque band
     * @param clearanceMm  how far inside the boundary and away from a wall a start must sit
     * @return one point per role, or an empty map when the floor cannot hold both
     */
    public static Map<Role, PointMm> suggest(List<PointMm> ring, List<Wall> walls, int clearanceMm) {
        if (ring == null || ring.size() < 3) {
            return Map.of();
        }
        List<List<PointMm>> wallSegments = new ArrayList<>();
        if (walls != null) {
            for (Wall wall : walls) {
                wallSegments.add(List.of(wall.a(), wall.b()));
            }
        }
        List<PointMm> candidates = candidates(ring, wallSegments, Math.max(0, clearanceMm));
        if (candidates.size() < 2) {
            return Map.of();
        }

        PointMm first = null;
        PointMm second = null;
        double best = -1;
        for (int i = 0; i < candidates.size(); i++) {
            for (int j = i + 1; j < candidates.size(); j++) {
                double apart = distance(candidates.get(i), candidates.get(j));
                if (apart > best) {
                    best = apart;
                    first = candidates.get(i);
                    second = candidates.get(j);
                }
            }
        }
        if (first == null || best < MIN_SEPARATION_MM) {
            return Map.of();
        }
        // A stable role assignment keeps a replayed map identical: the southern point is POLICE.
        PointMm police = second;
        PointMm thief = first;
        if (first.yMm() < second.yMm()
                || (first.yMm() == second.yMm() && first.xMm() < second.xMm())) {
            police = first;
            thief = second;
        }
        Map<Role, PointMm> starts = new EnumMap<>(Role.class);
        starts.put(Role.POLICE, police);
        starts.put(Role.THIEF, thief);
        return starts;
    }

    /**
     * The heading the POLICE should be calibrated to: from their start towards the THIEF's, so the
     * opening view looks across the room instead of into the nearest wall.
     */
    public static double headingToward(Map<Role, PointMm> starts) {
        PointMm from = starts.get(Role.POLICE);
        PointMm to = starts.get(Role.THIEF);
        if (from == null || to == null) {
            return Math.PI / 2.0;
        }
        return FloorPoseMath.wrap0To2Pi(Math.atan2(to.yMm() - from.yMm(), to.xMm() - from.xMm()));
    }

    /** A grid of usable points, ordered by row then column so the tie-break is stable. */
    private static List<PointMm> candidates(List<PointMm> ring, List<List<PointMm>> walls, int clearanceMm) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (PointMm p : ring) {
            minX = Math.min(minX, p.xMm());
            minY = Math.min(minY, p.yMm());
            maxX = Math.max(maxX, p.xMm());
            maxY = Math.max(maxY, p.yMm());
        }
        int span = Math.max(maxX - minX, maxY - minY);
        if (span <= 0) {
            return List.of();
        }
        int step = Math.max(250, span / 24);
        List<PointMm> out = new ArrayList<>();
        for (int y = minY + step / 2; y < maxY; y += step) {
            for (int x = minX + step / 2; x < maxX; x += step) {
                PointMm candidate = new PointMm(x, y);
                if (!FieldMaterialSpawner.inside(ring, candidate)) {
                    continue;
                }
                if (FieldMaterialSpawner.clearance(ring, candidate) < clearanceMm) {
                    continue;
                }
                boolean clearOfWalls = true;
                for (List<PointMm> wall : walls) {
                    if (FieldMaterialSpawner.distanceToSegmentMm(candidate, wall.get(0), wall.get(1))
                            < clearanceMm) {
                        clearOfWalls = false;
                        break;
                    }
                }
                if (clearOfWalls) {
                    out.add(candidate);
                }
            }
        }
        return out;
    }

    private static double distance(PointMm a, PointMm b) {
        return Math.hypot(a.xMm() - b.xMm(), a.yMm() - b.yMm());
    }
}
