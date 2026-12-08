package com.lightchase.contracts;

/** A public, unclaimed key card on the map. */
public final class GroundCard {
    public final String cardId;
    public final String portalId;
    public final double x;
    public final double y;

    public GroundCard(String cardId, String portalId, double x, double y) {
        if (cardId == null || cardId.trim().isEmpty()) {
            throw new IllegalArgumentException("cardId must not be blank");
        }
        if (portalId == null || portalId.trim().isEmpty()) {
            throw new IllegalArgumentException("portalId must not be blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("card position must be finite");
        }
        this.cardId = cardId;
        this.portalId = portalId;
        this.x = x;
        this.y = y;
    }
}
