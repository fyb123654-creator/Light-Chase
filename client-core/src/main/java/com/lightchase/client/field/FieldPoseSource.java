package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPoseFrame;

/**
 * Where the player's position and heading come from. The app injects one: a scripted source on a
 * desktop or in a debug build, ARCore plus the compass on a phone.
 *
 * <p>Nothing else in the client knows how a pose is produced. That is what lets the whole field UI
 * be developed and asserted before any sensor exists.
 */
public interface FieldPoseSource {

    /** Begins tracking against a named physical reference (the printed image). */
    void start(String referenceId);

    /** The police needs a heading; the thief does not, but the source may still track it. */
    void setRole(Role role);

    /** Asks for a fresh alignment; the next frames use the new reference until it is lost. */
    void requestAlignment();

    /** Stops tracking. After this, {@link #latest()} must report an invalid pose, not the last one. */
    void stop();

    /** The most recent sample. Never null, but its {@code tracking} flag may be false. */
    FieldPoseFrame latest();

    /** True when the platform fell back to manual control (e.g. ARCore unavailable or unpermitted). */
    default boolean isManualFallback() {
        return false;
    }

    /** Optional 2D step nudge (in metres) supported when {@link #isManualFallback()} is true. */
    default void nudgeManual(double dxMetres, double dyMetres) {}

    /** Optional yaw nudge (in radians) supported when {@link #isManualFallback()} is true. */
    default void turnManual(double deltaRad) {}
}
