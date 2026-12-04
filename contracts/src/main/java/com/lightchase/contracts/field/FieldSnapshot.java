package com.lightchase.contracts.field;

public record FieldSnapshot(long serverTimeMs, long ackIntentSeq, FieldPlayerView view) {}
