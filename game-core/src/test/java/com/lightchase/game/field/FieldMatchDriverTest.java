package com.lightchase.game.field;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.OriginStatus;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.ThiefPrivate;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.game.FieldMatchDriver;
import java.util.List;
import org.junit.Test;

import static com.lightchase.game.field.FieldTestFixtures.POLICE_ID;
import static com.lightchase.game.field.FieldTestFixtures.THIEF_ID;
import static com.lightchase.game.field.FieldTestFixtures.aimPose;
import static com.lightchase.game.field.FieldTestFixtures.draft;
import static com.lightchase.game.field.FieldTestFixtures.drop;
import static com.lightchase.game.field.FieldTestFixtures.exit;
import static com.lightchase.game.field.FieldTestFixtures.held;
import static com.lightchase.game.field.FieldTestFixtures.init;
import static com.lightchase.game.field.FieldTestFixtures.material;
import static com.lightchase.game.field.FieldTestFixtures.outOfBounds;
import static com.lightchase.game.field.FieldTestFixtures.pose;
import static com.lightchase.game.field.FieldTestFixtures.rect;
import static com.lightchase.game.field.FieldTestFixtures.rulesWithDuration;
import static com.lightchase.game.field.FieldTestFixtures.sampleDraft;
import static com.lightchase.game.field.FieldTestFixtures.sampleMap;
import static com.lightchase.game.field.FieldTestFixtures.sampleRules;
import static com.lightchase.game.field.FieldTestFixtures.start;
import static com.lightchase.game.field.FieldTestFixtures.stale;
import static com.lightchase.game.field.FieldTestFixtures.step;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * The v3 field driver ported onto the shared classic match state: a field map compiled through
 * {@link FieldMatchBridge} is stepped with {@link FieldLivePose}/{@link FieldIntent} and the
 * shared state owns marking, protection, materials and outcomes. No legacy
 * {@code FieldMatchState} is involved.
 */
public class FieldMatchDriverTest {

    private static final FieldRules RULES = rulesWithDuration(3000);

    private static FieldMap openMap() {
        FieldMapDraft draft = draft(
                rect(-10000, 0, 10000, 15000),
                List.of(),
                List.of(start(Role.POLICE, -6000, 4000), start(Role.THIEF, 6000, 4000)),
                List.of(material("M1", 5000, 5000, -4000, 5000),
                        material("M2", -7000, 10000, 5000, 10000),
                        material("M3", 6000, 12000, -4000, 12000)),
                List.of(exit("E1", -8000, 13000), exit("E2", 8000, 13000)));
        return FieldTestFixtures.compile(draft, RULES);
    }

    private static FieldMap wallMap() {
        return FieldTestFixtures.compile(sampleDraft(), RULES);
    }

    @Test
    public void poseSequenceMarksAndProtectsThroughTheSharedState() {
        FieldMatchDriver driver = new FieldMatchDriver(openMap(), RULES, init());
        FieldLivePose police = aimPose(-6, 4, 0.0);
        FieldLivePose thief = pose(6, 4);

        for (long tick = 1; tick <= 45; tick++) {
            driver.step(step(tick, police, thief));
        }
        PlayerView policeView = driver.viewFor(POLICE_ID);
        assertEquals("forty-five eligible beam ticks produce the first mark", 1, policeView.marks);
        assertNull("a fresh mark hides the thief from the police view", policeView.opponent);
        ThiefPrivate thiefView = driver.viewFor(THIEF_ID).thief;
        assertEquals(Protection.INVISIBLE, thiefView.protection);
        assertEquals(45, thiefView.protectionRemainingTicks);

        for (long tick = 46; tick <= 90; tick++) {
            driver.step(step(tick, police, thief));
        }
        assertEquals(Protection.IMMUNE, driver.viewFor(THIEF_ID).thief.protection);
        assertEquals(30, driver.viewFor(THIEF_ID).thief.protectionRemainingTicks);

        for (long tick = 91; tick <= 120; tick++) {
            driver.step(step(tick, police, thief));
        }
        assertEquals(Protection.NORMAL, driver.viewFor(THIEF_ID).thief.protection);
        assertEquals(0, driver.viewFor(THIEF_ID).thief.protectionRemainingTicks);
        assertEquals(1, driver.viewFor(POLICE_ID).marks);
        assertNull(driver.result());
    }

    @Test
    public void wallsBlockTheBeamForTheSharedState() {
        FieldMatchDriver driver = new FieldMatchDriver(wallMap(), RULES, init());
        FieldLivePose police = aimPose(-2, 4, 0.0);
        FieldLivePose thief = pose(2, 4);

        for (long tick = 1; tick <= 45; tick++) {
            driver.step(step(tick, police, thief));
        }
        assertEquals(0, driver.viewFor(POLICE_ID).marks);
        assertNull("the solid wall hides the thief", driver.viewFor(POLICE_ID).opponent);
        assertEquals(Protection.NORMAL, driver.viewFor(THIEF_ID).thief.protection);
    }

    @Test
    public void doorGapLetsTheBeamThrough() {
        FieldMatchDriver driver = new FieldMatchDriver(wallMap(), RULES, init());
        FieldLivePose police = aimPose(-2, 7.5, 0.0);
        FieldLivePose thief = pose(2, 7.5);

        for (long tick = 1; tick <= 45; tick++) {
            driver.step(step(tick, police, thief));
        }
        assertEquals(1, driver.viewFor(POLICE_ID).marks);
    }

