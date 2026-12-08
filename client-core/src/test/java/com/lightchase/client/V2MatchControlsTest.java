package com.lightchase.client;

import com.lightchase.contracts.v2.InteractionType;
import com.lightchase.contracts.v2.EffectType;
import com.lightchase.contracts.v2.EffectView;
import com.lightchase.contracts.v2.InteractionBlock;
import com.lightchase.contracts.v2.InteractionTarget;
import com.lightchase.contracts.v2.InteractionView;
import com.lightchase.contracts.v2.ItemType;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class V2MatchControlsTest {

    private static InteractionView interaction(InteractionType type, String id, InteractionBlock block) {
        InteractionTarget target = type == null ? null : new InteractionTarget(type, id, null);
        return new InteractionView(target, null, 0, 0, false, block);
    }

    @Test
    public void actionZonesStayClearOfTheSticksAndSlots() {
        float w = 1600f;
        assertTrue(V2MatchControls.inAction(w / 2f, V2MatchControls.actionCy(), w));
        assertTrue(V2MatchControls.inDrop(V2MatchControls.dropCx(w), V2MatchControls.actionCy(), w));
        assertFalse(V2MatchControls.inAction(V2MatchControls.dropCx(w), V2MatchControls.actionCy(), w));
        assertFalse(V2MatchControls.inDrop(w / 2f, V2MatchControls.actionCy(), w));

        assertFalse(V2MatchControls.inAction(MatchHudV2.leftStickCx(), MatchHudV2.stickCy(), w));
        assertFalse(V2MatchControls.inAction(MatchHudV2.rightStickCx(w), MatchHudV2.stickCy(), w));
        assertFalse(V2MatchControls.inDrop(MatchHudV2.leftStickCx(), MatchHudV2.stickCy(), w));
    }

    @Test
    public void quitButtonSitsTopRight() {
        float w = 1600f;
        float x = V2MatchControls.quitX(w) + V2MatchControls.QUIT_W / 2f;
        float y = UiTheme.H - V2MatchControls.QUIT_TOP - V2MatchControls.QUIT_H / 2f;
        assertTrue(V2MatchControls.inQuit(x, y, w));
        assertFalse(V2MatchControls.inQuit(w / 2f, y, w));
    }

    @Test
    public void everyTargetTypeHasAReadableCaption() {
        assertEquals("PICK UP M1",
                V2MatchControls.interactionLabel(interaction(InteractionType.PICKUP, "M1",
                        InteractionBlock.NONE), null));
        assertEquals("DELIVER M1",
                V2MatchControls.interactionLabel(interaction(InteractionType.DELIVER, "M1",
                        InteractionBlock.NONE), null));
        assertEquals("ESCAPE",
                V2MatchControls.interactionLabel(interaction(InteractionType.ESCAPE, "E1",
                        InteractionBlock.NONE), null));
        assertEquals("TAKE SHIELD",
                V2MatchControls.interactionLabel(interaction(InteractionType.PICKUP_ITEM, "I-1",
                        InteractionBlock.NONE), "SHIELD"));
        assertEquals("TAKE I-1",
                V2MatchControls.interactionLabel(interaction(InteractionType.PICKUP_ITEM, "I-1",
                        InteractionBlock.NONE), null));
        assertEquals("TAKE CARD",
                V2MatchControls.interactionLabel(interaction(InteractionType.PICKUP_CARD, "C1",
                        InteractionBlock.NONE), null));
        assertEquals("UNLOCK P2",
                V2MatchControls.interactionLabel(interaction(InteractionType.UNLOCK_PORTAL, "P2",
                        InteractionBlock.NONE), null));
        assertEquals("ENTER P2",
                V2MatchControls.interactionLabel(interaction(InteractionType.ENTER_PORTAL, "P2",
                        InteractionBlock.NONE), null));
    }

    @Test
    public void blockedReasonsUseTheServerVocabulary() {
        assertEquals("INVISIBLE",
                V2MatchControls.interactionLabel(interaction(null, null, InteractionBlock.INVISIBLE), null));
        assertEquals("STAND STILL",
                V2MatchControls.interactionLabel(interaction(null, null, InteractionBlock.MOVING), null));
        assertEquals("CARD REQUIRED",
                V2MatchControls.interactionLabel(interaction(null, null, InteractionBlock.CARD_REQUIRED), null));
        assertEquals("WRONG CARD",
                V2MatchControls.interactionLabel(interaction(null, null, InteractionBlock.WRONG_CARD), null));
        assertEquals("SLOTS FULL",
                V2MatchControls.interactionLabel(interaction(null, null, InteractionBlock.INVENTORY_FULL), null));
        assertEquals("",
                V2MatchControls.interactionLabel(interaction(null, null, InteractionBlock.NONE), null));
    }

    @Test
    public void effectsReportRemainingSeconds() {
        assertEquals("SHIELD 3S",
                V2MatchControls.effectLabel(new EffectView(EffectType.SHIELD, 100), 20, 30));
        assertEquals("SPEED 1S",
                V2MatchControls.effectLabel(new EffectView(EffectType.SPEED_BOOST, 40), 20, 30));
        assertEquals("",
                V2MatchControls.effectLabel(new EffectView(EffectType.LIGHT_BOOST, 10), 20, 30));
    }

    @Test
    public void itemGlyphsAndWordsAreStable() {
        assertEquals("SHIELD", V2MatchControls.itemWord(ItemType.SHIELD));
        assertEquals("SPEED", V2MatchControls.itemWord(ItemType.SPEED_BOOST));
        assertEquals("LIGHT", V2MatchControls.itemWord(ItemType.LIGHT_BOOST));
        assertEquals("S", V2MatchControls.itemInitial(ItemType.SHIELD));
        assertEquals("SP", V2MatchControls.itemInitial(ItemType.SPEED_BOOST));
    }
}
