package com.lightchase.contracts.field;

import com.lightchase.contracts.Protection;
import java.util.List;

public record FieldThief(
        String carriedMaterialId,
        Protection protection,
        int protectionRemainingTicks,
        List<FieldGround> groundMaterials,
        List<String> deliveredMaterialIds,
        FieldInteraction interaction) {
    public FieldThief {
        groundMaterials = List.copyOf(groundMaterials);
        deliveredMaterialIds = List.copyOf(deliveredMaterialIds);
    }
}
