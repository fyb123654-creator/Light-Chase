package com.lightchase.contracts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Private thief state. Interaction is published at PlayerView.interaction. */
public final class ThiefPrivate {
    public final String carriedMaterialId;
    public final Protection protection;
    public final int protectionRemainingTicks;
    public final List<GroundMaterial> groundMaterials;
    public final List<String> deliveredMaterialIds;
    public final transient InteractionView interaction;

    public ThiefPrivate(String carriedMaterialId, Protection protection, int protectionRemainingTicks,
                        List<GroundMaterial> groundMaterials, List<String> deliveredMaterialIds,
                        InteractionView interaction) {
        this.carriedMaterialId = carriedMaterialId;
        this.protection = protection;
        this.protectionRemainingTicks = protectionRemainingTicks;
        this.groundMaterials = Collections.unmodifiableList(new ArrayList<>(groundMaterials));
        this.deliveredMaterialIds = Collections.unmodifiableList(new ArrayList<>(deliveredMaterialIds));
        this.interaction = interaction;
    }
}
