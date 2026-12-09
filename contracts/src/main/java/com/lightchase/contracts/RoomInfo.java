package com.lightchase.contracts;
/** Immutable mode/host descriptor sent separately from RoomState, so the classic v1 room wire stays unchanged. */
public final class RoomInfo {
    public final String roomId;
    public final GameMode mode;
    public final String hostPlayerId;
    public RoomInfo(String roomId, GameMode mode, String hostPlayerId) {
        this.roomId = roomId;
        this.mode = mode;
        this.hostPlayerId = hostPlayerId;
    }
}
