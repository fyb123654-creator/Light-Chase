package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.PointM;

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

    /**
     * Re-anchors this source so the spot the player is standing on right now is the given point of
     * the map.
     *
     * <p>Two phones have two independent ARCore origins, so a map walked on one phone means nothing
     * on the other. The map publishes where each role starts, and the player is standing on their
     * own start when the round is set up, so mapping "here" onto that start puts both phones in the
     * map's coordinates without any shared anchor. Implementations apply it on the next good sample;
     * sources that cannot re-anchor simply keep their frame.
     */
    default void calibrate(PointM mapPoint, double mapHeadingRad) {
    }

    /** Stops tracking. After this, {@link #latest()} must report an invalid pose, not the last one. */
    void stop();

    /** The most recent sample. Never null, but its {@code tracking} flag may be false. */
    FieldPoseFrame latest();

    /** True when the platform fell back to manual control (e.g. ARCore unavailable or unpermitted). */
    default boolean isManualFallback() {
        return false;
    }

    /** Current device tracking or fallback status for the field UI, if available. */
    default String trackingHint() {
        return "";
    }

    /**
     * True when this run's AR frame is gone: the session was recreated, the camera died, or the
     * anchor was lost. Short tracking losses do not count; they recover on their own and the walk
     * can continue. Only a lost frame makes the walked trail meaningless, so the page asks for a
     * fresh pass instead of silently stitching two coordinate systems.
     */
    default boolean needsRedraw() {
        return false;
    }

    /** Optional 2D step nudge (in metres) supported when {@link #isManualFallback()} is true. */
    default void nudgeManual(double dxMetres, double dyMetres) {}

    /** Optional yaw nudge (in radians) supported when {@link #isManualFallback()} is true. */
    default void turnManual(double deltaRad) {}
}
