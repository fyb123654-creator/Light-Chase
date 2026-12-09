package com.lightchase.game.core;

import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.MapPoint;
import com.lightchase.contracts.MaterialPoint;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.SpawnPose;
import com.lightchase.contracts.WallCell;
import com.lightchase.contracts.geometry.WorldGeometry;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** The classic world must forward exactly the shared grid geometry. */
public class ClassicMatchWorldTest {
    private static final double HALF_BEAM = Math.toRadians(30);

    private static MapDefinition room() {
        List<WallCell> walls = new ArrayList<>();
        // A 2x2 block around (4..5, 4..5) in a 10x10 open room.
        for (int col = 4; col <= 5; col++) {
            for (int row = 4; row <= 5; row++) {
                walls.add(new WallCell(col, row));
            }
        }
        return new MapDefinition("t", 1, 10, 10, walls,
                new HashMap<Role, SpawnPose>(), new ArrayList<MaterialPoint>(),
                new ArrayList<MapPoint>(), new ArrayList<MapPoint>());
    }

    private final MapDefinition map = room();
    private final ClassicMatchWorld world = new ClassicMatchWorld(map);

    @Test
    public void rejectsNullMap() {
        assertThrows(IllegalArgumentException.class, () -> new ClassicMatchWorld(null));
    }

    @Test
    public void canStandMatchesGridGeometry() {
        assertTrue(world.canStand(2.0, 2.0, 0.25));
        assertFalse(world.canStand(4.5, 4.5, 0.25));
        assertFalse(world.canStand(0.1, 5.0, 0.25));
        assertFalse(world.canStand(9.95, 5.0, 0.25));
        assertEquals(WorldGeometry.canStand(map, 2.0, 2.0, 0.25),
                world.canStand(2.0, 2.0, 0.25));
    }

    @Test
    public void segmentBlockedMatchesGridGeometry() {
        assertTrue(world.segmentBlocked(2.0, 4.5, 8.0, 4.5));
        assertFalse(world.segmentBlocked(2.0, 2.0, 8.0, 2.0));
        // Grazing the wall corner at (4,4) still blocks sight.
        assertTrue(world.segmentBlocked(3.0, 3.0, 5.0, 5.0));
        assertEquals(WorldGeometry.segmentBlocked(map, 2.0, 4.5, 8.0, 4.5),
                world.segmentBlocked(2.0, 4.5, 8.0, 4.5));
    }

    @Test
    public void beamChecksRangeAngleAndWalls() {
        double heading = 0.0; // facing +x
        assertTrue(world.inBeam(1.0, 1.0, heading, 3.0, 1.0, 4.0, HALF_BEAM));
        assertFalse(world.inBeam(1.0, 1.0, heading, 5.5, 1.0, 4.0, HALF_BEAM));
        assertFalse(world.inBeam(1.0, 1.0, heading, 2.0, 3.0, 4.0, HALF_BEAM));
        // Exactly 30 degrees is inside; 30.001 is not.
        double boundary = 1.0 + Math.tan(HALF_BEAM);
        assertTrue(world.inBeam(1.0, 1.0, heading, 2.0, boundary, 4.0, HALF_BEAM));
        assertFalse(world.inBeam(1.0, 1.0, heading, 2.0, boundary + 0.01, 4.0, HALF_BEAM));
        // Wall between police at (3.5,4.5) and thief at (6.5,4.5).
        assertFalse(world.inBeam(3.5, 4.5, heading, 6.5, 4.5, 4.0, HALF_BEAM));
        // Zero distance ignores the angle.
        assertTrue(world.inBeam(2.0, 2.0, Math.PI, 2.0, 2.0, 4.0, HALF_BEAM));
    }

    @Test
    public void thiefViewRectangleIncludesBoundary() {
        double halfWidth = 8.0 * 16 / 9 / 2;
        double halfHeight = 4.0;
        assertTrue(world.inViewRect(5 + halfWidth, 9, 5, 5, halfWidth, halfHeight));
        assertTrue(world.inViewRect(5 - halfWidth, 1, 5, 5, halfWidth, halfHeight));
        assertFalse(world.inViewRect(5, 5 + halfHeight + 0.01, 5, 5, halfWidth, halfHeight));
        assertFalse(world.inViewRect(5 + halfWidth + 0.01, 5, 5, 5, halfWidth, halfHeight));
        assertEquals(WorldGeometry.inViewRect(5, 5, 5 + halfWidth, 9, halfWidth, halfHeight),
                world.inViewRect(5 + halfWidth, 9, 5, 5, halfWidth, halfHeight));
    }
}
