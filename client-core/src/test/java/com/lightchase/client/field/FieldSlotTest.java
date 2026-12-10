package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** A slot changes its word by fading out and back in, never by replacing it. */
public class FieldSlotTest {

    @Test
    public void aNewWordOnlyAppearsAfterTheOldOneHasFadedOut() {
        FieldSlot slot = new FieldSlot("DRAW BOUNDARY");

        slot.want("STOP DRAWING");
        assertEquals("the old word is still on screen", "DRAW BOUNDARY", slot.label());

        for (int i = 0; i < 20; i++) {
            slot.tick(0.05f);
        }

        assertEquals("STOP DRAWING", slot.label());
        assertTrue("and it fades in afterwards", slot.alpha() > 0.9f);
    }

    @Test
    public void askingForTheSameWordChangesNothing() {
        FieldSlot slot = new FieldSlot("ADD A WALL");
        slot.want("ADD A WALL");

        slot.tick(0.1f);

        assertEquals("ADD A WALL", slot.label());
        assertEquals(1f, slot.alpha(), 1e-6);
    }

    @Test
    public void aSlotCanBeDisabledIndependentlyOfItsWord() {
        FieldSlot slot = new FieldSlot("CONFIRM");
        slot.enabled = false;

        assertEquals("CONFIRM", slot.label());
        assertTrue(!slot.enabled);
    }
}
