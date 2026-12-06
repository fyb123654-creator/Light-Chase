package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldTarget;

import org.junit.Test;

/** The single hold button: what it says, how full it is, and when it is dead. */
public class FieldHoldTest {

    private static FieldInteraction at(InteractionType type, String id,
                                       FieldTarget active, int progress, int required,
                                       boolean release, FieldBlock block) {
        return new FieldInteraction(new FieldTarget(type, id), active, progress, required, release, block);
    }

    @Test
    public void aCandidateNamesTheAction() {
        assertEquals("PICK UP", FieldHold.label(at(InteractionType.PICKUP, "M1", null, 0, 30, false,
                FieldBlock.NONE)));
        assertEquals("DELIVER", FieldHold.label(at(InteractionType.DELIVER, "D2", null, 0, 30, false,
                FieldBlock.NONE)));
        assertEquals("ESCAPE", FieldHold.label(at(InteractionType.ESCAPE, "E1", null, 0, 30, false,
                FieldBlock.NONE)));
    }

    @Test
    public void theActiveTargetOutranksTheCandidate() {
        FieldInteraction both = at(InteractionType.PICKUP, "M1",
                new FieldTarget(InteractionType.DELIVER, "D1"), 12, 30, false, FieldBlock.NONE);

        assertEquals("DELIVER", FieldHold.label(both));
    }

    @Test
    public void nothingToDoReadsAsNothing() {
        assertEquals("", FieldHold.label(null));
        assertEquals("", FieldHold.label(new FieldInteraction(null, null, 0, 0, false,
                FieldBlock.NONE)));
    }

    @Test
    public void aBlockReasonIsShownSoThePlayerKnowsWhy() {
        assertEquals("POSE_UNAVAILABLE", FieldHold.label(new FieldInteraction(null, null, 0, 30,
                false, FieldBlock.POSE_UNAVAILABLE)));
    }

    @Test
    public void theProgressComesFromTheServersTicks() {
        assertEquals(0.4, FieldHold.progress01(at(InteractionType.DELIVER, "D2", null, 12, 30, false,
                FieldBlock.NONE)), 1e-9);
        assertEquals(0, FieldHold.progress01(at(InteractionType.DELIVER, "D2", null, 0, 0, false,
                FieldBlock.NONE)), 1e-9);
    }

    @Test
    public void theProgressIsClampedEvenIfTheServerOvershoots() {
        assertEquals(1.0, FieldHold.progress01(at(InteractionType.DELIVER, "D2", null, 40, 30, false,
                FieldBlock.NONE)), 1e-9);
    }

    @Test
    public void aTargetWaitingForReleaseMakesTheButtonDead() {
        FieldInteraction waiting = at(InteractionType.PICKUP, "M1", null, 30, 30, true, FieldBlock.NONE);

        assertFalse(FieldHold.pressable(waiting));
        assertEquals("PICK UP", FieldHold.label(waiting));
    }

    @Test
    public void aLiveTargetIsPressable() {
        assertTrue(FieldHold.pressable(at(InteractionType.PICKUP, "M1", null, 0, 30, false,
                FieldBlock.NONE)));
        assertFalse(FieldHold.pressable(null));
    }
}
