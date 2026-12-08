package com.lightchase.contracts.field;

/** Orthogonal two-player field floor drawing and confirmation stage in LOBBY. */
public enum FieldSetupStage {
    NONE,
    BOUNDARY_DRAWING,
    BOUNDARY_REVIEW,
    BOUNDARY_CONFIRMING,
    WALL_DRAWING,
    WALL_REVIEW,
    WALL_CONFIRMING,
    READY
}
