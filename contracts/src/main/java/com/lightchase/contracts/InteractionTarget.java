package com.lightchase.contracts;

/** A locked interaction target. expectedCardId is set only for UNLOCK_PORTAL. */
public final class InteractionTarget {
    public final InteractionType type;
    public final String targetId;
    // New A-facing field stays transient until B migrates the wire schema.
    public final transient String expectedCardId;

    /** Legacy constructor used by the base game and old tests. */
    public InteractionTarget(InteractionType type, String targetId) {
        this(type, targetId, null);
    }

    public InteractionTarget(InteractionType type, String targetId, String expectedCardId) {
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        if (targetId == null || targetId.trim().isEmpty()) {
            throw new IllegalArgumentException("targetId must not be blank");
        }
        this.type = type;
        this.targetId = targetId;
        this.expectedCardId = expectedCardId;
    }
}
