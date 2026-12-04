package com.lightchase.contracts.field;

public record FieldInteraction(
        FieldTarget candidate,
        FieldTarget active,
        int progressTicks,
        int requiredTicks,
        boolean requiresRelease,
        FieldBlock blockedReason) {}
