package com.lightchase.server;

import static org.junit.Assert.*;

import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldIntent;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldPoseBody;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.MaterialOrigin;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.network.FieldMapCanonicalizer;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class FieldMatchRuntimeTest {

    private static final class RecordingFieldEngine implements FieldMatchEngine {
        final List<FieldStepInput> steps = new ArrayList<>();
        long terminateAtTick = -1;
        final String matchId;
        final FieldMap map;

        RecordingFieldEngine(String matchId, FieldMap map) {
            this.matchId = matchId;
            this.map = map;
        }

        @Override
        public FieldStepResult step(FieldStepInput input) {
            steps.add(input);
            MatchResult res = null;
            if (terminateAtTick > 0 && input.tick() >= terminateAtTick) {
                res = new MatchResult(matchId + ":result", matchId, Role.POLICE, ResultReason.TIMEOUT,
                        null, (int) input.tick(), 0, 0, input.tick());
            }
            return new FieldStepResult(input.tick(), false, false, res);
        }

        @Override
        public FieldPlayerView viewFor(String playerId) {
            boolean police = "p1".equals(playerId);
            long tick = steps.isEmpty() ? 0 : steps.get(steps.size() - 1).tick();
            return new FieldPlayerView(
                    matchId, tick, 1L, map.mapHash(),
                    police ? Role.POLICE : Role.THIEF,
                    7200 - (int) tick, 0, 0, false,
                    new FieldSelf(playerId, new PointM(0, 4), PoseStatus.VALID,
                            police ? 0.0 : null, police ? AimStatus.VALID : AimStatus.NOT_APPLICABLE),
                    null,
                    police ? new FieldBeam(0, 45) : null,
                    List.of(new MaterialOrigin("M1", false)),
                    police ? null : new FieldThief(null, Protection.NORMAL, 0, List.of(), List.of(),
                            new FieldInteraction(null, null, 0, 30, false, FieldBlock.NO_TARGET)));
        }

        @Override
        public MatchResult abort() {
            long tick = steps.isEmpty() ? 0 : steps.get(steps.size() - 1).tick();
            return new MatchResult(matchId + ":result", matchId, null, ResultReason.SERVER_ABORTED,
                    null, (int) tick, 0, 0, tick);
        }
    }

    private static FieldMap buildMap(FieldRules rules, FieldTestFixtures.FakeFieldGeometryService geom) throws Exception {
        FieldMapDraft draft = FieldMapCanonicalizer.canonicalize(FieldTestFixtures.bundledSampleDraft());
        return new FieldMap(draft, FieldMapCanonicalizer.sha256Hex(draft), geom.validateAndCompile(draft, rules));
    }

    @Test
    public void enforcesRoleConstraintsIndependentExpiryAndFifoDropDeduplication() throws Exception {
        FieldRules rules = FieldTestFixtures.bundledSampleRules();
        var geom = new FieldTestFixtures.FakeFieldGeometryService();
        FieldMap map = buildMap(rules, geom);
        RecordingFieldEngine engine = new RecordingFieldEngine("m-1", map);

        FieldPoseTracker policeTracker = new FieldPoseTracker();
        FieldPoseTracker thiefTracker = new FieldPoseTracker();
        FieldMatchRuntime runtime = new FieldMatchRuntime(
                engine, map, rules, geom, new MatchInit("m-1", "p1", "p2"),
                policeTracker, thiefTracker, 1000L);

        // Role rejections do not mutate pose or sequence.
        assertEquals("INVALID_ACTION", runtime.intent("p1", 1L, true, null, 1010L));
        assertEquals("INVALID_ACTION", runtime.pose("p2",
                new FieldPoseBody(1, 1, 1, true, new PointM(6, 4), 10, 0.5, 10), 1010L));

        // Police position fresh (age 10), aim near expiry (age 460).
        assertNull(runtime.pose("p1",
                new FieldPoseBody(1, 1, 1, true, new PointM(-2, 4), 10, 1.2, 460), 1010L));
        // Thief position pre-expired on arrival (age 500 >= 500).
        assertNull(runtime.pose("p2",
                new FieldPoseBody(1, 1, 1, true, new PointM(6, 4), 500, null, null), 1010L));

        // 40ms elapsed -> now=1050: police pos total age = 50 (<500), aim total age = 500 (>=500 -> expired!).
        // Thief pos total age = 540 (>=500 -> STALE!).
        runtime.pump(1050L, step -> {});
        assertEquals(1, engine.steps.size());
        FieldStepInput step1 = engine.steps.get(0);
        assertEquals(PoseStatus.VALID, step1.police().status());
        assertNotNull(step1.police().position());
        assertNull(step1.police().aimRad());
        assertEquals(PoseStatus.STALE, step1.thief().status());
        assertNull(step1.thief().position());

        // Thief sends held + dropId=5, then duplicate dropId=5 with release (held=false):
        // duplicate drop pulse stripped, release still preserved in FIFO order!
        assertNull(runtime.intent("p2", 1L, true, 5L, 1060L));
        assertNull(runtime.intent("p2", 2L, false, 5L, 1070L));
        assertEquals("STALE_INPUT", runtime.intent("p2", 2L, true, null, 1075L));

        runtime.pump(1090L, step -> {});
        assertEquals(2, engine.steps.size());
        List<FieldIntent> delivered = engine.steps.get(1).intents();
        assertEquals(2, delivered.size());
        assertEquals(new FieldIntent("p2", 1L, true, 5L), delivered.get(0));
        assertEquals(new FieldIntent("p2", 2L, false, null), delivered.get(1));

        FieldSnapshot thiefSnap = runtime.snapshotFor("p2", 1090L);
        assertEquals(2L, thiefSnap.ackIntentSeq());
        assertEquals(0L, runtime.snapshotFor("p1", 1090L).ackIntentSeq());
    }

    @Test
    public void handlesIntentLeaseExpiryCatchUpIsolationAndEarlyTimeout() throws Exception {
        FieldRules rules = FieldTestFixtures.bundledSampleRules();
        var geom = new FieldTestFixtures.FakeFieldGeometryService();
        FieldMap map = buildMap(rules, geom);
        RecordingFieldEngine engine = new RecordingFieldEngine("m-2", map);

        FieldMatchRuntime runtime = new FieldMatchRuntime(
                engine, map, rules, geom, new MatchInit("m-2", "p1", "p2"),
                new FieldPoseTracker(), new FieldPoseTracker(), 1000L);

        // Thief holds interaction at t=1010.
        assertNull(runtime.intent("p2", 1L, true, null, 1010L));
        runtime.pump(1040L, step -> {});
        assertEquals(1, engine.steps.get(0).intents().size());
        assertEquals(1L, runtime.snapshotFor("p2", 1040L).ackIntentSeq());

        // Advance past 250ms intent lease (now=1260): catch-up burst runs multiple ticks.
        // Only final tick of burst gets synthetic release (intentSeq=0); ackIntentSeq stays 1!
        runtime.pump(1140L, step -> {}); // +100ms -> 3 steps
        assertEquals(4, engine.steps.size());
        for (int i = 1; i < 3; i++) {
            assertEquals(PoseStatus.STALE, engine.steps.get(i).police().status());
            assertTrue(engine.steps.get(i).intents().isEmpty());
        }

        // Advance to 1270 (lease expired >= 250ms since 1010).
        runtime.pump(1270L, step -> {});
        FieldStepInput last = engine.steps.get(engine.steps.size() - 1);
        assertEquals(List.of(new FieldIntent("p2", 0L, false, null)), last.intents());
        assertEquals(1L, runtime.snapshotFor("p2", 1270L).ackIntentSeq());

        // Early termination during multi-step catch-up stops remaining ticks and doesn't consume trailing queued departure.
        RecordingFieldEngine timeoutEngine = new RecordingFieldEngine("m-3", map);
        timeoutEngine.terminateAtTick = 2L;
        FieldMatchRuntime runtime3 = new FieldMatchRuntime(
                timeoutEngine, map, rules, geom, new MatchInit("m-3", "p1", "p2"),
                new FieldPoseTracker(), new FieldPoseTracker(), 1000L);
        assertNull(runtime3.pose("p1",
                new FieldPoseBody(1, 1, 1, true, new PointM(-2, 4), 5, 0.0, 5), 1050L));
        runtime3.depart("p2", DepartureReason.QUIT);

        // +100ms = 3 steps planned, but tick 2 terminates -> stops at 2 steps and never applies departure on tick 3.
        runtime3.pump(1100L, step -> {});
        assertEquals(2, timeoutEngine.steps.size());
        assertTrue(timeoutEngine.steps.get(0).departures().isEmpty());
        assertTrue(timeoutEngine.steps.get(1).departures().isEmpty());
    }
}
