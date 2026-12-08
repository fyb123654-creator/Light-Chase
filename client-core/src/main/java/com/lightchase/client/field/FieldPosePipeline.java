package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPoseFrame;

/**
 * The one place a phone's sensors become the pose this game sends.
 *
 * <p>It exists so the Android side has nothing to decide: ARCore and the compass hand over numbers,
 * this class applies the calibration, drops anything stale and keeps the latest frame. The page
 * draws that frame; the transport sends it. Nothing else needs to know a sensor exists.
 */
public final class FieldPosePipeline {

    private final FieldPoseSource source;
    private FieldPoseSampler sampler = new FieldPoseSampler(FieldPoseTransform.identity(), 500);
    private FieldPoseFrame last;
    private Role role = Role.THIEF;
    private boolean started;
    private String referenceId;

    public FieldPosePipeline(FieldPoseSource source) {
        this.source = source;
    }

    /** Starts tracking against the printed reference the round uses. */
    public void start(String referenceId) {
        this.referenceId = referenceId;
        this.started = source != null;
        if (started) {
            source.start(referenceId);
        }
    }

    public void stop() {
        started = false;
        last = null;
        if (source != null) {
            source.stop();
        }
    }

    /** The role decides whether a heading matters; the police needs it, the thief does not. */
    public void role(Role role) {
        if (role == null || role == this.role) {
            return;
        }
        this.role = role;
        if (source != null) {
            source.setRole(role);
        }
    }

    /** Installs the on-site calibration once the host has stood on a known spot. */
    public void calibrate(FieldPoseTransform transform, long maxAgeMs) {
        this.sampler = new FieldPoseSampler(transform, maxAgeMs);
    }

    /**
     * One sensor sample in, at most one usable frame out.
     *
     * @return the frame to send, or null when the phone cannot answer right now
     */
    public FieldPoseFrame sample(boolean tracking, double sessionX, double sessionY,
                                 long positionAtMs, Double sessionHeadingRad, long headingAtMs,
                                 long nowMs) {
        if (!started) {
            return null;
        }
        FieldPoseFrame frame = sampler.sample(tracking, sessionX, sessionY, positionAtMs,
                role == Role.POLICE ? sessionHeadingRad : null, headingAtMs, nowMs);
        last = frame;
        return FieldPoseSampler.sendable(frame) ? frame : null;
    }

    /** The most recent frame, usable or not; the page needs it even when it says "no position". */
    public FieldPoseFrame latest() {
        return last;
    }

    public boolean started() {
        return started;
    }

    public String referenceId() {
        return referenceId;
    }
}
