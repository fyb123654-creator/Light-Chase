package com.lightchase.contracts;

/** Lifecycle state of one client-submitted item action. */
public enum ActionState {
    PENDING,
    SUCCEEDED,
    FAILED,
    TIMED_OUT,
    CANCELLED
}
