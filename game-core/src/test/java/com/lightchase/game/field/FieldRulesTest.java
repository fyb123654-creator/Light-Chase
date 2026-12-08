package com.lightchase.game.field;

import com.lightchase.contracts.field.FieldMapException;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.data.FieldDataFiles;
import org.junit.Test;

import static com.lightchase.game.field.FieldTestFixtures.sampleDraft;
import static com.lightchase.game.field.FieldTestFixtures.sampleRules;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class FieldRulesTest {

    private final DefaultFieldGeometryService service = new DefaultFieldGeometryService();

    @Test
    public void bundledRulesMatchTheSharedFixture() {
        assertEquals(sampleRules(), FieldDataFiles.bundledRules());
    }

    @Test
    public void documentedFirstVersionDefaultsAreStable() {
        FieldRules rules = FieldDataFiles.bundledRules();
        assertEquals(30, rules.tickRate());
        assertEquals(7200, rules.durationTicks());
        assertEquals(3000, rules.countdownMs());
        assertEquals(12.0, rules.beamRangeM(), 0.0);
        assertEquals(0.5235987755982988, rules.beamHalfAngleRad(), 0.0);
        assertEquals(45, rules.beamMarkTicks());
        assertEquals(3, rules.maxMarks());
        assertEquals(45, rules.invisibleTicks());
        assertEquals(30, rules.immuneTicks());
        assertEquals(12.0, rules.observationRangeM(), 0.0);
        assertEquals(1.5, rules.interactionRangeM(), 0.0);
        assertEquals(30, rules.interactionTicks());
        assertEquals(1.5, rules.spawnRangeM(), 0.0);
        assertEquals(500, rules.poseMaxAgeMs());
        assertEquals(250, rules.intentLeaseMs());
        assertEquals(300, rules.wallThicknessMm());
        assertEquals(100, rules.minAreaM2());
        assertEquals(1200, rules.maxAreaM2());
        assertEquals(50000, rules.maxSpanMm());
        assertEquals(40, rules.maxVertices());
        assertEquals(32, rules.maxWalls());
        assertEquals(12, rules.maxDoors());
        assertEquals(100, rules.minSegmentMm());
        assertEquals(300, rules.minDoorWidthMm());
    }

    @Test
    public void geometryRejectsMapsOutsideConfiguredAreaAndSpan() {
        FieldRules areaRules = FieldTestFixtures.rulesWithArea(400, 1200);
        FieldMapException areaError = assertThrows(FieldMapException.class,
                () -> service.validateAndCompile(sampleDraft(), areaRules));
        assertEquals("boundary", areaError.path());

        FieldRules spanRules = FieldTestFixtures.rulesWithSpan(20000);
        FieldMapException spanError = assertThrows(FieldMapException.class,
                () -> service.validateAndCompile(sampleDraft(), spanRules));
        assertEquals("boundary", spanError.path());
    }
}
