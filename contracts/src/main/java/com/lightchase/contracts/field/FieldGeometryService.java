package com.lightchase.contracts.field;

import com.lightchase.contracts.Role;

public interface FieldGeometryService {
    FieldGeometry validateAndCompile(FieldMapDraft map, FieldRules rules) throws FieldMapException;

    PoseStatus classify(FieldMap map, PointM position);

    boolean isInStartZone(FieldMap map, FieldRules rules, Role role, PointM position);
}
