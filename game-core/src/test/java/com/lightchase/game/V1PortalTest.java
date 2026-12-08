package com.lightchase.game;

import com.lightchase.contracts.CardInstance;
import com.lightchase.contracts.CardSpawn;
import com.lightchase.contracts.InteractionBlock;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.ItemSpawn;
import com.lightchase.contracts.ItemType;
import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.MapPoint;
import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.MaterialPoint;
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
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A10/A11: card, unlock, release-before-enter and public transit. */
public class V1PortalTest {
    private static final PortalDefinition P1 = new PortalDefinition("P1",
            new Position(5.6, 5.5), new Position(8.5, 5.5));
    private static final PortalDefinition P2 = new PortalDefinition("P2",
            new Position(2.5, 2.5), new Position(2.5, 7.5));

    private static MatchEngine engine(List<CardSpawn> cards, List<PortalDefinition> portals,
                                      List<MaterialPoint> materials,
                                      List<MapPoint> deliveries, List<MapPoint> exits) {
        Map<Role, SpawnPose> spawns = new LinkedHashMap<>();
        spawns.put(Role.POLICE, new SpawnPose(1.5, 1.5, 0));
        spawns.put(Role.THIEF, new SpawnPose(5.5, 5.5, Math.PI));
        MapDefinition map = new MapDefinition("portal-test", 2, 12, 10,
                Collections.emptyList(), spawns, materials, deliveries, exits,
                Collections.emptyList(), cards, portals);
        return new V1EngineFactory().create(map, TestMaps.extensionRules(), TestMaps.init());
    }

    private static MatchEngine portalEngine() {
        return engine(Arrays.asList(
                        new CardSpawn("C1", "P1", 5.4, 5.5),
                        new CardSpawn("C2", "P2", 2.4, 2.5)),
                Arrays.asList(P1, P2), Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList());
    }

    private static StepInput press(long tick) {
        return new StepInput(tick, Collections.singletonList(
                new PlayerCommand("t", tick, 0, 0, null, true, null)),
                Collections.emptyList());
    }

    private static StepInput release(long tick) {
        return new StepInput(tick, Collections.singletonList(
                new PlayerCommand("t", tick, 0, 0, null, false, null)),
                Collections.emptyList());
    }

    private static PlayerView thief(MatchEngine engine) {
        return engine.viewFor("t");
    }

    @Test
    public void cardThenUnlockThenReleaseThenEnter() {
        MatchEngine engine = portalEngine();
        assertEquals(InteractionType.PICKUP_CARD, thief(engine).interaction.candidate.type);

        engine.step(press(1));
        engine.step(press(2)); // card pickup complete
        assertEquals("C1", thief(engine).thief.card.cardId);
        assertTrue(thief(engine).interaction.requiresRelease);
        engine.step(release(3));

        engine.step(press(4));
        engine.step(press(5)); // unlock complete
        assertTrue(thief(engine).interaction.requiresRelease);
        assertTrue(engine.viewFor("t").portals.stream()
                .anyMatch(p -> p.portalId.equals("P1") && p.unlocked));
        assertNull(thief(engine).thief.card);
        engine.step(release(6));

        engine.step(press(7));
        StepResult started = engine.step(press(8)); // enter complete at tick 8
        assertEquals(1, started.events.size());
        assertEquals("P1", started.events.get(0).portalId);
        assertEquals(1, thief(engine).transits.size());
        assertEquals(com.lightchase.contracts.Motion.TRANSIT, thief(engine).self.motion);
        assertNull(engine.viewFor("p").opponent);

        engine.step(new StepInput(9, Collections.emptyList(), Collections.emptyList()));
        engine.step(new StepInput(10, Collections.emptyList(), Collections.emptyList()));
        engine.step(new StepInput(11, Collections.emptyList(), Collections.emptyList()));
        engine.step(new StepInput(12, Collections.emptyList(), Collections.emptyList()));
        PlayerView landed = thief(engine);
        assertTrue(landed.transits.isEmpty());
        assertEquals(com.lightchase.contracts.Motion.GROUND, landed.self.motion);
        assertEquals(8.5, landed.self.x, 1e-9);
        assertEquals(5.5, landed.self.y, 1e-9);
        assertTrue(landed.interaction.requiresRelease);
    }

    @Test
    public void fullInventoryStillAllowsCardPickup() {
        MatchEngine engine = portalEngine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().thief.inventory[0] = new com.lightchase.contracts.ItemInstance(
                "I1", ItemType.SPEED_BOOST);
        impl.state().thief.inventory[1] = new com.lightchase.contracts.ItemInstance(
                "I2", ItemType.SPEED_BOOST);

        engine.step(press(1));
        engine.step(press(2));
        assertEquals("C1", thief(engine).thief.card.cardId);
        assertEquals(2, thief(engine).inventory.stream().filter(java.util.Objects::nonNull).count());
    }

    @Test
    public void wrongCardIsNotConsumed() {
        MatchEngine engine = portalEngine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().thief.card = new CardInstance("C2", "P2");
        impl.state().groundCards.remove("C1");
        engine.step(new StepInput(1, Collections.emptyList(), Collections.emptyList()));
        engine.step(press(2));
        engine.step(press(3));
        assertEquals("C2", thief(engine).thief.card.cardId);
        assertFalse(thief(engine).portals.stream()
                .anyMatch(p -> p.portalId.equals("P1") && p.unlocked));
        assertEquals(InteractionBlock.WRONG_CARD, thief(engine).interaction.blockedReason);
    }

    @Test
    public void cardSlotFullRejectsSecondCard() {
        MatchEngine engine = portalEngine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().thief.card = new CardInstance("C9", "P2");
        engine.step(new StepInput(1, Collections.emptyList(), Collections.emptyList()));
        assertEquals(InteractionBlock.CARD_SLOT_FULL, thief(engine).interaction.blockedReason);
        assertNull(thief(engine).interaction.candidate);
    }

    @Test
    public void policeCannotUsePortalOrPickCard() {
        MatchEngine engine = portalEngine();
        PlayerView police = engine.viewFor("p");
        assertEquals(InteractionBlock.NO_TARGET, police.interaction.blockedReason);
        assertNull(police.interaction.candidate);
    }

    @Test
    public void taskCandidateWinsOverCloserItem() {
        MapDefinition map = new MapDefinition("priority", 2, 12, 10,
                Collections.emptyList(), spawns(), Arrays.asList(
                new MaterialPoint("M1", 5.7, 5.5, "D1")), Arrays.asList(
                new MapPoint("D1", 5.5, 6.0)), Collections.emptyList(),
                Arrays.asList(new ItemSpawn("I1", ItemType.SPEED_BOOST,
                        Role.THIEF, 5.4, 5.5)), Collections.emptyList(),
                Collections.emptyList());
        MatchEngine engine = new V1EngineFactory().create(map, TestMaps.extensionRules(),
                TestMaps.init());
        PlayerView view = engine.viewFor("t");
        assertEquals(InteractionType.PICKUP, view.interaction.candidate.type);
        assertEquals("M1", view.interaction.candidate.targetId);
    }

    private static Map<Role, SpawnPose> spawns() {
        Map<Role, SpawnPose> spawns = new LinkedHashMap<>();
        spawns.put(Role.POLICE, new SpawnPose(1.5, 1.5, 0));
        spawns.put(Role.THIEF, new SpawnPose(5.5, 5.5, Math.PI));
        return spawns;
    }
}
