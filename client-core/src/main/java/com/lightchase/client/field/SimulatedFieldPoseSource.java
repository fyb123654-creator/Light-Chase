package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.PointM;

/**
 * A scripted pose source for tests, the desktop build and a debug device build: it walks a metre
 * frame on command instead of following a camera.
 *
 * <p>Two rules make it a faithful stand-in: a stopped source reports an invalid pose rather than
 * the last position, and every sample carries its own timestamp so a consumer cannot mistake an old
 * reading for a fresh one. The formal UI has no way to type a live position - this source is only
 * reachable from a debug entry point.
 */
public final class SimulatedFieldPoseSource implements FieldPoseSource {

    private final long startMs;
    private long clockMs;
    private String referenceId;
    private Role role;
    private boolean tracking;
    private boolean aligned;
    private PointM position;
    private Double aimRad;
    private long positionSampleAtMs = -1;
    private long aimSampleAtMs = -1;

    public SimulatedFieldPoseSource(long startMs) {
        this.startMs = startMs;
        this.clockMs = startMs;
    }

    // ---- scripting ------------------------------------------------------------------------

    /** Advances the simulated clock; a stale sample is produced when nothing is re-sampled. */
    public void tickMs(long deltaMs) {
        clockMs += Math.max(0, deltaMs);
    }

    /** Places the player at a metre position and stamps a fresh position sample. */
    public void placeAt(double x, double y) {
        position = new PointM(x, y);
        positionSampleAtMs = clockMs;
        if (aligned) {
            tracking = true;
        }
    }

    public void moveBy(double dx, double dy) {
        double x = position == null ? 0 : position.x();
        double y = position == null ? 0 : position.y();
        placeAt(x + dx, y + dy);
    }

    /** Sets the heading in radians; null means "no usable heading this frame". */
    public void setAim(Double radians) {
        aimRad = radians;
        aimSampleAtMs = radians == null ? -1 : clockMs;
    }

    /** Simulates losing tracking without leaving the reference (a temporary occlusion). */
    public void loseTracking() {
        tracking = false;
    }

    long clockMs() {
        return clockMs;
    }

    // ---- FieldPoseSource ------------------------------------------------------------------

    @Override
    public void start(String referenceId) {
        this.referenceId = referenceId;
        this.tracking = false;
        this.aligned = false;
        this.position = null;
        this.positionSampleAtMs = -1;
    }

    @Override
    public void setRole(Role role) {
        this.role = role;
        if (role == Role.THIEF) {
            aimRad = null;
            aimSampleAtMs = -1;
        }
    }

    @Override
    public void requestAlignment() {
        aligned = true;
        if (position == null) {
            // Standing at the reference image means the shared origin is (0, 0).
            placeAt(0, 0);
        }
    }

    @Override
    public void stop() {
        tracking = false;
        aligned = false;
        position = null;
        positionSampleAtMs = -1;
        aimRad = null;
        aimSampleAtMs = -1;
    }

    @Override
    public FieldPoseFrame latest() {
        boolean valid = tracking && aligned && position != null;
        return new FieldPoseFrame(valid,
                valid ? position : null,
                valid ? positionSampleAtMs : null,
                aimRad,
                aimRad == null ? null : aimSampleAtMs);
    }

    public String referenceId() {
        return referenceId;
    }

    Role role() {
        return role;
    }

    public boolean aligned() {
        return aligned;
    }

    long ageMs() {
        return clockMs - startMs;
    }
}
