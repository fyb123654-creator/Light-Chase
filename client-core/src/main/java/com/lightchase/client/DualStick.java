package com.lightchase.client;

import com.lightchase.contracts.v2.InputFrame;

/**
 * Two independent thumb sticks: the left one moves, the right one aims.
 *
 * <p>The rule that matters here is that the two never touch each other - moving updates only
 * {@code moveX}/{@code moveY}, aiming updates only {@code aimRad}. Releasing the aim stick keeps
 * the last angle, because the officer should not have to hold a direction to keep looking there.
 */
final class DualStick {

    /** Below this the stick counts as released, so a resting thumb cannot drift the beam. */
    static final float DEAD_ZONE = 0.15f;

    private float moveX;
    private float moveY;
    private Double aimRad;

    private boolean moveHeld;
    private boolean aimHeld;

    void moveTo(float x, float y) {
        moveHeld = magnitude(x, y) > DEAD_ZONE;
        if (moveHeld) {
            moveX = clamp(x);
            moveY = clamp(y);
        } else {
            moveX = 0f;
            moveY = 0f;
        }
    }

    void releaseMove() {
        moveX = 0f;
        moveY = 0f;
        moveHeld = false;
    }

    /**
     * Points the beam. Anything inside the dead zone keeps the previous angle, which is what lets a
     * player lift their thumb without the beam snapping back.
     */
    void aimTo(float x, float y) {
        aimHeld = magnitude(x, y) > DEAD_ZONE;
        if (aimHeld) {
            double angle = Math.atan2(y, x);
            if (angle < 0) {
                angle += Math.PI * 2;
            }
            aimRad = angle;
        }
    }

    void releaseAim() {
        aimHeld = false;
    }

    /** Forgets the aim entirely; used when a new match starts. */
    void resetAim() {
        aimRad = null;
        aimHeld = false;
    }

    /** The frame the gateway sends: movement and aim are independent values. */
    InputFrame frame(boolean interactHeld, boolean dropPressed) {
        return new InputFrame(moveX, moveY, aimRad, interactHeld, dropPressed);
    }

    float moveX() {
        return moveX;
    }

    float moveY() {
        return moveY;
    }

    boolean moving() {
        return moveHeld;
    }

    boolean aiming() {
        return aimHeld;
    }

    /** The last chosen angle, or null before the player has aimed at all. */
    Double aimRad() {
        return aimRad;
    }

    private static float clamp(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }

    private static float magnitude(float x, float y) {
        return (float) Math.hypot(x, y);
    }
}
