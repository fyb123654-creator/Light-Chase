package com.lightchase.contracts.field;

import com.lightchase.contracts.MatchResult;

public record FieldStepResult(
        long tick,
        boolean marksChanged,
        boolean policeBlipVisibilityChanged,
        MatchResult result) {}
