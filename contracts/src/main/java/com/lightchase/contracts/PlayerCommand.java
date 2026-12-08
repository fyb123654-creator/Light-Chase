package com.lightchase.contracts;

/** Immutable wire/domain DTO. Nullability is defined in docs/development/02_接口契约.md. */
public final class PlayerCommand {
    public final String playerId;
    public final long inputSeq;
    public final double moveX;
    public final double moveY;
    public final Double aimRad;
    public final boolean interactHeld;
    public final Long dropId;

    /** Legacy constructor used by the base game and old tests. */
    public PlayerCommand(String playerId, long inputSeq, double moveX, double moveY,
                         boolean interactHeld, Long dropId) {
        this(playerId, inputSeq, moveX, moveY, null, interactHeld, dropId);
    }

    public PlayerCommand(String playerId, long inputSeq, double moveX, double moveY,
                         Double aimRad, boolean interactHeld, Long dropId) {
        if (playerId == null || playerId.trim().isEmpty()) {
            throw new IllegalArgumentException("playerId must not be blank");
        }
        if (inputSeq < 0) {
            throw new IllegalArgumentException("inputSeq must be >= 0");
        }
        if (!Double.isFinite(moveX) || !Double.isFinite(moveY)
                || Math.abs(moveX) > 1.0 || Math.abs(moveY) > 1.0) {
            throw new IllegalArgumentException("movement must be finite and within [-1, 1]");
        }
        if (aimRad != null && (!Double.isFinite(aimRad)
                || aimRad < 0.0 || aimRad >= 2.0 * Math.PI)) {
            throw new IllegalArgumentException("aimRad must be finite and in [0, 2*pi)");
        }
        if (dropId != null && dropId < 1) {
            throw new IllegalArgumentException("dropId must be >= 1");
        }
        this.playerId = playerId;
        this.inputSeq = inputSeq;
        this.moveX = moveX;
        this.moveY = moveY;
        this.aimRad = aimRad;
        this.interactHeld = interactHeld;
        this.dropId = dropId;
    }
}
