package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.field.FieldPoseFrame;

import org.junit.Test;

/** What the phone measured is only sent when it is both tracked and fresh. */
public class FieldPoseSamplerTest {

    private static final long MAX_AGE = 500;
    private static FieldPoseSampler sampler() {
        return new FieldPoseSampler(FieldPoseTransform.identity(), MAX_AGE);
    }

    @Test
    public void aFreshTrackedSampleIsSentWithItsCalibrationApplied() {
        FieldPoseSampler s = new FieldPoseSampler(
                new FieldPoseTransform(10, 20, Math.PI / 2), MAX_AGE);

        FieldPoseFrame frame = s.sample(true, 2, 0, 1000, 0.0, 1000, 1200);

        assertTrue(frame.tracking());
        assertEquals(10, frame.position().x(), 1e-9);
        assertEquals(22, frame.position().y(), 1e-9);
        assertTrue(FieldPoseSampler.sendable(frame));
    }

    @Test
    public void aStalePositionIsReportedAsNoPositionAtAll() {
        FieldPoseFrame frame = sampler().sample(true, 3, 4, 1000, null, 0, 1600);

        assertFalse(frame.tracking());
        assertNull("a stale position must never be drawn", frame.position());
        assertFalse(FieldPoseSampler.sendable(frame));
    }

    @Test
    public void anUntrackedSampleIsNeverSent() {
        FieldPoseFrame frame = sampler().sample(false, 3, 4, 1000, 0.0, 1000, 1000);

        assertFalse(frame.tracking());
        assertNull(frame.position());
    }

    @Test
    public void aStaleHeadingKeepsThePositionButDropsTheAim() {
        FieldPoseFrame frame = sampler().sample(true, 3, 4, 1000, 1.0, 200, 1200);

        assertTrue(frame.tracking());
        assertEquals(3, frame.position().x(), 1e-9);
        assertNull("an old compass reading is worse than none", frame.aimRad());
        assertNull(frame.aimSampleAtMs());
    }

    @Test
    public void aMissingHeadingIsNotAnError() {
        FieldPoseFrame frame = sampler().sample(true, 3, 4, 1000, null, 0, 1000);

        assertTrue(frame.tracking());
        assertNull(frame.aimRad());
    }

    @Test
    public void theSampleTimeTravelsWithTheFrame() {
        FieldPoseFrame frame = sampler().sample(true, 0, 0, 1234, 0.5, 1300, 1400);

        assertEquals(Long.valueOf(1234), frame.positionSampleAtMs());
        assertEquals(Long.valueOf(1300), frame.aimSampleAtMs());
    }
}
