package com.lightchase.game;

import com.lightchase.contracts.CardInstance;
import com.lightchase.contracts.CardSpawn;
import com.lightchase.contracts.ItemInstance;
import com.lightchase.contracts.ItemSpawn;
import com.lightchase.contracts.ItemType;
import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.PortalDefinition;
import com.lightchase.contracts.Position;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.Role;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A12: a fresh match owns fresh state. */
public class V1NewMatchTest {
    @Test
    public void newEngineStartsWithNoOldInventoryCardEffectsOrOpenDoor() {
        PortalDefinition portal = new PortalDefinition("P1",
                new Position(5.6, 5.5), new Position(8.5, 5.5));
        MatchEngine first = new V1EngineFactory().create(
                TestMaps.extensionMap(12, 10, 1.5, 1.5, 5.5, 5.5,
                        Collections.singletonList(new ItemSpawn("I1", ItemType.SPEED_BOOST,
                                Role.POLICE, 1.6, 1.5)),
                        Collections.singletonList(new CardSpawn("C1", "P1", 5.4, 5.5)),
                        Collections.singletonList(portal)),
                TestMaps.extensionRules(), TestMaps.init());
        V1MatchEngine old = (V1MatchEngine) first;
        old.state().police.inventory[0] = new ItemInstance("I1", ItemType.SPEED_BOOST);
        old.state().thief.card = new CardInstance("C1", "P1");
        old.state().portals.get("P1").unlocked = true;
        old.state().portals.get("P1").revision = 1;
        old.state().invisibleUntilTick = 50;
        old.state().immuneUntilTick = 60;
        old.state().shieldEffectUntilTick = 50;
        assertFalse(first.viewFor("p").inventory.get(0) == null);
        assertTrue(first.viewFor("t").portals.get(0).unlocked);

        MatchEngine second = new V1EngineFactory().create(
                TestMaps.extensionMap(12, 10, 1.5, 1.5, 5.5, 5.5,
                        Collections.singletonList(new ItemSpawn("I1", ItemType.SPEED_BOOST,
                                Role.POLICE, 1.6, 1.5)),
                        Collections.singletonList(new CardSpawn("C1", "P1", 5.4, 5.5)),
                        Collections.singletonList(portal)),
                TestMaps.extensionRules(), TestMaps.init());
        PlayerView police = second.viewFor("p");
        PlayerView thief = second.viewFor("t");
        assertNull(police.inventory.get(0));
        assertNull(police.inventory.get(1));
        assertNull(thief.thief.card);
        assertEquals(Protection.NORMAL, thief.thief.protection);
        assertEquals(0, thief.effects.size());
        assertEquals(0L, thief.thief.invisibleUntilTick);
        assertEquals(0L, thief.thief.markImmuneUntilTick);
        assertEquals(1, thief.groundItems.size());
        assertEquals(1, thief.groundCards.size());
        assertFalse(thief.portals.get(0).unlocked);
        assertEquals(0L, thief.portals.get(0).revision);
        assertTrue(thief.transits.isEmpty());
    }
}
