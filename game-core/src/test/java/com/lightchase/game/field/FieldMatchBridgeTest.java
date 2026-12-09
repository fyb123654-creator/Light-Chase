package com.lightchase.game.field;

import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.MapPoint;
import com.lightchase.contracts.MaterialPoint;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RuleConfig;
import com.lightchase.contracts.SpawnPose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.game.FieldMatchDriver;
import java.util.List;
import org.junit.Test;

import static com.lightchase.game.field.FieldTestFixtures.aimPose;
import static com.lightchase.game.field.FieldTestFixtures.init;
import static com.lightchase.game.field.FieldTestFixtures.pose;
import static com.lightchase.game.field.FieldTestFixtures.sampleDraft;
import static com.lightchase.game.field.FieldTestFixtures.sampleMap;
import static com.lightchase.game.field.FieldTestFixtures.sampleRules;
import static com.lightchase.game.field.FieldTestFixtures.step;
import static com.lightchase.game.field.FieldTestFixtures.wall;
import static com.lightchase.game.field.FieldTestFixtures.withWalls;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The field-to-shared-core bridge: spawns/tasks/exits must survive the conversion, the shared
 * rule values must follow the documented mapping, and the shared world must use the compiled
 * flat wall bands (door gaps open, jambs solid).
 */
public class FieldMatchBridgeTest {

    private final FieldMap sampleMap = sampleMap();
    private final FieldRules sampleRules = sampleRules();

    @Test
    public void sampleFieldMapConvertsSpawnsTasksAndExits() {
        FieldMatchBridge.FieldMatchSetup setup = FieldMatchBridge.compile(sampleMap, sampleRules);
        MapDefinition map = setup.map();

        assertEquals("LC_FIELD_REF_1", map.mapId);
        assertEquals(1, map.mapVersion);
        assertEquals(20, map.width);
        assertEquals(15, map.height);
        assertTrue("the field layout ships no grid wall cells", map.walls.isEmpty());

        SpawnPose police = map.spawns.get(Role.POLICE);
        assertNotNull(police);
        assertEquals(-6.0, police.x, 0.0);
        assertEquals(4.0, police.y, 0.0);
        assertEquals(0.0, police.headingRad, 0.0);
        SpawnPose thief = map.spawns.get(Role.THIEF);
        assertNotNull(thief);
        assertEquals(6.0, thief.x, 0.0);
        assertEquals(4.0, thief.y, 0.0);

        assertEquals(3, map.materials.size());
        MaterialPoint m1 = map.materials.get(0);
        assertEquals("M1", m1.id);
        assertEquals(5.0, m1.x, 0.0);
        assertEquals(5.0, m1.y, 0.0);
        assertEquals("D-M1", m1.deliveryId);
        assertEquals(3, map.deliveries.size());
        MapPoint d1 = map.deliveries.get(0);
        assertEquals("D-M1", d1.id);
        assertEquals(-4.0, d1.x, 0.0);
        assertEquals(5.0, d1.y, 0.0);

        assertEquals(2, map.exits.size());
        assertEquals("E1", map.exits.get(0).id);
        assertEquals(-8.0, map.exits.get(0).x, 0.0);
        assertEquals(13.0, map.exits.get(0).y, 0.0);
        assertEquals("E2", map.exits.get(1).id);
        assertEquals(8.0, map.exits.get(1).x, 0.0);
        assertEquals(13.0, map.exits.get(1).y, 0.0);

        assertNotNull(setup.world());
        // The layout keeps the same geometry the setup exposes.
        assertFalse(setup.layout().world().segmentBlocked(-2.0, 7.5, 2.0, 7.5));
        assertTrue(setup.layout().world().segmentBlocked(-2.0, 4.0, 2.0, 4.0));
    }

