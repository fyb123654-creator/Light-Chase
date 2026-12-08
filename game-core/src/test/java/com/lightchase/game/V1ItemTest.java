package com.lightchase.game;

import com.lightchase.contracts.ItemInstance;
import com.lightchase.contracts.ItemSpawn;
import com.lightchase.contracts.ItemType;
import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.PlayerAction;
import com.lightchase.contracts.PlayerCommand;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.StepInput;
import com.lightchase.contracts.StepResult;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A8: two-slot pickup and discrete item use. */
public class V1ItemTest {
    private static MatchEngine engine(List<ItemSpawn> items) {
        return new V1EngineFactory().create(
                TestMaps.extensionMap(12, 10, 1.5, 1.5, 5.5, 5.5,
                        items, Collections.emptyList(), Collections.emptyList()),
                TestMaps.extensionRules(), TestMaps.init());
    }

    private static StepInput press(long tick, String player) {
        return new StepInput(tick, Collections.singletonList(
                new PlayerCommand(player, tick, 0, 0, player.equals("p") ? 0.0 : null, true, null)),
                Collections.emptyList());
    }

    private static StepInput release(long tick, String player) {
        return new StepInput(tick, Collections.singletonList(
                new PlayerCommand(player, tick, 0, 0, player.equals("p") ? 0.0 : null, false, null)),
                Collections.emptyList());
    }

    private static StepInput move(long tick, String player, double x, double y) {
        return new StepInput(tick, Collections.singletonList(
                new PlayerCommand(player, tick, x, y, player.equals("p") ? 0.0 : null, false, null)),
                Collections.emptyList());
    }

    private static StepInput action(long tick, String player, long actionId, int slot, String itemId) {
        return new StepInput(tick, Collections.emptyList(),
                Collections.singletonList(new PlayerAction(player, actionId, slot, itemId)),
                Collections.emptyList());
    }

    private static void pickup(MatchEngine engine, long tick, String player) {
        engine.step(press(tick, player));
        engine.step(press(tick + 1, player));
        engine.step(release(tick + 2, player));
    }

    @Test
    public void policePicksOwnItemIntoLowestSlot() {
        MatchEngine engine = engine(Collections.singletonList(
                new ItemSpawn("P1", ItemType.LIGHT_BOOST, Role.POLICE, 1.6, 1.5)));
        pickup(engine, 1, "p");
        PlayerView view = engine.viewFor("p");
        assertNotNull(view.inventory.get(0));
        assertEquals("P1", view.inventory.get(0).itemId);
        assertNull(view.inventory.get(1));
        assertTrue(view.groundItems.isEmpty());
    }

    @Test
    public void fullInventoryLeavesThirdItemOnGround() {
        MatchEngine engine = engine(Arrays.asList(
                new ItemSpawn("P1", ItemType.SPEED_BOOST, Role.POLICE, 1.6, 1.5),
                new ItemSpawn("P2", ItemType.SPEED_BOOST, Role.POLICE, 1.4, 1.5),
                new ItemSpawn("P3", ItemType.SPEED_BOOST, Role.POLICE, 1.5, 1.6)));
        pickup(engine, 1, "p");
        pickup(engine, 4, "p");
        PlayerView view = engine.viewFor("p");
        assertNotNull(view.inventory.get(0));
        assertNotNull(view.inventory.get(1));
        assertEquals("P3", view.groundItems.get(0).itemId);
        pickup(engine, 7, "p");
        assertEquals(1, engine.viewFor("p").groundItems.size());
    }

    @Test
    public void duplicateActionReturnsCachedResultAndConsumesOnce() {
        MatchEngine engine = engine(Collections.emptyList());
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().police.inventory[0] = new ItemInstance("S1", ItemType.SPEED_BOOST);
        PlayerAction action = new PlayerAction("p", 1, 0, "S1");
        StepInput input = new StepInput(1, Collections.emptyList(),
                Arrays.asList(action, action), Collections.emptyList());
        StepResult result = engine.step(input);

        assertEquals(2, result.actionResults.size());
        assertTrue(result.actionResults.get(0).result.success);
        assertTrue(result.actionResults.get(1).result.success);
        assertNull(engine.viewFor("p").inventory.get(0));
        assertEquals(1, engine.viewFor("p").effects.size());
    }

    @Test
    public void wrongInstanceDoesNotConsume() {
        MatchEngine engine = engine(Collections.emptyList());
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().police.inventory[0] = new ItemInstance("S1", ItemType.SPEED_BOOST);
        StepResult result = engine.step(action(1, "p", 1, 0, "S2"));

        assertEquals(1, result.actionResults.size());
        assertEquals("ITEM_INSTANCE_MISMATCH", result.actionResults.get(0).result.code);
        assertEquals("S1", engine.viewFor("p").inventory.get(0).itemId);
    }

    @Test
    public void sameTypeActiveEffectIsRejectedWithoutConsumingSecondSlot() {
        MatchEngine engine = engine(Collections.emptyList());
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().police.inventory[0] = new ItemInstance("S1", ItemType.SPEED_BOOST);
        impl.state().police.inventory[1] = new ItemInstance("S2", ItemType.SPEED_BOOST);

        engine.step(action(1, "p", 1, 0, "S1"));
        StepResult result = engine.step(action(2, "p", 2, 1, "S2"));

        assertEquals("EFFECT_ACTIVE", result.actionResults.get(0).result.code);
        assertEquals("S2", engine.viewFor("p").inventory.get(1).itemId);
    }

    @Test
    public void lightBoostExtendsReportedBeamAndExpires() {
        MatchEngine engine = new V1EngineFactory().create(
                TestMaps.extensionMap(12, 10, 1.5, 1.5, 6.5, 1.5,
                        Collections.emptyList(), Collections.emptyList(), Collections.emptyList()),
                TestMaps.extensionRules(), TestMaps.init());
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().police.inventory[0] = new ItemInstance("L1", ItemType.LIGHT_BOOST);

        assertNull(engine.viewFor("p").opponent);
        engine.step(action(1, "p", 1, 0, "L1"));
        PlayerView boosted = engine.viewFor("p");
        assertNotNull(boosted.opponent);
        assertEquals(6.0, boosted.self.beam.range, 1e-9);
        assertEquals(1, boosted.effects.size());

        for (long tick = 2; tick <= 11; tick++) engine.step(TestScripts.empty(tick));
        assertEquals(4.0, engine.viewFor("p").self.beam.range, 1e-9);
    }

    @Test
    public void speedBoostChangesMovementDistance() {
        MatchEngine base = engine(Collections.emptyList());
        base.step(move(1, "p", 1, 0));

        MatchEngine boosted = engine(Collections.emptyList());
        V1MatchEngine impl = (V1MatchEngine) boosted;
        impl.state().police.inventory[0] = new ItemInstance("SP", ItemType.SPEED_BOOST);
        boosted.step(action(1, "p", 1, 0, "SP"));
        boosted.step(move(2, "p", 1, 0));

        double baseX = base.viewFor("p").self.x;
        double boostedX = boosted.viewFor("p").self.x;
        assertEquals(1.6, baseX, 1e-9);
        assertTrue(boostedX > baseX + 0.04);
    }
}
