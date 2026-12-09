package com.lightchase.contracts;

/** Exact reason an interaction cannot start, or the nearest related rejection. */
public enum InteractionBlock {
    NONE,
    INVISIBLE,
    MOVING,
    NO_TARGET,
    RELEASE_REQUIRED
}
