package com.lightchase.client;

import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Role;

/**
 * Interpolates render positions between the two most recent role-filtered snapshots.
 *
 * <p>Rules that matter and are easy to get wrong:
 * <ul>
 *   <li>the first snapshot of a match is used as-is (nothing to interpolate from);</li>
 *   <li>a hidden opponent is <b>not</b> interpolated — knowing it vanished must be immediate;</li>
 *   <li>a new {@code matchId} resets the history so a previous match can never leak in.</li>
 * </ul>
 *
 * <p>Pure arithmetic over contract DTOs: no libGDX, no clock of its own (the caller passes "now"),
 * so all of the above is unit-testable.
 */
public final class ViewInterpolator {

    private final long windowMs;
    private PlayerView previous;
    private PlayerView current;
    private long currentAtMs;

    private double selfX;
    private double selfY;
    private double selfHeading;
    private double policeAim;
    private float markProgress;
    private double opponentX;
    private double opponentY;
    private boolean opponentVisible;
    private boolean opponentCarrying;

    public ViewInterpolator(long windowMs) {
        this.windowMs = Math.max(1, windowMs);
    }

    /** Accept a snapshot that already passed the monotonic-tick check. */
    public void accept(PlayerView view, long nowMs) {
        if (view == null) { clear(); return; }
        if (current == null || current.matchId == null || !current.matchId.equals(view.matchId)) {
            previous = null;
        } else {
            previous = current;
        }
        current = view;
        currentAtMs = nowMs;
    }

    public void clear() {
        previous = null;
        current = null;
        currentAtMs = 0;
        opponentVisible = false;
        opponentCarrying = false;
        selfX = selfY = opponentX = opponentY = 0;
        selfHeading = policeAim = 0;
        markProgress = 0f;
    }

    /** Compute the positions to draw at {@code nowMs}. Call once per frame before rendering. */
    public void sample(long nowMs) {
        opponentVisible = false;
        opponentCarrying = false;
        policeAim = 0;
        if (current == null) return;

        double alpha = 1.0;
        if (previous != null) {
            alpha = (nowMs - currentAtMs) / (double) windowMs;
            if (alpha < 0) alpha = 0;
            if (alpha > 1) alpha = 1;
        }

        double lastProgress = previous == null || current.marks != previous.marks
                ? current.markProgress : previous.markProgress;
        markProgress = (float) (lastProgress + (current.markProgress - lastProgress) * alpha);

        double px = previous == null ? current.self.x : previous.self.x;
        double py = previous == null ? current.self.y : previous.self.y;
        selfX = px + (current.self.x - px) * alpha;
        selfY = py + (current.self.y - py) * alpha;
        double previousHeading = previous == null ? current.self.headingRad : previous.self.headingRad;
        selfHeading = interpolateAngle(previousHeading, current.self.headingRad, alpha);
        if (current.role == Role.POLICE) {
            policeAim = sampleAim(previous == null ? null : previous.self.aimRad,
                    current.self.aimRad, selfHeading, alpha);
        }

        if (current.opponent != null) {
            opponentVisible = true;
            boolean hadOpponent = previous != null && previous.opponent != null;
            double ox = hadOpponent ? previous.opponent.x : current.opponent.x;
            double oy = hadOpponent ? previous.opponent.y : current.opponent.y;
            opponentX = ox + (current.opponent.x - ox) * alpha;
            opponentY = oy + (current.opponent.y - oy) * alpha;
            // A boolean cannot be interpolated: always follow the newest snapshot.
            opponentCarrying = current.opponent.carrying;
            if (current.opponent.role == Role.POLICE) {
                policeAim = sampleAim(hadOpponent ? previous.opponent.aimRad : null,
                        current.opponent.aimRad, current.opponent.headingRad, alpha);
            }
        }
    }

    private static double sampleAim(Double from, Double to, double heading, double alpha) {
        if (to == null) return heading;
        return from == null ? to : interpolateAngle(from, to, alpha);
    }

    private static double interpolateAngle(double from, double to, double alpha) {
        double delta = to - from;
        while (delta > Math.PI) delta -= Math.PI * 2.0;
        while (delta < -Math.PI) delta += Math.PI * 2.0;
        return from + delta * alpha;
    }

    public boolean hasCurrent() { return current != null; }
    public boolean opponentVisible() { return opponentVisible; }
    public boolean opponentCarrying() { return opponentCarrying; }
    public double selfX() { return selfX; }
    public double selfY() { return selfY; }
    public double selfHeading() { return selfHeading; }
    public double policeAim() { return policeAim; }
    public float markProgress() { return markProgress; }
    public double opponentX() { return opponentX; }
    public double opponentY() { return opponentY; }
}
