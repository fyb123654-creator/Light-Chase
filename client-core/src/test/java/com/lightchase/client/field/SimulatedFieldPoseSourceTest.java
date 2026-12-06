package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.PointM;

import org.junit.Test;

/** The scripted pose source: it must never hand out a pose it does not have. */
public class SimulatedFieldPoseSourceTest {

    private static SimulatedFieldPoseSource started() {
        SimulatedFieldPoseSource source = new SimulatedFieldPoseSource(1000L);
        source.start("LC_FIELD_REF_1");
        source.setRole(Role.POLICE);
        source.requestAlignment();
        return source;
    }

    @Test
    public void beforeStartingThereIsNoPose() {
        SimulatedFieldPoseSource source = new SimulatedFieldPoseSource(0L);

        FieldPoseFrame frame = source.latest();

        assertFalse(frame.tracking());
        assertNull(frame.position());
        assertNull(frame.positionSampleAtMs());
    }

    @Test
    public void aligningPlacesThePlayerAtTheSharedOrigin() {
        SimulatedFieldPoseSource source = started();

        FieldPoseFrame frame = source.latest();

        assertTrue(frame.tracking());
        assertEquals(new PointM(0, 0), frame.position());
        assertNotNull(frame.positionSampleAtMs());
    }

    @Test
    public void movingStampsANewSample() {
        SimulatedFieldPoseSource source = started();
        long firstSample = source.latest().positionSampleAtMs();

        source.tickMs(500);
        source.moveBy(3.0, -1.5);

        FieldPoseFrame frame = source.latest();
        assertEquals(new PointM(3.0, -1.5), frame.position());
        assertTrue("a new position must be stamped later", frame.positionSampleAtMs() > firstSample);
    }

    @Test
    public void aStoppedSourceReportsNoPositionRatherThanTheLastOne() {
        SimulatedFieldPoseSource source = started();
        source.moveBy(2.0, 2.0);

        source.stop();

        FieldPoseFrame frame = source.latest();
        assertFalse(frame.tracking());
        assertNull("the last position must not be reused", frame.position());
        assertNull(frame.positionSampleAtMs());
    }

    @Test
    public void losingTrackingKeepsTheReferenceButWithholdsThePose() {
        SimulatedFieldPoseSource source = started();
        source.moveBy(1.0, 1.0);

        source.loseTracking();

        assertFalse(source.latest().tracking());
        assertNull(source.latest().position());
        assertTrue("the reference is still the same session", source.aligned());
    }

    @Test
    public void anAimAngleIsCarriedWithItsOwnSampleTime() {
        SimulatedFieldPoseSource source = started();
        source.tickMs(200);
        source.setAim(Math.PI / 2);

        FieldPoseFrame frame = source.latest();

        assertEquals(Math.PI / 2, frame.aimRad(), 1e-9);
        assertNotNull(frame.aimSampleAtMs());
    }

    @Test
    public void theThiefGetsNoAimAngle() {
        SimulatedFieldPoseSource source = started();
        source.setAim(1.0);
        source.setRole(Role.THIEF);

        FieldPoseFrame frame = source.latest();

        assertNull("the thief has no beam to point", frame.aimRad());
        assertNull(frame.aimSampleAtMs());
    }

    @Test
    public void clearingTheAimIsReportedAsNullNotAsZero() {
        SimulatedFieldPoseSource source = started();
        source.setAim(0.0);
        source.setAim(null);

        assertNull(source.latest().aimRad());
    }

    @Test
    public void aSecondStartForgetsTheOldPosition() {
        SimulatedFieldPoseSource source = started();
        source.moveBy(5.0, 5.0);

        source.start("LC_FIELD_REF_1");
        source.requestAlignment();

        assertEquals(new PointM(0, 0), source.latest().position());
    }
}
