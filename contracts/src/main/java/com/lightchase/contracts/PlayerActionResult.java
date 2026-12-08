package com.lightchase.contracts;

/** ActionResult tagged with the player it belongs to. */
public final class PlayerActionResult {
    public final String playerId;
    public final ActionResult result;

    public PlayerActionResult(String playerId, ActionResult result) {
        if (playerId == null || playerId.trim().isEmpty()) {
            throw new IllegalArgumentException("playerId must not be blank");
        }
        if (result == null) {
            throw new IllegalArgumentException("result must not be null");
        }
        this.playerId = playerId;
        this.result = result;
    }
}
