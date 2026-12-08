package com.lightchase.contracts;

/** Fixed item placement in the map definition. */
public final class ItemSpawn {
    public final String itemId;
    public final ItemType type;
    public final Role ownerRole;
    public final double x;
    public final double y;

    public ItemSpawn(String itemId, ItemType type, Role ownerRole, double x, double y) {
        if (itemId == null || itemId.trim().isEmpty()) {
            throw new IllegalArgumentException("itemId must not be blank");
        }
        if (type == null || ownerRole == null) {
            throw new IllegalArgumentException("type and ownerRole must not be null");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("item position must be finite");
        }
        this.itemId = itemId;
        this.type = type;
        this.ownerRole = ownerRole;
        this.x = x;
        this.y = y;
    }
}
