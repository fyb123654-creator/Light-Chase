package com.lightchase.network;

import com.google.gson.JsonObject;
import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeRoomPlayer;
import com.lightchase.contracts.field.ModeRoomState;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Connection-local authority, revision, mapHash, and lifecycle checks for dual-mode ROOM_STATE. */
final class ModeRoomStateTracker {
    private ModeRoomState previous;
    private JsonObject previousBody;
    private final Set<String> finishedMatches = new HashSet<>();

    void reset() {
        previous = null;
        previousBody = null;
        finishedMatches.clear();
    }

    void finish(String matchId) {
        if (matchId != null) {
            finishedMatches.add(matchId);
        }
    }

    /** False means a stale revision or an identical retransmission. */
    boolean accept(ModeRoomState room, JsonObject body, ConnectionOptions options, String playerId) {
        if (playerId == null
                || !Objects.equals(options.roomId.trim().toUpperCase(Locale.ROOT), room.roomId())
                || !Objects.equals(options.mapHash, room.classicMapHash())
                || !Objects.equals(options.configHash, room.classicConfigHash())
                || room.classicMapId().trim().isEmpty()) {
            bad();
        }
        if (room.mode() == GameMode.FIELD && room.fieldMap() != null) {
            String computed = FieldMapCanonicalizer.sha256Hex(room.fieldMap().map());
            if (!Objects.equals(computed, room.fieldMap().mapHash())) {
                bad();
            }
        }
        if (previous != null) {
            if (!Objects.equals(previous.classicMapId(), room.classicMapId())) bad();
            if (room.revision() < previous.revision()) return false;
            if (room.revision() == previous.revision()) {
                if (!previousBody.equals(body)) bad();
                return false;
            }
            if (room.modeRevision() < previous.modeRevision()
                    || room.fieldRevision() < previous.fieldRevision()) {
                bad();
            }
            if (room.mode() != previous.mode() && room.modeRevision() == previous.modeRevision()) {
                bad();
            }
        }
        validateMembersAndPhase(room, playerId);
        if (room.matchId() != null && finishedMatches.contains(room.matchId())
                && (room.phase() == RoomPhase.RUNNING || previous == null
                        || !Objects.equals(previous.matchId(), room.matchId()))) {
            bad();
        }
        if (previous != null && room.matchId() != null && Objects.equals(previous.matchId(), room.matchId())) {
            for (ModeRoomPlayer member : room.players()) {
                ModeRoomPlayer old = find(previous, member.playerId());
                if (old == null || old.role() != member.role() || old.ready() != member.ready()
                        || (old.returned() && !member.returned())) {
                    bad();
                }
            }
        }
        if (previous != null && previous.matchId() != null && !Objects.equals(previous.matchId(), room.matchId())) {
            finish(previous.matchId());
        }
        if (room.phase() == RoomPhase.FINISHED) {
            finish(room.matchId());
        }
        previous = room;
        previousBody = body.deepCopy();
        return true;
    }

    private static void validateMembersAndPhase(ModeRoomState room, String playerId) {
        boolean inMatch = room.phase() == RoomPhase.RUNNING || room.phase() == RoomPhase.FINISHED;
        if (inMatch != (room.matchId() != null) || (room.matchId() != null && room.matchId().trim().isEmpty())) {
            bad();
        }
        int maxCountdown = room.mode() == GameMode.FIELD && room.fieldRules() != null
                ? room.fieldRules().countdownMs()
                : 3000;
        if (room.countdownRemainingMs() < 0 || room.countdownRemainingMs() > maxCountdown
                || (room.phase() != RoomPhase.COUNTDOWN && room.countdownRemainingMs() != 0)) {
            bad();
        }
        if (room.players().isEmpty() || room.players().size() > 2) {
            bad();
        }
        Set<String> ids = new HashSet<>();
        Set<Role> roles = new HashSet<>();
        for (ModeRoomPlayer member : room.players()) {
            if (member.playerId().trim().isEmpty() || !ids.add(member.playerId())) bad();
            if (member.role() != null && !roles.add(member.role())) bad();
            if ((member.ready() && member.role() == null) || (member.returned() && room.phase() != RoomPhase.FINISHED)) {
                bad();
            }
            if (inMatch && member.role() == null) bad();
        }
        if (!ids.contains(playerId)) bad();
        if (room.hostPlayerId() == null || !ids.contains(room.hostPlayerId())) bad();
        if (room.phase() == RoomPhase.COUNTDOWN) {
            if (room.players().size() != 2 || roles.size() != 2) bad();
            for (ModeRoomPlayer member : room.players()) {
                if (!member.ready()) bad();
            }
        }
        if (room.phase() == RoomPhase.RUNNING && (room.players().size() != 2 || roles.size() != 2)) {
            bad();
        }
    }

    private static ModeRoomPlayer find(ModeRoomState room, String playerId) {
        for (ModeRoomPlayer member : room.players()) {
            if (member.playerId().equals(playerId)) return member;
        }
        return null;
    }

    private static void bad() {
        throw new IllegalArgumentException("INVALID_ROOM_STATE");
    }
}
