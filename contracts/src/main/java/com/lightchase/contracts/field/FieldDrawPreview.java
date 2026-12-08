package com.lightchase.contracts.field;

import java.util.List;

/**
 * A transient setup preview, forwarded by the server to the other player only. It is not part of
 * the rule state and is discarded as soon as the field revision changes.
 */
public record FieldDrawPreview(long fieldRevision, FieldPreviewStage stage, List<PointM> trail) {
    public FieldDrawPreview {
        if (fieldRevision < 0) {
            throw new IllegalArgumentException("fieldRevision must be >= 0");
        }
        if (stage == null) {
            throw new IllegalArgumentException("stage must not be null");
        }
        trail = trail == null ? List.of() : List.copyOf(trail);
        if (trail.size() > 40) {
            throw new IllegalArgumentException("trail must contain at most 40 points");
        }
    }
}
