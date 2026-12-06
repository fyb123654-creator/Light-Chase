package com.lightchase.game.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldGeometryService;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMapException;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.contracts.field.RoleStart;
import java.util.Objects;

/**
 * A-side field geometry: validates the host's metre map, compiles the opaque wall bands that the
 * server publishes, and answers the pose classification and start-zone questions the runtime
 * asks. This class is loaded reflectively by the v3 server, so it stays public with a public
 * no-argument constructor.
 */
public final class DefaultFieldGeometryService implements FieldGeometryService {

    public DefaultFieldGeometryService() {
    }

    @Override
    public FieldGeometry validateAndCompile(FieldMapDraft map, FieldRules rules) throws FieldMapException {
        if (map == null) {
            throw new IllegalArgumentException("map: missing");
        }
        if (rules == null) {
            throw new IllegalArgumentException("rules: missing");
        }
        FieldMapValidator.validate(map, rules);
        return FieldBandCompiler.compile(map, rules);
    }

    @Override
    public PoseStatus classify(FieldMap map, PointM position) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(position, "position");
        if (!Double.isFinite(position.x()) || !Double.isFinite(position.y())) {
            throw new IllegalArgumentException("position: coordinates must be finite");
        }
        if (!FieldPlanar.pointInPolygon(map.map().boundary(), position)) {
            return PoseStatus.OUT_OF_BOUNDS;
        }
        if (FieldPlanar.pointInAnyBand(map.geometry().wallBands(), position)) {
            return PoseStatus.IN_WALL;
        }
        return PoseStatus.VALID;
    }

    @Override
    public boolean isInStartZone(FieldMap map, FieldRules rules, Role role, PointM position) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(role, "role");
        if (position == null) {
            return false;
        }
        for (RoleStart start : map.map().starts()) {
            if (start.role() == role) {
                PointM centre = FieldPlanar.meters(start.point());
                return FieldPlanar.distance(centre, position) <= rules.spawnRangeM();
            }
        }
        return false;
    }
}
