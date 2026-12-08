package com.lightchase.contracts;

/** One public, active portal trip. */
public final class TransitView {
    public final String transitId;
    public final String portalId;
    public final String playerId;
    public final Position from;
    public final Position to;
    public final long startTick;
    public final long endTick;

    public TransitView(String transitId, String portalId, String playerId,
                       Position from, Position to, long startTick, long endTick) {
        if (transitId == null || transitId.trim().isEmpty()) {
            throw new IllegalArgumentException("transitId must not be blank");
        }
        if (portalId == null || portalId.trim().isEmpty()) {
            throw new IllegalArgumentException("portalId must not be blank");
        }
        if (playerId == null || playerId.trim().isEmpty()) {
            throw new IllegalArgumentException("playerId must not be blank");
        }
        if (from == null || to == null) {
            throw new IllegalArgumentException("transit endpoints must not be null");
        }
        if (startTick < 0 || endTick < startTick) {
            throw new IllegalArgumentException("invalid transit tick range");
        }
        this.transitId = transitId;
        this.portalId = portalId;
        this.playerId = playerId;
        this.from = from;
        this.to = to;
        this.startTick = startTick;
        this.endTick = endTick;
    }
}
