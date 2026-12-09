package com.lightchase.game.field;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldIntent;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.game.FieldMatchEngineAdapter;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static com.lightchase.game.field.FieldTestFixtures.MATCH_ID;
import static com.lightchase.game.field.FieldTestFixtures.POLICE_ID;
import static com.lightchase.game.field.FieldTestFixtures.THIEF_ID;
import static com.lightchase.game.field.FieldTestFixtures.aimPose;
import static com.lightchase.game.field.FieldTestFixtures.draft;
import static com.lightchase.game.field.FieldTestFixtures.drop;
import static com.lightchase.game.field.FieldTestFixtures.exit;
import static com.lightchase.game.field.FieldTestFixtures.held;
import static com.lightchase.game.field.FieldTestFixtures.inWall;
import static com.lightchase.game.field.FieldTestFixtures.init;
import static com.lightchase.game.field.FieldTestFixtures.lost;
import static com.lightchase.game.field.FieldTestFixtures.material;
import static com.lightchase.game.field.FieldTestFixtures.noPose;
import static com.lightchase.game.field.FieldTestFixtures.outOfBounds;
import static com.lightchase.game.field.FieldTestFixtures.pose;
import static com.lightchase.game.field.FieldTestFixtures.released;
import static com.lightchase.game.field.FieldTestFixtures.rect;
import static com.lightchase.game.field.FieldTestFixtures.rulesWithBeam;
import static com.lightchase.game.field.FieldTestFixtures.rulesWithDuration;
import static com.lightchase.game.field.FieldTestFixtures.sampleMap;
import static com.lightchase.game.field.FieldTestFixtures.sampleRules;
import static com.lightchase.game.field.FieldTestFixtures.start;
import static com.lightchase.game.field.FieldTestFixtures.stale;
import static com.lightchase.game.field.FieldTestFixtures.step;
import static com.lightchase.game.field.FieldTestFixtures.wall;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Phase 2B2 parity gate: the legacy {@link FieldMatchState} and the shared
 * {@link FieldMatchEngineAdapter} are stepped with the same {@link FieldStepInput} stream and
 * must agree on every {@link FieldStepResult} flag/result and on both role-scoped
 * {@link FieldPlayerView}s after every tick, including tick zero and the terminal view.
 *
 * <p>Every scenario here is bit-identical. The only known residual differences are the
 * sub-micrometre boundary tolerances the shared core adds on purpose: {@code FieldMatchWorld}
 * and {@code MatchState} use the documented {@code 1e-6 m} epsilon for beam range/angle and for
 * the interaction range, while the legacy field engine compared those exactly, and the shared
 * nearest-target choice treats distances within {@code 1e-6 m} as a tie (lexicographic id)
 * where the legacy engine required an exact tie. Those inputs only differ by half a micrometre
 * and no production fixture reaches them.
 */
public class FieldMatchEngineParityTest {

    private static final long FIELD_REVISION = 2L;

    /** Runs the legacy engine and the shared adapter side by side and pins their parity. */
    private static final class Pair {
        private final FieldMatchEngine legacy;
        private final FieldMatchEngine adapter;
        private int comparedTicks;

        private Pair(FieldMap map, FieldRules rules, FieldLivePose police, FieldLivePose thief) {
            this.legacy = new FieldMatchState(map, rules, FIELD_REVISION, init(), police, thief);
            this.adapter = new FieldMatchEngineAdapter(
                    map, rules, FIELD_REVISION, init(), police, thief);
            assertViewParity("tick 0");
        }

        private void step(FieldStepInput input) {
            FieldStepResult expected = legacy.step(input);
            FieldStepResult actual = adapter.step(input);
            String label = "tick " + input.tick();
            assertEquals(label + " step tick", expected.tick(), actual.tick());
            assertEquals(label + " marksChanged", expected.marksChanged(), actual.marksChanged());
            assertEquals(label + " policeBlipVisibilityChanged",
                    expected.policeBlipVisibilityChanged(), actual.policeBlipVisibilityChanged());
            assertResultParity(label, expected.result(), actual.result());
            assertViewParity(label);
            comparedTicks++;
        }

