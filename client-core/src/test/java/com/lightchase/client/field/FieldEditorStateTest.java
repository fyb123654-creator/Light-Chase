package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;

import org.junit.Test;

import java.util.List;

/** The editor steps: boundary, walls, doors projected onto a wall, points, undo. */
public class FieldEditorStateTest {

    private static FieldEditorState withRectangle() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(8000, 5000));
        return state;
    }

    @Test
    public void aRectangleBecomesFourOrderedCornersAndMovesToTheWallStep() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(8000, 5000));

        assertEquals(4, state.boundary().size());
        assertEquals(new PointMm(0, 0), state.boundary().get(0));
        assertEquals(new PointMm(8000, 0), state.boundary().get(1));
        assertEquals(new PointMm(8000, 5000), state.boundary().get(2));
        assertEquals(new PointMm(0, 5000), state.boundary().get(3));
        assertEquals(FieldEditorState.Step.WALL, state.step());
        assertTrue(state.boundaryClosed());
    }

    @Test
    public void aPolygonNeedsThreeCornersBeforeItCanClose() {
        FieldEditorState state = new FieldEditorState();
        state.addBoundaryPoint(new PointMm(0, 0));
        state.addBoundaryPoint(new PointMm(4000, 0));

        assertFalse(state.closeBoundary());
        assertEquals(FieldEditorState.Step.BOUNDARY, state.step());

        state.addBoundaryPoint(new PointMm(4000, 3000));
        assertTrue(state.closeBoundary());
        assertEquals(3, state.boundary().size());
        assertEquals(FieldEditorState.Step.WALL, state.step());
    }

    @Test
    public void aDraggedCornerMovesWithoutDuplicating() {
        FieldEditorState state = withRectangle();

        state.moveBoundaryPoint(2, new PointMm(9000, 5500));

        assertEquals(4, state.boundary().size());
        assertEquals(new PointMm(9000, 5500), state.boundary().get(2));
    }

    @Test
    public void aWallGetsAnIdAndBecomesSelected() {
        FieldEditorState state = withRectangle();

        String id = state.addWall(new PointMm(0, 2000), new PointMm(3000, 2000));

        assertNotNull(id);
        assertEquals(1, state.walls().size());
        assertEquals(id, state.selectedWallId());
        assertEquals(new PointMm(0, 2000), state.walls().get(0).a());
    }

    @Test
    public void aDegenerateWallIsRejected() {
        FieldEditorState state = withRectangle();

        assertNull(state.addWall(new PointMm(0, 0), new PointMm(0, 0)));
        assertTrue(state.walls().isEmpty());
    }

    @Test
    public void doorFramesAreProjectedOntoTheWallAndOrdered() {
        FieldEditorState state = withRectangle();
        state.addWall(new PointMm(0, 2000), new PointMm(6000, 2000));

        // Frames given right-to-left: 5 m then 2 m from the wall's first endpoint.
        String doorId = state.addDoor(new PointMm(5000, 2100), new PointMm(2000, 1900));

        assertNotNull(doorId);
        Wall wall = state.walls().get(0);
        assertEquals(1, wall.doors().size());
        DoorGap gap = wall.doors().get(0);
        assertTrue("the near frame must come first", gap.startMm() <= gap.endMm());
        assertEquals(2000, gap.startMm());
        assertEquals(5000, gap.endMm());
    }

    @Test
    public void aDoorCannotBePlacedWithoutASelectedWall() {
        FieldEditorState state = withRectangle();

        assertNull(state.addDoor(new PointMm(0, 0), new PointMm(1000, 0)));
    }

    @Test
    public void aWallWithDoorsCannotBeReversedOrTheDoorDistancesInvert() {
        FieldEditorState state = withRectangle();
        String id = state.addWall(new PointMm(0, 2000), new PointMm(6000, 2000));
        state.addDoor(new PointMm(2000, 2000), new PointMm(3000, 2000));

        assertFalse(state.canReverse(id));
        assertFalse(state.reverseWall(id));

        state.deleteDoor(id, state.walls().get(0).doors().get(0).id());
        assertTrue(state.canReverse(id));
        assertTrue(state.reverseWall(id));
        assertEquals(new PointMm(6000, 2000), state.walls().get(0).a());
    }

    @Test
    public void deletingAWallAlsoDropsItsDoorStep() {
        FieldEditorState state = withRectangle();
        String id = state.addWall(new PointMm(0, 2000), new PointMm(6000, 2000));

        assertTrue(state.deleteWall(id));
        assertTrue(state.walls().isEmpty());
        assertNull(state.selectedWallId());
    }

    @Test
    public void submittingRequiresEverySiteAndAnArea() {
        FieldEditorState state = new FieldEditorState();

        assertFalse(state.canSubmit());
        assertTrue(state.localProblems().contains("BOUNDARY_OPEN"));

        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(8000, 5000));
        assertTrue(state.localProblems().contains("START_MISSING"));

        state.placeStart(Role.POLICE, new PointMm(1000, 1000));
        state.placeStart(Role.THIEF, new PointMm(7000, 4000));
        for (int i = 0; i < 3; i++) {
            state.placeMaterial(i, new PointMm(2000 + i * 1000, 1000), new PointMm(3000, 3000));
        }
        state.placeExit(0, new PointMm(500, 500));
        state.placeExit(1, new PointMm(7500, 500));

        assertTrue("expected a complete draft, got " + state.localProblems(), state.canSubmit());
    }

    @Test
    public void undoRestoresThePreviousDraftIncludingDeletions() {
        FieldEditorState state = withRectangle();
        state.addWall(new PointMm(0, 2000), new PointMm(6000, 2000));

        state.undo();

        assertTrue(state.walls().isEmpty());
        assertEquals(4, state.boundary().size());
    }

    @Test
    public void undoOnAFreshEditorDoesNothing() {
        FieldEditorState state = new FieldEditorState();

        state.undo();

        assertTrue(state.boundary().isEmpty());
        assertFalse(state.canUndo());
    }

    @Test
    public void theDraftCarriesTheSchemaVersionAndTheFixedReferenceImage() {
        FieldEditorState state = withRectangle();

        assertEquals(FieldEditorState.SCHEMA_VERSION, state.draft().schemaVersion());
        assertEquals(FieldEditorState.DEFAULT_REFERENCE_ID, state.draft().referenceId());
        assertEquals(4, state.draft().boundary().size());
        assertEquals(3, state.draft().materials().size());
        assertEquals(2, state.draft().exits().size());
    }

    @Test
    public void aProjectionOfAPointBesideTheWallUsesThePerpendicularFoot() {
        Wall wall = new Wall("W1", new PointMm(0, 0), new PointMm(4000, 0), List.of());

        assertEquals(2000, FieldEditorState.projectOntoWall(wall, new PointMm(2000, 1500)));
    }

    @Test
    public void aDoorlessWallCanHaveEitherEndDragged() {
        FieldEditorState state = withRectangle();
        String id = state.addWall(new PointMm(0, 2000), new PointMm(6000, 2000));

        assertTrue(state.moveWallPoint(id, true, new PointMm(7000, 2500)));
        assertEquals(new PointMm(7000, 2500), state.walls().get(0).b());
        assertEquals("the other end stays", new PointMm(0, 2000), state.walls().get(0).a());

        assertTrue(state.moveWallPoint(id, false, new PointMm(-500, 1500)));
        assertEquals(new PointMm(-500, 1500), state.walls().get(0).a());
    }

    @Test
    public void aWallWithDoorsRefusesToBeDragged() {
        FieldEditorState state = withRectangle();
        String id = state.addWall(new PointMm(0, 2000), new PointMm(6000, 2000));
        state.addDoor(new PointMm(2000, 2000), new PointMm(3000, 2000));

        assertFalse("moving an end would re-measure the door",
                state.moveWallPoint(id, true, new PointMm(7000, 2000)));
        assertEquals(new PointMm(6000, 2000), state.walls().get(0).b());
    }

    @Test
    public void draggingAnEndOntoTheOtherIsRefused() {
        FieldEditorState state = withRectangle();
        String id = state.addWall(new PointMm(0, 2000), new PointMm(6000, 2000));

        assertFalse(state.moveWallPoint(id, true, new PointMm(0, 2000)));
        assertEquals(new PointMm(6000, 2000), state.walls().get(0).b());
    }

    @Test
    public void draggingAnUnknownWallChangesNothing() {
        FieldEditorState state = withRectangle();

        assertFalse(state.moveWallPoint("W9", true, new PointMm(1000, 1000)));
        assertTrue(state.walls().isEmpty());
    }

    @Test
    public void aWallDragCanBeUndone() {
        FieldEditorState state = withRectangle();
        String id = state.addWall(new PointMm(0, 2000), new PointMm(6000, 2000));

        state.moveWallPoint(id, true, new PointMm(7000, 2500));
        state.undo();

        assertEquals(new PointMm(6000, 2000), state.walls().get(0).b());
    }

    @Test
    public void anIncompleteDraftReportsItsFirstProblem() {
        FieldEditorState state = new FieldEditorState();

        assertEquals("BOUNDARY_OPEN", state.firstProblem(TestRules.basic()));
    }

    @Test
    public void aCompleteDraftReportsNothing() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(12000, 10000));
        state.placeStart(Role.POLICE, new PointMm(1500, 1500));
        state.placeStart(Role.THIEF, new PointMm(10000, 8000));
        for (int i = 0; i < 3; i++) {
            state.placeMaterial(i, new PointMm(2000 + i * 1000, 1200), new PointMm(9000, 8000));
        }
        state.placeExit(0, new PointMm(800, 9000));
        state.placeExit(1, new PointMm(11200, 800));

        assertNull(state.firstProblem(TestRules.basic()));
    }

    @Test
    public void aCornerCanBeRemovedWhileThreeRemain() {
        FieldEditorState state = new FieldEditorState();
        state.addBoundaryPoint(new PointMm(0, 0));
        state.addBoundaryPoint(new PointMm(6000, 0));
        state.addBoundaryPoint(new PointMm(6000, 5000));
        state.addBoundaryPoint(new PointMm(0, 5000));

        assertTrue(state.deleteBoundaryPoint(3));

        assertEquals(3, state.boundary().size());
        assertEquals(new PointMm(6000, 5000), state.boundary().get(2));
    }

    @Test
    public void theRingNeverDropsBelowThreeCorners() {
        FieldEditorState state = new FieldEditorState();
        state.addBoundaryPoint(new PointMm(0, 0));
        state.addBoundaryPoint(new PointMm(6000, 0));
        state.addBoundaryPoint(new PointMm(6000, 5000));

        assertFalse(state.deleteBoundaryPoint(0));
        assertEquals(3, state.boundary().size());
    }

    @Test
    public void removingACornerCanBeUndone() {
        FieldEditorState state = withRectangle();

        state.deleteBoundaryPoint(1);
        state.undo();

        assertEquals(4, state.boundary().size());
    }

    @Test
    public void aWalkedRingReplacesTheBoundary() {
        FieldEditorState state = withRectangle();
        List<PointMm> walked = List.of(new PointMm(0, 0), new PointMm(8000, 0),
                new PointMm(8000, 7000), new PointMm(0, 7000));

        assertTrue(state.setBoundary(walked));

        assertEquals(4, state.boundary().size());
        assertEquals(8000, state.boundary().get(1).xMm());
    }

    @Test
    public void aRingWithTwoPointsIsNotABoundary() {
        FieldEditorState state = withRectangle();

        assertFalse(state.setBoundary(List.of(new PointMm(0, 0), new PointMm(1, 1))));
        assertEquals(4, state.boundary().size());
    }

    @Test
    public void replacingTheBoundaryCanBeUndone() {
        FieldEditorState state = withRectangle();
        state.setBoundary(List.of(new PointMm(0, 0), new PointMm(5000, 0),
                new PointMm(5000, 5000)));

        state.undo();

        assertEquals(4, state.boundary().size());
    }
}
