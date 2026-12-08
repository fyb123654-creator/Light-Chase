package com.lightchase.game;

import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.PlayerCommand;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.StepInput;
import com.lightchase.contracts.WallCell;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

/** A7: movement and flashlight direction are independent. */
public class V1AimTest {
    private static MatchEngine engine() {
        return new V1EngineFactory().create(
                TestMaps.open(10, 10, 5.5, 5.5, 7.5, 5.5),
                TestMaps.rules(5400), TestMaps.init());
    }

    private static StepInput police(long tick, double moveX, double moveY, Double aimRad) {
        return new StepInput(tick,
                Collections.singletonList(
                        new PlayerCommand("p", tick, moveX, moveY, aimRad, false, null)),
                Collections.emptyList());
    }

    private static StepInput thiefAim(long tick) {
        return new StepInput(tick,
                Collections.singletonList(
                        new PlayerCommand("t", tick, 0, 0, 1.0, false, null)),
                Collections.emptyList());
    }

    @Test
    public void policeMovesRightWhileAimingLeftAndKeepsAngle() {
        MatchEngine engine = engine();
        PlayerView initial = engine.viewFor("p");
        assertEquals(0.0, initial.self.aimRad, 1e-9);
        assertNotNull(initial.self.beam);

        engine.step(police(1, 1, 0, Math.PI));
        PlayerView turned = engine.viewFor("p");
        assertEquals(Math.PI, turned.self.aimRad, 1e-9);
        assertEquals(0.0, turned.self.headingRad, 1e-9);
        assertNull("aiming away must hide the thief", turned.opponent);

        engine.step(new StepInput(2, Collections.emptyList(), Collections.emptyList()));
        PlayerView held = engine.viewFor("p");
        assertEquals(Math.PI, held.self.aimRad, 1e-9);
        assertEquals(0.0, held.self.headingRad, 1e-9);
        assertNull(held.opponent);

        engine.step(police(3, 0, 1, null));
        PlayerView moved = engine.viewFor("p");
        assertEquals("null aim preserves the last aim", Math.PI, moved.self.aimRad, 1e-9);
        assertEquals(Math.PI / 2.0, moved.self.headingRad, 1e-9);
    }

    @Test
    public void initialAimComesFromSpawnHeading() {
        MatchEngine engine = new V1EngineFactory().create(
                TestMaps.open(10, 10, 5.5, 5.5, 7.5, 5.5),
                TestMaps.rules(5400), TestMaps.init());
        PlayerView view = engine.viewFor("p");
        assertEquals(0.0, view.self.aimRad, 1e-9);
        assertEquals(0.0, view.self.headingRad, 1e-9);
        assertEquals(Role.POLICE, view.role);
        assertNull(engine.viewFor("t").self.aimRad);
    }

    @Test
    public void wallStillBlocksTheAimedBeam() {
        MatchEngine engine = new V1EngineFactory().create(
                TestMaps.withWalls(10, 10, 5.5, 5.5, 7.5, 5.5,
                        Arrays.asList(new WallCell(6, 5))),
                TestMaps.rules(5400), TestMaps.init());
        engine.step(police(1, 0, 0, 0.0));
        assertNull(engine.viewFor("p").opponent);
        assertNotNull(engine.viewFor("t").opponent);
    }

    @Test
    public void thiefCannotSendAim() {
        MatchEngine engine = engine();
        assertThrows(IllegalArgumentException.class, () -> engine.step(thiefAim(1)));
    }

    @Test
    public void outOfRangeAimIsRejectedByTheCommand() {
        assertThrows(IllegalArgumentException.class,
                () -> new PlayerCommand("p", 1, 0, 0, 2 * Math.PI, false, null));
    }

    @Test
    public void policeBeamViewUsesConfiguredRangeAndAngle() {
        MatchEngine engine = engine();
        PlayerView view = engine.viewFor("p");
        assertNotNull(view.self.beam);
        assertEquals(4.0, view.self.beam.range, 1e-9);
        assertEquals(Math.toRadians(30), view.self.beam.halfAngleRad, 1e-9);
    }
}
