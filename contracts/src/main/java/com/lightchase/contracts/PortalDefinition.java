package com.lightchase.contracts;

/** Static one-way passage definition. */
public final class PortalDefinition {
    public final String portalId;
    public final Position entry;
    public final Position exit;

    public PortalDefinition(String portalId, Position entry, Position exit) {
        if (portalId == null || portalId.trim().isEmpty()) {
            throw new IllegalArgumentException("portalId must not be blank");
        }
        if (entry == null || exit == null) {
            throw new IllegalArgumentException("portal endpoints must not be null");
        }
        this.portalId = portalId;
        this.entry = entry;
        this.exit = exit;
    }
}