    @Test
    public void unavailablePoseKeepsLastKnownPositionAndCannotMark() {
        FieldMatchDriver driver = new FieldMatchDriver(openMap(), RULES, init());
        driver.step(step(1, aimPose(-6, 4, 0.0), pose(6, 4)));
        assertEquals(-6.0, driver.viewFor(POLICE_ID).self.x, 0.0);

        driver.step(step(2, stale(), pose(6, 4)));
        assertEquals("a pose without a position keeps the last known one",
                -6.0, driver.viewFor(POLICE_ID).self.x, 0.0);

        // A classified pose still carries the last known position for display in the legacy
        // field view; it must not be able to acquire a mark either.
        driver.step(step(3, outOfBounds(100, 100), pose(6, 4)));
        assertEquals(100.0, driver.viewFor(POLICE_ID).self.x, 0.0);

        for (long tick = 4; tick <= 60; tick++) {
            driver.step(step(tick, stale(), pose(6, 4)));
        }
        assertEquals(0, driver.viewFor(POLICE_ID).marks);
        assertEquals(100.0, driver.viewFor(POLICE_ID).self.x, 0.0);
        assertNull(driver.result());
    }

    @Test
    public void thiefIntentsDriveTheSharedInteractionMachine() {
        FieldMatchDriver driver = new FieldMatchDriver(openMap(), RULES, init());
        // Police aims away so the beam cannot interfere with the pickup sequence.
        FieldLivePose police = aimPose(-6, 4, Math.PI);
        FieldLivePose thief = pose(5, 5);

        for (long tick = 1; tick <= 30; tick++) {
            driver.step(new FieldStepInput(tick, police, thief, List.of(held()), List.of()));
        }
        ThiefPrivate thiefView = driver.viewFor(THIEF_ID).thief;
        assertEquals("M1", thiefView.carriedMaterialId);
        boolean m1EverPicked = false;
        for (OriginStatus origin : driver.viewFor(THIEF_ID).originStatus) {
            if ("M1".equals(origin.materialId)) {
                m1EverPicked = origin.everPicked;
            }
        }
        assertTrue(m1EverPicked);
        assertEquals(0, driver.viewFor(POLICE_ID).marks);
    }

    @Test
    public void emptyHandDropPulseDoesNotInterruptAHold() {
        FieldMatchDriver driver = new FieldMatchDriver(openMap(), RULES, init());
        FieldLivePose police = aimPose(-6, 4, Math.PI);
        FieldLivePose thief = pose(5, 5);
        for (long tick = 1; tick <= 30; tick++) {
            // A drop pulse at tick 5 arrives while the thief is still empty-handed.
            driver.step(new FieldStepInput(
                    tick, police, thief,
                    List.of(tick == 5 ? drop(9L) : held()),
                    List.of()));
        }
        assertEquals("M1", driver.viewFor(THIEF_ID).thief.carriedMaterialId);
    }

    @Test
    public void lowLevelPoseStepKeepsTheV3PrototypeApi() {
        FieldMatchDriver driver = new FieldMatchDriver(openMap(), RULES, init());
        for (long tick = 1; tick <= 45; tick++) {
            driver.step(tick,
                    FieldMatchDriver.Pose.valid(-6, 4, 0.0),
                    FieldMatchDriver.Pose.valid(6, 4, 0.0),
                    false, false, false, null, List.of());
        }
        assertEquals(1, driver.viewFor(POLICE_ID).marks);
    }

    @Test
    public void departureEndsTheSharedMatch() {
        FieldMatchDriver driver = new FieldMatchDriver(openMap(), RULES, init());
        driver.step(new FieldStepInput(
                1,
                aimPose(-6, 4, Math.PI),
                pose(6, 4),
                List.of(),
                List.of(new Departure(POLICE_ID, DepartureReason.QUIT))));

        MatchResult result = driver.result();
        assertNotNull(result);
        assertEquals(Role.THIEF, result.winner);
        assertEquals(ResultReason.QUIT, result.reason);
        assertEquals(POLICE_ID, result.departedPlayerId);

        // Once ended, the driver returns the terminal view without advancing the tick.
        PlayerView terminal = driver.step(step(99, aimPose(-6, 4, Math.PI), pose(6, 4)));
        assertEquals(1, terminal.tick);
        assertEquals(ResultReason.QUIT, driver.result().reason);
    }

    @Test
    public void nonConsecutiveTickIsRejected() {
        FieldMatchDriver driver = new FieldMatchDriver(openMap(), RULES, init());
        driver.step(step(1, aimPose(-6, 4, 0.0), pose(6, 4)));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> driver.step(step(3, aimPose(-6, 4, 0.0), pose(6, 4))));
        assertTrue(error.getMessage().contains("expected 2"));
    }

    @Test
    public void defaultFieldRulesExceedTheSharedDurationCap() {
        // Known Phase 2A integration constraint: the bundled field rules use 7200 ticks while
        // the shared classic validation caps durationTicks at 5400. The bridge maps the value
        // faithfully; the shared MatchState rejects it until Phase 2B decides the final cap.
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new FieldMatchDriver(sampleMap(), sampleRules(), init()));
        assertTrue(error.getMessage().contains("durationTicks"));
        assertFalse(error.getMessage().isEmpty());
    }
}