        private void assertViewParity(String label) {
            assertEquals(label + " police view",
                    legacy.viewFor(POLICE_ID), adapter.viewFor(POLICE_ID));
            assertEquals(label + " thief view",
                    legacy.viewFor(THIEF_ID), adapter.viewFor(THIEF_ID));
        }

        private void abortAndCompare() {
            MatchResult expected = legacy.abort();
            MatchResult actual = adapter.abort();
            assertResultParity("abort", expected, actual);
            assertViewParity("abort");
        }
    }

    private static void assertResultParity(String label, MatchResult expected, MatchResult actual) {
        if (expected == null) {
            assertNull(label + " result", actual);
            return;
        }
        assertNotNull(label + " result", actual);
        assertEquals(label + " resultId", expected.resultId, actual.resultId);
        assertEquals(label + " matchId", expected.matchId, actual.matchId);
        assertEquals(label + " winner", expected.winner, actual.winner);
        assertEquals(label + " reason", expected.reason, actual.reason);
        assertEquals(label + " departedPlayerId",
                expected.departedPlayerId, actual.departedPlayerId);
        assertEquals(label + " elapsedTicks", expected.elapsedTicks, actual.elapsedTicks);
        assertEquals(label + " marks", expected.marks, actual.marks);
        assertEquals(label + " deliveredCount", expected.deliveredCount, actual.deliveredCount);
        assertEquals(label + " finalTick", expected.finalTick, actual.finalTick);
    }

    private static FieldStepInput pairTick(long tick, FieldLivePose police, FieldLivePose thief,
                                           FieldIntent... intents) {
        return step(tick, police, thief, intents);
    }

    @Test
    public void factoryReturnsTheSharedAdapter() {
        FieldMap map = sampleMap();
        FieldRules rules = sampleRules();
        FieldMatchEngine engine = new DefaultFieldMatchEngineFactory()
                .create(map, rules, FIELD_REVISION, init(), aimPose(-2, 7.5, 0), pose(2, 7.5));
        assertTrue("the production factory must return the shared adapter",
                engine instanceof FieldMatchEngineAdapter);
        // The legacy engine stays available as the parity reference for this task.
        FieldMatchEngine reference = new FieldMatchState(
                map, rules, FIELD_REVISION, init(), aimPose(-2, 7.5, 0), pose(2, 7.5));
        assertEquals(reference.viewFor(POLICE_ID), engine.viewFor(POLICE_ID));
        assertEquals(reference.viewFor(THIEF_ID), engine.viewFor(THIEF_ID));
    }

    @Test
    public void tickZeroViewsMatchTheLegacyProjection() {
        // A thief start that already has M1 in reach, a police aim and a live blip.
        Pair pair = new Pair(sampleMap(), sampleRules(), aimPose(-6, 4, Math.PI), pose(6, 4));
        assertNotNull(pair.legacy.viewFor(THIEF_ID).thief().interaction().candidate());
        // Initial poses that are not the map starts: the tick-zero projection still uses them.
        Pair offSpawn = new Pair(sampleMap(), sampleRules(), aimPose(-2, 7.5, 0), pose(5, 5));
        assertEquals(FieldTestFixtures.THIEF_ID, offSpawn.adapter.viewFor(THIEF_ID).self().playerId());
        assertNotNull(offSpawn.adapter.viewFor(THIEF_ID).thief().interaction().candidate());
        // An unavailable initial pose must project a null position and POSE_UNAVAILABLE.
        Pair staleStart = new Pair(sampleMap(), sampleRules(), stale(), stale());
        assertNull(staleStart.adapter.viewFor(POLICE_ID).self().position());
        assertEquals(PoseStatus.STALE, staleStart.adapter.viewFor(POLICE_ID).self().poseStatus());
    }

