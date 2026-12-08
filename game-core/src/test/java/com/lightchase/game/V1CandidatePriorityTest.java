package com.lightchase.game;

import com.lightchase.contracts.CardSpawn;
import com.lightchase.contracts.InteractionBlock;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.ItemSpawn;
import com.lightchase.contracts.ItemType;
import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.MapPoint;
import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.MaterialPoint;
import com.lightchase.contracts.PortalDefinition;
import com.lightchase.contracts.Position;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.SpawnPose;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

/** A10: original task candidates always outrank newly added item/card targets. */
public class V1CandidatePriorityTest {
    private static Map<Role, SpawnPose> spawns() {
        Map<Role, SpawnPose> spawns = new LinkedHashMap<>();
        spawns.put(Role.POLICE, new SpawnPose(1.5, 1.5, 0));
        spawns.put(Role.THIEF, new SpawnPose(5.5, 5.5, Math.PI));
        return spawns;
    }

    private static MatchEngine engine(java.util.List<MaterialPoint> materials,
                                      java.util.List<MapPoint> deliveries,
                                      java.util.List<MapPoint> exits,
                                      java.util.List<ItemSpawn> items,
                                      java.util.List<CardSpawn> cards) {
        MapDefinition map = new MapDefinition("priority", 2, 12, 10,
                Collections.emptyList(), spawns(), materials, deliveries, exits,
                items, cards, Collections.emptyList());
        return new V1EngineFactory().create(map, TestMaps.extensionRules(), TestMaps.init());
    }

    @Test
    public void taskMaterialWinsOverCloserItem() {
        MatchEngine engine = engine(
                Collections.singletonList(new MaterialPoint("M1", 5.7, 5.5, "D1")),
                Collections.singletonList(new MapPoint("D1", 5.5, 6.0)),
                Collections.emptyList(),
                Collections.singletonList(new ItemSpawn("I1", ItemType.SPEED_BOOST,
                        Role.THIEF, 5.4, 5.5)),
                Collections.emptyList());
        assertEquals(InteractionType.PICKUP, engine.viewFor("t").interaction.candidate.type);
        assertEquals("M1", engine.viewFor("t").interaction.candidate.targetId);
    }

    @Test
    public void itemIsSelectedWhenNoTaskCandidateExists() {
        MatchEngine engine = engine(Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(),
                Collections.singletonList(new ItemSpawn("I1", ItemType.SPEED_BOOST,
                        Role.THIEF, 5.4, 5.5)),
                Collections.emptyList());
        assertEquals(InteractionType.PICKUP_ITEM, engine.viewFor("t").interaction.candidate.type);
        assertEquals("I1", engine.viewFor("t").interaction.candidate.targetId);
    }

    @Test
    public void carryingTaskPrefersDeliveryOverCloserItem() {
        MatchEngine engine = engine(
                Collections.singletonList(new MaterialPoint("M1", 5.4, 5.5, "D1")),
                Collections.singletonList(new MapPoint("D1", 5.6, 5.5)),
                Collections.emptyList(),
                Collections.singletonList(new ItemSpawn("I1", ItemType.SPEED_BOOST,
                        Role.THIEF, 5.5, 5.4)),
                Collections.emptyList());
        V1MatchEngine impl = (V1MatchEngine) engine;
        MaterialState material = impl.state().materials.get("M1");
        material.status = MaterialState.Status.CARRIED;
        impl.state().carrying = material;
        engine.step(TestScripts.empty(1));
        assertEquals(InteractionType.DELIVER, engine.viewFor("t").interaction.candidate.type);
        assertEquals("D1", engine.viewFor("t").interaction.candidate.targetId);
    }

    @Test
    public void openExitOutranksCloserItem() {
        MatchEngine engine = engine(Collections.emptyList(), Collections.emptyList(),
                Collections.singletonList(new MapPoint("E1", 5.6, 5.5)),
                Collections.singletonList(new ItemSpawn("I1", ItemType.SPEED_BOOST,
                        Role.THIEF, 5.4, 5.5)),
                Collections.emptyList());
        V1MatchEngine impl = (V1MatchEngine) engine;
        impl.state().exitsOpen = true;
        engine.step(TestScripts.empty(1));
        assertEquals(InteractionType.ESCAPE, engine.viewFor("t").interaction.candidate.type);
        assertEquals("E1", engine.viewFor("t").interaction.candidate.targetId);
    }

    @Test
    public void newTargetTieUsesStableId() {
        MatchEngine engine = engine(Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(),
                Collections.singletonList(new ItemSpawn("I1", ItemType.SPEED_BOOST,
                        Role.THIEF, 5.5, 5.4)),
                Collections.singletonList(new CardSpawn("C1", "P1", 5.5, 5.4)));
        assertEquals(InteractionType.PICKUP_CARD, engine.viewFor("t").interaction.candidate.type);
        assertEquals("C1", engine.viewFor("t").interaction.candidate.targetId);
    }

    @Test
    public void policeOnlyGetsOwnItemTarget() {
        MatchEngine engine = engine(Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(),
                Collections.singletonList(new ItemSpawn("I1", ItemType.LIGHT_BOOST,
                        Role.POLICE, 1.6, 1.5)),
                Collections.emptyList());
        assertEquals(InteractionType.PICKUP_ITEM, engine.viewFor("p").interaction.candidate.type);
        assertEquals("I1", engine.viewFor("p").interaction.candidate.targetId);
        assertEquals(InteractionBlock.NO_TARGET, engine.viewFor("t").interaction.blockedReason);
    }
}
