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
        List<ModeRoomPlayer> players) {
    public ModeRoomState {
        players = List.copyOf(players);
    }
}