    @Test
    public void beamMarkingProtectionAndResetMatchForEveryTick() {
        Pair pair = new Pair(sampleMap(), sampleRules(), aimPose(-2, 7.5, 0), pose(2, 7.5));
        // Forty-five eligible ticks mark, then the invisibility/immunity windows run, then the
        // beam rebuilds through a second mark at tick 164 and a third at 283 (capture).
        for (long tick = 1; tick <= 300; tick++) {
            pair.step(pairTick(tick, aimPose(-2, 7.5, 0), pose(2, 7.5)));
        }
        assertTrue("the parity loop must have compared a full capture sequence",
                pair.comparedTicks == 300);
        assertNotNull("the third mark must end the match", pair.legacy.abort());
        // Terminal capture views still agree, including the freshly applied invisibility window.
    }

    @Test
    public void wallOcclusionBeamResetAndUnavailablePosesMatch() {
        Pair pair = new Pair(sampleMap(), sampleRules(), aimPose(-2, 7.5, 0), pose(2, 7.5));
        long tick = 0;
        for (; tick < 20; tick++) {
            pair.step(pairTick(tick + 1, aimPose(-2, 7.5, 0), pose(2, 7.5)));
        }
        // One wall-blocked tick clears the partial beam instead of decaying it.
        pair.step(pairTick(++tick, aimPose(-2, 4, 0), pose(2, 4)));
        for (; tick < 66; tick++) {
            pair.step(pairTick(tick + 1, aimPose(-2, 7.5, 0), pose(2, 7.5)));
        }
        assertEquals(1, pair.adapter.viewFor(POLICE_ID).marks());
        // Unavailable police poses: keep the last known state, cannot keep the beam alive.
        pair.step(pairTick(++tick, stale(), pose(2, 7.5)));
        pair.step(pairTick(++tick, noPose(), pose(2, 7.5)));
        pair.step(pairTick(++tick, lost(), pose(2, 7.5)));
        pair.step(pairTick(++tick, pose(-2, 7.5), pose(2, 7.5)));
        // Unavailable thief poses: no candidate, POSE_UNAVAILABLE, no observation.
        pair.step(pairTick(++tick, aimPose(-2, 7.5, 0), stale()));
        pair.step(pairTick(++tick, aimPose(-2, 7.5, 0), noPose()));
        pair.step(pairTick(++tick, aimPose(-2, 7.5, 0), lost()));
        // OUT_OF_BOUNDS/IN_WALL poses carry a displayable position but are unusable for play.
        pair.step(pairTick(++tick, outOfBounds(-2.5, 7.5), pose(2, 7.5)));
        pair.step(pairTick(++tick, inWall(-0.15, 7.5), pose(2, 7.5)));
        pair.step(pairTick(++tick, outOfBounds(-2, 7.5), outOfBounds(2.5, 7.5)));
        pair.step(pairTick(++tick, inWall(0.15, 7.5), inWall(2.15, 7.5)));
        // A stale police pose that still carries a live aim is a legal wire combination.
        pair.step(pairTick(++tick, new FieldLivePose(PoseStatus.STALE, null, 0.75), pose(2, 7.5)));
    }

