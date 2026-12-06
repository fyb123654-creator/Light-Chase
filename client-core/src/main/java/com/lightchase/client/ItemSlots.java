package com.lightchase.client;

import com.lightchase.contracts.v2.ItemInstance;
import com.lightchase.contracts.v2.ItemType;

import java.util.List;

/**
 * The two item slots on the match screen. The server owns what is in them; this class only mirrors
 * the last inventory it was given and reports which (slot, item id) pair a press should send.
 *
 * <p>Two items of the same type occupy both slots and stay separately pressable, because the pair is
 * identified by instance id, never by type.
 */
final class ItemSlots {

    static final int SLOTS = 2;

    private final String[] itemId = new String[SLOTS];
    private final ItemType[] type = new ItemType[SLOTS];
    private final boolean[] pending = new boolean[SLOTS];

    /** Replaces the slots with an authoritative inventory. Fewer than two entries leaves gaps. */
    void apply(List<ItemInstance> inventory) {
        for (int slot = 0; slot < SLOTS; slot++) {
            ItemInstance item = inventory != null && slot < inventory.size() ? inventory.get(slot) : null;
            itemId[slot] = item == null ? null : item.itemId();
            type[slot] = item == null ? null : item.type();
            if (item == null) {
                // The slot is empty, so any request for it is no longer in flight.
                pending[slot] = false;
            }
        }
    }

    boolean empty(int slot) {
        return itemId[slot] == null;
    }

    String itemId(int slot) {
        return itemId[slot];
    }

    ItemType type(int slot) {
        return type[slot];
    }

    /** True while a use request for this slot has not been answered. */
    boolean pending(int slot) {
        return pending[slot];
    }

    /**
     * Records the intent to use a slot.
     *
     * @return the expected instance id to send, or null when the slot is empty or already sending
     */
    String press(int slot) {
        if (slot < 0 || slot >= SLOTS || itemId[slot] == null || pending[slot]) {
            return null;
        }
        pending[slot] = true;
        return itemId[slot];
    }

    /** A settled answer arrived for this slot: the button can be pressed again. */
    void resolved(int slot) {
        if (slot >= 0 && slot < SLOTS) {
            pending[slot] = false;
        }
    }

    void clearPending() {
        for (int slot = 0; slot < SLOTS; slot++) {
            pending[slot] = false;
        }
    }
}
