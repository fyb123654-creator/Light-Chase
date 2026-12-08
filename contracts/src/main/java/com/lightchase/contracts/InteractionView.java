package com.lightchase.contracts;

/** Candidate/active interaction and hold progress for one actor. */
public final class InteractionView {
    public final InteractionTarget candidate;
    public final InteractionTarget active;
    public final int progressTicks;
    // New A-facing field stays transient until B migrates the wire schema.
    public final transient int requiredTicks;
    public final boolean requiresRelease;
    public final InteractionBlock blockedReason;

    /** Legacy constructor used by the base game and old tests; requiredTicks is 0. */
    public InteractionView(InteractionTarget candidate, InteractionTarget active,
                           int progressTicks, boolean requiresRelease, String blockedReason) {
        this(candidate, active, progressTicks, 0, requiresRelease, parse(blockedReason));
    }

    /** Legacy constructor with an already typed reason and no requiredTicks. */
    public InteractionView(InteractionTarget candidate, InteractionTarget active,
                           int progressTicks, boolean requiresRelease,
                           InteractionBlock blockedReason) {
        this(candidate, active, progressTicks, 0, requiresRelease, blockedReason);
    }

    public InteractionView(InteractionTarget candidate, InteractionTarget active,
                           int progressTicks, int requiredTicks, boolean requiresRelease,
                           InteractionBlock blockedReason) {
        if (progressTicks < 0 || requiredTicks < 0) {
            throw new IllegalArgumentException("interaction ticks must be >= 0");
        }
        this.candidate = candidate;
        this.active = active;
        this.progressTicks = progressTicks;
        this.requiredTicks = requiredTicks;
        this.requiresRelease = requiresRelease;
        this.blockedReason = blockedReason == null ? InteractionBlock.NO_TARGET : blockedReason;
    }

    private static InteractionBlock parse(String value) {
        if (value == null || value.trim().isEmpty()) {
            return InteractionBlock.NO_TARGET;
        }
        return InteractionBlock.valueOf(value);
    }
}
