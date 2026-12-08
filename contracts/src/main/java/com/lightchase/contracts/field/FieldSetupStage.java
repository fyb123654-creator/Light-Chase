package com.lightchase.contracts.field;

/** The two-stage field setup handshake, independent of the classic {@code RoomPhase}. */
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
