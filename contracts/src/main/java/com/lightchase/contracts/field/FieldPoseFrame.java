package com.lightchase.contracts.field;

public record FieldPoseFrame(
        boolean tracking,
        PointM position,
        Long positionSampleAtMs,
        Double aimRad,
        Long aimSampleAtMs) {}
