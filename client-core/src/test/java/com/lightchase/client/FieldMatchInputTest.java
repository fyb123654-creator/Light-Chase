package com.lightchase.client;

import com.badlogic.gdx.Input;
import com.lightchase.contracts.FieldIntentBody;
import com.lightchase.contracts.FieldPoseBody;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The real-world page's uplink contract: simulated metre poses at 30 Hz, press/release intent
 * edges, and nothing that looks like a classic {@code InputFrame}. The Android ARCore source will
 * replace the simulation later; these are the behaviours the server depends on until then.
 */
public class FieldMatchInputTest {

    private static final float UPDATE = 1f / 30f;

    private static FieldMatchInput fresh() {
        FieldMatchInput input = new FieldMatchInput();
        input.reset();
        return input;
    }

    // ------------------------------------------------------------------ pose cadence

    @Test
    public void posesAreSentAtThirtyHertzNotOncePerFrame() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();

        input.update(0.5f, gateway);
        assertEquals("half a second is fifteen pose samples", 15, gateway.poses.size());
        input.update(0.5f, gateway);
        assertEquals("one second is thirty pose samples", 30, gateway.poses.size());

        FieldPoseBody pose = gateway.poses.get(gateway.poses.size() - 1);
        assertTrue("the simulator always reports a valid pose", pose.valid);
        assertEquals(FieldMatchInput.START_X_METRES, pose.x, 1e-9);
        assertEquals(FieldMatchInput.START_Y_METRES, pose.y, 1e-9);
    }

    @Test
    public void aFrameShorterThanTheIntervalSendsNoPose() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();
        input.update(UPDATE / 4f, gateway);
        assertTrue("a quarter of an interval must not send", gateway.poses.isEmpty());
    }

    @Test
    public void fieldUpdatesNeverSendClassicInputFrames() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();
        input.keyDown(Input.Keys.D);
        input.keyDown(Input.Keys.SPACE);
        input.update(1.0f, gateway);
        input.update(1.0f, gateway);
        assertTrue("the field page must not use the classic INPUT channel",
                gateway.inputFrames.isEmpty());
        assertEquals(60, gateway.poses.size());
    }

    // ------------------------------------------------------------------ simulation

    @Test
    public void movementIsInMetresPerSecond() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();

        input.keyDown(Input.Keys.D);
        input.update(1.0f, gateway);
        assertEquals("2 m/s east for one second", 5.0 + 2.0, input.x(), 1e-9);
        assertEquals(5.0, input.y(), 1e-9);
        input.keyUp(Input.Keys.D);
    }

    @Test
    public void diagonalMovementIsNotFasterThanStraightMovement() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();

        input.keyDown(Input.Keys.W);
        input.keyDown(Input.Keys.D);
        input.update(1.0f, gateway);
        double distance = Math.hypot(input.x() - 5.0, input.y() - 5.0);
        assertEquals("a diagonal must move at the same 2 m/s", 2.0, distance, 1e-9);
    }

    @Test
    public void turningChangesTheHeadingWithoutMoving() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();

        input.keyDown(Input.Keys.E);
        input.update(0.5f, gateway);
        assertEquals("90 degrees per second for half a second",
                Math.PI / 4.0, input.headingRad(), 1e-9);
        assertEquals(5.0, input.x(), 1e-9);
        input.keyUp(Input.Keys.E);
    }

    // ------------------------------------------------------------------ intent

    @Test
    public void holdingSendsPressThenReleaseEdges() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();

        input.keyDown(Input.Keys.SPACE);
        assertTrue("an edge is queued, not sent from the key handler", gateway.intents.isEmpty());
        input.update(0f, gateway);

        assertEquals(1, gateway.intents.size());
        FieldIntentBody press = gateway.intents.get(0);
        assertTrue(press.held);
        assertTrue(press.pressEdge);
        assertFalse(press.releaseEdge);
        assertNull("the simulate view never drops a material", press.dropId);
        assertTrue(input.held());

        input.keyUp(Input.Keys.SPACE);
        input.update(0f, gateway);
        assertEquals(2, gateway.intents.size());
        FieldIntentBody release = gateway.intents.get(1);
        assertFalse(release.held);
        assertFalse(release.pressEdge);
        assertTrue(release.releaseEdge);
        assertFalse(input.held());
    }

    @Test
    public void aPressAndReleaseInsideOneFrameBothSurvive() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();

        input.keyDown(Input.Keys.SPACE);
        input.keyUp(Input.Keys.SPACE);
        input.update(0f, gateway);

        assertEquals("a quick tap must not collapse into a single intent", 2, gateway.intents.size());
        assertTrue(gateway.intents.get(0).pressEdge);
        assertTrue(gateway.intents.get(1).releaseEdge);
    }

    // ------------------------------------------------------------------ touch

    @Test
    public void theJoystickRingSimulatesMetricMovement() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();

        assertTrue(input.touchDown(0, FieldMatchInput.JOY_CX - FieldMatchInput.JOY_RADIUS,
                FieldMatchInput.JOY_CY));
        assertTrue(input.joystickActive());
        input.update(0.5f, gateway);
        assertEquals("full left for half a second is one metre west",
                5.0 - 1.0, input.x(), 1e-9);
        assertTrue(input.touchUp(0));
        assertFalse(input.joystickActive());
    }

    @Test
    public void theHoldButtonIsTheIntentControl() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();

        assertTrue(input.touchDown(1, input.holdX(), FieldMatchInput.HOLD_CY));
        input.update(0f, gateway);
        assertEquals(1, gateway.intents.size());
        assertTrue(gateway.intents.get(0).pressEdge);
        assertTrue(input.held());

        // Sliding off the button releases the hold; the pointer stays captured until it lifts.
        assertTrue(input.touchDragged(1, input.holdX() + FieldMatchInput.HOLD_RADIUS * 3f,
                FieldMatchInput.HOLD_CY));
        input.update(0f, gateway);
        assertEquals(2, gateway.intents.size());
        assertTrue(gateway.intents.get(1).releaseEdge);
        assertFalse(input.held());
        assertTrue(input.touchUp(1));
    }

    @Test
    public void touchesOutsideTheControlsAreNotSwallowed() {
        FieldMatchInput input = fresh();
        assertFalse(input.touchDown(0, TouchController.UI_WIDTH / 2f, TouchController.UI_HEIGHT / 2f));
    }

    // ------------------------------------------------------------------ reset

    @Test
    public void resetReturnsTheStartPoseAndDropsQueuedEdges() {
        FieldMatchInput input = fresh();
        RecordingGateway gateway = new RecordingGateway();
        input.keyDown(Input.Keys.D);
        input.keyDown(Input.Keys.SPACE);
        input.update(0.5f, gateway);
        int sentBeforeReset = gateway.intents.size();
        assertTrue(sentBeforeReset > 0);

        input.reset();
        assertEquals(FieldMatchInput.START_X_METRES, input.x(), 1e-9);
        assertEquals(FieldMatchInput.START_Y_METRES, input.y(), 1e-9);
        assertEquals(FieldMatchInput.START_HEADING_RAD, input.headingRad(), 1e-9);
        assertFalse(input.held());

        input.update(0f, gateway);
        assertEquals("a new match must not replay the previous hold edge",
                sentBeforeReset, gateway.intents.size());
    }

    // ------------------------------------------------------------------ server spawn

    @Test
    public void theFirstSnapshotPlacesTheSimulatedPlayerOnTheServerField() {
        FieldMatchInput input = fresh();
        input.adoptInitialPose(8.0, 5.0, Math.PI);
        assertEquals("the server's spawn replaces the simulator's arbitrary centre", 8.0,
                input.x(), 1e-9);
        assertEquals(5.0, input.y(), 1e-9);
        assertEquals(Math.PI, input.headingRad(), 1e-9);

        input.keyDown(Input.Keys.D);
        input.update(0.5f, new RecordingGateway());
        input.adoptInitialPose(2.0, 5.0, 0.0);
        assertEquals("later snapshots must never overwrite the simulated input",
                8.0 + 1.0, input.x(), 1e-9);
        assertEquals(5.0, input.y(), 1e-9);
    }

    @Test
    public void resetReArmsTheSpawnAdoptionForTheNextMatch() {
        FieldMatchInput input = fresh();
        input.adoptInitialPose(8.0, 5.0, 0.0);
        input.reset();
        input.adoptInitialPose(2.0, 5.0, 0.0);
        assertEquals("a new match adopts its own spawn", 2.0, input.x(), 1e-9);
    }

    @Test
    public void aMissingGatewayDoesNotThrow() {
        FieldMatchInput input = fresh();
        input.keyDown(Input.Keys.SPACE);
        input.update(1.0f, null);
        input.keyUp(Input.Keys.SPACE);
        input.update(1.0f, null);
    }
}
