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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The map editor's state: what has been drawn so far, which step is active, and how a submit is
 * assembled. It is pure - no rendering, no network - so every editing rule can be asserted without
 * a device.
 *
 * <p>Everything is stored in millimetres, because that is what the draft is saved and compared in.
 * Screen coordinates never reach this class: the caller converts first.
 */
public final class FieldEditorState {

    /** The five steps the task document asks for: boundary, walls and doors, points, preview. */
    enum Step { BOUNDARY, WALL, DOOR, POINT, PREVIEW }

    public static final int SCHEMA_VERSION = 1;
    public static final String DEFAULT_REFERENCE_ID = "LC_FIELD_REF_1";

    private final List<PointMm> boundary = new ArrayList<>();
    private final List<Wall> walls = new ArrayList<>();
    private final Map<Role, PointMm> starts = new LinkedHashMap<>();
    private final List<MaterialSite> materials = new ArrayList<>();
    private final List<ExitSite> exits = new ArrayList<>();

    private final List<FieldMapDraft> undoStack = new ArrayList<>();
    private Step step = Step.BOUNDARY;
    private String selectedWallId;
    private int nextWallId = 1;
    private int nextDoorId = 1;

    public FieldEditorState() {
        // Three material pairs and two exits are what a field match needs; they start unplaced.
        for (int i = 1; i <= 3; i++) {
            materials.add(new MaterialSite("M" + i, null, null));
        }
        for (int i = 1; i <= 2; i++) {
            exits.add(new ExitSite("E" + i, null));
        }
    }

    Step step() {
        return step;
    }

    public void setStep(Step step) {
        this.step = step;
    }

    public List<PointMm> boundary() {
        return List.copyOf(boundary);
    }

    public List<Wall> walls() {
        return List.copyOf(walls);
    }

    Map<Role, PointMm> starts() {
        return Map.copyOf(starts);
    }

    public List<MaterialSite> materials() {
        return List.copyOf(materials);
    }

    public List<ExitSite> exits() {
        return List.copyOf(exits);
    }

    public String selectedWallId() {
        return selectedWallId;
    }

    public boolean boundaryClosed() {
        return boundary.size() >= 3;
    }

    // ---- boundary ------------------------------------------------------------------------

    /** Appends one corner of the boundary polygon. */
    public void addBoundaryPoint(PointMm point) {
        if (point == null) {
            return;
        }
        pushUndo();
        boundary.add(point);
    }

    /**
     * Closes the ring. The closing edge is implicit, so the first point is not appended again.
     *
     * @return false when there are fewer than three corners
     */
    public boolean closeBoundary() {
        if (boundary.size() < 3) {
            return false;
        }
        boundary.remove(boundary.size() - 1);           // re-add so undo restores the open ring
        PointMm last = peekLast();
        boundary.add(last);
        step = Step.WALL;
        return true;
    }

    /** Rectangle shortcut: two opposite corners become four ordered points. */
    public void addRectangleBoundary(PointMm a, PointMm b) {
        if (a == null || b == null) {
            return;
        }
        pushUndo();
        boundary.clear();
        boundary.add(new PointMm(a.xMm(), a.yMm()));
        boundary.add(new PointMm(b.xMm(), a.yMm()));
        boundary.add(new PointMm(b.xMm(), b.yMm()));
        boundary.add(new PointMm(a.xMm(), b.yMm()));
        step = Step.WALL;
    }

    /** Moves one corner; used by dragging a handle. */
    public void moveBoundaryPoint(int index, PointMm point) {
        if (index < 0 || index >= boundary.size() || point == null) {
            return;
        }
        pushUndo();
        boundary.set(index, point);
    }

    // ---- walls ---------------------------------------------------------------------------

    /**
     * Adds a wall between two points.
     *
     * @return the new wall's id, or null when the segment is degenerate
     */
    public String addWall(PointMm a, PointMm b) {
        if (a == null || b == null) {
            return null;
        }
        double lengthMm = Math.hypot(a.xMm() - b.xMm(), a.yMm() - b.yMm());
        if (lengthMm < 1.0) {
            return null;
        }
        pushUndo();
        String id = "W" + nextWallId++;
        walls.add(new Wall(id, a, b, List.of()));
        selectedWallId = id;
        step = Step.WALL;
        return id;
    }

    /** Removes a wall and any doors that belonged to it; a door on a missing wall is meaningless. */
    public boolean deleteWall(String wallId) {
        int index = wallIndex(wallId);
        if (index < 0) {
            return false;
        }
        pushUndo();
        walls.remove(index);
        if (wallId.equals(selectedWallId)) {
            selectedWallId = null;
        }
        return true;
    }

    public void selectWall(String wallId) {
        selectedWallId = wallIndex(wallId) >= 0 ? wallId : null;
    }

