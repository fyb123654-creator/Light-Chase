package com.lightchase.contracts;

import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSetupStage;
import com.lightchase.contracts.field.GameMode;

import java.util.List;

public record RoomSnapshot(
        String roomId,
        long revision,
        RoomPhase phase,
        GameMode mode,
        String hostPlayerId,
        long modeRevision,
        long fieldRevision,
        String classicMapId,
        String classicMapHash,
        String classicConfigHash,
        FieldMap fieldMap,
        FieldRules fieldRules,
        String matchId,
        int countdownRemainingMs,
        List<RoomMember> players,
        FieldSetupStage setupStage,
        String setupDrawerId) {
    public RoomSnapshot {
        players = List.copyOf(players);
        setupStage = setupStage == null ? FieldSetupStage.NONE : setupStage;
    }

    /** Creates a snapshot with no active field setup. */
    public RoomSnapshot(
            String roomId,
            long revision,
            RoomPhase phase,
            GameMode mode,
            String hostPlayerId,
            long modeRevision,
            long fieldRevision,
            String classicMapId,
            String classicMapHash,
            String classicConfigHash,
            FieldMap fieldMap,
            FieldRules fieldRules,
            String matchId,
            int countdownRemainingMs,
            List<RoomMember> players) {
        this(roomId, revision, phase, mode, hostPlayerId, modeRevision, fieldRevision,
                classicMapId, classicMapHash, classicConfigHash, fieldMap, fieldRules, matchId,
                countdownRemainingMs, players, FieldSetupStage.NONE, null);
    }

}
