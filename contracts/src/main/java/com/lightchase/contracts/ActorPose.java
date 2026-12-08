package com.lightchase.contracts;

/** One actor's public pose. Police carry aim/beam; transit actors move along the orb. */
public final class ActorPose {
    public final String playerId;
    public final double x;
    public final double y;
    public final double headingRad;
    // New A-facing fields stay transient until B migrates the wire schema.
    public final transient Double aimRad;
    public final transient BeamView beam;
    public final transient Motion motion;

    /** Legacy constructor used by the base game and old tests. */
    public ActorPose(String playerId, double x, double y, double headingRad) {
        this(playerId, x, y, headingRad, null, null, Motion.GROUND);
    }

    public ActorPose(String playerId, double x, double y, double headingRad,
                     Double aimRad, BeamView beam, Motion motion) {
        if (playerId == null || playerId.trim().isEmpty()) {
            throw new IllegalArgumentException("playerId must not be blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(headingRad)) {
            throw new IllegalArgumentException("pose must be finite");
        }
        if (motion == null) {
            throw new IllegalArgumentException("motion must not be null");
        }
        this.playerId = playerId;
        this.x = x;
        this.y = y;
        this.headingRad = headingRad;
        this.aimRad = aimRad;
        this.beam = beam;
        this.motion = motion;
    }
}
