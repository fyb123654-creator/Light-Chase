package com.lightchase.network;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeRoomPlayer;
import com.lightchase.contracts.field.ModeRoomState;
import java.util.Objects;

/** Semantic checks for incoming FIELD_SNAPSHOT frames against the active ModeRoomState. */
final class FieldSnapshotValidator {
    private FieldSnapshotValidator() {}

    static void validate(FieldSnapshot snapshot, String playerId, ModeRoomState room) {
        if (playerId == null || room == null || room.mode() != GameMode.FIELD
                || room.fieldMap() == null || room.fieldRules() == null) {
            bad();
        }
        FieldPlayerView view = snapshot.view();
        if (!Objects.equals(room.matchId(), view.matchId())
                || view.fieldRevision() != room.fieldRevision()
                || !Objects.equals(room.fieldMap().mapHash(), view.mapHash())
                || !Objects.equals(playerId, view.self().playerId())) {
            bad();
        }
        ModeRoomPlayer self = null;
        for (ModeRoomPlayer member : room.players()) {
            if (Objects.equals(playerId, member.playerId())) {
                self = member;
                break;
            }
        }
        if (self == null || self.role() == null || view.role() != self.role()) {
            bad();
        }
        if (view.remainingTicks() < 0 || view.remainingTicks() > room.fieldRules().durationTicks()
                || view.marks() < 0 || view.marks() > room.fieldRules().maxMarks()
                || view.deliveredCount() < 0 || view.deliveredCount() > 3) {
            bad();
        }
        if (view.role() == Role.POLICE && (view.thief() != null || view.policeBlip() != null || snapshot.ackIntentSeq() != 0)) {
            bad();
        }
        if (view.role() == Role.THIEF && (view.beam() != null || view.thief() == null)) {
            bad();
        }
    }

    private static void bad() {
        throw new IllegalArgumentException("INVALID_SNAPSHOT");
    }
}
