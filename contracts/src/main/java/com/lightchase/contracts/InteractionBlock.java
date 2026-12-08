package com.lightchase.contracts;

/** Exact reason an interaction cannot start, or the nearest related rejection. */
public enum InteractionBlock {
    NONE,
    INVISIBLE,
    MOVING,
    NO_TARGET,
    RELEASE_REQUIRED,
    IN_TRANSIT,
    INVENTORY_FULL,
    CARD_SLOT_FULL,
    CARD_REQUIRED,
    WRONG_CARD,
    ROLE_FORBIDDEN,
    TARGET_GONE
}
