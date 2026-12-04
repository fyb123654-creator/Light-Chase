package com.lightchase.contracts.field;

import com.lightchase.contracts.MatchResult;

public interface FieldMatchEngine {
    FieldStepResult step(FieldStepInput input);

    FieldPlayerView viewFor(String playerId);

    MatchResult abort();
}
