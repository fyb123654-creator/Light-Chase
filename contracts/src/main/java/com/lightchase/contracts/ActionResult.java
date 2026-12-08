package com.lightchase.contracts;

/** Result of one item-use action, routed to the submitting player by B. */
public final class ActionResult {
    public final String matchId;
    public final long actionId;
    public final int slot;
    public final String expectedItemId;
    public final boolean success;
    public final String code;
    public final long appliedTick;

    public ActionResult(String matchId, long actionId, int slot, String expectedItemId,
                        boolean success, String code, long appliedTick) {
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
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        if (appliedTick < 0) {
            throw new IllegalArgumentException("appliedTick must be >= 0");
        }
        this.matchId = matchId;
        this.actionId = actionId;
        this.slot = slot;
        this.expectedItemId = expectedItemId;
        this.success = success;
        this.code = code;
        this.appliedTick = appliedTick;
    }
}
