package com.lightchase.contracts.field;

public record FieldSelf(
        String playerId,
        PointM position,
        PoseStatus poseStatus,
        Double aimRad,
        AimStatus aimStatus) {}
