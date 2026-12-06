package com.lightchase.game.field;

import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.network.ModeWireCodec;
import org.junit.Test;

import static com.lightchase.game.field.FieldTestFixtures.MATCH_ID;
import static com.lightchase.game.field.FieldTestFixtures.POLICE_ID;
import static com.lightchase.game.field.FieldTestFixtures.THIEF_ID;
import static com.lightchase.game.field.FieldTestFixtures.aimPose;
import static com.lightchase.game.field.FieldTestFixtures.engine;
import static com.lightchase.game.field.FieldTestFixtures.pose;
import static com.lightchase.game.field.FieldTestFixtures.sampleMap;
import static com.lightchase.game.field.FieldTestFixtures.sampleRules;
import static com.lightchase.game.field.FieldTestFixtures.step;
import static org.junit.Assert.assertEquals;

/**
 * Test-only seam against B's strict codec. This catches a projected view that compiles but cannot
 * legally travel on the wire (role leakage, a missing police beam, an unnormalised aim angle).
 */
public class FieldWireCompatibilityTest {

    @Test
    public void fieldViewsAndResultsSurviveTheStrictCodec() {
        ModeWireCodec codec = new ModeWireCodec();
        FieldRules rules = sampleRules();
        FieldLivePose police = aimPose(-6, 4, Math.PI);
        FieldLivePose thief = pose(6, 4);
        FieldMatchEngine engine = engine(sampleMap(), rules, police, thief);

        roundTrip(codec, engine.viewFor(POLICE_ID), 1);
        roundTrip(codec, engine.viewFor(THIEF_ID), 2);

        long tick = 0;
        for (int i = 0; i < 45; i++) {
            tick++;
            engine.step(step(tick, police, thief));
        }
        roundTrip(codec, engine.viewFor(POLICE_ID), 3);
        roundTrip(codec, engine.viewFor(THIEF_ID), 4);

        FieldLivePose stale = new FieldLivePose(PoseStatus.STALE, null, null);
        tick++;
        engine.step(step(tick, stale, thief));
        roundTrip(codec, engine.viewFor(POLICE_ID), 5);
        roundTrip(codec, engine.viewFor(THIEF_ID), 6);

        FieldLivePose staleWithAim = new FieldLivePose(PoseStatus.STALE, null, 0.75);
        tick++;
        engine.step(step(tick, staleWithAim, thief));
        roundTrip(codec, engine.viewFor(POLICE_ID), 7);
        roundTrip(codec, engine.viewFor(THIEF_ID), 8);

        MatchResult result = engine.abort();
        String text = codec.encodeServer("GAME_OVER", 10, null, MATCH_ID, result);
        MatchResult decoded = codec.body(codec.decodeServer(text), MatchResult.class);
        assertEquals(result.resultId, decoded.resultId);
        assertEquals(result.matchId, decoded.matchId);
        assertEquals(result.reason, decoded.reason);
        assertEquals(result.finalTick, decoded.finalTick);
        roundTrip(codec, engine.viewFor(POLICE_ID), 9);
        roundTrip(codec, engine.viewFor(THIEF_ID), 10);
    }

    private static void roundTrip(ModeWireCodec codec, FieldPlayerView view, long seq) {
        FieldSnapshot snapshot = new FieldSnapshot(1_000L, 0L, view);
        String text = codec.encodeServer("FIELD_SNAPSHOT", seq, null, view.matchId(), snapshot);
        FieldSnapshot decoded = codec.body(codec.decodeServer(text), FieldSnapshot.class);
        assertEquals(view, decoded.view());
    }
}
