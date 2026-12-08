package com.lightchase.game;

import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.ItemInstance;
import com.lightchase.contracts.ItemType;
import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.MapPoint;
import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.MaterialPoint;
import com.lightchase.contracts.Motion;
import com.lightchase.contracts.PlayerAction;
import com.lightchase.contracts.PlayerCommand;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.PortalDefinition;
import com.lightchase.contracts.Position;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.SpawnPose;
import com.lightchase.contracts.StepInput;
import com.lightchase.contracts.StepResult;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A11: transit hides the thief, carries tasks and rejects actions. */
public class V1TransitTest {
    private static final PortalDefinition P1 = new PortalDefinition("P1",
            new Position(5.6, 5.5), new Position(8.5, 5.5));

    private static MatchEngine engine() {
        Map<Role, SpawnPose> spawns = new LinkedHashMap<>();
        spawns.put(Role.POLICE, new SpawnPose(1.5, 1.5, 0));
        spawns.put(Role.THIEF, new SpawnPose(5.5, 5.5, Math.PI));
        MapDefinition map = new MapDefinition("transit", 2, 12, 10,
                Collections.emptyList(), spawns,
                Collections.singletonList(new MaterialPoint("M1", 5.4, 5.5, "D1")),
                Collections.singletonList(new MapPoint("D1", 10.5, 9.5)),
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
                Collections.singletonList(P1));
        MatchEngine engine = new V1EngineFactory().create(map, TestMaps.extensionRules(),
                TestMaps.init());
        V1MatchEngine impl = (V1MatchEngine) engine;
        MaterialState material = impl.state().materials.get("M1");
        material.status = MaterialState.Status.CARRIED;
        material.everPicked = true;
        impl.state().carrying = material;
        impl.state().portals.get("P1").unlocked = true;
        engine.step(empty(1));
        return engine;
    }

    private static StepInput press(long tick, boolean held) {
        return new StepInput(tick, Collections.singletonList(
                new PlayerCommand("t", tick, 0, 0, null, held, null)),
                Collections.emptyList());
    }

    private static StepInput empty(long tick) {
        return new StepInput(tick, Collections.emptyList(), Collections.emptyList());
    }

    @Test
    public void carryingTaskEntersAndStaysHiddenUntilLanding() {
        MatchEngine engine = engine();
        assertEquals(InteractionType.ENTER_PORTAL,
                engine.viewFor("t").interaction.candidate.type);

        engine.step(press(2, true));
        engine.step(press(3, true)); // start transit at tick 3
        PlayerView moving = engine.viewFor("t");
        assertEquals(Motion.TRANSIT, moving.self.motion);
        assertEquals(1, moving.transits.size());
        assertEquals("M1", moving.thief.carriedMaterialId);
        assertNull(engine.viewFor("p").opponent);

        engine.step(empty(4));
        PlayerView middle = engine.viewFor("t");
        assertTrue(middle.self.x > 5.6 && middle.self.x < 8.5);
        assertEquals(1, middle.transits.size());

        engine.step(empty(5));
        engine.step(empty(6));
        engine.step(empty(7));
        PlayerView landed = engine.viewFor("t");
        assertEquals(Motion.GROUND, landed.self.motion);
        assertTrue(landed.transits.isEmpty());
        assertEquals(8.5, landed.self.x, 1e-9);
        assertEquals("M1", landed.thief.carriedMaterialId);
        assertTrue(landed.interaction.requiresRelease);
    }

    @Test
    public void itemUseIsRejectedDuringTransit() {
        MatchEngine engine = engine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().thief.inventory[0] = new ItemInstance("S1", ItemType.SHIELD);
        engine.step(press(2, true));
        engine.step(press(3, true));

        StepInput use = new StepInput(4, Collections.emptyList(),
                Collections.singletonList(new PlayerAction("t", 1, 0, "S1")),
                Collections.emptyList());
        StepResult result = engine.step(use);
        assertEquals("IN_TRANSIT", result.actionResults.get(0).result.code);
        assertNotNull(engine.viewFor("t").inventory.get(0));
    }

    @Test
    public void transitCannotMoveTheActor() {
        MatchEngine engine = engine();
        engine.step(press(2, true));
        engine.step(press(3, true));
        PlayerView before = engine.viewFor("t");

        StepInput move = new StepInput(4, Collections.singletonList(
                new PlayerCommand("t", 4, 1, 0, null, false, null)),
                Collections.emptyList());
        engine.step(move);
        PlayerView after = engine.viewFor("t");
        assertEquals(before.self.x + (8.5 - 5.6) / 4.0, after.self.x, 1e-9);
        assertEquals(before.self.y, after.self.y, 1e-9);
        assertEquals(1, after.transits.size());
    }

    @Test
    public void endingDuringTransitClearsOrbAndEvents() {
        MatchEngine engine = engine();
        engine.step(press(2, true));
        StepResult started = engine.step(press(3, true));
        assertEquals(1, started.events.size());

        StepResult ended = engine.step(new StepInput(4,
                Collections.emptyList(), Collections.emptyList(),
                Collections.singletonList(new com.lightchase.contracts.Departure(
                        "t", com.lightchase.contracts.DepartureReason.QUIT))));
        assertTrue(ended.ended);
        assertTrue(ended.events.isEmpty());
        assertTrue(engine.viewFor("t").transits.isEmpty());
        assertFalse(engine.viewFor("t").interaction.candidate != null);
    }
}
