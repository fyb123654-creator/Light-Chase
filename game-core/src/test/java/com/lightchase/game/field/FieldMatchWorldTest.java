package com.lightchase.game.field;

import com.lightchase.game.field.FieldMatchWorld.Point;
import com.lightchase.game.field.FieldMatchWorld.Segment;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
}
