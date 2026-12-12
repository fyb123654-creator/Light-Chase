package com.lightchase.contracts;

import com.lightchase.contracts.field.GameMode;
/** Immutable wire/domain DTO. Nullability is defined in docs/development/02_接口契约.md. */
public final class ConnectionOptions {
    public final String host;
    public final int port;
    public final String roomId;
    public final String clientBuild;
    public final String mapHash;
    public final String configHash;
    public final GameMode gameMode;
    /** True when the server should allocate a fresh room code instead of joining {@link #roomId}. */
    public final boolean createRoom;
    /**
     * True when {@link #roomId} must already exist. The join screen sets it; older callers leave it
     * false and keep the historical create-on-first-join behaviour used by the integration tests.
     */
    public final boolean joinExisting;
    public ConnectionOptions(String host, int port, String roomId, String clientBuild, String mapHash, String configHash) {
        this(host, port, roomId, clientBuild, mapHash, configHash, GameMode.CLASSIC, false, false);
    }

    public ConnectionOptions(String host, int port, String roomId, String clientBuild,
                             String mapHash, String configHash, GameMode gameMode) {
        this(host, port, roomId, clientBuild, mapHash, configHash, gameMode, false, false);
    }

    public ConnectionOptions(String host, int port, String roomId, String clientBuild,
                             String mapHash, String configHash, GameMode gameMode, boolean createRoom) {
        this(host, port, roomId, clientBuild, mapHash, configHash, gameMode, createRoom, false);
    }

    public ConnectionOptions(String host, int port, String roomId, String clientBuild,
                             String mapHash, String configHash, GameMode gameMode,
                             boolean createRoom, boolean joinExisting) {
        this.host = host;
        this.port = port;
        this.roomId = roomId;
        this.clientBuild = clientBuild;
        this.mapHash = mapHash;
        this.configHash = configHash;
        this.gameMode = java.util.Objects.requireNonNull(gameMode);
        this.createRoom = createRoom;
        this.joinExisting = joinExisting;
    }
}
