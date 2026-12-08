package com.lightchase.client.field;

import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.PointM;

/**
 * Builds a protocol frame from one sensor sample, with the calibration applied.
 *
 * <p>ARCore and the compass are thin: they hand over "the session frame says this, at this moment"
 * and nothing else. Everything that decides whether that is good enough to send - is tracking
 * alive, is the sample too old, is the heading known - happens here, where it can be checked
 * without a phone.
 */
public final class FieldPoseSampler {

    private final FieldPoseTransform transform;
    private final long maxAgeMs;

    public FieldPoseSampler(FieldPoseTransform transform, long maxAgeMs) {
        this.transform = transform == null ? FieldPoseTransform.identity() : transform;
        this.maxAgeMs = Math.max(0, maxAgeMs);
    }

    /**
     * One frame for the wire.
     *
     * @param tracking          what the platform reported
     * @param sessionX          metres in the session frame
     * @param sessionY          metres in the session frame
     * @param positionAtMs      when that position was measured
     * @param sessionHeadingRad heading in the session frame, or null when it is unknown
     * @param headingAtMs       when that heading was measured
     * @param nowMs             the clock the age is judged against
     */
    public FieldPoseFrame sample(boolean tracking, double sessionX, double sessionY,
                                 long positionAtMs, Double sessionHeadingRad, long headingAtMs,
                                 long nowMs) {
        boolean positionFresh = tracking && nowMs - positionAtMs <= maxAgeMs;
        PointM position = transform.position(sessionX, sessionY);

        Double aim = null;
        Long aimAt = null;
        if (positionFresh && sessionHeadingRad != null && nowMs - headingAtMs <= maxAgeMs) {
            aim = transform.heading(sessionHeadingRad);
            aimAt = headingAtMs;
        }
        // A stale position is reported as no position at all: the client must never draw a player
        // where they were, because an opponent reading that would be reading a lie.
        return new FieldPoseFrame(positionFresh, positionFresh ? position : null,
                positionFresh ? Long.valueOf(positionAtMs) : null, aim, aimAt);
    }

    /** True when the frame is good enough to be sent at all. */
    public static boolean sendable(FieldPoseFrame frame) {
        return frame != null && frame.tracking() && frame.position() != null;
    }
}
