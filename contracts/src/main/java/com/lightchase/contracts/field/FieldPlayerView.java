package com.lightchase.contracts.field;

import com.lightchase.contracts.Role;
import java.util.List;

public record FieldPlayerView(
        String matchId,
        long tick,
        long fieldRevision,
        String mapHash,
        Role role,
        int remainingTicks,
        int marks,
        int deliveredCount,
        boolean exitsOpen,
        FieldSelf self,
        PoliceBlip policeBlip,
        FieldBeam beam,
        List<MaterialOrigin> origins,
        FieldThief thief) {
    public FieldPlayerView {
        origins = List.copyOf(origins);
    }
}
