package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;

import org.junit.Test;

import java.util.List;

/** A doorway must be a hole in the band, not a line drawn across it. */
public class WallSegmentsTest {

    private static Wall wall(DoorGap... doors) {
        // A 6 m wall along +x, so a distance along the wall is also its x in millimetres.
        return new Wall("W1", new PointMm(0, 0), new PointMm(6000, 0), List.of(doors));
    }

    @Test
    public void aWallWithoutDoorsIsOnePiece() {
        List<WallSegments.Piece> pieces = WallSegments.solid(wall());

        assertEquals(1, pieces.size());
        assertEquals(0, pieces.get(0).a.xMm());
        assertEquals(6000, pieces.get(0).b.xMm());
    }

    @Test
    public void aDoorInTheMiddleSplitsTheWallInTwo() {
        List<WallSegments.Piece> pieces = WallSegments.solid(
                wall(new DoorGap("D1", 2000, 3000)));

        assertEquals(2, pieces.size());
        assertEquals(0, pieces.get(0).a.xMm());
        assertEquals(2000, pieces.get(0).b.xMm());
        assertEquals(3000, pieces.get(1).a.xMm());
        assertEquals(6000, pieces.get(1).b.xMm());
    }

    @Test
    public void aDoorAtTheEndLeavesOnlyThePartBeforeIt() {
        List<WallSegments.Piece> pieces = WallSegments.solid(
                wall(new DoorGap("D1", 5000, 6000)));

        assertEquals(1, pieces.size());
        assertEquals(0, pieces.get(0).a.xMm());
        assertEquals(5000, pieces.get(0).b.xMm());
    }

    @Test
    public void aDoorAtTheStartLeavesOnlyThePartAfterIt() {
        List<WallSegments.Piece> pieces = WallSegments.solid(
                wall(new DoorGap("D1", 0, 1000)));

        assertEquals(1, pieces.size());
        assertEquals(1000, pieces.get(0).a.xMm());
        assertEquals(6000, pieces.get(0).b.xMm());
    }

    @Test
    public void twoDoorsGiveThreePiecesInOrder() {
        List<WallSegments.Piece> pieces = WallSegments.solid(
                wall(new DoorGap("D2", 4000, 4500), new DoorGap("D1", 1000, 1500)));

        assertEquals(3, pieces.size());
        assertEquals(0, pieces.get(0).a.xMm());
        assertEquals(1000, pieces.get(0).b.xMm());
        assertEquals(1500, pieces.get(1).a.xMm());
        assertEquals(4000, pieces.get(1).b.xMm());
        assertEquals(4500, pieces.get(2).a.xMm());
        assertEquals(6000, pieces.get(2).b.xMm());
    }

    @Test
    public void aDoorThatCoversTheWholeWallLeavesNothingToDraw() {
        assertTrue(WallSegments.solid(wall(new DoorGap("D1", 0, 6000))).isEmpty());
    }

    @Test
    public void overlappingDoorsDoNotProduceAnOverlappingPiece() {
        List<WallSegments.Piece> pieces = WallSegments.solid(
                wall(new DoorGap("D1", 1000, 3000), new DoorGap("D2", 2000, 4000)));

        assertEquals(2, pieces.size());
        assertEquals(0, pieces.get(0).a.xMm());
        assertEquals(1000, pieces.get(0).b.xMm());
        assertEquals(4000, pieces.get(1).a.xMm());
        assertEquals(6000, pieces.get(1).b.xMm());
    }

    @Test
    public void theDoorwayTestAnswersForPointsInsideTheGap() {
        Wall w = wall(new DoorGap("D1", 2000, 3000));

        assertFalse(WallSegments.inDoorway(w, 1999));
        assertTrue(WallSegments.inDoorway(w, 2500));
        assertFalse(WallSegments.inDoorway(w, 3001));
    }

    @Test
    public void aDiagonalWallStillMeasuresAlongItsOwnAxis() {
        Wall diagonal = new Wall("W2", new PointMm(0, 0), new PointMm(3000, 4000),
                List.of(new DoorGap("D1", 2500, 3500)));

        List<WallSegments.Piece> pieces = WallSegments.solid(diagonal);   // length 5000

        assertEquals(2, pieces.size());
        // Half way along a 3-4-5 wall is (1500, 2000).
        assertEquals(1500, pieces.get(0).b.xMm());
        assertEquals(2000, pieces.get(0).b.yMm());
        assertEquals(2100, pieces.get(1).a.xMm());
        assertEquals(2800, pieces.get(1).a.yMm());
    }
}
