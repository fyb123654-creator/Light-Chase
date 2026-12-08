package com.lightchase.contracts;

/** Private thief state. PlayerView.interaction is authoritative; the old field is a bridge. */
public final class ThiefPrivate {
    public final String carriedMaterialId;
    public final Protection protection;
    public final int protectionRemainingTicks;
    // New A-facing fields stay transient until B migrates the wire schema.
    public final transient long invisibleUntilTick;
    public final transient long markImmuneUntilTick;
    public final java.util.List<GroundMaterial> groundMaterials;
    public final java.util.List<String> deliveredMaterialIds;
    public final transient CardInstance card;
    /** @deprecated C still reads this during the incremental migration; use PlayerView.interaction. */
    @Deprecated
    public final InteractionView interaction;

    /** Legacy constructor used by the base game and old tests. */
    public ThiefPrivate(String carriedMaterialId, Protection protection,
                        int protectionRemainingTicks,
                        java.util.List<GroundMaterial> groundMaterials,
                        java.util.List<String> deliveredMaterialIds,
                        InteractionView interaction) {
        this(carriedMaterialId, protection, protectionRemainingTicks, 0L, 0L,
                groundMaterials, deliveredMaterialIds, null, interaction);
    }

    /** New target constructor without the legacy interaction bridge. */
    public ThiefPrivate(String carriedMaterialId, Protection protection,
                        int protectionRemainingTicks, long invisibleUntilTick,
                        long markImmuneUntilTick,
                        java.util.List<GroundMaterial> groundMaterials,
                        java.util.List<String> deliveredMaterialIds,
                        CardInstance card) {
        this(carriedMaterialId, protection, protectionRemainingTicks, invisibleUntilTick,
                markImmuneUntilTick, groundMaterials, deliveredMaterialIds, card, null);
    }

    /** Transitional constructor that also fills the legacy interaction field for current C. */
    public ThiefPrivate(String carriedMaterialId, Protection protection,
                        int protectionRemainingTicks, long invisibleUntilTick,
                        long markImmuneUntilTick,
                        java.util.List<GroundMaterial> groundMaterials,
                        java.util.List<String> deliveredMaterialIds,
                        CardInstance card, InteractionView interaction) {
        if (protection == null) {
            throw new IllegalArgumentException("protection must not be null");
        }
        this.carriedMaterialId = carriedMaterialId;
        this.protection = protection;
        this.protectionRemainingTicks = protectionRemainingTicks;
        this.invisibleUntilTick = invisibleUntilTick;
        this.markImmuneUntilTick = markImmuneUntilTick;
        this.groundMaterials = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(groundMaterials == null
                        ? java.util.Collections.emptyList() : groundMaterials));
        this.deliveredMaterialIds = java.util.Collections.unmodifiableList(
                new java.util.ArrayList<>(deliveredMaterialIds == null
                        ? java.util.Collections.emptyList() : deliveredMaterialIds));
        this.card = card;
        this.interaction = interaction;
    }
}
