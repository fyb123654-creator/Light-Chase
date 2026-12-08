package com.lightchase.contracts.field;

import java.util.List;

/** Real-time drawing trail preview relayed to the watching peer during BOUNDARY/WALL drawing. */
public record FieldDrawPreview(
        long fieldRevision,
        String stage,
        List<PointM> trail) {
    public FieldDrawPreview {
        trail = trail == null ? List.of() : List.copyOf(trail);
    }
}
