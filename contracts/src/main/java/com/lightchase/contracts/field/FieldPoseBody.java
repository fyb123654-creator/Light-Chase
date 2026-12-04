package com.lightchase.contracts.field;

public record FieldPoseBody(
        long modeRevision,
        long fieldRevision,
        long poseSeq,
        boolean tracking,
        PointM position,
        Integer positionAgeMs,
        Double aimRad,
        Integer aimAgeMs) {}
