package com.lightchase.client.field;

import static org.junit.Assert.*;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPoseFrame;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

public class FloorPoseMathAndManualSourceTest {
    @Test
    public void anchorYawIgnoresCameraPitchAndRejectsNearVerticalHeading() {
        // Looking down 60 degrees shrinks the forward vector, but cannot rotate the floor axes.
        assertEquals(Math.PI / 2.0, FloorPoseMath.yawAboutUp(-1.0, 0.0), 1e-9);
        assertEquals(Math.PI / 2.0, FloorPoseMath.yawAboutUp(-0.5, 0.0), 1e-9);
        assertEquals(-Math.PI / 4.0, FloorPoseMath.yawAboutUp(0.25, -0.25), 1e-9);
        assertTrue(FloorPoseMath.hasHorizontalHeading(-0.5, 0.0));
        assertFalse(FloorPoseMath.hasHorizontalHeading(0.01, 0.01));
    }

    @Test
    public void projectsAnchorRelativePoseToFloorCoordinatesAndWrapHeading() {
        // Straight ahead (-Z) at origin -> (0, 0), heading pi/2.
        FloorPoseMath.FloorPose start = FloorPoseMath.project(0.0, 0.0, 0.0, -1.0);
        assertEquals(0.0, start.x(), 1e-9);
        assertEquals(0.0, start.y(), 1e-9);
        assertEquals(Math.PI / 2.0, start.headingRad(), 1e-9);

        // Walking 2m straight forward (tz = -2) -> (0, +2).
        FloorPoseMath.FloorPose forward = FloorPoseMath.project(0.0, -2.0, 0.0, -1.0);
        assertEquals(0.0, forward.x(), 1e-9);
        assertEquals(2.0, forward.y(), 1e-9);

        // Turning 90 degrees right (+X) and walking 3m right -> (3, 0), heading 0.
        FloorPoseMath.FloorPose right = FloorPoseMath.project(3.0, 0.0, 1.0, 0.0);
        assertEquals(3.0, right.x(), 1e-9);
        assertEquals(0.0, right.y(), 1e-9);
        assertEquals(0.0, right.headingRad(), 1e-9);

        // Facing -Y (+Z in ARCore) wraps negative atan2 to 3*pi/2 in [0, 2*pi).
        FloorPoseMath.FloorPose backward = FloorPoseMath.project(0.0, 1.5, 0.0, 1.0);
        assertEquals(-1.5, backward.y(), 1e-9);
        assertEquals(1.5 * Math.PI, backward.headingRad(), 1e-9);
        assertTrue(backward.headingRad() >= 0.0 && backward.headingRad() < FloorPoseMath.TWO_PI);
    }

    @Test
    public void manualFallbackMovesInOneMetreStepsAlignsOriginAndReportsRoleHeading() {
        AtomicLong clock = new AtomicLong(1000L);
        ManualPoseSource source = new ManualPoseSource(clock::get);
        assertTrue(source.isManualFallback());
        assertFalse(source.latest().tracking());

        source.start("start-anchor");
        source.setRole(Role.POLICE);
        FieldPoseFrame origin = source.latest();
        assertTrue(origin.tracking());
        assertEquals(0.0, origin.position().x(), 1e-6);
        assertEquals(0.0, origin.position().y(), 1e-6);
        assertEquals(Math.PI / 2.0, origin.aimRad(), 1e-6);

        source.nudgeManual(1.0, 0.0);
        clock.addAndGet(50L);
        FieldPoseFrame steppedRight = source.latest();
        assertEquals(1.0, steppedRight.position().x(), 1e-6);
        assertEquals(0.0, steppedRight.position().y(), 1e-6);
        assertEquals(0.0, steppedRight.aimRad(), 1e-6);

        // Alignment resets origin to (0, 0).
        source.requestAlignment();
        FieldPoseFrame realigned = source.latest();
        assertEquals(0.0, realigned.position().x(), 1e-6);
        assertEquals(0.0, realigned.position().y(), 1e-6);

        // Thief omits aimRad; stop returns non-tracking.
        source.setRole(Role.THIEF);
        assertNull(source.latest().aimRad());
        source.stop();
        assertFalse(source.latest().tracking());
    }

    @Test
    public void manualSourceDrivesFieldPosePipelineWithoutCircularDelegation() {
        AtomicLong clock = new AtomicLong(5000L);
        ManualPoseSource source = new ManualPoseSource(clock::get);
        FieldPosePipeline pipeline = new FieldPosePipeline(source);
        pipeline.start("anchor-0");
        pipeline.role(Role.POLICE);

        source.nudgeManual(2.0, 0.0);
        FieldPoseFrame frame = source.latest();
        assertTrue(FieldPoseSampler.sendable(frame));
        assertEquals(2.0, frame.position().x(), 1e-6);
        assertEquals(0.0, frame.aimRad(), 1e-6);

        pipeline.stop();
        assertFalse(source.latest().tracking());
    }
}
