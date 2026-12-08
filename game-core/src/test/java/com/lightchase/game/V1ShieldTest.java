package com.lightchase.game;

import com.lightchase.contracts.InteractionTarget;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.ItemInstance;
import com.lightchase.contracts.ItemType;
import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.PlayerAction;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.StepInput;
import com.lightchase.contracts.StepResult;
import com.lightchase.contracts.ThiefPrivate;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A9: shield merges with existing invisibility but never extends mark immunity. */
public class V1ShieldTest {
    private static MatchEngine engine() {
        return new V1EngineFactory().create(
                TestMaps.extensionMap(12, 10, 1.5, 1.5, 5.5, 5.5,
                        Collections.emptyList(), Collections.emptyList(), Collections.emptyList()),
                TestMaps.extensionRules(), TestMaps.init());
    }

    private static StepInput action(long tick, long actionId, String itemId) {
        return new StepInput(tick, Collections.emptyList(),
                Collections.singletonList(new PlayerAction("t", actionId, 0, itemId)),
                Collections.emptyList());
    }

    private static ThiefPrivate thief(MatchEngine engine) {
        return engine.viewFor("t").thief;
    }

    @Test
    public void shieldClearsProgressAndSetsInvisibilityWithoutChangingMarks() {
        MatchEngine engine = engine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().marks = 2;
        impl.state().beamProgress = 9;
        impl.state().thief.inventory[0] = new ItemInstance("S1", ItemType.SHIELD);

        StepResult result = engine.step(action(1, 1, "S1"));
        assertTrue(result.actionResults.get(0).result.success);
        assertEquals(0, impl.state().beamProgress);
        assertEquals(2, impl.state().marks);
        assertEquals(Protection.INVISIBLE, thief(engine).protection);
        assertEquals(6, thief(engine).protectionRemainingTicks);
        assertEquals(7, thief(engine).invisibleUntilTick);
        assertEquals(1, engine.viewFor("t").effects.size());
        assertNull(engine.viewFor("t").inventory.get(0));
    }

    @Test
    public void shieldUsesMaximumOfOldAndNewInvisibility() {
        MatchEngine engine = engine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().invisibleUntilTick = 20;
        impl.state().immuneUntilTick = 30;
        impl.state().thief.inventory[0] = new ItemInstance("S1", ItemType.SHIELD);

        engine.step(action(1, 1, "S1"));
        assertEquals(20, thief(engine).invisibleUntilTick);
        assertEquals(19, thief(engine).protectionRemainingTicks);

        impl.state().tick = 20;
        assertEquals(Protection.IMMUNE, impl.state().protection());
        assertEquals(10, impl.state().protectionRemainingTicks());
    }

    @Test
    public void shieldLongerThanOldImmuneDoesNotCreateImmuneTail() {
        MatchEngine engine = engine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().immuneUntilTick = 5;
        impl.state().thief.inventory[0] = new ItemInstance("S1", ItemType.SHIELD);

        engine.step(action(1, 1, "S1"));
        assertEquals(7, thief(engine).invisibleUntilTick);
        assertEquals(6, thief(engine).protectionRemainingTicks);

        impl.state().tick = 7;
        assertEquals(Protection.NORMAL, impl.state().protection());
        assertEquals(0, impl.state().protectionRemainingTicks());
    }

    @Test
    public void shieldCancelsActiveInteractionAndRequiresRelease() {
        MatchEngine engine = engine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().thief.interaction.active =
                new InteractionTarget(InteractionType.PICKUP_ITEM, "I1", null);
        impl.state().thief.interaction.progressTicks = 1;
        impl.state().thief.inventory[0] = new ItemInstance("S1", ItemType.SHIELD);
        impl.state().thief.held = true;

        StepInput held = new StepInput(1, Collections.emptyList(),
                Collections.singletonList(new PlayerAction("t", 1, 0, "S1")),
                Collections.emptyList());
        engine.step(held);

        assertNull(impl.state().thief.interaction.active);
        assertEquals(0, impl.state().thief.interaction.progressTicks);
        assertTrue(impl.state().thief.interaction.requiresRelease);
    }

    @Test
    public void shieldDoesNotAdvanceMarksOrMarkImmunity() {
        MatchEngine engine = engine();
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().marks = 2;
        impl.state().immuneUntilTick = 12;
        impl.state().thief.inventory[0] = new ItemInstance("S1", ItemType.SHIELD);

        engine.step(action(1, 1, "S1"));
        assertEquals(2, impl.state().marks);
        assertEquals(12, impl.state().immuneUntilTick);
        assertEquals(6, thief(engine).protectionRemainingTicks);
    }
}
