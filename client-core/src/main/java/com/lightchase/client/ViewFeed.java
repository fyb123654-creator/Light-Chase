package com.lightchase.client;

import com.lightchase.contracts.PlayerView;

/**
 * Decides whether an arriving {@link PlayerView} is worth showing, and keeps the interpolation
 * window fed. The contract accepts only a strictly newer tick, and a new match restarts the
 * counter - a view from the previous match must never be interpolated into the new one.
 *
 * <p>It owns the "which match, which tick" bookkeeping so that a callback only has to hand it a
 * snapshot, and a test can drive the rule without a network.
 */
final class ViewFeed {

    private final ViewInterpolator interpolator;
    private String matchId;
    private long lastTick = Long.MIN_VALUE;
    private PlayerView current;

    ViewFeed(long interpolationWindowMs) {
        this.interpolator = new ViewInterpolator(interpolationWindowMs);
    }

    /**
     * Offers a snapshot.
     *
     * @param nowMs monotonic milliseconds, used to stamp the interpolation window
     * @return true when the snapshot was accepted and is now the one to render
     */
    boolean accept(PlayerView view, long nowMs) {
        if (view == null) {
            return false;
        }
        if (view.matchId == null || !view.matchId.equals(matchId)) {
            // A new match (or the first one): restart the counter rather than interpolate across
            // the boundary. The view itself is replaced right after, so this is not a dropped frame.
            matchId = view.matchId;
            lastTick = Long.MIN_VALUE;
            interpolator.clear();
        }
        if (view.tick <= lastTick) {
            return false;
        }
        lastTick = view.tick;
        interpolator.accept(view, nowMs);
        current = view;
        return true;
    }

    /** The view to render, or null before the first snapshot. */
    PlayerView current() {
        return current;
    }

    /** The interpolation source; always the window of the last accepted view. */
    ViewInterpolator interpolator() {
        return interpolator;
    }

    /** True once a snapshot of the given match has been accepted. */
    boolean isIn(String otherMatchId) {
        return matchId != null && matchId.equals(otherMatchId);
    }

    /**
     * Forgets the current match but keeps nothing: a countdown for a new match must not inherit the
     * previous match's tick counter.
     */
    void startNewMatch() {
        matchId = null;
        lastTick = Long.MIN_VALUE;
        interpolator.clear();
    }

    /** Drops the rendered frame; used when a session ends or a room change invalidates it. */
    void clear() {
        startNewMatch();
        current = null;
    }
}
