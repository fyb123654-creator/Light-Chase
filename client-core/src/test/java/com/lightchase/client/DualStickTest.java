package com.lightchase.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.v2.InputFrame;

import org.junit.Test;

/** The two sticks must stay independent: moving never rewrites the angle, aiming never moves. */
public class DualStickTest {

    @Test
    public void aMoveDoesNotChangeTheAimAngle() {
        DualStick stick = new DualStick();
        stick.aimTo(0f, 1f);                       // straight up
        Double aimed = stick.aimRad();

        stick.moveTo(1f, 0f);                      // now walking right
        InputFrame frame = stick.frame(false, false);

        assertEquals(aimed, frame.aimRad());
        assertEquals(aimed.doubleValue(), Math.PI / 2, 1e-6);
        assertEquals(1f, frame.moveX(), 1e-6f);
        assertEquals(0f, frame.moveY(), 1e-6f);
    }

    @Test
    public void anAimDoesNotChangeTheMovement() {
        DualStick stick = new DualStick();
        stick.moveTo(0f, -1f);
        stick.aimTo(-1f, 0f);

        InputFrame frame = stick.frame(true, false);

        assertEquals(0f, frame.moveX(), 1e-6f);
        assertEquals(-1f, frame.moveY(), 1e-6f);
        assertEquals(Math.PI, frame.aimRad(), 1e-6);
        assertTrue(frame.interactHeld());
    }

    @Test
    public void releasingTheAimStickKeepsTheLastAngle() {
        DualStick stick = new DualStick();
        stick.aimTo(1f, 0f);
        Double aimed = stick.aimRad();

        stick.releaseAim();

        assertFalse(stick.aiming());
        assertEquals(aimed, stick.frame(false, false).aimRad());
    }

    @Test
    public void theDeadZoneStopsAThumbAtRestFromDrifting() {
        DualStick stick = new DualStick();
        stick.aimTo(0.9f, 0f);
        Double aimed = stick.aimRad();

        stick.aimTo(DualStick.DEAD_ZONE / 2f, 0f);  // a resting thumb, below the threshold

        assertEquals(aimed, stick.aimRad());
        assertFalse(stick.aiming());
    }

    @Test
    public void aNewMatchForgetsTheAimRatherThanReusingTheOldOne() {
        DualStick stick = new DualStick();
        stick.aimTo(0f, 1f);
        stick.resetAim();

        assertNull(stick.frame(false, false).aimRad());
    }

    @Test
    public void movementIsClampedAndReportedInUnitRange() {
        DualStick stick = new DualStick();
        stick.moveTo(3f, -2f);

        InputFrame frame = stick.frame(false, false);

        assertEquals(1f, frame.moveX(), 1e-6f);
        assertEquals(-1f, frame.moveY(), 1e-6f);
    }

    @Test
    public void anglesAreReportedInTheContractRange() {
        DualStick stick = new DualStick();
        stick.aimTo(-1f, -1f);      // down-left is 225 degrees, not -135

        double angle = stick.aimRad();

        assertTrue("angle must be in [0, 2pi)", angle >= 0 && angle < Math.PI * 2);
        assertEquals(Math.PI * 1.25, angle, 1e-6);
    }
}