    @Test
    public void sharedWorldUsesTheCompiledBandsAndRespectsDoorGaps() {
        FieldMatchWorld world = FieldMatchBridge.compile(sampleMap, sampleRules).world();
        double r = FieldMatchBridge.NOMINAL_RADIUS;

        // Inside the field, next to and on the solid wall.
        assertTrue(world.canStand(-2.0, 4.0, r));
        assertFalse(world.canStand(0.0, 4.0, r));
        // The door gap (6.5..8.5 m along the wall) is walkable, both jambs are not.
        assertTrue(world.canStand(0.0, 7.5, r));
        assertFalse(world.canStand(0.0, 6.5, r));
        assertFalse(world.canStand(0.0, 8.5, r));
        assertFalse(world.canStand(0.0, 9.0, r));
        // Outside the boundary polygon.
        assertFalse(world.canStand(-10.5, 7.5, r));

        // Sight/beam: solid wall blocks, the door gap is open.
        assertTrue(world.segmentBlocked(-2.0, 4.0, 2.0, 4.0));
        assertFalse(world.segmentBlocked(-2.0, 7.5, 2.0, 7.5));
        assertFalse(world.inBeam(-2.0, 4.0, 0.0, 2.0, 4.0, 12.0, Math.PI / 6));
        assertTrue(world.inBeam(-2.0, 7.5, 0.0, 2.0, 7.5, 12.0, Math.PI / 6));
    }

    @Test
    public void sharedWorldMatchesTheLegacyFieldGeometry() {
        FieldMap map = sampleMap();
        FieldMatchWorld world = FieldMatchBridge.compile(map, sampleRules()).world();
        DefaultFieldGeometryService service = new DefaultFieldGeometryService();

        // Standing classification over a half-metre grid covering the whole boundary,
        // including both sides of the wall and both sides of the door jambs.
        for (double x = -11.0; x <= 11.0; x += 0.5) {
            for (double y = 0.0; y <= 15.0; y += 0.5) {
                boolean legacyValid = service.classify(map, new PointM(x, y)) == PoseStatus.VALID;
                assertEquals("standing at " + x + "," + y,
                        legacyValid, world.canStand(x, y, FieldMatchBridge.NOMINAL_RADIUS));
            }
        }

        // Sight/beam blocking over segments that cross the solid wall, the door, both jambs
        // and the boundary corners.
        List<double[]> segments = List.of(
                new double[] {-2, 4, 2, 4},
                new double[] {-2, 7.5, 2, 7.5},
                new double[] {-2, 6.5, 2, 6.5},
                new double[] {-2, 6.6, 2, 6.6},
                new double[] {-2, 8.4, 2, 8.4},
                new double[] {0, 1, 0, 9},
                new double[] {-6, 4, 6, 4},
                new double[] {-6, 4, -4, 13});
        for (double[] segment : segments) {
            boolean legacyBlocked = FieldPlanar.segmentBlocked(map.geometry().wallBands(),
                    new PointM(segment[0], segment[1]), new PointM(segment[2], segment[3]));
            assertEquals("segment " + segment[0] + "," + segment[1] + " -> "
                            + segment[2] + "," + segment[3],
                    legacyBlocked,
                    world.segmentBlocked(segment[0], segment[1], segment[2], segment[3]));
        }
    }

    @Test
    public void wallEndsAreFlatBandsNotRoundedCaps() {
        // A wall without the door: a point 0.1 m past the end of a band and 0.1 m off the
        // centre line is outside the flat opaque band. The v3 capsule model would have
        // treated it as blocked because the distance to the end point is < half thickness.
        FieldMatchWorld world = FieldMatchBridge.compile(
                FieldTestFixtures.compile(
                        withWalls(sampleDraft(), List.of(wall("W1", 0, 0, 0, 7000))),
                        sampleRules()),
                sampleRules()).world();
        assertTrue(world.canStand(0.1, 7.1, FieldMatchBridge.NOMINAL_RADIUS));
        assertFalse(world.canStand(0.1, 6.9, FieldMatchBridge.NOMINAL_RADIUS));
        assertFalse(world.segmentBlocked(-1.0, 7.1, 1.0, 7.1));
        assertTrue(world.segmentBlocked(-1.0, 6.9, 1.0, 6.9));
    }

    @Test
    public void ruleConfigUsesTheDocumentedMapping() {
        RuleConfig rules = FieldMatchBridge.ruleConfig(sampleRules);

        assertEquals(FieldMatchBridge.NOMINAL_SPEED, rules.speed, 0.0);
        // observationRangeM = 12 m mapped to a square view: viewHeight = 2R, aspect = 1.
        assertEquals(24.0, rules.viewHeight, 0.0);
        assertEquals(1.0, rules.viewAspect, 0.0);
        assertEquals(12.0, rules.beamRange, 0.0);
        assertEquals(2.0 * Math.toDegrees(sampleRules.beamHalfAngleRad()),
                rules.beamAngleDeg, 1e-12);
        assertEquals(45, rules.markTicks);
        assertEquals(45, rules.invisibleTicks);
        assertEquals(30, rules.immuneTicks);
        assertEquals(1.5, rules.interactRange, 0.0);
        assertEquals(30, rules.interactTicks);
        assertEquals(3, rules.maxMarks);
        assertEquals(7200, rules.durationTicks);
        assertEquals(30, rules.tickRate);
        // countdownMs 3000 at 30 Hz.
        assertEquals(90, rules.countdownTicks);
        assertEquals(FieldMatchBridge.NOMINAL_RADIUS, rules.radius, 0.0);
    }