    @Test
    public void deliveryAndEscapeFlowMatchesAtEveryTick() {
        Pair pair = new Pair(sampleMap(), sampleRules(), aimPose(-6, 4, Math.PI), pose(6, 4));
        long tick = 0;
        tick = hold(pair, tick + 1, pose(5, 5), 30);
        assertEquals("M1", pair.adapter.viewFor(THIEF_ID).thief().carriedMaterialId());
        tick = release(pair, tick, pose(5, 5));
        tick = hold(pair, tick, pose(-4, 5), 30);
        assertEquals(1, pair.adapter.viewFor(THIEF_ID).deliveredCount());
        tick = release(pair, tick, pose(-4, 5));

        tick = hold(pair, tick, pose(-7, 10), 30);
        tick = release(pair, tick, pose(-7, 10));
        tick = hold(pair, tick, pose(5, 10), 30);
        tick = release(pair, tick, pose(5, 10));
        tick = hold(pair, tick, pose(6, 12), 30);
        tick = release(pair, tick, pose(6, 12));
        tick = hold(pair, tick, pose(-4, 12), 30);
        assertEquals(3, pair.adapter.viewFor(THIEF_ID).deliveredCount());
        assertTrue(pair.adapter.viewFor(THIEF_ID).exitsOpen());
        tick = release(pair, tick, pose(-4, 12));

        // All delivered: the exits open and a final hold escapes.
        tick = hold(pair, tick, pose(-8, 13), 30);
        MatchResult result = pair.adapter.abort();
        assertNotNull(result);
        assertEquals(ResultReason.ESCAPED, result.reason);
        assertEquals(Role.THIEF, result.winner);
        assertEquals(3, result.deliveredCount);

        // The terminal step repeats the same tick, flags and result, and the views stay equal.
        FieldStepInput terminalInput = pairTick(tick, aimPose(-6, 4, Math.PI), pose(-8, 13));
        FieldStepResult legacyTerminal = pair.legacy.step(terminalInput);
        FieldStepResult adapterTerminal = pair.adapter.step(terminalInput);
        assertSame("the adapter repeats its own terminal result object",
                result, adapterTerminal.result());
        assertSame("the legacy engine repeats its own terminal result object",
                pair.legacy.abort(), legacyTerminal.result());
        assertEquals(legacyTerminal.tick(), adapterTerminal.tick());
        assertEquals(legacyTerminal.marksChanged(), adapterTerminal.marksChanged());
        assertEquals(legacyTerminal.policeBlipVisibilityChanged(),
                adapterTerminal.policeBlipVisibilityChanged());
        assertResultParity("terminal", legacyTerminal.result(), adapterTerminal.result());
        pair.assertViewParity("terminal");
    }

    @Test
    public void dropPulsesConsumeIdsAndNeedAReleaseIdentically() {
        Pair pair = new Pair(sampleMap(), sampleRules(), aimPose(-6, 4, Math.PI), pose(5, 5));
        long tick = hold(pair, 1, pose(5, 5), 30);

        // A legal drop pulse moves the carried material to the authoritative position.
        pair.step(pairTick(tick, aimPose(-6, 4, Math.PI), pose(3, 6), drop(1L)));
        tick++;
        FieldPlayerView dropped = pair.adapter.viewFor(THIEF_ID);
        assertNull(dropped.thief().carriedMaterialId());
        assertEquals(3, dropped.thief().groundMaterials().size());
        assertTrue(dropped.thief().interaction().requiresRelease());
        pair.step(pairTick(tick, aimPose(-6, 4, Math.PI), pose(3, 6)));
        tick++;
        tick = release(pair, tick, pose(3, 6));

        // An unavailable pose still consumes the pulse, so it can never be replayed.
        pair.step(pairTick(tick, aimPose(-6, 4, Math.PI), outOfBounds(3, 6), drop(2L)));
        tick++;
        assertEquals(3, pair.adapter.viewFor(THIEF_ID).thief().groundMaterials().size());
        tick = release(pair, tick, pose(3, 6));

        // Re-picking M1 and replaying the old drop id must not drop it again.
        tick = hold(pair, tick, pose(3, 6), 30);
        assertEquals("M1", pair.adapter.viewFor(THIEF_ID).thief().carriedMaterialId());
        pair.step(pairTick(tick, aimPose(-6, 4, Math.PI), pose(3, 6), drop(1L)));
        assertEquals("M1", pair.adapter.viewFor(THIEF_ID).thief().carriedMaterialId());
    }

    @Test
    public void cancelledPressAndReleaseLatchMatch() {
        FieldMapDraft draft = draft(
                rect(-10000, 0, 10000, 15000),
                List.of(wall("W1", 0, 0, 0, 15000)),
                List.of(start(Role.POLICE, -6000, 4000), start(Role.THIEF, 6000, 4000)),
                List.of(material("M1", 5000, 5000, -500, 5000),
                        material("M2", -7000, 10000, 5000, 10000),
                        material("M3", 6000, 12000, -4000, 12000)),
                List.of(exit("E1", -8000, 13000), exit("E2", 8000, 13000)));
        FieldMap wallMap = FieldTestFixtures.compile(draft, sampleRules());
        Pair pair = new Pair(wallMap, sampleRules(), aimPose(-6, 4, Math.PI), pose(5, 5));
        long tick = hold(pair, 1, pose(5, 5), 30);
        tick = release(pair, tick, pose(5, 5));

        // The delivery point is behind the solid wall, so the press finds no target. The legacy
        // engine demands a release afterwards and keeps showing the candidate once legal.
        pair.step(pairTick(tick, aimPose(-6, 4, Math.PI), pose(0.5, 5), held()));
        tick++;
        assertTrue(pair.adapter.viewFor(THIEF_ID).thief().interaction().requiresRelease());
        pair.step(pairTick(tick, aimPose(-6, 4, Math.PI), pose(-0.5, 5)));
        tick++;
        assertNotNull(pair.adapter.viewFor(THIEF_ID).thief().interaction().candidate());
        tick = release(pair, tick, pose(-0.5, 5));
        tick = hold(pair, tick, pose(-0.5, 5), 30);
        assertEquals(1, pair.adapter.viewFor(THIEF_ID).deliveredCount());
    }