    /**
     * Reversing a wall would invert every door distance on it, so the first version refuses while
     * the wall still carries doors - the caller deletes the doors or redraws the wall.
     */
    /**
     * Drags one end of a wall.
     *
     * <p>A wall that already carries doors is refused, exactly like reversal: every door is stored
     * as a distance from the first endpoint, and moving an endpoint re-measures all of them.
     * The host deletes the doors or redraws the wall instead.
     *
     * @param second true for the {@code b} end, false for {@code a}
     * @return true when the wall moved
     */
    /**
     * The first physical problem with the current draft, or null when it could be submitted.
     *
     * <p>The server still decides; this is what lets the host see the refusal while standing in the
     * room, and it lives here rather than in the page so a test can ask the same question.
     */
    /**
     * Removes one corner of the boundary.
     *
     * <p>Refused while it would leave fewer than three corners: a two-point ring has no inside, and
     * every later check would be answering a question about a shape that cannot hold a room.
     *
     * @return true when the corner was removed
     */
    /**
     * Replaces the whole boundary, for a ring that was walked rather than tapped.
     *
     * <p>The trail arrives simplified and smoothed, so this is the one entry point a walked floor
     * needs; it keeps the undo stack honest by snapshotting the previous ring exactly like an edit.
     */
    public boolean setBoundary(List<PointMm> ring) {
        if (ring == null || ring.size() < 3) {
            return false;                       // a ring needs an inside
        }
        pushUndo();
        boundary.clear();
        boundary.addAll(ring);
        return true;
    }

    /** Removes one wall by id; the doors live inside it, so they go with it. */
    public boolean removeWall(String wallId) {
        int index = wallIndex(wallId);
        if (index < 0) {
            return false;
        }
        pushUndo();
        walls.remove(index);
        return true;
    }

    public boolean deleteBoundaryPoint(int index) {
        if (index < 0 || index >= boundary.size() || boundary.size() <= 3) {
            return false;
        }
        pushUndo();
        boundary.remove(index);
        return true;
    }

    public String firstProblem(FieldRules rules) {
        List<String> problems = FieldMapChecks.problems(draft(), rules);
        return problems.isEmpty() ? null : problems.get(0);
    }

    public boolean moveWallPoint(String wallId, boolean second, PointMm point) {
        int index = wallIndex(wallId);
        if (index < 0 || point == null) {
            return false;
        }
        Wall wall = walls.get(index);
        if (!wall.doors().isEmpty()) {
            return false;
        }
        PointMm a = second ? wall.a() : point;
        PointMm b = second ? point : wall.b();
        if (a.xMm() == b.xMm() && a.yMm() == b.yMm()) {
            return false;
        }
        pushUndo();
        walls.set(index, new Wall(wall.id(), a, b, List.of()));
        return true;
    }

    public boolean canReverse(String wallId) {
        int index = wallIndex(wallId);
        return index >= 0 && walls.get(index).doors().isEmpty();
    }

    public boolean reverseWall(String wallId) {
        int index = wallIndex(wallId);
        if (index < 0 || !canReverse(wallId)) {
            return false;
        }
        pushUndo();
        Wall w = walls.get(index);
        walls.set(index, new Wall(w.id(), w.b(), w.a(), List.of()));
        return true;
    }

    // ---- doors ---------------------------------------------------------------------------

    /**
     * Projects two door-frame points onto the selected wall's axis and stores them as distances from
     * the wall's first endpoint, ordered so {@code startMm <= endMm}.
     *
     * @return the new gap's id, or null when no wall is selected or the frames do not separate
     */
    public String addDoor(PointMm frameA, PointMm frameB) {
        int index = wallIndex(selectedWallId);
        if (index < 0 || frameA == null || frameB == null) {
            return null;
        }
        Wall wall = walls.get(index);
        int d0 = projectOntoWall(wall, frameA);
        int d1 = projectOntoWall(wall, frameB);
        int start = Math.min(d0, d1);
        int end = Math.max(d0, d1);
        if (end - start < 1) {
            return null;
        }
        // Clamp inside the wall so a frame dragged past the end cannot create a negative gap.
        double lengthMm = Math.hypot(wall.b().xMm() - wall.a().xMm(), wall.b().yMm() - wall.a().yMm());
        int max = (int) Math.floor(lengthMm);
        start = Math.max(0, Math.min(start, max));
        end = Math.max(0, Math.min(end, max));
        if (end - start < 1) {
            return null;
        }
        pushUndo();
        String id = "D" + nextDoorId++;
        List<DoorGap> doors = new ArrayList<>(wall.doors());
        doors.add(new DoorGap(id, start, end));
        doors.sort((x, y) -> Integer.compare(x.startMm(), y.startMm()));
        walls.set(index, new Wall(wall.id(), wall.a(), wall.b(), doors));
        step = Step.DOOR;
        return id;
    }

    /** Distance in millimetres from the wall's first endpoint to the projection of a point. */
    public static int projectOntoWall(Wall wall, PointMm point) {
        double ax = wall.a().xMm();
        double ay = wall.a().yMm();
        double bx = wall.b().xMm();
        double by = wall.b().yMm();
        double dx = bx - ax;
        double dy = by - ay;
        double lengthSq = dx * dx + dy * dy;
        if (lengthSq <= 0) {
            return 0;
        }
        double t = ((point.xMm() - ax) * dx + (point.yMm() - ay) * dy) / lengthSq;
        return (int) Math.round(t * Math.sqrt(lengthSq));
    }

