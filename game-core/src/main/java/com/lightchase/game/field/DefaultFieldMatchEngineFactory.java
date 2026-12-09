package com.lightchase.game.field;

import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldMatchEngineFactory;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.game.FieldMatchEngineAdapter;
import java.util.Objects;

/**
 * A-side entry point for a field match. The v3 server loads this reflectively, so it is public
 * with a public no-argument constructor.
 *
 * <p>Since Phase 2B2 the returned engine is {@link FieldMatchEngineAdapter}: the shared
 * {@code MatchState}/{@code FieldMatchDriver} own the field rules and this factory keeps the
 * legacy {@code FieldMatchState} only as a parity reference in the game-core tests.
 */
public final class DefaultFieldMatchEngineFactory implements FieldMatchEngineFactory {

    public DefaultFieldMatchEngineFactory() {
    }

    @Override
    public FieldMatchEngine create(FieldMap map, FieldRules rules, long fieldRevision,
                                   MatchInit init, FieldLivePose police, FieldLivePose thief) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(init, "matchInit");
        Objects.requireNonNull(police, "police");
        Objects.requireNonNull(thief, "thief");
        if (fieldRevision < 0L) {
            throw new IllegalArgumentException("fieldRevision: must be >= 0");
        }
        if (init.matchId == null || init.matchId.isBlank()) {
            throw new IllegalArgumentException("matchInit.matchId: must not be blank");
        }
        if (init.policePlayerId == null || init.policePlayerId.isBlank()
                || init.thiefPlayerId == null || init.thiefPlayerId.isBlank()) {
            throw new IllegalArgumentException("matchInit: both player ids are required");
        }
        if (init.policePlayerId.equals(init.thiefPlayerId)) {
            throw new IllegalArgumentException("matchInit: player ids must differ");
        }
        return new FieldMatchEngineAdapter(map, rules, fieldRevision, init, police, thief);
    }
}
