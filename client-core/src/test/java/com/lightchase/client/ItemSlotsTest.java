package com.lightchase.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.v2.ItemInstance;
import com.lightchase.contracts.v2.ItemType;

import org.junit.Test;

import java.util.List;

/** Two slots, two instance ids: the same type twice must stay separately pressable. */
public class ItemSlotsTest {

    private static ItemSlots twoShields() {
        ItemSlots slots = new ItemSlots();
        slots.apply(List.of(
                new ItemInstance("S1", ItemType.SHIELD),
                new ItemInstance("S2", ItemType.SHIELD)));
        return slots;
    }

    @Test
    public void twoItemsOfTheSameTypeKeepTheirOwnInstanceIds() {
        ItemSlots slots = twoShields();

        assertEquals("S1", slots.itemId(0));
        assertEquals("S2", slots.itemId(1));
        assertEquals(ItemType.SHIELD, slots.type(0));
        assertEquals(ItemType.SHIELD, slots.type(1));
    }

    @Test
    public void pressingEachSlotSendsItsOwnInstanceId() {
        ItemSlots slots = twoShields();

        assertEquals("S1", slots.press(0));
        assertTrue(slots.pending(0));
        assertEquals("S2", slots.press(1));
        assertTrue(slots.pending(1));
    }

    @Test
    public void aSlotAlreadySendingIsNotPressedTwice() {
        ItemSlots slots = twoShields();
        slots.press(0);

        assertNull("a second press while the first is unanswered must be ignored", slots.press(0));
    }

    @Test
    public void anEmptySlotSendsNothing() {
        ItemSlots slots = new ItemSlots();
        slots.apply(List.of(new ItemInstance("S1", ItemType.SHIELD)));

        assertFalse(slots.empty(0));
        assertTrue(slots.empty(1));
        assertNull(slots.press(1));
    }

    @Test
    public void theAuthoritativeViewEmptiesTheConsumedSlot() {
        ItemSlots slots = twoShields();
        slots.press(1);

        // The server consumed S2 and sent a view with only S1 left.
        slots.apply(List.of(new ItemInstance("S1", ItemType.SHIELD)));

        assertEquals("S1", slots.itemId(0));
        assertTrue(slots.empty(1));
        assertFalse("the answered slot stops waiting", slots.pending(1));
    }

    @Test
    public void aSettledAnswerUnlocksTheSlotAgain() {
        ItemSlots slots = twoShields();
        slots.press(0);
        slots.resolved(0);

        assertEquals("S1", slots.press(0));
    }

    @Test
    public void aNewMatchClearsEverySlot() {
        ItemSlots slots = twoShields();
        slots.press(0);
        slots.apply(List.of());

        assertTrue(slots.empty(0));
        assertTrue(slots.empty(1));
        assertFalse(slots.pending(0));
    }
}