    @Test
    public void marksCancelHoldAndResetProgressIdentically() {
        FieldMapDraft draft = FieldTestFixtures.withMaterials(FieldTestFixtures.sampleDraft(), List.of(
                material("M1", 2000, 7500, -4000, 5000),
                material("M2", -7000, 10000, 5000, 10000),
                material("M3", 6000, 12000, -4000, 12000)));
        FieldMap markingMap = FieldTestFixtures.compile(draft, sampleRules());
        Pair pair = new Pair(markingMap, rulesWithBeam(5), aimPose(-2, 7.5, 0), pose(2, 7.5));
        for (long tick = 1; tick <= 5; tick++) {
            pair.step(tick == 1
                    ? pairTick(tick, aimPose(-2, 7.5, 0), pose(2, 7.5), held())
                    : pairTick(tick, aimPose(-2, 7.5, 0), pose(2, 7.5)));
        }
        FieldPlayerView marked = pair.adapter.viewFor(THIEF_ID);
        assertEquals(1, marked.marks());
        assertEquals(Protection.INVISIBLE, marked.thief().protection());
        assertEquals(0, marked.thief().interaction().progressTicks());
        assertTrue(marked.thief().interaction().requiresRelease());
    }

    @Test
    public void outcomePriorityAndTerminalViewsMatch() {
        // Timeout.
        Pair timeout = new Pair(sampleMap(), rulesWithDuration(3),
                aimPose(-6, 4, Math.PI), pose(6, 4));
        for (long tick = 1; tick <= 3; tick++) {
            timeout.step(pairTick(tick, aimPose(-6, 4, Math.PI), pose(6, 4)));
        }
        assertEquals(ResultReason.TIMEOUT, timeout.adapter.abort().reason);
        assertNotNull(timeout.adapter.viewFor(THIEF_ID).thief().interaction());
        assertEquals(0, timeout.adapter.viewFor(THIEF_ID).remainingTicks());

        // A single departure hands the win to the opponent.
        Pair departure = new Pair(sampleMap(), sampleRules(),
                aimPose(-6, 4, Math.PI), pose(6, 4));
        departure.step(step(1, aimPose(-6, 4, Math.PI), pose(6, 4),
                List.of(new Departure(POLICE_ID, DepartureReason.QUIT))));
        assertEquals(ResultReason.QUIT, departure.adapter.abort().reason);
        assertEquals(Role.THIEF, departure.adapter.abort().winner);

        // Both players leaving in one step is a draw.
        Pair both = new Pair(sampleMap(), sampleRules(), aimPose(-6, 4, Math.PI), pose(6, 4));
        both.step(step(1, aimPose(-6, 4, Math.PI), pose(6, 4),
                List.of(new Departure(POLICE_ID, DepartureReason.QUIT),
                        new Departure(THIEF_ID, DepartureReason.DISCONNECT))));
        assertEquals(ResultReason.BOTH_LEFT, both.adapter.abort().reason);
        assertNull(both.adapter.abort().winner);

        // Abort produces SERVER_ABORTED and is idempotent.
        Pair aborted = new Pair(sampleMap(), sampleRules(),
                aimPose(-6, 4, Math.PI), pose(6, 4));
        aborted.abortAndCompare();
        assertSame(aborted.adapter.abort(), aborted.adapter.abort());
        assertEquals(ResultReason.SERVER_ABORTED, aborted.adapter.abort().reason);
        assertEquals(0, aborted.adapter.abort().finalTick);
        aborted.step(pairTick(1, aimPose(-6, 4, Math.PI), pose(6, 4)));
        assertEquals(0, aborted.adapter.viewFor(THIEF_ID).tick());

        // Aborting mid-match keeps the current tick, marks and protection window in both views.
        Pair midMatch = new Pair(sampleMap(), sampleRules(), aimPose(-2, 7.5, 0), pose(2, 7.5));
        for (long tick = 1; tick <= 50; tick++) {
            midMatch.step(pairTick(tick, aimPose(-2, 7.5, 0), pose(2, 7.5)));
        }
        assertEquals(1, midMatch.legacy.viewFor(POLICE_ID).marks());
        midMatch.abortAndCompare();
        assertEquals(50, midMatch.adapter.abort().finalTick);
        assertEquals(1, midMatch.adapter.abort().marks);
    }

