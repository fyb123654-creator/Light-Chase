package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.PointMm;

import org.junit.Test;

import java.util.List;

/** The checks that exist because this is a real room with real people in it. */
public class FieldMapChecksTest {

    private static List<PointMm> room(int wMm, int hMm) {
        return List.of(new PointMm(0, 0), new PointMm(wMm, 0),
                new PointMm(wMm, hMm), new PointMm(0, hMm));
    }

    @Test
    public void aPointInsideAndOutsideTheFloorAreToldApart() {
        List<PointMm> ring = room(8000, 5000);

        assertTrue(FieldMapChecks.inside(ring, new PointMm(4000, 2500)));
        assertFalse(FieldMapChecks.inside(ring, new PointMm(9000, 2500)));
        assertFalse(FieldMapChecks.inside(ring, new PointMm(-1, 2500)));
    }

    @Test
    public void aFigureOfEightFloorIsRejected() {
        // A bow-tie: edge 1-3 crosses edge 0-2.
        List<PointMm> bowTie = List.of(
                new PointMm(0, 0), new PointMm(4000, 4000),
                new PointMm(4000, 0), new PointMm(0, 4000));

        assertTrue(FieldMapChecks.selfIntersects(bowTie));
        assertFalse(FieldMapChecks.selfIntersects(room(8000, 5000)));
    }

    @Test
    public void theSpanIsTheLongerSide() {
        assertEquals(8000, FieldMapChecks.spanMm(room(8000, 5000)));
    }

    @Test
    public void aDoorNarrowerThanTheRulesMinimumIsReported() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(8000, 5000));
        String wallId = state.addWall(new PointMm(0, 2500), new PointMm(8000, 2500));
        state.addDoor(new PointMm(3000, 2500), new PointMm(3300, 2500));   // 300 mm

        List<String> problems = FieldMapChecks.problems(state.draft(), TestRules.withDoorMinimum(600));

        assertTrue(problems.contains("DOOR_TOO_NARROW:D1"));
        assertEquals(wallId, state.selectedWallId());
    }

    @Test
    public void aDoorWideEnoughIsNotReported() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(8000, 5000));
        state.addWall(new PointMm(0, 2500), new PointMm(8000, 2500));
        state.addDoor(new PointMm(3000, 2500), new PointMm(3900, 2500));   // 900 mm

        List<String> problems = FieldMapChecks.problems(state.draft(), TestRules.withDoorMinimum(600));

        assertFalse(problems.toString(), problems.stream().anyMatch(p -> p.startsWith("DOOR_TOO_NARROW")));
    }

    @Test
    public void aWallThatLeavesTheFloorIsReported() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(8000, 5000));
        state.addWall(new PointMm(0, 2500), new PointMm(12000, 2500));

        List<String> problems = FieldMapChecks.problems(state.draft(), TestRules.basic());

        assertTrue(problems.toString(), problems.contains("WALL_OUTSIDE:W1"));
    }

    @Test
    public void aStartOutsideTheFloorIsReported() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(8000, 5000));
        state.placeStart(Role.POLICE, new PointMm(-500, 1000));
        state.placeStart(Role.THIEF, new PointMm(7000, 4000));

        List<String> problems = FieldMapChecks.problems(state.draft(), TestRules.basic());

        assertTrue(problems.toString(), problems.contains("START_OUTSIDE:POLICE"));
    }

    @Test
    public void aFloorTooSmallForTwoPeopleAndThreeTaskPairsIsReported() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(2000, 2000));   // 4 m2

        List<String> problems = FieldMapChecks.problems(state.draft(), TestRules.basic());

        assertTrue(problems.toString(), problems.contains("AREA_TOO_SMALL"));
    }

    @Test
    public void aWallShorterThanTheNoiseFloorIsReported() {
        FieldEditorState state = new FieldEditorState();
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(8000, 5000));
        state.addWall(new PointMm(4000, 2500), new PointMm(4050, 2500));         // 50 mm

        List<String> problems = FieldMapChecks.problems(state.draft(), TestRules.withMinSegment(200));

        assertTrue(problems.toString(), problems.contains("WALL_TOO_SHORT:W1"));
    }

    @Test
    public void aCompleteFloorWithEverythingPlacedHasNoProblems() {
        FieldEditorState state = new FieldEditorState();
        // 12 m x 10 m = 120 m2, above the 100 m2 minimum the real rules use.
        state.addRectangleBoundary(new PointMm(0, 0), new PointMm(12000, 10000));
        state.addWall(new PointMm(6000, 0), new PointMm(6000, 4000));
        state.addDoor(new PointMm(6000, 1000), new PointMm(6000, 1900));
        state.placeStart(Role.POLICE, new PointMm(1500, 1500));
        state.placeStart(Role.THIEF, new PointMm(10000, 8000));
        for (int i = 0; i < 3; i++) {
            state.placeMaterial(i, new PointMm(2000 + i * 1000, 1200), new PointMm(9000, 8000));
        }
        state.placeExit(0, new PointMm(800, 9000));
        state.placeExit(1, new PointMm(11200, 800));

        assertEquals(List.of(), FieldMapChecks.problems(state.draft(), TestRules.basic()));
    }
}
