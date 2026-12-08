package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;

import com.lightchase.contracts.field.PointM;

import org.junit.Test;

/** Walking coordinates: the session frame must land on the floor plan, and back again. */
public class FieldPoseTransformTest {

    private static final double EPS = 1e-9;

    @Test
    public void anIdentityTransformLeavesThePositionAlone() {
        PointM p = FieldPoseTransform.identity().position(3.5, -2.0);

        assertEquals(3.5, p.x(), EPS);
        assertEquals(-2.0, p.y(), EPS);
    }

    @Test
    public void aQuarterTurnMapsTheAxesOntoEachOther() {
        FieldPoseTransform t = new FieldPoseTransform(0, 0, Math.PI / 2);

        PointM p = t.position(1, 0);          // one metre along the phone's x

        assertEquals(0, p.x(), EPS);
        assertEquals(1, p.y(), EPS);
    }

    @Test
    public void theOriginIsAddedAfterTheRotation() {
        FieldPoseTransform t = new FieldPoseTransform(10, 20, Math.PI / 2);

        PointM p = t.position(2, 0);

        assertEquals(10, p.x(), EPS);
        assertEquals(22, p.y(), EPS);
    }

    @Test
    public void aCalibrationPutsTheHostExactlyWhereTheyStood() {
        PointM host = new PointM(4, 6);
        double hostHeading = Math.toRadians(30);

        FieldPoseTransform t = FieldPoseTransform.fromCalibration(
                host, hostHeading, 1.2, -0.4, Math.toRadians(65));

        PointM landed = t.position(1.2, -0.4);

        assertEquals("the spot the host stood on is the spot the phone lands on", host.x(), landed.x(), EPS);
        assertEquals(host.y(), landed.y(), EPS);
    }

    @Test
    public void aCalibrationMakesTheMeasuredHeadingFaceTheHostsHeading() {
        double hostHeading = Math.toRadians(30);

        FieldPoseTransform t = FieldPoseTransform.fromCalibration(
                new PointM(0, 0), hostHeading, 0, 0, Math.toRadians(65));

        assertEquals(hostHeading, t.heading(Math.toRadians(65)), 1e-9);
    }

    @Test
    public void theHeadingIsWrappedIntoOneTurn() {
        FieldPoseTransform t = new FieldPoseTransform(0, 0, Math.toRadians(350));

        assertEquals(Math.toRadians(10), t.heading(Math.toRadians(20)), 1e-9);
        assertEquals(Math.toRadians(340), t.heading(Math.toRadians(-10)), 1e-9);
    }
}
