package com.lightchase.contracts;

/** Public unlock state for one passage. */
public final class PortalState {
    public final String portalId;
    public final boolean unlocked;
    public final long revision;

    public PortalState(String portalId, boolean unlocked, long revision) {
        if (portalId == null || portalId.trim().isEmpty()) {
            throw new IllegalArgumentException("portalId must not be blank");
        }
        if (revision < 0) {
            throw new IllegalArgumentException("revision must be >= 0");
        }
        this.portalId = portalId;
        this.unlocked = unlocked;
        this.revision = revision;
    }
}
