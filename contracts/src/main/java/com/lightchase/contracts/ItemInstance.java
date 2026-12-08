package com.lightchase.contracts;

/** One owned item in a two-slot inventory. */
public final class ItemInstance {
    public final String itemId;
    public final ItemType type;

    public ItemInstance(String itemId, ItemType type) {
        if (itemId == null || itemId.trim().isEmpty()) {
            throw new IllegalArgumentException("itemId must not be blank");
        }
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        this.itemId = itemId;
        this.type = type;
    }

    public String itemId() { return itemId; }
    public ItemType type() { return type; }
}
