package com.lightchase.contracts;

/** The thief's single independent key card. */
public final class CardInstance {
    public final String cardId;
    public final String portalId;

    public CardInstance(String cardId, String portalId) {
        if (cardId == null || cardId.trim().isEmpty()) {
            throw new IllegalArgumentException("cardId must not be blank");
        }
        if (portalId == null || portalId.trim().isEmpty()) {
            throw new IllegalArgumentException("portalId must not be blank");
        }
        this.cardId = cardId;
        this.portalId = portalId;
    }
}
