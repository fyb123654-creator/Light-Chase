package com.lightchase.game.field;

import com.lightchase.game.field.FieldMatchWorld.Point;
import com.lightchase.game.field.FieldMatchWorld.Segment;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Field geometry unit tests. The first three cases are the v3 prototype's
 * {@code FieldMatchWorldTest}; the last one pins the adaptation to main's flat-ended
 * opaque bands (walls split at doors, no rounded caps around a wall end).
 */
public class FieldMatchWorldTest {
    private final FieldMatchWorld world = new FieldMatchWorld(
            List.of(new Point(0, 0), new Point(10, 0), new Point(10, 10), new Point(0, 10)),
            List.of(new Segment(new Point(5, 0), new Point(5, 10))),
            0.3);

    @Test
    public void boundaryAndWallThicknessBlockStanding() {
        assertTrue(world.canStand(2, 5, 0.3));
        assertFalse(world.canStand(5, 5, 0.3));
        assertFalse(world.canStand(-0.1, 5, 0.3));
        assertFalse(world.canStand(11, 5, 0.3));
    }

    @Test
    public void beamUsesRangeAngleAndWalls() {
        assertTrue(world.inBeam(2, 5, 0, 4, 5, 3, Math.PI / 4));
        assertFalse(world.inBeam(2, 5, 0, 7, 5, 10, Math.PI / 4));
        assertFalse(world.inBeam(2, 5, Math.PI, 4, 5, 10, Math.PI / 4));
        assertFalse(world.inBeam(2, 5, 0, 5, 5, 10, Math.PI / 4));
    }

    @Test
    public void viewRectangleIsIndependentOfWalls() {
        assertTrue(world.inViewRect(2, 5, 5.5, 5, 4, 4));
        assertFalse(world.inViewRect(2, 5, 15, 5, 4, 4));
    }

    @Test
    public void wallEndsAndDoorJambsFollowTheFlatBandContract() {
        FieldMatchWorld gapped = new FieldMatchWorld(
                List.of(new Point(0, 0), new Point(10, 0), new Point(10, 10), new Point(0, 10)),
                List.of(new Segment(new Point(5, 0), new Point(5, 3)),
                        new Segment(new Point(5, 7), new Point(5, 10))),
                0.3);
        // Through the door gap: open.
        assertFalse(gapped.segmentBlocked(2, 5, 8, 5));
        // 0.1 m past a flat wall end is outside the opaque band; the v3 capsule model would
        // have blocked it because it was within half the wall thickness of the end point.
        assertFalse(gapped.segmentBlocked(2, 6.9, 8, 6.9));
        assertTrue(gapped.canStand(5, 6.6, 0.0));
        // Touching the jamb corner counts as blocked (closed band contract).
        assertTrue(gapped.segmentBlocked(2, 7.0, 8, 7.0));
        // Standing on a band edge is inside the closed opaque band...
        assertFalse(gapped.canStand(5, 3.0, 0.0));
        // ...while the middle of the door gap is walkable.
        assertTrue(gapped.canStand(5, 5.0, 0.3));
    }
}
