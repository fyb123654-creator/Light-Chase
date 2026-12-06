package com.lightchase.game.field;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import java.util.List;
import org.junit.Test;

import static com.lightchase.game.field.FieldTestFixtures.POLICE_ID;
import static com.lightchase.game.field.FieldTestFixtures.THIEF_ID;
import static com.lightchase.game.field.FieldTestFixtures.aimPose;
import static com.lightchase.game.field.FieldTestFixtures.draft;
import static com.lightchase.game.field.FieldTestFixtures.drop;
import static com.lightchase.game.field.FieldTestFixtures.engine;
import static com.lightchase.game.field.FieldTestFixtures.exit;
import static com.lightchase.game.field.FieldTestFixtures.held;
import static com.lightchase.game.field.FieldTestFixtures.inWall;
import static com.lightchase.game.field.FieldTestFixtures.lost;
import static com.lightchase.game.field.FieldTestFixtures.material;
import static com.lightchase.game.field.FieldTestFixtures.noPose;
import static com.lightchase.game.field.FieldTestFixtures.outOfBounds;
import static com.lightchase.game.field.FieldTestFixtures.pose;
import static com.lightchase.game.field.FieldTestFixtures.rect;
import static com.lightchase.game.field.FieldTestFixtures.released;
import static com.lightchase.game.field.FieldTestFixtures.rulesWithDuration;
import static com.lightchase.game.field.FieldTestFixtures.sampleDraft;
import static com.lightchase.game.field.FieldTestFixtures.sampleMap;
import static com.lightchase.game.field.FieldTestFixtures.sampleRules;
import static com.lightchase.game.field.FieldTestFixtures.start;
import static com.lightchase.game.field.FieldTestFixtures.step;
import static com.lightchase.game.field.FieldTestFixtures.wall;
import static com.lightchase.game.field.FieldTestFixtures.withMaterials;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class FieldFullMatchTest {

    private final FieldRules rules = sampleRules();
    private final FieldMap map = sampleMap();
    private final FieldLivePose idlePolice = aimPose(-6, 4, Math.PI);

    @Test
    public void tickZeroViewsDescribeBothRolesLegally() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(6, 4));
        FieldPlayerView policeView = engine.viewFor(POLICE_ID);
        FieldPlayerView thiefView = engine.viewFor(THIEF_ID);

        assertEquals(0, policeView.tick());
        assertEquals(rules.durationTicks(), policeView.remainingTicks());
        assertEquals(Role.POLICE, policeView.role());
        assertNotNull(policeView.beam());
        assertEquals(0, policeView.beam().progressTicks());
        assertEquals(rules.beamMarkTicks(), policeView.beam().requiredTicks());
        assertNull(policeView.policeBlip());
        assertNull(policeView.thief());

        assertEquals(Role.THIEF, thiefView.role());
        assertNull(thiefView.beam());
        assertNull(thiefView.self().aimRad());
        assertEquals(com.lightchase.contracts.field.AimStatus.NOT_APPLICABLE,
                thiefView.self().aimStatus());
        assertNotNull(thiefView.thief());
        assertNotNull(thiefView.policeBlip());
        assertEquals(3, thiefView.origins().size());
        assertEquals("M1", thiefView.origins().get(0).materialId());
        assertEquals("M3", thiefView.origins().get(2).materialId());

        // The thief starts 1.41 m from M1's pickup point, so the tick-zero view already offers it.
        assertNotNull(thiefView.thief().interaction().candidate());
        assertEquals(InteractionType.PICKUP, thiefView.thief().interaction().candidate().type());
        assertEquals("M1", thiefView.thief().interaction().candidate().targetId());
        assertEquals(FieldBlock.NONE, thiefView.thief().interaction().blockedReason());
    }

    @Test
    public void thiefCanDeliverAllThreeMaterialsAndEscape() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(6, 4));
        long tick = 0;

        tick = hold(engine, tick + 1, pose(5, 5), 30);
        FieldPlayerView view = engine.viewFor(THIEF_ID);
        assertEquals("M1", view.thief().carriedMaterialId());
        assertTrue(view.origins().get(0).everPicked());
        assertTrue(view.thief().interaction().requiresRelease());
        assertEquals(0, view.thief().interaction().progressTicks());
        assertEquals(0, view.deliveredCount());
        assertFalse(view.exitsOpen());

        tick = release(engine, tick, pose(5, 5));
        tick = hold(engine, tick, pose(-4, 5), 30);
        assertEquals(1, engine.viewFor(THIEF_ID).deliveredCount());
        assertNull(engine.viewFor(THIEF_ID).thief().carriedMaterialId());

        tick = release(engine, tick, pose(-4, 5));
        tick = hold(engine, tick, pose(-7, 10), 30);
        tick = release(engine, tick, pose(-7, 10));
        tick = hold(engine, tick, pose(5, 10), 30);
        assertEquals(2, engine.viewFor(THIEF_ID).deliveredCount());
        assertFalse(engine.viewFor(THIEF_ID).exitsOpen());

        tick = release(engine, tick, pose(5, 10));
        tick = hold(engine, tick, pose(6, 12), 30);
        tick = release(engine, tick, pose(6, 12));
        tick = hold(engine, tick, pose(-4, 12), 30);
        FieldPlayerView afterThird = engine.viewFor(THIEF_ID);
        assertEquals(3, afterThird.deliveredCount());
        assertTrue(afterThird.exitsOpen());

        tick = release(engine, tick, pose(-4, 12));
        tick = hold(engine, tick, pose(-8, 13), 30);

        MatchResult result = engine.abort();
        assertEquals(ResultReason.ESCAPED, result.reason);
        assertEquals(Role.THIEF, result.winner);
        assertEquals(3, result.deliveredCount);
        assertEquals(0, result.marks);
        assertEquals(tick - 1, result.finalTick);
        assertEquals("field-test-01:result", result.resultId);

        FieldStepResult terminal = engine.step(step(tick, idlePolice, pose(-8, 13)));
        assertEquals(tick - 1, terminal.tick());
        assertSame(result, terminal.result());
        assertFalse(terminal.marksChanged());
        assertFalse(terminal.policeBlipVisibilityChanged());

        FieldPlayerView terminalView = engine.viewFor(THIEF_ID);
        assertEquals(tick - 1, terminalView.tick());
        assertEquals(FieldBlock.MATCH_ENDED, terminalView.thief().interaction().blockedReason());
        assertNull(terminalView.thief().interaction().candidate());
        assertEquals(0, terminalView.thief().interaction().progressTicks());
    }

    @Test
    public void beamMarksOnFortyFifthEligibleTickAndHonoursProtectionWindows() {
        FieldLivePose police = aimPose(-2, 7.5, 0);
        FieldLivePose thief = pose(2, 7.5);
        FieldMatchEngine engine = engine(map, rules, police, thief);

        for (int tick = 1; tick <= 44; tick++) {
            engine.step(step(tick, police, thief));
        }
        assertEquals(44, engine.viewFor(POLICE_ID).beam().progressTicks());
        assertEquals(0, engine.viewFor(POLICE_ID).marks());

        FieldStepResult markStep = engine.step(step(45, police, thief));
        assertTrue(markStep.marksChanged());
        assertEquals(1, engine.viewFor(POLICE_ID).marks());
        assertEquals(0, engine.viewFor(POLICE_ID).beam().progressTicks());
        FieldPlayerView marked = engine.viewFor(THIEF_ID);
        assertEquals(Protection.INVISIBLE, marked.thief().protection());
        assertEquals(45, marked.thief().protectionRemainingTicks());

        for (int tick = 46; tick <= 89; tick++) {
            engine.step(step(tick, police, thief));
            assertEquals(0, engine.viewFor(POLICE_ID).beam().progressTicks());
        }
        engine.step(step(90, police, thief));
        assertEquals(Protection.IMMUNE, engine.viewFor(THIEF_ID).thief().protection());
        assertEquals(30, engine.viewFor(THIEF_ID).thief().protectionRemainingTicks());
        assertEquals(0, engine.viewFor(POLICE_ID).beam().progressTicks());

        for (int tick = 91; tick <= 119; tick++) {
            engine.step(step(tick, police, thief));
        }
        assertEquals(1, engine.viewFor(THIEF_ID).thief().protectionRemainingTicks());
        engine.step(step(120, police, thief));
        assertEquals(Protection.NORMAL, engine.viewFor(THIEF_ID).thief().protection());
        assertEquals(1, engine.viewFor(POLICE_ID).beam().progressTicks());
    }

    @Test
    public void aWallBlockedTickResetsBeamProgressCompletely() {
        FieldLivePose doorPolice = aimPose(-2, 7.5, 0);
        FieldLivePose doorThief = pose(2, 7.5);
        FieldLivePose wallPolice = aimPose(-2, 4, 0);
        FieldLivePose wallThief = pose(2, 4);
        FieldMatchEngine engine = engine(map, rules, doorPolice, doorThief);

        for (int tick = 1; tick <= 10; tick++) {
            engine.step(step(tick, doorPolice, doorThief));
        }
        assertEquals(10, engine.viewFor(POLICE_ID).beam().progressTicks());

        engine.step(step(11, wallPolice, wallThief));
        assertEquals(0, engine.viewFor(POLICE_ID).beam().progressTicks());
        assertEquals(0, engine.viewFor(POLICE_ID).marks());

        engine.step(step(12, doorPolice, doorThief));
        assertEquals(1, engine.viewFor(POLICE_ID).beam().progressTicks());
    }

    @Test
    public void thirdMarkCapturesThiefAndIgnoresLaterInput() {
        FieldLivePose police = aimPose(-2, 7.5, 0);
        FieldLivePose thief = pose(2, 7.5);
        FieldMatchEngine engine = engine(map, rules, police, thief);
        for (int tick = 1; tick <= 45; tick++) {
            engine.step(step(tick, police, thief));
        }
        for (int tick = 46; tick <= 119; tick++) {
            engine.step(step(tick, police, thief));
        }
        for (int tick = 120; tick <= 164; tick++) {
            engine.step(step(tick, police, thief));
        }
        assertEquals(2, engine.viewFor(POLICE_ID).marks());

        for (int tick = 165; tick <= 239; tick++) {
            engine.step(step(tick, police, thief));
        }
        for (int tick = 240; tick <= 283; tick++) {
            FieldStepResult result = engine.step(step(tick, police, thief));
            if (tick < 283) {
                assertNull(result.result());
            } else {
                assertNotNull(result.result());
            }
        }
        MatchResult result = engine.abort();
        assertEquals(ResultReason.CAPTURED, result.reason);
        assertEquals(Role.POLICE, result.winner);
        assertEquals(3, result.marks);
        assertEquals(283, result.finalTick);
        assertEquals(283, result.elapsedTicks);
        assertEquals(FieldBlock.MATCH_ENDED, engine.viewFor(THIEF_ID).thief().interaction().blockedReason());
    }

    @Test
    public void observationIsRangeOnlyAndPoliceViewsStayPrivate() {
        FieldLivePose police = aimPose(-2, 4, 0);
        FieldMatchEngine engine = engine(map, rules, police, pose(2, 4));

        assertEquals(new PointM(-2, 4), engine.viewFor(THIEF_ID).policeBlip().position());
        assertNull(engine.viewFor(POLICE_ID).thief());
        assertNull(engine.viewFor(POLICE_ID).policeBlip());

        engine.step(step(1, police, pose(10, 4)));
        assertNotNull(engine.viewFor(THIEF_ID).policeBlip());

        engine.step(step(2, police, pose(10.1, 4)));
        assertNull(engine.viewFor(THIEF_ID).policeBlip());

        engine.step(step(3, police, outOfBounds(2, 4)));
        assertNull(engine.viewFor(THIEF_ID).policeBlip());

        long tick = 3;
        for (PoseStatus status : List.of(PoseStatus.STALE, PoseStatus.NO_POSE, PoseStatus.TRACKING_LOST)) {
            tick++;
            engine.step(step(tick, police, poseFor(status)));
            assertNull(engine.viewFor(THIEF_ID).policeBlip());
        }
        assertNull(engine.viewFor(POLICE_ID).thief());
    }

    @Test
    public void interactionNeedsAReleaseAfterACancelledPressAndRequiresCleanLineOfSight() {
        FieldMapDraft draft = draft(
                rect(-10000, 0, 10000, 15000),
                List.of(wall("W1", 0, 0, 0, 15000)),
                List.of(start(Role.POLICE, -6000, 4000), start(Role.THIEF, 6000, 4000)),
                List.of(material("M1", 5000, 5000, -500, 5000),
                        material("M2", -7000, 10000, 5000, 10000),
                        material("M3", 6000, 12000, -4000, 12000)),
                List.of(exit("E1", -8000, 13000), exit("E2", 8000, 13000)));
        FieldMap wallMap = FieldTestFixtures.compile(draft, rules);
        FieldMatchEngine engine = engine(wallMap, rules, idlePolice, pose(5, 5));
        long tick = 0;

        tick = hold(engine, 1, pose(5, 5), 30);
        assertEquals("M1", engine.viewFor(THIEF_ID).thief().carriedMaterialId());
        tick = release(engine, tick, pose(5, 5));

        engine.step(step(tick, idlePolice, pose(0.5, 5), held()));
        tick++;
        FieldInteraction blocked = engine.viewFor(THIEF_ID).thief().interaction();
        assertNull(blocked.candidate());
        assertTrue(blocked.requiresRelease());
        assertEquals(FieldBlock.RELEASE_REQUIRED, blocked.blockedReason());

        engine.step(step(tick, idlePolice, pose(-0.5, 5)));
        tick++;
        FieldInteraction visible = engine.viewFor(THIEF_ID).thief().interaction();
        assertNotNull(visible.candidate());
        assertEquals(InteractionType.DELIVER, visible.candidate().type());
        assertEquals("M1", visible.candidate().targetId());
        assertEquals(FieldBlock.RELEASE_REQUIRED, visible.blockedReason());
        assertEquals(0, visible.progressTicks());

        tick = release(engine, tick, pose(-0.5, 5));
        tick = hold(engine, tick, pose(-0.5, 5), 30);
        assertEquals(1, engine.viewFor(THIEF_ID).deliveredCount());
    }

    @Test
    public void leavingTheInteractionRangeMidHoldResetsProgressAndRequiresRelease() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(5, 5));
        long tick = 0;
        for (int i = 0; i < 10; i++) {
            tick++;
            engine.step(i == 0 ? step(tick, idlePolice, pose(5, 5), held())
                    : step(tick, idlePolice, pose(5, 5)));
        }
        assertEquals(10, engine.viewFor(THIEF_ID).thief().interaction().progressTicks());

        tick++;
        engine.step(step(tick, idlePolice, pose(7, 4)));
        FieldInteraction walkedOut = engine.viewFor(THIEF_ID).thief().interaction();
        assertEquals(0, walkedOut.progressTicks());
        assertNull(walkedOut.candidate());
        assertTrue(walkedOut.requiresRelease());
        assertEquals(FieldBlock.RELEASE_REQUIRED, walkedOut.blockedReason());

        tick++;
        engine.step(step(tick, idlePolice, pose(5, 5)));
        FieldInteraction returned = engine.viewFor(THIEF_ID).thief().interaction();
        assertEquals(0, returned.progressTicks());
        assertNotNull(returned.candidate());
        assertEquals(FieldBlock.RELEASE_REQUIRED, returned.blockedReason());

        tick++;
        tick = release(engine, tick, pose(5, 5));
        engine.step(step(tick, idlePolice, pose(5, 5), held()));
        assertEquals(1, engine.viewFor(THIEF_ID).thief().interaction().progressTicks());
    }

    @Test
    public void holdingTwentyNineTicksIsNotEnoughAndRePressStartsFromOne() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(5, 5));
        long tick = hold(engine, 1, pose(5, 5), 29);
        assertEquals(29, engine.viewFor(THIEF_ID).thief().interaction().progressTicks());
        assertNull(engine.viewFor(THIEF_ID).thief().carriedMaterialId());
        assertEquals(30, tick);

        tick = release(engine, tick, pose(5, 5));
        engine.step(step(tick, idlePolice, pose(5, 5), held()));
        assertEquals(1, engine.viewFor(THIEF_ID).thief().interaction().progressTicks());
        assertEquals(30, engine.viewFor(THIEF_ID).thief().interaction().requiredTicks());
    }

    @Test
    public void dropConsumesPulsesKeepsIdentityAndNeedsRelease() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(5, 5));
        long tick = hold(engine, 1, pose(5, 5), 30);

        engine.step(step(tick, idlePolice, pose(3, 6), drop(1)));
        tick++;
        FieldPlayerView dropped = engine.viewFor(THIEF_ID);
        assertNull(dropped.thief().carriedMaterialId());
        assertEquals(3, dropped.thief().groundMaterials().size());
        assertEquals("M1", dropped.thief().groundMaterials().get(0).materialId());
        assertEquals(new PointM(3, 6), dropped.thief().groundMaterials().get(0).position());
        assertTrue(dropped.thief().interaction().requiresRelease());
        assertTrue(dropped.origins().get(0).everPicked());

        engine.step(step(tick, idlePolice, pose(3, 6)));
        tick++;
        assertEquals(0, engine.viewFor(THIEF_ID).thief().interaction().progressTicks());

        tick = release(engine, tick, pose(3, 6));
        engine.step(step(tick, idlePolice, outOfBounds(3, 6), drop(2)));
        tick++;
        assertEquals(3, engine.viewFor(THIEF_ID).thief().groundMaterials().size());

        tick = release(engine, tick, pose(3, 6));
        tick = hold(engine, tick, pose(3, 6), 30);
        assertEquals("M1", engine.viewFor(THIEF_ID).thief().carriedMaterialId());

        engine.step(step(tick, idlePolice, pose(3, 6), drop(1)));
        tick++;
        assertEquals("M1", engine.viewFor(THIEF_ID).thief().carriedMaterialId());
    }

    @Test
    public void newMarkCancelsAnInteractionInProgress() {
        FieldMapDraft draft = withMaterials(sampleDraft(), List.of(
                material("M1", 2000, 7500, -4000, 5000),
                material("M2", -7000, 10000, 5000, 10000),
                material("M3", 6000, 12000, -4000, 12000)));
        FieldMap markingMap = FieldTestFixtures.compile(draft, rules);
        FieldLivePose police = aimPose(-2, 7.5, 0);
        FieldLivePose thief = pose(2, 7.5);
        FieldMatchEngine engine = engine(markingMap, FieldTestFixtures.rulesWithBeam(5), police, thief);

        for (int tick = 1; tick <= 4; tick++) {
            engine.step(tick == 1 ? step(tick, police, thief, held()) : step(tick, police, thief));
        }
        assertEquals(4, engine.viewFor(THIEF_ID).thief().interaction().progressTicks());

        engine.step(step(5, police, thief));
        FieldPlayerView marked = engine.viewFor(THIEF_ID);
        assertEquals(1, marked.marks());
        assertEquals(0, marked.thief().interaction().progressTicks());
        assertTrue(marked.thief().interaction().requiresRelease());
        assertEquals(Protection.INVISIBLE, marked.thief().protection());
        assertEquals(FieldBlock.INVISIBLE, marked.thief().interaction().blockedReason());
    }

    @Test
    public void nearestTargetTiesUseLexicographicId() {
        FieldMapDraft draft = draft(
                rect(-10000, 0, 10000, 15000),
                List.of(),
                List.of(start(Role.POLICE, -6000, 4000), start(Role.THIEF, 0, 5000)),
                List.of(material("M1", 1000, 5000, -4000, 5000),
                        material("M2", -1000, 5000, 4000, 5000),
                        material("M3", 5000, 12000, -4000, 12000)),
                List.of(exit("E1", -8000, 13000), exit("E2", 8000, 13000)));
        FieldMap tieMap = FieldTestFixtures.compile(draft, rules);
        FieldMatchEngine engine = engine(tieMap, rules, idlePolice, pose(0, 5));
        FieldInteraction interaction = engine.viewFor(THIEF_ID).thief().interaction();
        assertNotNull(interaction.candidate());
        assertEquals("M1", interaction.candidate().targetId());
    }

    @Test
    public void timeoutWinsAtTheConfiguredDurationAndRefusesNewInput() {
        FieldRules shortRules = rulesWithDuration(3);
        FieldMatchEngine engine = engine(map, shortRules, idlePolice, pose(6, 4));
        assertNull(engine.step(step(1, idlePolice, pose(6, 4))).result());
        assertNull(engine.step(step(2, idlePolice, pose(6, 4))).result());
        FieldStepResult timeout = engine.step(step(3, idlePolice, pose(6, 4)));
        assertNotNull(timeout.result());
        assertEquals(ResultReason.TIMEOUT, timeout.result().reason);
        assertEquals(Role.POLICE, timeout.result().winner);
        assertEquals(3, timeout.result().finalTick);
        assertEquals(3, timeout.result().elapsedTicks);
        assertEquals(0, timeout.result().marks);
        assertEquals(0, timeout.result().deliveredCount);
        assertEquals(0, engine.viewFor(THIEF_ID).remainingTicks());
        assertEquals(FieldBlock.MATCH_ENDED,
                engine.viewFor(THIEF_ID).thief().interaction().blockedReason());

        FieldStepResult terminal = engine.step(step(4, idlePolice, pose(6, 4)));
        assertEquals(3, terminal.tick());
        assertSame(timeout.result(), terminal.result());
        assertFalse(terminal.marksChanged());
    }

    @Test
    public void timeoutOutranksADepartureOnTheSameTick() {
        FieldRules shortRules = rulesWithDuration(1);
        FieldMatchEngine engine = engine(map, shortRules, idlePolice, pose(6, 4));
        FieldStepResult outcome = engine.step(step(1, idlePolice, pose(6, 4),
                List.of(new Departure(POLICE_ID, DepartureReason.QUIT))));
        assertEquals(ResultReason.TIMEOUT, outcome.result().reason);
        assertEquals(Role.POLICE, outcome.result().winner);
        assertNull(outcome.result().departedPlayerId);
    }

    @Test
    public void singleDepartureGivesTheOpponentTheWinAndDuplicatesUseTheFirstReason() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(6, 4));
        FieldStepResult outcome = engine.step(step(1, idlePolice, pose(6, 4),
                List.of(new Departure(POLICE_ID, DepartureReason.QUIT))));
        assertEquals(Role.THIEF, outcome.result().winner);
        assertEquals(ResultReason.QUIT, outcome.result().reason);
        assertEquals(POLICE_ID, outcome.result().departedPlayerId);

        FieldMatchEngine duplicate = engine(map, rules, idlePolice, pose(6, 4));
        FieldStepResult duplicateOutcome = duplicate.step(step(1, idlePolice, pose(6, 4),
                List.of(new Departure(POLICE_ID, DepartureReason.QUIT),
                        new Departure(POLICE_ID, DepartureReason.BACKGROUND))));
        assertEquals(ResultReason.QUIT, duplicateOutcome.result().reason);
        assertEquals(Role.THIEF, duplicateOutcome.result().winner);
    }

    @Test
    public void bothPlayersLeavingInTheSameStepEndsWithoutAWinner() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(6, 4));
        FieldStepResult bothOutcome = engine.step(step(1, idlePolice, pose(6, 4),
                List.of(new Departure(POLICE_ID, DepartureReason.QUIT),
                        new Departure(THIEF_ID, DepartureReason.DISCONNECT))));
        assertEquals(ResultReason.BOTH_LEFT, bothOutcome.result().reason);
        assertNull(bothOutcome.result().winner);
        assertNull(bothOutcome.result().departedPlayerId);
    }

    @Test
    public void abortProducesServerAbortedAndIsIdempotent() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(6, 4));
        MatchResult result = engine.abort();
        assertEquals(ResultReason.SERVER_ABORTED, result.reason);
        assertEquals(0, result.finalTick);
        assertEquals(0, result.elapsedTicks);
        assertNull(result.winner);
        assertNull(result.departedPlayerId);
        assertSame(result, engine.abort());

        FieldStepResult terminal = engine.step(step(1, idlePolice, pose(6, 4)));
        assertEquals(0, terminal.tick());
        assertSame(result, terminal.result());
        assertEquals(FieldBlock.MATCH_ENDED,
                engine.viewFor(THIEF_ID).thief().interaction().blockedReason());
    }

    @Test
    public void stepRejectsOutOfOrderTicks() {
        FieldMatchEngine engine = engine(map, rules, idlePolice, pose(6, 4));
        assertThrows(IllegalArgumentException.class,
                () -> engine.step(step(2, idlePolice, pose(6, 4))));
        assertThrows(IllegalArgumentException.class,
                () -> engine.step(step(0, idlePolice, pose(6, 4))));
    }

    @Test
    public void viewsKeepRolePrivacyAndTerminalShapeThroughAScriptedMatch() {
        FieldLivePose police = aimPose(-2, 7.5, 0);
        FieldLivePose thief = pose(2, 7.5);
        FieldMatchEngine engine = engine(map, rules, police, thief);
        for (int tick = 1; tick <= 130; tick++) {
            engine.step(step(tick, police, thief));
            FieldPlayerView policeView = engine.viewFor(POLICE_ID);
            FieldPlayerView thiefView = engine.viewFor(THIEF_ID);
            assertNull(policeView.thief());
            assertNull(policeView.policeBlip());
            assertNotNull(policeView.beam());
            assertNull(thiefView.beam());
            assertNull(thiefView.self().aimRad());
            assertNotNull(thiefView.thief());
            assertEquals(tick, policeView.tick());
            assertEquals(rules.durationTicks() - tick, policeView.remainingTicks());
            assertTrue(thiefView.thief().interaction().progressTicks()
                    <= thiefView.thief().interaction().requiredTicks());
            assertTrue(thiefView.thief().protectionRemainingTicks() >= 0);
        }
        assertEquals(1, engine.viewFor(POLICE_ID).marks());
    }

    private long hold(FieldMatchEngine engine, long firstTick, FieldLivePose thief, int ticks) {
        long tick = firstTick;
        for (int i = 0; i < ticks; i++) {
            engine.step(i == 0 ? step(tick, idlePolice, thief, held()) : step(tick, idlePolice, thief));
            tick++;
        }
        return tick;
    }

    private long release(FieldMatchEngine engine, long tick, FieldLivePose thief) {
        engine.step(step(tick, idlePolice, thief, released()));
        return tick + 1;
    }

    private static FieldLivePose poseFor(PoseStatus status) {
        switch (status) {
            case STALE:
                return FieldTestFixtures.stale();
            case NO_POSE:
                return noPose();
            case TRACKING_LOST:
                return lost();
            case IN_WALL:
                return inWall(2, 4);
            default:
                return pose(2, 4);
        }
    }
}
