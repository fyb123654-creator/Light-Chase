package com.lightchase.game.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMapException;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.RoleStart;
import com.lightchase.contracts.field.Wall;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Structural validation for a submitted field map. It deliberately checks only data rules
 * (shape, counts, containment) and never judges whether a layout is fair or reachable.
 * Every failure carries the path of the offending raw submission item so the host editor can
 * point at it.
 */
final class FieldMapValidator {

    static final int MAX_COORD_MM = 100_000;
    static final String REFERENCE_ID = "LC_FIELD_REF_1";
    private static final int SCHEMA_VERSION = 1;
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]{0,15}");

    private FieldMapValidator() {
    }

    static void validate(FieldMapDraft draft, FieldRules rules) {
        Objects.requireNonNull(draft, "map");
        Objects.requireNonNull(rules, "rules");
        if (draft.schemaVersion() != SCHEMA_VERSION) {
            fail("schemaVersion", "must be " + SCHEMA_VERSION);
        }
        if (!REFERENCE_ID.equals(draft.referenceId())) {
            fail("referenceId", "must be " + REFERENCE_ID);
        }
        List<PointMm> boundary = draft.boundary();
        validateBoundary(boundary, rules);
        Set<String> ids = new HashSet<>();
        validateWalls(draft.walls(), boundary, rules, ids);
        List<OpaqueBand> bands = FieldBandCompiler.compile(draft, rules).wallBands();
        validateStarts(draft.starts(), boundary, bands);
        validateMaterials(draft.materials(), boundary, bands, ids);
        validateExits(draft.exits(), boundary, bands, ids);
    }

    private static void validateBoundary(List<PointMm> boundary, FieldRules rules) {
        int size = boundary.size();
        if (size < 3 || size > rules.maxVertices()) {
            fail("boundary", "must have 3.." + rules.maxVertices() + " vertices");
        }
        for (int i = 0; i < size; i++) {
            requireCoordinate(boundary.get(i), "boundary[" + i + "]");
        }
        for (int i = 0; i < size; i++) {
            for (int j = i + 1; j < size; j++) {
                if (boundary.get(i).equals(boundary.get(j))) {
                    fail("boundary[" + j + "]", "duplicate vertex");
                }
            }
        }
        for (int i = 0; i < size; i++) {
            PointMm a = boundary.get(i);
            PointMm b = boundary.get((i + 1) % size);
            if (lengthMm(a, b) < rules.minSegmentMm()) {
                fail("boundary[" + i + "]", "edge must be at least " + rules.minSegmentMm() + " mm");
            }
        }
        for (int i = 0; i < size; i++) {
            PointMm a = boundary.get(i);
            PointMm b = boundary.get((i + 1) % size);
            PointMm c = boundary.get((i + 2) % size);
            long dx1 = (long) b.xMm() - a.xMm();
            long dy1 = (long) b.yMm() - a.yMm();
            long dx2 = (long) c.xMm() - b.xMm();
            long dy2 = (long) c.yMm() - b.yMm();
            long cross = dx1 * dy2 - dy1 * dx2;
            long dot = dx1 * dx2 + dy1 * dy2;
            if (cross == 0L && dot < 0L) {
                fail("boundary[" + ((i + 1) % size) + "]", "adjacent edges must not fold back");
            }
        }
        for (int i = 0; i < size; i++) {
            for (int j = i + 1; j < size; j++) {
                if (adjacent(i, j, size)) {
                    continue;
                }
                PointMm a = boundary.get(i);
                PointMm b = boundary.get((i + 1) % size);
                PointMm c = boundary.get(j);
                PointMm d = boundary.get((j + 1) % size);
                if (segmentsIntersect(a, b, c, d)) {
                    fail("boundary[" + i + "]", "edges must not intersect or touch");
                }
            }
        }
        long doubledArea = 0L;
        for (int i = 0; i < size; i++) {
            PointMm a = boundary.get(i);
            PointMm b = boundary.get((i + 1) % size);
            doubledArea += (long) a.xMm() * b.yMm() - (long) a.yMm() * b.xMm();
        }
        doubledArea = Math.abs(doubledArea);
        long minDoubled = 2L * rules.minAreaM2() * 1_000_000L;
        long maxDoubled = 2L * rules.maxAreaM2() * 1_000_000L;
        if (doubledArea < minDoubled || doubledArea > maxDoubled) {
            fail("boundary", "absolute area must be " + rules.minAreaM2() + ".." + rules.maxAreaM2() + " m2");
        }
        long maxSpanSq = (long) rules.maxSpanMm() * rules.maxSpanMm();
        for (int i = 0; i < size; i++) {
            for (int j = i + 1; j < size; j++) {
                long dx = (long) boundary.get(i).xMm() - boundary.get(j).xMm();
                long dy = (long) boundary.get(i).yMm() - boundary.get(j).yMm();
                if (dx * dx + dy * dy > maxSpanSq) {
                    fail("boundary", "any two vertices must stay within " + rules.maxSpanMm() + " mm");
                }
            }
        }
    }

    private static void validateWalls(List<Wall> walls, List<PointMm> boundary, FieldRules rules, Set<String> ids) {
        if (walls.size() > rules.maxWalls()) {
            fail("walls", "must contain at most " + rules.maxWalls() + " walls");
        }
        Set<String> segments = new HashSet<>();
        int doorCount = 0;
        for (int i = 0; i < walls.size(); i++) {
            Wall wall = walls.get(i);
            String path = "walls[" + i + "]";
            if (wall == null) {
                fail(path, "must not be null");
            }
            validateId(wall.id(), path + ".id", ids);
            requireCoordinate(wall.a(), path + ".a");
            requireCoordinate(wall.b(), path + ".b");
            if (wall.a().equals(wall.b())) {
                fail(path, "must not be zero length");
            }
            double lengthMm = lengthMm(wall.a(), wall.b());
            if (lengthMm < rules.minSegmentMm()) {
                fail(path, "must be at least " + rules.minSegmentMm() + " mm long");
            }
            if (!segments.add(segmentKey(wall.a(), wall.b()))) {
                fail(path, "duplicate wall segment");
            }
            if (!FieldPlanar.segmentInsideOrOnBoundary(
                    boundary, FieldPlanar.meters(wall.a()), FieldPlanar.meters(wall.b()))) {
                fail(path, "centre line must stay inside or on the boundary");
            }
            doorCount += validateDoors(wall, path, lengthMm, rules, ids, doorCount);
        }
    }

    private static int validateDoors(Wall wall, String wallPath, double wallLengthMm,
                                     FieldRules rules, Set<String> ids, int doorCount) {
        List<DoorGap> doors = wall.doors();
        if (doors == null) {
            fail(wallPath + ".doors", "must not be null");
        }
        for (int j = 0; j < doors.size(); j++) {
            DoorGap door = doors.get(j);
            String path = wallPath + ".doors[" + j + "]";
            if (door == null) {
                fail(path, "must not be null");
            }
            validateId(door.id(), path + ".id", ids);
            if (door.startMm() <= 0) {
                fail(path, "start must be > 0");
            }
            if (door.endMm() <= door.startMm()) {
                fail(path, "end must be after start");
            }
            if (door.endMm() >= wallLengthMm) {
                fail(path, "end must be before the wall end");
            }
            if ((long) door.endMm() - door.startMm() < rules.minDoorWidthMm()) {
                fail(path, "gap must be at least " + rules.minDoorWidthMm() + " mm wide");
            }
            doorCount++;
            if (doorCount > rules.maxDoors()) {
                fail(path, "at most " + rules.maxDoors() + " gaps are allowed");
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int j = 0; j < doors.size(); j++) {
            order.add(j);
        }
        order.sort(Comparator.comparingInt((Integer j) -> doors.get(j).startMm())
                .thenComparingInt(j -> doors.get(j).endMm()));
        for (int k = 1; k < order.size(); k++) {
            DoorGap previous = doors.get(order.get(k - 1));
            DoorGap current = doors.get(order.get(k));
            if (current.startMm() <= previous.endMm()) {
                fail(wallPath + ".doors[" + order.get(k) + "]", "gaps must not overlap or touch");
            }
        }
        return doors.size();
    }

    private static void validateStarts(List<RoleStart> starts, List<PointMm> boundary, List<OpaqueBand> bands) {
        if (starts.size() != 2) {
            fail("starts", "must contain exactly POLICE and THIEF");
        }
        Set<Role> roles = new HashSet<>();
        for (int i = 0; i < starts.size(); i++) {
            Role role = starts.get(i).role();
            if (role == null || !roles.add(role)) {
                fail("starts[" + i + "].role", "must be POLICE or THIEF exactly once");
            }
        }
        if (!roles.contains(Role.POLICE) || !roles.contains(Role.THIEF)) {
            fail("starts", "must contain exactly POLICE and THIEF");
        }
        for (int i = 0; i < starts.size(); i++) {
            validatePoint(starts.get(i).point(), "starts[" + i + "].point", boundary, bands);
        }
    }

    private static void validateMaterials(List<MaterialSite> materials, List<PointMm> boundary,
                                          List<OpaqueBand> bands, Set<String> ids) {
        if (materials.size() != 3) {
            fail("materials", "must contain exactly 3 materials");
        }
        for (int i = 0; i < materials.size(); i++) {
            MaterialSite material = materials.get(i);
            validateId(material.id(), "materials[" + i + "].id", ids);
            validatePoint(material.pickup(), "materials[" + i + "].pickup", boundary, bands);
            validatePoint(material.delivery(), "materials[" + i + "].delivery", boundary, bands);
        }
    }

    private static void validateExits(List<ExitSite> exits, List<PointMm> boundary,
                                      List<OpaqueBand> bands, Set<String> ids) {
        if (exits.size() != 2) {
            fail("exits", "must contain exactly 2 exits");
        }
        for (int i = 0; i < exits.size(); i++) {
            validateId(exits.get(i).id(), "exits[" + i + "].id", ids);
            validatePoint(exits.get(i).point(), "exits[" + i + "].point", boundary, bands);
        }
    }

    private static void validatePoint(PointMm point, String path, List<PointMm> boundary, List<OpaqueBand> bands) {
        requireCoordinate(point, path);
        PointM meters = FieldPlanar.meters(point);
        if (!FieldPlanar.pointInPolygon(boundary, meters)) {
            fail(path, "must be inside or on the boundary");
        }
        if (FieldPlanar.pointInAnyBand(bands, meters)) {
            fail(path, "must not be inside or touch a wall band");
        }
    }

    private static void validateId(String id, String path, Set<String> ids) {
        if (id == null || !ID_PATTERN.matcher(id).matches()) {
            fail(path, "must match [A-Z][A-Z0-9_]{0,15}");
        }
        if (!ids.add(id)) {
            fail(path, "duplicate id " + id);
        }
    }

    private static void requireCoordinate(PointMm point, String path) {
        if (point == null) {
            fail(path, "must not be null");
        }
        if (Math.abs(point.xMm()) > MAX_COORD_MM || Math.abs(point.yMm()) > MAX_COORD_MM) {
            fail(path, "must be within +/-" + MAX_COORD_MM + " mm on each axis");
        }
    }

    private static boolean adjacent(int i, int j, int size) {
        return (i + 1) % size == j || (j + 1) % size == i;
    }

    private static double lengthMm(PointMm a, PointMm b) {
        return Math.hypot((double) b.xMm() - a.xMm(), (double) b.yMm() - a.yMm());
    }

    private static String segmentKey(PointMm a, PointMm b) {
        PointMm first = a;
        PointMm second = b;
        if (a.xMm() > b.xMm() || (a.xMm() == b.xMm() && a.yMm() > b.yMm())) {
            first = b;
            second = a;
        }
        return first.xMm() + "," + first.yMm() + "," + second.xMm() + "," + second.yMm();
    }

    private static boolean segmentsIntersect(PointMm a, PointMm b, PointMm c, PointMm d) {
        int o1 = orient(a, b, c);
        int o2 = orient(a, b, d);
        int o3 = orient(c, d, a);
        int o4 = orient(c, d, b);
        if (o1 == 0 && onSegment(a, b, c)) {
            return true;
        }
        if (o2 == 0 && onSegment(a, b, d)) {
            return true;
        }
        if (o3 == 0 && onSegment(c, d, a)) {
            return true;
        }
        if (o4 == 0 && onSegment(c, d, b)) {
            return true;
        }
        return o1 != 0 && o2 != 0 && o3 != 0 && o4 != 0
                && (o1 > 0) != (o2 > 0) && (o3 > 0) != (o4 > 0);
    }

    private static int orient(PointMm a, PointMm b, PointMm c) {
        long value = ((long) b.xMm() - a.xMm()) * ((long) c.yMm() - a.yMm())
                - ((long) b.yMm() - a.yMm()) * ((long) c.xMm() - a.xMm());
        return Long.compare(value, 0L);
    }

    private static boolean onSegment(PointMm a, PointMm b, PointMm p) {
        return Math.min(a.xMm(), b.xMm()) <= p.xMm() && p.xMm() <= Math.max(a.xMm(), b.xMm())
                && Math.min(a.yMm(), b.yMm()) <= p.yMm() && p.yMm() <= Math.max(a.yMm(), b.yMm());
    }

    private static void fail(String path, String message) {
        throw new FieldMapException(path, message);
    }
}