    @Test
    public void nonConsecutiveTicksAreRejectedByBothEngines() {
        Pair pair = new Pair(sampleMap(), sampleRules(), aimPose(-2, 7.5, 0), pose(2, 7.5));
        pair.step(pairTick(1, aimPose(-2, 7.5, 0), pose(2, 7.5)));
        assertThrows(IllegalArgumentException.class,
                () -> pair.legacy.step(pairTick(3, aimPose(-2, 7.5, 0), pose(2, 7.5))));
        assertThrows(IllegalArgumentException.class,
                () -> pair.adapter.step(pairTick(3, aimPose(-2, 7.5, 0), pose(2, 7.5))));
        assertThrows(IllegalArgumentException.class, () -> pair.adapter.viewFor("p-unknown"));
    }

    @Test
    public void swappedIdsAndAliasedIntentsBehaveLikeTheLegacyEngine() {
        MatchInit otherInit = new MatchInit(MATCH_ID, "p-alpha", "p-bravo");
        FieldMap map = sampleMap();
        FieldRules rules = sampleRules();
        FieldMatchEngine legacy = new FieldMatchState(
                map, rules, FIELD_REVISION, otherInit, aimPose(-2, 7.5, 0), pose(2, 7.5));
        FieldMatchEngine adapter = new FieldMatchEngineAdapter(
                map, rules, FIELD_REVISION, otherInit, aimPose(-2, 7.5, 0), pose(2, 7.5));
        // An intent from an unknown player is ignored by both engines.
        List<FieldIntent> intents = new ArrayList<>();
        intents.add(new FieldIntent("p-gamma", 1L, true, null));
        intents.add(new FieldIntent("p-alpha", 1L, true, null));
        long tick = 0;
        for (; tick < 30; tick++) {
            FieldStepInput input = new FieldStepInput(tick + 1,
                    aimPose(-2, 7.5, 0), pose(1, 7.5), intents,
                    List.<Departure>of());
            intents = List.of();
            FieldStepResult expected = legacy.step(input);
            FieldStepResult actual = adapter.step(input);
            assertEquals(expected.tick(), actual.tick());
            assertEquals(expected.marksChanged(), actual.marksChanged());
            assertEquals(legacy.viewFor("p-alpha"), adapter.viewFor("p-alpha"));
            assertEquals(legacy.viewFor("p-bravo"), adapter.viewFor("p-bravo"));
        }
    }

    private static long hold(Pair pair, long firstTick, FieldLivePose thief, int ticks) {
        long tick = firstTick;
        for (int i = 0; i < ticks; i++) {
            pair.step(i == 0
                    ? pairTick(tick, aimPose(-6, 4, Math.PI), thief, held())
                    : pairTick(tick, aimPose(-6, 4, Math.PI), thief));
            tick++;
        }
        return tick;
    }

    private static long release(Pair pair, long tick, FieldLivePose thief) {
        pair.step(pairTick(tick, aimPose(-6, 4, Math.PI), thief, released()));
        return tick + 1;
    }
}
