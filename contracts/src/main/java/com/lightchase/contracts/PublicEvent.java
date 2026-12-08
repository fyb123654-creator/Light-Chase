package com.lightchase.contracts;

/** A reliable public event; the same instance is delivered to both players. */
public final class PublicEvent {
    public final String eventId;
    public final PublicEventType type;
    public final String matchId;
    public final long tick;
    public final String portalId;
    public final String transitId;

    public PublicEvent(String eventId, PublicEventType type, String matchId, long tick,
                       String portalId, String transitId) {
        if (eventId == null || eventId.trim().isEmpty()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        if (matchId == null || matchId.trim().isEmpty()) {
            throw new IllegalArgumentException("matchId must not be blank");
        }
        if (tick < 0) {
            throw new IllegalArgumentException("tick must be >= 0");
        }
        if (portalId == null || portalId.trim().isEmpty()) {
            throw new IllegalArgumentException("portalId must not be blank");
        }
        if (transitId == null || transitId.trim().isEmpty()) {
            throw new IllegalArgumentException("transitId must not be blank");
        }
        this.eventId = eventId;
        this.type = type;
        this.matchId = matchId;
        this.tick = tick;
        this.portalId = portalId;
        this.transitId = transitId;
    }
}
