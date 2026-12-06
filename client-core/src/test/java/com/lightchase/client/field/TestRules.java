package com.lightchase.client.field;

import com.lightchase.contracts.field.FieldRules;

/**
 * The real field rules from {@code docs/development/fixtures/field-v1/rules.json}, plus two
 * variants that tighten a single limit so one check can be asserted in isolation.
 */
final class TestRules {

    private TestRules() {
    }

    /** The shared fixture values: a room of 100–1200 m2, 300 mm walls, 300 mm door minimum. */
    static FieldRules basic() {
        return new FieldRules(
                30, 7200, 3000,
                12.0, 0.5235987755982988,
                45, 3, 45, 30,
                12.0, 1.5, 30, 1.5,
                500, 250,
                300, 100, 1200, 50000, 24, 32, 12,
                100, 300);
    }

    static FieldRules withDoorMinimum(int doorMinMm) {
        FieldRules r = basic();
        return new FieldRules(r.tickRate(), r.durationTicks(), r.countdownMs(), r.beamRangeM(),
                r.beamHalfAngleRad(), r.beamMarkTicks(), r.maxMarks(), r.invisibleTicks(),
                r.immuneTicks(), r.observationRangeM(), r.interactionRangeM(), r.interactionTicks(),
                r.spawnRangeM(), r.poseMaxAgeMs(), r.intentLeaseMs(), r.wallThicknessMm(),
                r.minAreaM2(), r.maxAreaM2(), r.maxSpanMm(), r.maxVertices(), r.maxWalls(),
                r.maxDoors(), r.minSegmentMm(), doorMinMm);
    }

    static FieldRules withMinSegment(int segmentMm) {
        FieldRules r = basic();
        return new FieldRules(r.tickRate(), r.durationTicks(), r.countdownMs(), r.beamRangeM(),
                r.beamHalfAngleRad(), r.beamMarkTicks(), r.maxMarks(), r.invisibleTicks(),
                r.immuneTicks(), r.observationRangeM(), r.interactionRangeM(), r.interactionTicks(),
                r.spawnRangeM(), r.poseMaxAgeMs(), r.intentLeaseMs(), r.wallThicknessMm(),
                r.minAreaM2(), r.maxAreaM2(), r.maxSpanMm(), r.maxVertices(), r.maxWalls(),
                r.maxDoors(), segmentMm, r.minDoorWidthMm());
    }
}
