package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Two passes, one walker: the picked player draws both, the other confirms each. */
public class FieldDrawFlowTest {

    private static final String DRAWER = "p1";
    private static final String OTHER = "p2";

    @Test
    public void thePickedPlayerOwnsBothPasses() {
        assertTrue(FieldDrawFlow.isDrawer(DRAWER, DRAWER));
        assertFalse(FieldDrawFlow.isDrawer(DRAWER, OTHER));
        assertFalse("a null drawer owns nothing", FieldDrawFlow.isDrawer(null, DRAWER));
    }

    @Test
    public void onlyTheWalkerSeesTheTrailControls() {
        assertTrue(FieldDrawFlow.isDrawing(
                FieldDrawFlow.Stage.BOUNDARY_DRAWING, DRAWER, DRAWER));
        assertFalse(FieldDrawFlow.isDrawing(
                FieldDrawFlow.Stage.BOUNDARY_DRAWING, DRAWER, OTHER));
        assertTrue(FieldDrawFlow.isDrawing(FieldDrawFlow.Stage.WALL_DRAWING, DRAWER, DRAWER));
        assertFalse(FieldDrawFlow.isDrawing(FieldDrawFlow.Stage.WALL_DRAWING, DRAWER, OTHER));
        assertFalse("a confirming stage never draws", FieldDrawFlow.isDrawing(
                FieldDrawFlow.Stage.BOUNDARY_CONFIRMING, DRAWER, DRAWER));
    }

    @Test
    public void theWholeRoundWalksThroughBothConfirmations() {
        FieldDrawFlow.Stage s = FieldDrawFlow.Stage.NONE;
        s = FieldDrawFlow.next(s, FieldDrawFlow.Event.START);
        assertEquals(FieldDrawFlow.Stage.BOUNDARY_DRAWING, s);
        s = FieldDrawFlow.next(s, FieldDrawFlow.Event.DRAWING_FINISHED);
        assertEquals(FieldDrawFlow.Stage.BOUNDARY_REVIEW, s);
        s = FieldDrawFlow.next(s, FieldDrawFlow.Event.DRAWER_CONFIRMED);
        assertEquals(FieldDrawFlow.Stage.BOUNDARY_CONFIRMING, s);
        s = FieldDrawFlow.next(s, FieldDrawFlow.Event.OTHER_CONFIRMED);
        assertEquals(FieldDrawFlow.Stage.WALL_DRAWING, s);
        s = FieldDrawFlow.next(s, FieldDrawFlow.Event.WALL_ADDED);
        assertEquals(FieldDrawFlow.Stage.WALL_REVIEW, s);
        s = FieldDrawFlow.next(s, FieldDrawFlow.Event.DRAWER_CONFIRMED);
        assertEquals(FieldDrawFlow.Stage.WALL_CONFIRMING, s);
        s = FieldDrawFlow.next(s, FieldDrawFlow.Event.OTHER_CONFIRMED);
        assertEquals(FieldDrawFlow.Stage.READY, s);
    }

    @Test
    public void anEventThatCannotHappenLeavesTheStageAlone() {
        assertEquals(FieldDrawFlow.Stage.WALL_DRAWING,
                FieldDrawFlow.next(FieldDrawFlow.Stage.WALL_DRAWING, FieldDrawFlow.Event.OTHER_CONFIRMED));
        assertEquals("nothing to start from an empty stage",
                FieldDrawFlow.Stage.NONE,
                FieldDrawFlow.next(FieldDrawFlow.Stage.NONE, FieldDrawFlow.Event.OTHER_CONFIRMED));
        assertEquals("a review cannot end the pass twice",
                FieldDrawFlow.Stage.WALL_REVIEW,
                FieldDrawFlow.next(FieldDrawFlow.Stage.WALL_REVIEW, FieldDrawFlow.Event.DRAWING_FINISHED));
        assertEquals(FieldDrawFlow.Stage.BOUNDARY_DRAWING,
                FieldDrawFlow.next(FieldDrawFlow.Stage.BOUNDARY_DRAWING, FieldDrawFlow.Event.RESTART));
    }

    @Test
    public void aBadWallGoesBackToDrawingWithoutTouchingTheFloor() {
        FieldDrawFlow.Stage review = FieldDrawFlow.Stage.WALL_REVIEW;

        assertEquals(FieldDrawFlow.Stage.WALL_DRAWING,
                FieldDrawFlow.next(review, FieldDrawFlow.Event.RESTART));
    }

    @Test
    public void eachStageTellsOnlyThePlayerWhoCanAct() {
        assertTrue(FieldDrawFlow.mayConfirm(
                FieldDrawFlow.Stage.BOUNDARY_REVIEW, DRAWER, DRAWER));
        assertFalse(FieldDrawFlow.mayConfirm(
                FieldDrawFlow.Stage.BOUNDARY_REVIEW, DRAWER, OTHER));
        assertTrue(FieldDrawFlow.mayConfirm(
                FieldDrawFlow.Stage.BOUNDARY_CONFIRMING, DRAWER, OTHER));
        assertFalse(FieldDrawFlow.mayConfirm(
                FieldDrawFlow.Stage.BOUNDARY_CONFIRMING, DRAWER, DRAWER));
        assertTrue(FieldDrawFlow.mayConfirm(
                FieldDrawFlow.Stage.WALL_REVIEW, DRAWER, DRAWER));
        assertFalse(FieldDrawFlow.mayConfirm(
                FieldDrawFlow.Stage.WALL_REVIEW, DRAWER, OTHER));
        assertTrue(FieldDrawFlow.mayConfirm(
                FieldDrawFlow.Stage.WALL_CONFIRMING, DRAWER, OTHER));
        assertFalse(FieldDrawFlow.mayConfirm(
                FieldDrawFlow.Stage.WALL_CONFIRMING, DRAWER, DRAWER));
        assertFalse("a finished floor has nothing left to confirm",
                FieldDrawFlow.mayConfirm(FieldDrawFlow.Stage.READY, DRAWER, OTHER));
    }

    @Test
    public void everyStageSaysSomething() {
        for (FieldDrawFlow.Stage stage : FieldDrawFlow.Stage.values()) {
            assertFalse(stage.name(), FieldDrawFlow.status(stage, DRAWER, DRAWER).isEmpty());
        }
    }
}
