package com.lightchase.contracts.field;

public record FieldIntent(String playerId, long intentSeq, boolean interactHeld, Long dropId) {}
