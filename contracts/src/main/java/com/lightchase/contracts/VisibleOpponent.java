package com.lightchase.contracts;

/** Role-filtered opponent information. */
public final class VisibleOpponent {
    public final String playerId;
    public final Role role;
    public final double x;
    public final double y;
    public final double headingRad;
    // New A-facing fields stay transient until B migrates the wire schema.
    public final transient Double aimRad;
    public final transient BeamView beam;
    public final boolean carrying;

    /** Legacy constructor used by the base game and old tests. */
    public VisibleOpponent(String playerId, Role role, double x, double y,
                           double headingRad, boolean carrying) {
        this(playerId, role, x, y, headingRad, null, null, carrying);
    }

    public VisibleOpponent(String playerId, Role role, double x, double y,
                           double headingRad, Double aimRad, BeamView beam,
                           boolean carrying) {
        if (playerId == null || playerId.trim().isEmpty()) {
            throw new IllegalArgumentException("playerId must not be blank");
        }
        if (role == null) {
            throw new IllegalArgumentException("role must not be null");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(headingRad)) {
            throw new IllegalArgumentException("opponent pose must be finite");
        }
        this.playerId = playerId;
        this.role = role;
        this.x = x;
        this.y = y;
        this.headingRad = headingRad;
        this.aimRad = aimRad;
        this.beam = beam;
        this.carrying = carrying;
    }
}
