package com.lightchase.server;

import com.google.gson.Gson;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldGeometryService;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMapException;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldMatchEngineFactory;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Shared test fixtures and deterministic fake A-side geometry/engine implementations for B1-B3 tests. */
final class FieldTestFixtures {
    private static final Gson GSON = new Gson();

    private FieldTestFixtures() {}

    static FieldRules bundledSampleRules() throws IOException {
        return GSON.fromJson(fixture("rules.json"), FieldRules.class);
    }

    static FieldMapDraft bundledSampleDraft() throws IOException {
        return GSON.fromJson(fixture("map-draft.json"), FieldMapDraft.class);
    }

    static String fixture(String name) throws IOException {
        try (InputStream in = FieldTestFixtures.class.getResourceAsStream("/field-v1/" + name)) {
            if (in == null) {
                throw new IOException("Missing fixture /field-v1/" + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Stub geometry: checks rectangular bounds [-10,10]x[0,15], rejects maps with referenceId="REJECT_ME", and checks circular start zones. */
    static final class FakeFieldGeometryService implements FieldGeometryService {
        @Override
        public FieldGeometry validateAndCompile(FieldMapDraft map, FieldRules rules) throws FieldMapException {
            if ("REJECT_ME".equals(map.referenceId())) {
                throw new FieldMapException("walls[0].doors[1]", "gap overlaps existing door");
            }
            return new FieldGeometry(List.of(
                    new OpaqueBand("W1", new PointM(0, 0), new PointM(0, 6.5), 0.15),
                    new OpaqueBand("W1", new PointM(0, 8.5), new PointM(0, 15.0), 0.15)));
        }

        @Override
        public PoseStatus classify(FieldMap map, PointM position) {
            if (position.x() < -10.0 || position.x() > 10.0 || position.y() < 0.0 || position.y() > 15.0) {
                return PoseStatus.OUT_OF_BOUNDS;
            }
            if (Math.abs(position.x()) <= 0.15 && (position.y() <= 6.5 || position.y() >= 8.5)) {
                return PoseStatus.IN_WALL;
            }
            return PoseStatus.VALID;
        }

        @Override
        public boolean isInStartZone(FieldMap map, FieldRules rules, Role role, PointM position) {
            for (var start : map.map().starts()) {
                if (start.role() == role) {
                    double dx = position.x() - start.point().xMm() / 1000.0;
                    double dy = position.y() - start.point().yMm() / 1000.0;
                    return Math.hypot(dx, dy) <= rules.spawnRangeM();
                }
            }
            return false;
        }
    }
}
