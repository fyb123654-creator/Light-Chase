package com.lightchase.network;

import com.google.gson.JsonObject;
import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.RoomMember;
import com.lightchase.contracts.RoomSnapshot;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Connection-local authority, revision, mapHash, and lifecycle checks for dual-mode ROOM_STATE. */
final class RoomStateTracker {
    private RoomSnapshot previous;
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
    boolean accept(RoomSnapshot room, JsonObject body, ConnectionOptions options, String playerId,
                   String expectedRoomId) {
        if (playerId == null
                || (expectedRoomId != null
                && !Objects.equals(expectedRoomId.trim().toUpperCase(Locale.ROOT), room.roomId()))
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
        if (previous != null) {
            long changes = room.revision() - previous.revision();
            if (changes < minimumTransitions(previous, room)) bad();
            if (previous.phase() == RoomPhase.COUNTDOWN) {
                if (room.phase() == RoomPhase.COUNTDOWN && changes < 3
                        && (room.countdownRemainingMs() > previous.countdownRemainingMs()
                        || !sameAssignments(previous, room))) bad();
                if (room.phase() == RoomPhase.RUNNING && changes < 4
                        && !sameAssignments(previous, room)) bad();
            }
            if (room.matchId() != null && Objects.equals(previous.matchId(), room.matchId())) {
                if (room.mode() != previous.mode() || room.modeRevision() != previous.modeRevision()) bad();
                for (RoomMember member : room.players()) {
                    RoomMember old = find(previous, member.playerId());
                    if (old == null || old.role() != member.role() || old.ready() != member.ready()
                            || (old.returned() && !member.returned())) bad();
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

    private static void validateMembersAndPhase(RoomSnapshot room, String playerId) {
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
        for (RoomMember member : room.players()) {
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
            // The host starts the room; only the other player has to be ready.
            for (RoomMember member : room.players()) {
                if (!member.playerId().equals(room.hostPlayerId()) && !member.ready()) bad();
            }
        }
        if (room.phase() == RoomPhase.RUNNING && (room.players().size() != 2 || roles.size() != 2)) {
            bad();
        }
    }

    /** A revision gap may cover broadcasts the client never received. */
    private static int minimumTransitions(RoomSnapshot from, RoomSnapshot to) {
        if (from.matchId() != null && to.matchId() != null && !from.matchId().equals(to.matchId())) {
            return (from.phase() == RoomPhase.RUNNING ? 1 : 0) + (to.phase() == RoomPhase.RUNNING ? 3 : 4);
        }
        return switch (from.phase()) {
            case LOBBY -> switch (to.phase()) {
                case LOBBY -> 0;
                case COUNTDOWN -> 1;
                case RUNNING -> 2;
                case FINISHED -> 3;
            };
            case COUNTDOWN -> switch (to.phase()) {
                case COUNTDOWN -> 0;
                case LOBBY, RUNNING -> 1;
                case FINISHED -> 2;
            };
            case RUNNING -> switch (to.phase()) {
                case RUNNING -> 0;
                case FINISHED -> 1;
                case LOBBY -> 2;
                case COUNTDOWN -> 3;
            };
            case FINISHED -> switch (to.phase()) {
                case FINISHED -> 0;
                case LOBBY -> 1;
                case COUNTDOWN -> 2;
                case RUNNING -> 3;
            };
        };
    }

    private static boolean sameAssignments(RoomSnapshot from, RoomSnapshot to) {
        if (from.players().size() != to.players().size()) return false;
        for (RoomMember member : to.players()) {
            RoomMember old = find(from, member.playerId());
            if (old == null || old.role() != member.role()) return false;
        }
        return true;
    }

    private static RoomMember find(RoomSnapshot room, String playerId) {
        for (RoomMember member : room.players()) {
            if (member.playerId().equals(playerId)) return member;
        }
        return null;
    }

    private static void bad() {
        throw new IllegalArgumentException("INVALID_ROOM_STATE");
    }
}