    @Test
    public void draftOverloadCompilesTheSameMatchInputs() {
        FieldMatchBridge.FieldMatchSetup fromDraft = FieldMatchBridge.compile(sampleDraft(), sampleRules);
        FieldMatchBridge.FieldMatchSetup fromMap = FieldMatchBridge.compile(sampleMap, sampleRules);

        MapDefinition draftMap = fromDraft.map();
        MapDefinition map = fromMap.map();
        assertEquals(map.mapId, draftMap.mapId);
        assertEquals(map.width, draftMap.width);
        assertEquals(map.height, draftMap.height);
        assertEquals(map.spawns.get(Role.POLICE).x, draftMap.spawns.get(Role.POLICE).x, 0.0);
        assertEquals(map.spawns.get(Role.THIEF).y, draftMap.spawns.get(Role.THIEF).y, 0.0);
        assertEquals(map.materials.size(), draftMap.materials.size());
        assertEquals(map.exits.size(), draftMap.exits.size());
        assertEquals(fromMap.rules().durationTicks, fromDraft.rules().durationTicks);
        assertFalse(fromDraft.world().segmentBlocked(-2.0, 7.5, 2.0, 7.5));
    }

    @Test
    public void defaultFieldRulesConstructTheSharedState() {
        // Bundled FIELD rules run 7200 ticks (240 s at 30 Hz). The bridge maps the duration
        // unchanged, so the shared state must accept and keep that duration instead of
        // clamping it to the classic 180 s (5400 ticks).
        assertEquals(7200, sampleRules.durationTicks());
        FieldMatchDriver driver = new FieldMatchDriver(sampleMap, sampleRules, init());

        assertEquals(7200, driver.viewFor(FieldTestFixtures.POLICE_ID).remainingTicks);
        // A full field step still runs: through the door gap the shared beam accumulates.
        driver.step(step(1, aimPose(-2, 7.5, 0.0), pose(2, 7.5)));
        assertEquals(7199, driver.viewFor(FieldTestFixtures.POLICE_ID).remainingTicks);
        assertEquals(1.0 / sampleRules.beamMarkTicks(),
                driver.viewFor(FieldTestFixtures.POLICE_ID).markProgress, 1e-12);
        assertNull(driver.result());
    }

    @Test
    public void observationMatchesTheLegacyCircularRange() {
        FieldMatchBridge.FieldMatchSetup setup = FieldMatchBridge.compile(sampleMap, sampleRules);
        double halfWidth = setup.rules().viewHeight * setup.rules().viewAspect / 2.0;
        double halfHeight = setup.rules().viewHeight / 2.0;
        // The bridge maps observationRangeM to a 2R x 2R square, so its inscribed circle is
        // exactly the legacy range.
        assertEquals(sampleRules.observationRangeM(), halfWidth, 0.0);
        assertEquals(sampleRules.observationRangeM(), halfHeight, 0.0);

        FieldMatchWorld world = setup.world();
        double range = sampleRules.observationRangeM();
        for (double dx = -13.0; dx <= 13.0; dx += 0.5) {
            for (double dy = -13.0; dy <= 13.0; dy += 0.5) {
                // The legacy field engine's observation predicate is range-only:
                // distance <= observationRangeM.
                boolean legacyVisible = Math.hypot(dx, dy) <= range;
                boolean sharedVisible = world.inViewRect(
                        -6.0, 4.0, -6.0 + dx, 4.0 + dy, halfWidth, halfHeight);
                assertEquals("observation at offset " + dx + "," + dy,
                        legacyVisible, sharedVisible);
            }
        }
        // A square-corner target is inside the view rectangle but outside the legacy circle.
        assertFalse(world.inViewRect(-6.0, 4.0, 4.0, 14.0, halfWidth, halfHeight));
    }
}
