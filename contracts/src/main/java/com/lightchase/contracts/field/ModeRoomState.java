package com.lightchase.contracts.field;

import com.lightchase.contracts.RoomPhase;
import java.util.List;

public record ModeRoomState(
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
        List<ModeRoomPlayer> players,
        FieldSetupStage setupStage,
        String setupDrawerId) {
    public ModeRoomState {
        players = List.copyOf(players);
        setupStage = setupStage == null ? FieldSetupStage.NONE : setupStage;
    }

    /** Keeps older callers and tests source-compatible while setup data is rolled out. */
    public ModeRoomState(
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
            List<ModeRoomPlayer> players) {
        this(roomId, revision, phase, mode, hostPlayerId, modeRevision, fieldRevision,
                classicMapId, classicMapHash, classicConfigHash, fieldMap, fieldRules, matchId,
                countdownRemainingMs, players, FieldSetupStage.NONE, null);
    }
}
