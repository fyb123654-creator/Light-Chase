package com.lightchase.data;

import com.lightchase.contracts.field.FieldRules;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class FieldDataFilesTest {

    private static String bundledJson() throws IOException {
        try (InputStream in = FieldDataFiles.class.getResourceAsStream("/rules/field-v1.json")) {
            if (in == null) {
                throw new IOException("Missing /rules/field-v1.json");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static void assertRejected(String json) {
        assertThrows(IllegalArgumentException.class, () -> FieldDataFiles.read(bytes(json)));
    }

    @Test
    public void bundledRulesAreStrictlyReadableAndStable() throws Exception {
        FieldRules rules = FieldDataFiles.bundledRules();
        assertEquals(30, rules.tickRate());
        assertEquals(7200, rules.durationTicks());
        assertEquals(3000, rules.countdownMs());
        assertEquals(12.0, rules.beamRangeM(), 0.0);
        assertEquals(45, rules.beamMarkTicks());
        assertEquals(3, rules.maxMarks());
        assertEquals(45, rules.invisibleTicks());
        assertEquals(30, rules.immuneTicks());
        assertEquals(1.5, rules.interactionRangeM(), 0.0);
        assertEquals(30, rules.interactionTicks());
        assertEquals(300, rules.wallThicknessMm());
        assertEquals(100, rules.minAreaM2());
        assertEquals(1200, rules.maxAreaM2());
        assertEquals(50000, rules.maxSpanMm());
        assertEquals(40, rules.maxVertices());
        assertEquals(32, rules.maxWalls());
        assertEquals(12, rules.maxDoors());
        assertEquals(100, rules.minSegmentMm());
        assertEquals(300, rules.minDoorWidthMm());
        assertEquals(rules, FieldDataFiles.read(bytes(bundledJson())));
    }

    @Test
    public void rejectsMissingUnknownAndMisplacedFields() throws Exception {
        String json = bundledJson();
        assertRejected(json.replace("\"tickRate\": 30,", ""));
        assertRejected(json.replace("\"durationTicks\": 7200,", "\"durationTicks\": 7200,\n  \"extra\": 1,"));
        assertRejected(json.replace("\"maxMarks\": 3,", ""));
        assertRejected("[]");
        assertRejected("");
    }

    @Test
    public void rejectsWrongTypesAndNonIntegralValues() throws Exception {
        String json = bundledJson();
        assertRejected(json.replace("\"tickRate\": 30,", "\"tickRate\": 30.5,"));
        assertRejected(json.replace("\"maxMarks\": 3,", "\"maxMarks\": \"3\","));
        assertRejected(json.replace("\"beamRangeM\": 12,", "\"beamRangeM\": \"12\","));
        assertRejected(json.replace("\"beamRangeM\": 12,", "\"beamRangeM\": NaN,"));
        assertRejected(json.replace("\"tickRate\": 30,", "\"tickRate\": 30,\n  \"tickRate\": 30,"));
    }

    @Test
    public void rejectsOutOfRangeOrInconsistentRules() throws Exception {
        String json = bundledJson();
        assertRejected(json.replace("\"tickRate\": 30,", "\"tickRate\": 0,"));
        assertRejected(json.replace("\"durationTicks\": 7200,", "\"durationTicks\": -1,"));
        assertRejected(json.replace("\"countdownMs\": 3000,", "\"countdownMs\": -1,"));
        assertRejected(json.replace("\"beamRangeM\": 12,", "\"beamRangeM\": 0,"));
        assertRejected(json.replace("\"beamHalfAngleRad\": 0.5235987755982988,",
                "\"beamHalfAngleRad\": 2.0,"));
        assertRejected(json.replace("\"maxMarks\": 3,", "\"maxMarks\": 0,"));
        assertRejected(json.replace("\"invisibleTicks\": 45,", "\"invisibleTicks\": -1,"));
        assertRejected(json.replace("\"spawnRangeM\": 1.5,", "\"spawnRangeM\": -0.1,"));
        assertRejected(json.replace("\"wallThicknessMm\": 300,", "\"wallThicknessMm\": 0,"));
        assertRejected(json.replace("\"minAreaM2\": 100,", "\"minAreaM2\": 0,"));
        assertRejected(json.replace("\"maxAreaM2\": 1200,", "\"maxAreaM2\": 99,"));
        assertRejected(json.replace("\"maxVertices\": 40,", "\"maxVertices\": 2,"));
        assertRejected(json.replace("\"maxWalls\": 32,", "\"maxWalls\": -1,"));
        assertRejected(json.replace("\"minDoorWidthMm\": 300", "\"minDoorWidthMm\": 0"));
    }
}
