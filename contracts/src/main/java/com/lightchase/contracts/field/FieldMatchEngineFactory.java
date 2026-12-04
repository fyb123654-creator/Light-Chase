package com.lightchase.contracts.field;

import com.lightchase.contracts.MatchInit;

public interface FieldMatchEngineFactory {
    FieldMatchEngine create(
            FieldMap map,
            FieldRules rules,
            long fieldRevision,
            MatchInit init,
            FieldLivePose police,
            FieldLivePose thief);
}
