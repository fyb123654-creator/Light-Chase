package com.lightchase.game;

import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Role;
import com.lightchase.data.DataFiles;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/** A12: one projection shape for both roles and public/private filtering. */
public class V1ExtendedViewTest {
    @Test
    public void bothRolesUseTheSameExtendedViewShape() {
        DataFiles data = DataFiles.bundledExtension();
        MatchEngine engine = new V1EngineFactory().create(data.map, data.rules,
                new MatchInit("m", "p", "t"));
        PlayerView police = engine.viewFor("p");
        PlayerView thief = engine.viewFor("t");

        assertEquals(2, police.inventory.size());
        assertEquals(2, thief.inventory.size());
        assertNull(police.inventory.get(0));
        assertNull(police.inventory.get(1));
        assertNull(police.thief);
        assertNotNull(thief.thief);
        assertNotNull(police.interaction);
        assertNotNull(thief.interaction);
        assertNotNull(police.self.aimRad);
        assertNull(thief.self.aimRad);
        assertNotNull(police.self.beam);
        assertNull(thief.self.beam);
        assertEquals(2, police.portals.size());
        assertEquals(2, thief.portals.size());
        assertEquals(police.groundItems.size(), thief.groundItems.size());
        assertEquals(police.groundCards.size(), thief.groundCards.size());
        assertSame(Role.POLICE, police.role);
        assertSame(Role.THIEF, thief.role);
        assertSame(thief.interaction, thief.thief.interaction);
    }

    @Test
    public void interactionCarriesRequiredTicks() {
        DataFiles data = DataFiles.bundledExtension();
        MatchEngine engine = new V1EngineFactory().create(data.map, data.rules,
                new MatchInit("m", "p", "t"));
        for (Role role : Role.values()) {
            PlayerView view = engine.viewFor(role == Role.POLICE ? "p" : "t");
            if (view.interaction.candidate != null) {
                assertEquals(requiredFor(data, view), view.interaction.requiredTicks);
            } else {
                assertEquals(0, view.interaction.requiredTicks);
            }
        }
    }

    private static int requiredFor(DataFiles data, PlayerView view) {
        switch (view.interaction.candidate.type) {
            case PICKUP:
            case DELIVER:
            case ESCAPE:
                return data.rules.interactTicks;
            case PICKUP_ITEM:
                return data.rules.itemPickupTicks;
            case PICKUP_CARD:
                return data.rules.cardPickupTicks;
            case UNLOCK_PORTAL:
                return data.rules.portalUnlockTicks;
            case ENTER_PORTAL:
                return data.rules.portalEnterTicks;
            default:
                return 0;
        }
    }
}
