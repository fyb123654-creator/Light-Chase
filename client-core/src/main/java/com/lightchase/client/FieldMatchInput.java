package com.lightchase.client;

import com.badlogic.gdx.Input;
import com.lightchase.contracts.ClientGateway;
import com.lightchase.contracts.FieldIntentBody;
import com.lightchase.contracts.FieldPoseBody;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The real-world page's simulated pose source and its uplink.
 *
 * <p>A field client does not send movement input: the phone reports where the player physically is
 * and the server moves them there. Until ARCore is wired on Android, this class plays that part -
 * keyboard or on-screen controls move a simulated metric pose, which is then reported at the same
 * cadence a sensor source would use ({@value #SEND_HZ} Hz through
 * {@link ClientGateway#submitFieldPose}). The single hold button becomes
 * {@link ClientGateway#submitFieldIntent} edges.
 *
 * <p>Pure arithmetic plus a queue: no libGDX lifecycle, no clock of its own (the caller passes the
 * frame delta), so the send cadence and the edge semantics are unit-testable without a GL context.
 * The key constants are used only as compile-time integers from {@link Input.Keys}.
 */
final class FieldMatchInput {

    /** Pose uplink cadence. The server treats a pose older than 500 ms as invalid. */
    static final double SEND_HZ = 30.0;
    static final double SEND_INTERVAL_SECONDS = 1.0 / SEND_HZ;
    /** How many frames of backlog one update may flush before dropping stale samples. */
    private static final int MAX_SENDS_PER_UPDATE = 90;

    static final double MOVE_SPEED_METRES_PER_SECOND = 2.0;
    static final double TURN_RATE_RAD_PER_SECOND = Math.PI / 2.0;

    /** Simulator start: the middle of the server's built-in 10 m x 10 m demo field. */
    static final double START_X_METRES = 5.0;
    static final double START_Y_METRES = 5.0;
    static final double START_HEADING_RAD = 0.0;

    // On-screen controls, UI space (y-up from the bottom edge) like TouchController's.
    static final float JOY_CX = 210f;
    static final float JOY_CY = 150f;
    static final float JOY_RADIUS = 90f;
    /** A finger grabs slightly outside the ring, as it does for the classic stick. */
    static final float JOY_GRAB = JOY_RADIUS * 1.2f;
    static final float HOLD_RADIUS = 70f;
    static final float HOLD_CY = 150f;
    /** The hold button is parked this far from the right edge of the UI world. */
    static final float HOLD_RIGHT_MARGIN = 200f;
    static final double DEADZONE = 0.15;

    private double x = START_X_METRES;
    private double y = START_Y_METRES;
    private double headingRad = START_HEADING_RAD;

    private boolean forward;
    private boolean backward;
    private boolean left;
    private boolean right;
    private boolean turnLeft;
    private boolean turnRight;

    private double joystickX;
    private double joystickY;
    private int joystickPointer = -1;
    private int holdPointer = -1;
    private boolean holdKey;
    private boolean holdTouch;
    private boolean held;

    /** Press/release edges are queued so a press landed at the end of a frame is not overwritten. */
    private final Deque<FieldIntentBody> pendingIntents = new ArrayDeque<>();
    private double sendAccumulator;
    private float worldWidth = TouchController.UI_WIDTH;
    /** True once the first authoritative snapshot supplied the starting pose for this match. */
    private boolean poseAdopted;

    void setWorldWidth(float width) {
        if (width > 0f) worldWidth = width;
    }

    float holdX() {
        return worldWidth - HOLD_RIGHT_MARGIN;
    }

    /**
     * Takes the first snapshot's {@link com.lightchase.contracts.PlayerView#self} pose as the
     * simulation origin, so the field round starts where the server actually placed the player
     * instead of at the simulator's arbitrary centre. Only the first snapshot of a match counts:
     * after that the simulated movement is the input and must not be overwritten by snapshots.
     */
    void adoptInitialPose(double metresX, double metresY, double headingRadValue) {
        if (poseAdopted) return;
        if (!Double.isFinite(metresX) || !Double.isFinite(metresY)
                || !Double.isFinite(headingRadValue)) return;
        x = metresX;
        y = metresY;
        headingRad = headingRadValue;
        poseAdopted = true;
    }

    // ------------------------------------------------------------------ keyboard

    /** @return true when the key belongs to the field controls and was consumed. */
    boolean keyDown(int key) {
        switch (key) {
            case Input.Keys.W: case Input.Keys.UP: forward = true; return true;
            case Input.Keys.S: case Input.Keys.DOWN: backward = true; return true;
            case Input.Keys.A: case Input.Keys.LEFT: left = true; return true;
            case Input.Keys.D: case Input.Keys.RIGHT: right = true; return true;
            case Input.Keys.Q: turnLeft = true; return true;
            case Input.Keys.E: turnRight = true; return true;
            case Input.Keys.SPACE: holdKey = true; syncHeld(); return true;
            default: return false;
        }
    }

    boolean keyUp(int key) {
        switch (key) {
            case Input.Keys.W: case Input.Keys.UP: forward = false; return true;
            case Input.Keys.S: case Input.Keys.DOWN: backward = false; return true;
            case Input.Keys.A: case Input.Keys.LEFT: left = false; return true;
            case Input.Keys.D: case Input.Keys.RIGHT: right = false; return true;
            case Input.Keys.Q: turnLeft = false; return true;
            case Input.Keys.E: turnRight = false; return true;
            case Input.Keys.SPACE: holdKey = false; syncHeld(); return true;
            default: return false;
        }
    }

    // ------------------------------------------------------------------ touch

    /** @return true when a field control consumed the press. */
    boolean touchDown(int pointer, float uiX, float uiY) {
        if (joystickPointer == -1 && distance(uiX, uiY, JOY_CX, JOY_CY) <= JOY_GRAB) {
            joystickPointer = pointer;
            updateJoystick(uiX, uiY);
            return true;
        }
        if (holdPointer == -1 && distance(uiX, uiY, holdX(), HOLD_CY) <= HOLD_RADIUS * 1.2f) {
            holdPointer = pointer;
            holdTouch = true;
            syncHeld();
            return true;
        }
        return false;
    }

    boolean touchDragged(int pointer, float uiX, float uiY) {
        if (pointer == joystickPointer) {
            updateJoystick(uiX, uiY);
            return true;
        }
        if (pointer == holdPointer) {
            // Sliding off the button releases the hold but keeps the pointer captured.
            holdTouch = distance(uiX, uiY, holdX(), HOLD_CY) <= HOLD_RADIUS;
            syncHeld();
            return true;
        }
        return false;
    }

    boolean touchUp(int pointer) {
        boolean consumed = false;
        if (pointer == joystickPointer) {
            joystickPointer = -1;
            joystickX = 0;
            joystickY = 0;
            consumed = true;
        }
        if (pointer == holdPointer) {
            holdPointer = -1;
            holdTouch = false;
            syncHeld();
            consumed = true;
        }
        return consumed;
    }

    // ------------------------------------------------------------------ frame

    /**
     * Advances the simulated pose and sends the uplink for this frame.
     *
     * <p>Pose samples go out at {@value #SEND_HZ} Hz regardless of the render rate; a frame may
     * carry zero, one or (after a stall) several samples. Intent edges queued by the key/touch
     * handlers are flushed in order on the same frame, so a tap press is never lost to rounding.
     */
    void update(float deltaSeconds, ClientGateway gateway) {
        double dt = Math.max(0.0, deltaSeconds);
        simulate(dt);
        int sends = flushPoseSamples(dt);
        if (gateway == null) {
            pendingIntents.clear();
            return;
        }
        for (int i = 0; i < sends; i++) {
            gateway.submitFieldPose(new FieldPoseBody(x, y, headingRad, true));
        }
        FieldIntentBody intent;
        while ((intent = pendingIntents.pollFirst()) != null) {
            gateway.submitFieldIntent(intent);
        }
    }

    private void simulate(double dt) {
        if (dt <= 0.0) return;
        double moveX = (right ? 1 : 0) - (left ? 1 : 0) + joystickX;
        double moveY = (forward ? 1 : 0) - (backward ? 1 : 0) + joystickY;
        double magnitude = Math.hypot(moveX, moveY);
        if (magnitude > 1.0) {
            moveX /= magnitude;
            moveY /= magnitude;
        }
        x += moveX * MOVE_SPEED_METRES_PER_SECOND * dt;
        y += moveY * MOVE_SPEED_METRES_PER_SECOND * dt;
        double turn = (turnRight ? 1 : 0) - (turnLeft ? 1 : 0);
        headingRad += turn * TURN_RATE_RAD_PER_SECOND * dt;
        headingRad = Math.atan2(Math.sin(headingRad), Math.cos(headingRad));
    }

    /** @return how many pose samples this frame must send. */
    private int flushPoseSamples(double dt) {
        sendAccumulator += dt;
        int sends = (int) Math.floor(sendAccumulator / SEND_INTERVAL_SECONDS + 1e-9);
        if (sends <= 0) return 0;
        sends = Math.min(sends, MAX_SENDS_PER_UPDATE);
        sendAccumulator -= sends * SEND_INTERVAL_SECONDS;
        return sends;
    }

    // ------------------------------------------------------------------ state

    /** Back to the simulator start, with every control released and no queued edge. */
    void reset() {
        x = START_X_METRES;
        y = START_Y_METRES;
        headingRad = START_HEADING_RAD;
        forward = backward = left = right = turnLeft = turnRight = false;
        joystickPointer = -1;
        holdPointer = -1;
        joystickX = 0;
        joystickY = 0;
        holdKey = false;
        holdTouch = false;
        held = false;
        poseAdopted = false;
        pendingIntents.clear();
        sendAccumulator = 0.0;
    }

    double x() { return x; }
    double y() { return y; }
    double headingRad() { return headingRad; }
    boolean held() { return held; }
    double joystickX() { return joystickX; }
    double joystickY() { return joystickY; }
    boolean joystickActive() { return joystickPointer != -1; }

    // ------------------------------------------------------------------ internals

    private void syncHeld() {
        boolean next = holdKey || holdTouch;
        if (next == held) return;
        held = next;
        pendingIntents.addLast(new FieldIntentBody(next, next, !next, null));
    }

    private void updateJoystick(float uiX, float uiY) {
        double dx = (uiX - JOY_CX) / JOY_RADIUS;
        double dy = (uiY - JOY_CY) / JOY_RADIUS;
        double length = Math.hypot(dx, dy);
        if (length < DEADZONE) {
            joystickX = 0;
            joystickY = 0;
            return;
        }
        if (length > 1.0) length = 1.0;
        joystickX = dx / Math.hypot(dx, dy) * length;
        joystickY = dy / Math.hypot(dx, dy) * length;
    }

    private static double distance(float ax, float ay, float bx, float by) {
        return Math.hypot(ax - bx, ay - by);
    }
}
