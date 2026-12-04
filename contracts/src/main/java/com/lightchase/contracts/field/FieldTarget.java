package com.lightchase.contracts.field;

import com.lightchase.contracts.InteractionType;

public record FieldTarget(InteractionType type, String targetId) {}
