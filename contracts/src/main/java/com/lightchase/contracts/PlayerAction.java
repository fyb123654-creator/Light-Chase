package com.lightchase.contracts;

/** One discrete item-use request submitted within a step. */
public final class PlayerAction {
    public final String playerId;
    public final long actionId;
    public final int slot;
    public final String expectedItemId;

    public PlayerAction(String playerId, long actionId, int slot, String expectedItemId) {
        if (playerId == null || playerId.trim().isEmpty()) {
            throw new IllegalArgumentException("playerId must not be blank");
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
        this.playerId = playerId;
        this.actionId = actionId;
        this.slot = slot;
        this.expectedItemId = expectedItemId;
    }
}
