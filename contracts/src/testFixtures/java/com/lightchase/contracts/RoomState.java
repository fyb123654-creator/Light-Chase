package com.lightchase.contracts;
/** Classic room projection for existing test assertions. */
public final class RoomState {
    public final String roomId;
    public final long revision;
    public final RoomPhase phase;
    public final String mapId;
    public final String mapHash;
    public final String configHash;
    public final String matchId;
    public final int countdownRemainingMs;
    public final java.util.List<RoomPlayer> players;
    public RoomState(String roomId, long revision, RoomPhase phase, String mapId, String mapHash, String configHash, String matchId, int countdownRemainingMs, java.util.List<RoomPlayer> players) {
        this.roomId = roomId;
        this.revision = revision;
        this.phase = phase;
        this.mapId = mapId;
        this.mapHash = mapHash;
        this.configHash = configHash;
        this.matchId = matchId;
        this.countdownRemainingMs = countdownRemainingMs;
        this.players = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(players));
    }

    public static RoomState from(RoomSnapshot room) {
        java.util.List<RoomPlayer> players = room.players().stream()
                .map(p -> new RoomPlayer(p.playerId(), p.role(), p.ready(), p.connection(), p.returned()))
                .toList();
        return new RoomState(room.roomId(), room.revision(), room.phase(), room.classicMapId(),
                room.classicMapHash(), room.classicConfigHash(), room.matchId(),
                room.countdownRemainingMs(), players);
    }
}
