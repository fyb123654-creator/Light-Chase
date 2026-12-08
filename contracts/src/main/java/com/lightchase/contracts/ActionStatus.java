package com.lightchase.contracts;

/** Local gateway callback status for a single item-use request. */
public final class ActionStatus {
    public final String matchId;
    public final long actionId;
    public final int slot;
    public final String expectedItemId;
    public final ActionState state;
    public final String code;
    public final Long appliedTick;

    public ActionStatus(String matchId, long actionId, int slot, String expectedItemId,
                        ActionState state, String code, Long appliedTick) {
        if (matchId == null || matchId.trim().isEmpty()) {
            throw new IllegalArgumentException("matchId must not be blank");
        }
        if (actionId < 1) {
            throw new IllegalArgumentException("actionId must be >= 1");
        }
        if (slot < 0 || slot > 1) {
            throw new IllegalArgumentException("slot must be 0 or 1");
        }
        if (expectedItemId == null || expectedItemId.trim().isEmpty()) {
            throw new IllegalArgumentException("expectedItemId must not be blank");
        }
        if (state == null) {
            throw new IllegalArgumentException("state must not be null");
        }
        if (state == ActionState.PENDING) {
            if (code != null || appliedTick != null) {
                throw new IllegalArgumentException("PENDING status must have null code and appliedTick");
            }
        } else {
            if (code == null || code.trim().isEmpty()) {
                throw new IllegalArgumentException("Terminal status must have non-blank code");
            }
            if ((state == ActionState.TIMED_OUT || state == ActionState.CANCELLED) && appliedTick != null) {
                throw new IllegalArgumentException("TIMED_OUT/CANCELLED status must have null appliedTick");
            }
            if (state == ActionState.SUCCEEDED && appliedTick == null) {
                throw new IllegalArgumentException("SUCCEEDED status must have non-null appliedTick");
            }
        }
        if (appliedTick != null && appliedTick < 0) {
            throw new IllegalArgumentException("appliedTick must be >= 0");
        }
        this.matchId = matchId;
        this.actionId = actionId;
        this.slot = slot;
        this.expectedItemId = expectedItemId;
        this.state = state;
        this.code = code;
        this.appliedTick = appliedTick;
    }
}
