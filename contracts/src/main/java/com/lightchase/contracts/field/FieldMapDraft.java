package com.lightchase.contracts.field;

import java.util.List;

public record FieldMapDraft(
        int schemaVersion,
        String referenceId,
        List<PointMm> boundary,
        List<Wall> walls,
        List<RoleStart> starts,
        List<MaterialSite> materials,
        List<ExitSite> exits) {
    public FieldMapDraft {
        boundary = List.copyOf(boundary);
        walls = List.copyOf(walls);
        starts = List.copyOf(starts);
        materials = List.copyOf(materials);
        exits = List.copyOf(exits);
    }
}
