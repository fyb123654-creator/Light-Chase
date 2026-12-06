package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.FieldTarget;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PoseStatus;

/**
 * Everything the field match screen shows, derived from the authoritative room and snapshot.
 *
 * <p>It keeps no game rules of its own: it decides which frame is current, and it renders what the
 * server sent or nothing at all. Three guards matter in a real room where frames arrive late:
 * a snapshot of another match is dropped, a snapshot of an older map revision is dropped, and an
 * older tick never replaces a newer one.
 */
public final class FieldClientState {

    private ModeRoomState room;
    private FieldPlayerView view;
    private long acceptedTick = -1;

    /** Installs a new room. Any change that invalidates the running match clears the frame. */
    public void applyRoom(ModeRoomState next) {
        if (next == null) {
            clear();
            return;
        }
        boolean invalidates = room == null
                || room.mode() != next.mode()
                || room.fieldRevision() != next.fieldRevision()
                || !sameMatch(room.matchId(), next.matchId());
        room = next;
        if (invalidates) {
            view = null;
            acceptedTick = -1;
        }
    }

    /**
     * Accepts a snapshot only when it belongs to the room's current match and map revision.
     *
     * @return true when the frame is now the one on screen
     */
    public boolean applySnapshot(FieldSnapshot snapshot) {
        if (snapshot == null || snapshot.view() == null || room == null
                || room.mode() != GameMode.FIELD) {
            return false;
        }
        FieldPlayerView next = snapshot.view();
        if (!sameMatch(next.matchId(), room.matchId())) {
            return false;
        }
        if (next.fieldRevision() != room.fieldRevision()) {
            return false;
        }
        if (next.tick() <= acceptedTick) {
            return false;
        }
        acceptedTick = next.tick();
        view = next;
        return true;
    }

    /** Leaving the room, losing the connection or finishing the match drops the frame at once. */
    public void clear() {
        room = null;
        view = null;
        acceptedTick = -1;
    }

    public boolean isField() {
        return room != null && room.mode() == GameMode.FIELD;
    }

    public ModeRoomState room() {
        return room;
    }

    public FieldPlayerView view() {
        return view;
    }

    public FieldMap map() {
        return room == null ? null : room.fieldMap();
    }

    /** True when the host has published a map both players can work with. */
    public boolean hasMap() {
        return map() != null;
    }

    public boolean amHost() {
        return room != null && room.hostPlayerId() != null
                && room.hostPlayerId().equals(selfPlayerId());
    }

    public String selfPlayerId() {
        return view != null && view.self() != null ? view.self().playerId() : null;
    }

    public Role role() {
        return view == null ? (room == null ? null : null) : view.role();
    }

    public double secondsLeft() {
        if (view == null || room == null || room.fieldRules() == null) {
            return 0;
        }
        return Math.max(0.0, view.remainingTicks() / (double) room.fieldRules().tickRate());
    }

    public PoseStatus poseStatus() {
        return view == null || view.self() == null ? PoseStatus.NO_POSE : view.self().poseStatus();
    }

    /** The position to draw the player at, or null when the pose is not usable. */
    public com.lightchase.contracts.field.PointM selfPosition() {
        if (view == null || view.self() == null) {
            return null;
        }
        return view.self().poseStatus() == PoseStatus.VALID ? view.self().position() : null;
    }

    /**
     * The police marker the thief may draw, or null. The thief must not keep a marker once the
     * server stops sending one, so this returns exactly what the last frame carried.
     */
    public PoliceBlip policeBlip() {
        return view == null ? null : view.policeBlip();
    }

    public FieldInteraction interaction() {
        return view == null || view.thief() == null ? null : view.thief().interaction();
    }

    /** 0..1 of the current beam progress; the client never computes this itself. */
    public double beamProgress01() {
        if (view == null || view.beam() == null) {
            return 0;
        }
        FieldBeam beam = view.beam();
        if (beam.requiredTicks() <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(1, beam.progressTicks() / (double) beam.requiredTicks()));
    }

    public boolean aimReady() {
        return view != null && view.self() != null
                && view.self().aimStatus() == com.lightchase.contracts.field.AimStatus.VALID;
    }

    public int marks() {
        return view == null ? 0 : view.marks();
    }

    public int delivered() {
        return view == null ? 0 : view.deliveredCount();
    }

    /**
     * What the single hold button should read: the active target while accumulating, otherwise the
     * candidate, otherwise the block reason. Empty when there is nothing to interact with.
     */
    public String interactionLabel() {
        FieldInteraction interaction = interaction();
        if (interaction == null) {
            return "";
        }
        FieldTarget target = interaction.active() != null ? interaction.active() : interaction.candidate();
        if (target != null) {
            return labelOf(target);
        }
        return interaction.blockedReason() == null ? "" : interaction.blockedReason().name();
    }

    /** True when the server says the finger must be lifted before the next action may start. */
    public boolean requiresRelease() {
        FieldInteraction interaction = interaction();
        return interaction != null && interaction.requiresRelease();
    }

    private static String labelOf(FieldTarget target) {
        switch (target.type()) {
            case PICKUP:
                return "PICK UP";
            case DELIVER:
                return "DELIVER";
            case ESCAPE:
                return "ESCAPE";
            default:
                return target.type().name();
        }
    }

    private static boolean sameMatch(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
