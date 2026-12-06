package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.RoleStart;
import com.lightchase.contracts.field.Wall;

import java.util.ArrayList;
import java.util.List;

/**
 * The physical checks a host should see before submitting a draft.
 *
 * <p>This is a field mode, so the limits are about people and rooms, not pixels: a door narrower
 * than the rules' minimum is a door nobody can walk through, a boundary smaller than the minimum
 * area cannot hold two people and three task pairs, and a wall that runs outside the marked floor
 * is drawn through a wall that may not exist.
 *
 * <p>Not authoritative: the server still validates. These checks exist so the host finds out while
 * still standing in the room and can redraw, instead of being rejected at submit.
 */
public final class FieldMapChecks {

    private FieldMapChecks() {
    }

    public static List<String> problems(FieldMapDraft draft, FieldRules rules) {
        List<String> problems = new ArrayList<>();
        List<PointMm> ring = draft.boundary();

        if (ring.size() < 3) {
            problems.add("BOUNDARY_OPEN");
            return problems;
        }
        if (rules.maxVertices() > 0 && ring.size() > rules.maxVertices()) {
            problems.add("BOUNDARY_TOO_MANY_VERTICES");
        }
        if (selfIntersects(ring)) {
            problems.add("BOUNDARY_SELF_INTERSECTING");
        }

        double areaM2 = Math.abs(FieldCoordinates.signedArea(ring));
        if (areaM2 < rules.minAreaM2()) {
            problems.add("AREA_TOO_SMALL");
        }
        if (rules.maxAreaM2() > 0 && areaM2 > rules.maxAreaM2()) {
            problems.add("AREA_TOO_LARGE");
        }
        if (rules.maxSpanMm() > 0 && spanMm(ring) > rules.maxSpanMm()) {
            problems.add("SPAN_TOO_LARGE");
        }

        if (rules.maxWalls() > 0 && draft.walls().size() > rules.maxWalls()) {
            problems.add("WALLS_TOO_MANY");
        }
        int doors = 0;
        for (Wall wall : draft.walls()) {
            doors += wall.doors().size();
            if (distanceMm(wall.a(), wall.b()) < rules.minSegmentMm()) {
                problems.add("WALL_TOO_SHORT:" + wall.id());
            }
            if (!inside(ring, wall.a()) || !inside(ring, wall.b())) {
                problems.add("WALL_OUTSIDE:" + wall.id());
            }
            for (DoorGap door : wall.doors()) {
                int width = door.endMm() - door.startMm();
                if (width < rules.minDoorWidthMm()) {
                    problems.add("DOOR_TOO_NARROW:" + door.id());
                }
            }
        }
        if (rules.maxDoors() > 0 && doors > rules.maxDoors()) {
            problems.add("DOORS_TOO_MANY");
        }

        for (RoleStart start : draft.starts()) {
            if (!inside(ring, start.point())) {
                problems.add("START_OUTSIDE:" + start.role());
            }
        }
        if (draft.starts().stream().noneMatch(s -> s.role() == Role.POLICE)
                || draft.starts().stream().noneMatch(s -> s.role() == Role.THIEF)) {
            problems.add("START_MISSING");
        }

        for (MaterialSite site : draft.materials()) {
            if (site.pickup() == null || site.delivery() == null) {
                problems.add("MATERIAL_INCOMPLETE:" + site.id());
                continue;
            }
            if (!inside(ring, site.pickup())) {
                problems.add("MATERIAL_OUTSIDE:" + site.id());
            }
            if (!inside(ring, site.delivery())) {
                problems.add("DELIVERY_OUTSIDE:" + site.id());
            }
        }

        for (ExitSite exit : draft.exits()) {
            if (exit.point() == null) {
                problems.add("EXIT_MISSING:" + exit.id());
            } else if (!inside(ring, exit.point())) {
                problems.add("EXIT_OUTSIDE:" + exit.id());
            }
        }
        return problems;
    }

    /** Even-odd winding test in millimetres; the boundary never has enough points for a faster test. */
    public static boolean inside(List<PointMm> ring, PointMm point) {
        if (ring.size() < 3) {
            return false;
        }
        double x = point.xMm();
        double y = point.yMm();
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

    /** True when two non-adjacent edges of the ring cross, which would make the floor ambiguous. */
    public static boolean selfIntersects(List<PointMm> ring) {
        int n = ring.size();
        for (int i = 0; i < n; i++) {
            PointMm a = ring.get(i);
            PointMm b = ring.get((i + 1) % n);
            for (int j = i + 1; j < n; j++) {
                if (j == i || (j + 1) % n == i || j == (i + 1) % n) {
                    continue;                       // adjacent edges share an endpoint
                }
                PointMm c = ring.get(j);
                PointMm d = ring.get((j + 1) % n);
                if (segmentsCross(a, b, c, d)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean segmentsCross(PointMm a, PointMm b, PointMm c, PointMm d) {
        double d1 = cross(c, d, a);
        double d2 = cross(c, d, b);
        double d3 = cross(a, b, c);
        double d4 = cross(a, b, d);
        return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0))
                && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0));
    }

    private static double cross(PointMm o, PointMm a, PointMm b) {
        return (double) (a.xMm() - o.xMm()) * (b.yMm() - o.yMm())
                - (double) (a.yMm() - o.yMm()) * (b.xMm() - o.xMm());
    }

    public static int spanMm(List<PointMm> ring) {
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
        return Math.max(maxX - minX, maxY - minY);
    }

    public static int distanceMm(PointMm a, PointMm b) {
        return (int) Math.round(Math.hypot(a.xMm() - b.xMm(), a.yMm() - b.yMm()));
    }
}
