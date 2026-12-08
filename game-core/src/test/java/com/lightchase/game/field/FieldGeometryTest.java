package com.lightchase.game.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMapException;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.contracts.field.Wall;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static com.lightchase.game.field.FieldTestFixtures.door;
import static com.lightchase.game.field.FieldTestFixtures.draft;
import static com.lightchase.game.field.FieldTestFixtures.exit;
import static com.lightchase.game.field.FieldTestFixtures.fixtureBands;
import static com.lightchase.game.field.FieldTestFixtures.geometryCases;
import static com.lightchase.game.field.FieldTestFixtures.material;
import static com.lightchase.game.field.FieldTestFixtures.mm;
import static com.lightchase.game.field.FieldTestFixtures.rect;
import static com.lightchase.game.field.FieldTestFixtures.sampleDraft;
import static com.lightchase.game.field.FieldTestFixtures.sampleMap;
import static com.lightchase.game.field.FieldTestFixtures.sampleRules;
import static com.lightchase.game.field.FieldTestFixtures.start;
import static com.lightchase.game.field.FieldTestFixtures.step;
import static com.lightchase.game.field.FieldTestFixtures.wall;
import static com.lightchase.game.field.FieldTestFixtures.withBoundary;
import static com.lightchase.game.field.FieldTestFixtures.withExits;
import static com.lightchase.game.field.FieldTestFixtures.withMaterials;
import static com.lightchase.game.field.FieldTestFixtures.withStarts;
import static com.lightchase.game.field.FieldTestFixtures.withWalls;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class FieldGeometryTest {

    private final DefaultFieldGeometryService service = new DefaultFieldGeometryService();
    private final FieldRules rules = sampleRules();

    @Test
    public void sampleMapCompilesToSharedGoldenBands() {
        FieldGeometry geometry = service.validateAndCompile(sampleDraft(), rules);
        assertEquals(fixtureBands(), geometry.wallBands());
        assertEquals(2, geometry.wallBands().size());
        assertEquals(0.15, geometry.wallBands().get(0).halfWidthM(), 0.0);
    }

    @Test
    public void classifyMatchesSharedGeometryVectors() {
        FieldMap map = sampleMap();
        for (FieldTestFixtures.PointCase pointCase : geometryCases().points) {
            assertEquals(pointCase.label, PoseStatus.valueOf(pointCase.status),
                    service.classify(map, pointCase.point));
        }
    }

    @Test
    public void beamAndObservationMatchSharedGeometryVectors() {
        FieldMap map = sampleMap();
        for (FieldTestFixtures.BeamCase beamCase : geometryCases().beamCases) {
            FieldLivePose police = new FieldLivePose(PoseStatus.VALID, beamCase.police, beamCase.aimRad);
            FieldLivePose thief = new FieldLivePose(PoseStatus.VALID, beamCase.thief, null);
            FieldMatchEngine engine = FieldTestFixtures.engine(map, rules, police, thief);
            engine.step(step(1, police, thief));
            FieldPlayerView policeView = engine.viewFor(FieldTestFixtures.POLICE_ID);
            FieldPlayerView thiefView = engine.viewFor(FieldTestFixtures.THIEF_ID);
            assertEquals(beamCase.label, beamCase.eligibleToMark ? 1 : 0,
                    policeView.beam().progressTicks());
            assertEquals(beamCase.label, beamCase.policeBlip, thiefView.policeBlip() != null);
            assertEquals(beamCase.label, beamCase.blocked,
                    FieldPlanar.segmentBlocked(map.geometry().wallBands(), beamCase.police, beamCase.thief));
        }
    }

    @Test
    public void interactionVectorsMatchSharedOcclusionCases() {
        FieldMap map = sampleMap();
        for (FieldTestFixtures.InteractionCase interactionCase : geometryCases().interactionCases) {
            boolean blocked = FieldPlanar.segmentBlocked(map.geometry().wallBands(),
                    interactionCase.thief, interactionCase.target);
            boolean eligible = FieldPlanar.distance(interactionCase.thief, interactionCase.target)
                    <= rules.interactionRangeM() && !blocked;
            assertEquals(interactionCase.label, interactionCase.eligible, eligible);
        }
    }

    @Test
    public void boundaryContactAndDoorJambFollowTheClosedBandRule() {
        FieldMap map = sampleMap();
        assertEquals(PoseStatus.VALID, service.classify(map, new PointM(-10.0, 7.5)));
        assertEquals(PoseStatus.VALID, service.classify(map, new PointM(0.0, 7.5)));
        assertEquals(PoseStatus.IN_WALL, service.classify(map, new PointM(-0.15, 4.0)));
        assertEquals(PoseStatus.IN_WALL, service.classify(map, new PointM(0.15, 4.0)));
        assertEquals(PoseStatus.IN_WALL, service.classify(map, new PointM(0.0, 6.5)));
        assertEquals(PoseStatus.IN_WALL, service.classify(map, new PointM(0.0, 8.5)));
        assertEquals(PoseStatus.OUT_OF_BOUNDS, service.classify(map, new PointM(10.0001, 4.0)));
    }

    @Test
    public void classifyRejectsNonFiniteCoordinates() {
        FieldMap map = sampleMap();
        assertThrows(IllegalArgumentException.class,
                () -> service.classify(map, new PointM(Double.NaN, 4.0)));
        assertThrows(IllegalArgumentException.class,
                () -> service.classify(map, new PointM(1.0, Double.POSITIVE_INFINITY)));
    }

    @Test
    public void classifyUsesTheRotatedBandRectangleInsteadOfABoundingBox() {
        FieldMapDraft draft = draft(
                rect(-10000, 0, 10000, 15000),
                List.of(wall("W1", -5000, 5000, 5000, 10000)),
                List.of(start(Role.POLICE, -6000, 4000), start(Role.THIEF, 6000, 4000)),
                List.of(material("M1", 5000, 5000, -4000, 11000),
                        material("M2", -7000, 10000, 7000, 10000),
                        material("M3", 6000, 12000, -4000, 12000)),
                List.of(exit("E1", -8000, 13000), exit("E2", 8000, 13000)));
        FieldMap map = FieldTestFixtures.compile(draft, rules);
        assertEquals(PoseStatus.IN_WALL, service.classify(map, new PointM(0.0, 7.5)));
        // Inside the wall's axis-aligned bounding box, but 2.2 mm outside the rotated band.
        assertEquals(PoseStatus.VALID, service.classify(map, new PointM(0.0, 5.0)));
    }

    @Test
    public void wallAlongTheOuterBoundaryKeepsHalfOfItsBandOutside() {
        FieldMapDraft draft = draft(
                rect(-10000, 0, 10000, 15000),
                List.of(wall("W1", -10000, 0, -10000, 15000)),
                List.of(start(Role.POLICE, -6000, 4000), start(Role.THIEF, 6000, 4000)),
                List.of(material("M1", 5000, 5000, -4000, 5000),
                        material("M2", -7000, 10000, 5000, 10000),
                        material("M3", 6000, 12000, -4000, 12000)),
                List.of(exit("E1", -8000, 13000), exit("E2", 8000, 13000)));
        FieldMap map = FieldTestFixtures.compile(draft, rules);
        assertEquals(PoseStatus.OUT_OF_BOUNDS, service.classify(map, new PointM(-10.1, 5.0)));
        assertEquals(PoseStatus.IN_WALL, service.classify(map, new PointM(-9.9, 5.0)));
        assertEquals(PoseStatus.VALID, service.classify(map, new PointM(-9.7, 5.0)));
    }

    @Test
    public void startZoneIsCircularAndInclusive() {
        FieldMap map = sampleMap();
        assertTrue(service.isInStartZone(map, rules, Role.POLICE, new PointM(-6.0, 5.5)));
        assertFalse(service.isInStartZone(map, rules, Role.POLICE, new PointM(-6.0, 5.5001)));
        assertFalse(service.isInStartZone(map, rules, Role.POLICE, new PointM(6.0, 4.0)));
        assertTrue(service.isInStartZone(map, rules, Role.THIEF, new PointM(6.0, 4.0)));
        assertFalse(service.isInStartZone(map, rules, Role.THIEF, null));
    }

    @Test
    public void wallThicknessComesFromRules() {
        FieldMapDraft draft = sampleDraft();
        FieldRules thick = FieldTestFixtures.rulesWithThickness(400);
        FieldMap map = FieldTestFixtures.compile(draft, thick);
        assertEquals(0.2, map.geometry().wallBands().get(0).halfWidthM(), 0.0);
        assertEquals(PoseStatus.IN_WALL, service.classify(map, new PointM(0.19, 4.0)));
        assertEquals(PoseStatus.VALID, service.classify(map, new PointM(0.21, 4.0)));
    }

    @Test
    public void emptyWallsAreAllowedAndNothingBlocks() {
        FieldMapDraft draft = withWalls(sampleDraft(), List.of());
        FieldMap map = FieldTestFixtures.compile(draft, rules);
        assertTrue(map.geometry().wallBands().isEmpty());
        assertEquals(PoseStatus.VALID, service.classify(map, new PointM(0.0, 7.5)));
        assertEquals(PoseStatus.VALID, service.classify(map, new PointM(0.0, 4.0)));
    }

    @Test
    public void concaveBoundaryAcceptsInsideWallsAndRejectsWallsCrossingTheNotch() {
        List<PointMm> boundary = List.of(
                mm(0, 0), mm(20000, 0), mm(20000, 10000),
                mm(10000, 10000), mm(10000, 20000), mm(0, 20000));
        List<MaterialSite> materials = List.of(
                material("M1", 3000, 3000, 4000, 4000),
                material("M2", 5000, 5000, 6000, 6000),
                material("M3", 7000, 7000, 8000, 8000));
        FieldMapDraft valid = draft(
                boundary,
                List.of(wall("W1", 10000, 5000, 10000, 10000)),
                List.of(start(Role.POLICE, 2000, 5000), start(Role.THIEF, 5000, 15000)),
                materials,
                List.of(exit("E1", 2000, 15000), exit("E2", 8000, 15000)));
        FieldMap map = FieldTestFixtures.compile(valid, rules);
        assertEquals(PoseStatus.IN_WALL, service.classify(map, new PointM(10.0, 7.5)));
        assertEquals(PoseStatus.VALID, service.classify(map, new PointM(5.0, 15.0)));

        FieldMapDraft invalid = withWalls(valid, List.of(wall("W1", 10000, 5000, 15000, 15000)));
        FieldMapException error = assertThrows(FieldMapException.class,
                () -> service.validateAndCompile(invalid, rules));
        assertEquals("walls[0]", error.path());
    }

    @Test
    public void rejectsBadSchemaAndReference() {
        FieldMapDraft draft = sampleDraft();
        FieldMapDraft badSchema = new FieldMapDraft(2, draft.referenceId(), draft.boundary(),
                draft.walls(), draft.starts(), draft.materials(), draft.exits());
        assertRejected(badSchema, "schemaVersion");
        FieldMapDraft badReference = new FieldMapDraft(1, "OTHER_REF", draft.boundary(),
                draft.walls(), draft.starts(), draft.materials(), draft.exits());
        assertRejected(badReference, "referenceId");
    }

    @Test
    public void rejectsDegenerateBoundaries() {
        FieldMapDraft draft = sampleDraft();
        assertRejected(withBoundary(draft, List.of(mm(-10000, 0), mm(10000, 0))), "boundary");

        List<PointMm> duplicate = new ArrayList<>(draft.boundary());
        duplicate.add(2, mm(10000, 0));
        assertRejected(withBoundary(draft, duplicate), "boundary[2]");

        assertRejected(withBoundary(draft, rect(0, 0, 50, 15000)), "boundary[0]");

        assertRejected(withBoundary(draft, List.of(mm(0, 0), mm(10000, 0), mm(5000, 0), mm(5000, 10000))),
                "boundary[1]");

        assertRejected(withBoundary(draft, List.of(mm(100001, 0), mm(10000, 0), mm(10000, 10000))),
                "boundary[0]");
    }

    @Test
    public void selfIntersectingBoundaryIsAcceptedWhenAreaAndPointsAreValid() {
        List<PointMm> boundary = List.of(
                mm(0, 0), mm(30000, 0), mm(0, 10000), mm(10000, 10000));
        FieldMapDraft draft = draft(boundary, List.of(),
                List.of(start(Role.POLICE, 6000, 5000), start(Role.THIEF, 7000, 5000)),
                List.of(material("M1", 6000, 6000, 7000, 6000),
                        material("M2", 7000, 6000, 8000, 6000),
                        material("M3", 8000, 6000, 9000, 6000)),
                List.of(exit("E1", 8000, 5000), exit("E2", 9000, 5000)));
        service.validateAndCompile(draft, rules);
    }

    @Test
    public void rejectsAreaAndSpanOutOfRange() {
        FieldMapDraft draft = sampleDraft();
        assertRejected(withBoundary(draft, rect(0, 0, 9999, 10000)), "boundary");
        assertRejected(withBoundary(draft, rect(0, 0, 40000, 30001)), "boundary");
        assertRejected(withBoundary(draft, rect(0, 0, 50001, 2000)), "boundary");

        FieldMapDraft minArea = draft(rect(0, 0, 10000, 10000), List.of(),
                List.of(start(Role.POLICE, 2000, 2000), start(Role.THIEF, 8000, 8000)),
                List.of(material("M1", 1000, 1000, 9000, 1000),
                        material("M2", 1000, 5000, 9000, 5000),
                        material("M3", 1000, 9000, 9000, 9000)),
                List.of(exit("E1", 2000, 9000), exit("E2", 8000, 9000)));
        service.validateAndCompile(minArea, rules);

        FieldMapDraft maxArea = draft(rect(0, 0, 40000, 30000), List.of(),
                List.of(start(Role.POLICE, 2000, 2000), start(Role.THIEF, 38000, 28000)),
                List.of(material("M1", 1000, 1000, 39000, 1000),
                        material("M2", 1000, 15000, 39000, 15000),
                        material("M3", 1000, 29000, 39000, 29000)),
                List.of(exit("E1", 2000, 28000), exit("E2", 38000, 2000)));
        service.validateAndCompile(maxArea, rules);
    }

    @Test
    public void rejectsWallsOutsideDuplicateOrTooShort() {
        FieldMapDraft draft = sampleDraft();
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 0, 0, 16000))), "walls[0]");
        assertRejected(withWalls(draft, List.of(wall("W1", -11000, 7000, 1000, 7000))), "walls[0]");
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 0, 0, 0))), "walls[0]");
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 7000, 50, 7000))), "walls[0]");
        assertRejected(withWalls(draft, List.of(
                draft.walls().get(0), wall("W2", 0, 15000, 0, 0))), "walls[1]");
    }

    @Test
    public void rejectsInvalidDoorGaps() {
        FieldMapDraft draft = sampleDraft();
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 0, 0, 15000, door("G1", 0, 1000)))),
                "walls[0].doors[0]");
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 0, 0, 15000, door("G1", 14000, 15000)))),
                "walls[0].doors[0]");
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 0, 0, 15000, door("G1", 6500, 6799)))),
                "walls[0].doors[0]");
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 0, 0, 15000,
                door("G1", 6500, 8500), door("G2", 8000, 9000)))), "walls[0].doors[1]");
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 0, 0, 15000,
                door("G1", 6500, 8500), door("G2", 8500, 9000)))), "walls[0].doors[1]");

        List<DoorGap> doors = new ArrayList<>();
        for (int i = 0; i < 13; i++) {
            doors.add(door("G" + (i + 1), 1000 + i * 600, 1000 + i * 600 + 500));
        }
        assertRejected(withWalls(draft, List.of(new Wall("W1", mm(0, 0), mm(0, 15000), doors))),
                "walls[0].doors[12]");
    }

    @Test
    public void rejectsPointsOutsideOrTouchingWallBands() {
        FieldMapDraft draft = sampleDraft();
        List<MaterialSite> materials = new ArrayList<>(draft.materials());
        materials.set(0, material("M1", 0, 5000, -4000, 5000));
        assertRejected(withMaterials(draft, materials), "materials[0].pickup");

        materials.set(0, material("M1", 150, 5000, -4000, 5000));
        assertRejected(withMaterials(draft, materials), "materials[0].pickup");

        assertRejected(withStarts(draft, List.of(start(Role.POLICE, 0, 4000),
                start(Role.THIEF, 6000, 4000))), "starts[0].point");

        assertRejected(withExits(draft, List.of(exit("E1", 11000, 13000),
                exit("E2", 8000, 13000))), "exits[0].point");
    }

    @Test
    public void rejectsWrongCountsRolesAndIds() {
        FieldMapDraft draft = sampleDraft();
        assertRejected(withStarts(draft, List.of(start(Role.POLICE, -6000, 4000),
                start(Role.POLICE, 6000, 4000))), "starts[1].role");
        assertRejected(withStarts(draft, List.of(start(Role.POLICE, -6000, 4000))), "starts");
        assertRejected(withMaterials(draft, List.of(draft.materials().get(0),
                draft.materials().get(1))), "materials");
        assertRejected(withExits(draft, List.of(draft.exits().get(0))), "exits");

        assertRejected(withWalls(draft, List.of(wall("w1", 0, 0, 0, 15000))), "walls[0].id");
        assertRejected(withWalls(draft, List.of(wall("W1", 0, 0, 0, 15000),
                wall("W1", 1000, 0, 1000, 15000))), "walls[1].id");

        List<MaterialSite> materials = new ArrayList<>(draft.materials());
        materials.set(0, material("W1", 5000, 5000, -4000, 5000));
        assertRejected(withMaterials(draft, materials), "materials[0].id");
    }

    @Test
    public void rejectsMissingArguments() {
        assertThrows(IllegalArgumentException.class, () -> service.validateAndCompile(null, rules));
        assertThrows(IllegalArgumentException.class, () -> service.validateAndCompile(sampleDraft(), null));
    }

    private void assertRejected(FieldMapDraft draft, String expectedPath) {
        FieldMapException error = assertThrows(FieldMapException.class,
                () -> service.validateAndCompile(draft, rules));
        assertEquals(expectedPath, error.path());
    }
}
