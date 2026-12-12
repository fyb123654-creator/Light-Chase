package com.lightchase.data;

import com.google.gson.JsonObject;
import com.lightchase.contracts.field.FieldRules;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Strict loader for the single field-mode rules resource. The v3 server reads it once at
 * startup and refuses to boot when the bundled values are missing or inconsistent; there is
 * intentionally no fallback to hard-coded defaults.
 */
public final class FieldDataFiles {

    private static final String RULES_RESOURCE = "/rules/field-v1.json";
    private static final String[] RULE_FIELDS = {
        "tickRate",
        "durationTicks",
        "countdownMs",
        "beamRangeM",
        "beamHalfAngleRad",
        "beamMarkTicks",
        "maxMarks",
        "invisibleTicks",
        "immuneTicks",
        "observationRangeM",
        "interactionRangeM",
        "interactionTicks",
        "spawnRangeM",
        "poseMaxAgeMs",
        "intentLeaseMs",
        "wallThicknessMm",
        "minAreaM2",
        "maxAreaM2",
        "maxSpanMm",
        "maxVertices",
        "maxWalls",
        "maxDoors",
        "minSegmentMm",
        "minDoorWidthMm"
    };

    private static volatile FieldRules bundled;

    private FieldDataFiles() {
    }

    /** Shared field rules for the running v3 server and both endpoints' fixtures. */
    public static FieldRules bundledRules() {
        FieldRules local = bundled;
        if (local == null) {
            local = read(resource(RULES_RESOURCE));
            bundled = local;
        }
        return local;
    }

    /** Strict parse seam used by tests; production callers use {@link #bundledRules()}. */
    static FieldRules read(byte[] json) {
        JsonObject object = StrictJson.parseObject(json, "rules");
        StrictJson.requireExactKeys(object, "rules", RULE_FIELDS);
        FieldRules rules = new FieldRules(
                StrictJson.requireInt(object, "tickRate", "rules"),
                StrictJson.requireInt(object, "durationTicks", "rules"),
                StrictJson.requireInt(object, "countdownMs", "rules"),
                StrictJson.requireDouble(object, "beamRangeM", "rules"),
                StrictJson.requireDouble(object, "beamHalfAngleRad", "rules"),
                StrictJson.requireInt(object, "beamMarkTicks", "rules"),
                StrictJson.requireInt(object, "maxMarks", "rules"),
                StrictJson.requireInt(object, "invisibleTicks", "rules"),
                StrictJson.requireInt(object, "immuneTicks", "rules"),
                StrictJson.requireDouble(object, "observationRangeM", "rules"),
                StrictJson.requireDouble(object, "interactionRangeM", "rules"),
                StrictJson.requireInt(object, "interactionTicks", "rules"),
                StrictJson.requireDouble(object, "spawnRangeM", "rules"),
                StrictJson.requireInt(object, "poseMaxAgeMs", "rules"),
                StrictJson.requireInt(object, "intentLeaseMs", "rules"),
                StrictJson.requireInt(object, "wallThicknessMm", "rules"),
                StrictJson.requireInt(object, "minAreaM2", "rules"),
                StrictJson.requireInt(object, "maxAreaM2", "rules"),
                StrictJson.requireInt(object, "maxSpanMm", "rules"),
                StrictJson.requireInt(object, "maxVertices", "rules"),
                StrictJson.requireInt(object, "maxWalls", "rules"),
                StrictJson.requireInt(object, "maxDoors", "rules"),
                StrictJson.requireInt(object, "minSegmentMm", "rules"),
                StrictJson.requireInt(object, "minDoorWidthMm", "rules"));
        validate(rules);
        return rules;
    }

    private static void validate(FieldRules rules) {
        requirePositive(rules.tickRate(), "tickRate");
        requirePositive(rules.durationTicks(), "durationTicks");
        requireNonNegative(rules.countdownMs(), "countdownMs");
        requirePositive(rules.beamRangeM(), "beamRangeM");
        if (!Double.isFinite(rules.beamHalfAngleRad())
                || rules.beamHalfAngleRad() <= 0.0
                || rules.beamHalfAngleRad() > Math.PI / 2.0) {
            throw invalid("beamHalfAngleRad", "must be finite in (0, PI/2]");
        }
        requirePositive(rules.beamMarkTicks(), "beamMarkTicks");
        requirePositive(rules.maxMarks(), "maxMarks");
        requireNonNegative(rules.invisibleTicks(), "invisibleTicks");
        requireNonNegative(rules.immuneTicks(), "immuneTicks");
        requirePositive(rules.observationRangeM(), "observationRangeM");
        requirePositive(rules.interactionRangeM(), "interactionRangeM");
        requirePositive(rules.interactionTicks(), "interactionTicks");
        if (!Double.isFinite(rules.spawnRangeM()) || rules.spawnRangeM() < 0.0) {
            throw invalid("spawnRangeM", "must be finite and >= 0");
        }
        requirePositive(rules.poseMaxAgeMs(), "poseMaxAgeMs");
        requirePositive(rules.intentLeaseMs(), "intentLeaseMs");
        requirePositive(rules.wallThicknessMm(), "wallThicknessMm");
        requirePositive(rules.minAreaM2(), "minAreaM2");
        requirePositive(rules.maxAreaM2(), "maxAreaM2");
        if (rules.maxAreaM2() < rules.minAreaM2()) {
            throw invalid("maxAreaM2", "must be >= minAreaM2");
        }
        requirePositive(rules.maxSpanMm(), "maxSpanMm");
        if (rules.maxVertices() < 3) {
            throw invalid("maxVertices", "must be >= 3");
        }
        requireNonNegative(rules.maxWalls(), "maxWalls");
        requireNonNegative(rules.maxDoors(), "maxDoors");
        requirePositive(rules.minSegmentMm(), "minSegmentMm");
        requirePositive(rules.minDoorWidthMm(), "minDoorWidthMm");
    }

    private static void requirePositive(int value, String field) {
        if (value <= 0) {
            throw invalid(field, "must be > 0");
        }
    }

    private static void requirePositive(double value, String field) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw invalid(field, "must be positive and finite");
        }
    }

    private static void requireNonNegative(int value, String field) {
        if (value < 0) {
            throw invalid(field, "must be >= 0");
        }
    }

    private static IllegalArgumentException invalid(String field, String detail) {
        return new IllegalArgumentException("rules." + field + ": " + detail);
    }

    private static byte[] resource(String path) {
        try (InputStream in = FieldDataFiles.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing bundled field resource " + path);
            }
            return DataFiles.readBytes(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read bundled field resource " + path, e);
        }
    }
}
