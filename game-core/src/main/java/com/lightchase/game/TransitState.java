package com.lightchase.game;

import com.lightchase.contracts.Position;

/** One active, publicly visible portal trip. */
final class TransitState {
    final String transitId;
    final String portalId;
    final String playerId;
    final Position from;
    final Position to;
    final long startTick;
    final long endTick;

    TransitState(String transitId, String portalId, String playerId,
                 Position from, Position to, long startTick, long endTick) {
        this.transitId = transitId;
        this.portalId = portalId;
        this.playerId = playerId;
        this.from = from;
        this.to = to;
        this.startTick = startTick;
        this.endTick = endTick;
    }

    Position positionAt(long tick) {
        double progress = (tick - (double) startTick) / (endTick - (double) startTick);
        progress = Math.max(0.0, Math.min(1.0, progress));
        return new Position(from.x + (to.x - from.x) * progress,
                from.y + (to.y - from.y) * progress);
    }
}