    public boolean deleteDoor(String wallId, String doorId) {
        int index = wallIndex(wallId);
        if (index < 0) {
            return false;
        }
        Wall wall = walls.get(index);
        List<DoorGap> kept = new ArrayList<>();
        boolean removed = false;
        for (DoorGap door : wall.doors()) {
            if (door.id().equals(doorId)) {
                removed = true;
            } else {
                kept.add(door);
            }
        }
        if (!removed) {
            return false;
        }
        pushUndo();
        walls.set(index, new Wall(wall.id(), wall.a(), wall.b(), kept));
        return true;
    }

    // ---- points --------------------------------------------------------------------------

    public void placeStart(Role role, PointMm point) {
        if (role == null || point == null) {
            return;
        }
        pushUndo();
        starts.put(role, point);
        step = Step.POINT;
    }

    public void placeMaterial(int index, PointMm pickup, PointMm delivery) {
        if (index < 0 || index >= materials.size()) {
            return;
        }
        pushUndo();
        MaterialSite old = materials.get(index);
        materials.set(index, new MaterialSite(old.id(),
                pickup == null ? old.pickup() : pickup,
                delivery == null ? old.delivery() : delivery));
    }

    public void placeExit(int index, PointMm point) {
        if (index < 0 || index >= exits.size() || point == null) {
            return;
        }
        pushUndo();
        exits.set(index, new ExitSite(exits.get(index).id(), point));
    }

    // ---- draft, undo ---------------------------------------------------------------------

    /** What would be submitted right now; positions are complete only when every site is placed. */
    public FieldMapDraft draft() {
        return new FieldMapDraft(SCHEMA_VERSION, DEFAULT_REFERENCE_ID,
                List.copyOf(boundary), List.copyOf(walls),
                new ArrayList<>(starts.entrySet()).stream()
                        .map(e -> new RoleStart(e.getKey(), e.getValue()))
                        .collect(Collectors.toList()),
                List.copyOf(materials), List.copyOf(exits));
    }

    /**
     * The reasons a draft cannot be submitted. The server is still authoritative; these are the
     * checks the editor can make on its own so the host is not surprised by a rejection.
     */
    public List<String> localProblems() {
        List<String> problems = new ArrayList<>();
        if (boundary.size() < 3) {
            problems.add("BOUNDARY_OPEN");
        }
        if (Math.abs(FieldCoordinates.signedArea(boundary)) < 1.0) {
            problems.add("BOUNDARY_TOO_SMALL");
        }
        if (!starts.containsKey(Role.POLICE) || !starts.containsKey(Role.THIEF)) {
            problems.add("START_MISSING");
        }
        for (MaterialSite site : materials) {
            if (site.pickup() == null || site.delivery() == null) {
                problems.add("MATERIAL_INCOMPLETE:" + site.id());
            }
        }
        for (ExitSite exit : exits) {
            if (exit.point() == null) {
                problems.add("EXIT_MISSING:" + exit.id());
            }
        }
        return problems;
    }

    public boolean canSubmit() {
        return localProblems().isEmpty();
    }

    public void undo() {
        if (undoStack.isEmpty()) {
            return;
        }
        FieldMapDraft previous = undoStack.remove(undoStack.size() - 1);
        restore(previous);
    }

    public boolean canUndo() {
        return !undoStack.isEmpty();
    }

    /** Snapshot before every mutation, so undo is a restore rather than an inverse operation. */
    private void pushUndo() {
        undoStack.add(draft());
        if (undoStack.size() > 64) {
            undoStack.remove(0);
        }
    }

    /** Replaces everything with the map the room accepted, so both phones render the same floor. */
    public void applyDraft(FieldMapDraft draft) {
        if (draft == null) {
            return;
        }
        undoStack.clear();
        restore(draft);
    }

    /** Empties the editor for a fresh setup round: no floor, no walls, unplaced task points. */
    public void clear() {
        boundary.clear();
        walls.clear();
        starts.clear();
        materials.clear();
        exits.clear();
        for (int i = 1; i <= 3; i++) {
            materials.add(new MaterialSite("M" + i, null, null));
        }
        for (int i = 1; i <= 2; i++) {
            exits.add(new ExitSite("E" + i, null));
        }
        undoStack.clear();
        selectedWallId = null;
        nextWallId = 1;
        nextDoorId = 1;
        step = Step.BOUNDARY;
    }

    private void restore(FieldMapDraft snapshot) {
        boundary.clear();
        boundary.addAll(snapshot.boundary());
        walls.clear();
        walls.addAll(snapshot.walls());
        starts.clear();
        for (RoleStart start : snapshot.starts()) {
            starts.put(start.role(), start.point());
        }
        materials.clear();
        materials.addAll(snapshot.materials());
        exits.clear();
        exits.addAll(snapshot.exits());
    }

    private PointMm peekLast() {
        return boundary.isEmpty() ? null : boundary.get(boundary.size() - 1);
    }

    private int wallIndex(String wallId) {
        for (int i = 0; i < walls.size(); i++) {
            if (walls.get(i).id().equals(wallId)) {
                return i;
            }
        }
        return -1;
    }
}
