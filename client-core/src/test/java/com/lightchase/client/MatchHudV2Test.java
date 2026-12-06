package com.lightchase.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.ItemInstance;
import com.lightchase.contracts.v2.ItemType;

import org.junit.Test;

import java.util.List;

/** The match HUD: two sticks that work at once, two slots that never overlap them. */
public class MatchHudV2Test {

    private static final float W = TouchController.UI_WIDTH;

    private static MatchHudV2 withTwoShields() {
        MatchHudV2 hud = new MatchHudV2();
        hud.slots().apply(List.of(
                new ItemInstance("S1", ItemType.SHIELD),
                new ItemInstance("S2", ItemType.SHIELD)));
        return hud;
    }

    @Test
    public void theTwoSticksSitInOppositeBottomCorners() {
        assertTrue(MatchHudV2.inLeftStick(MatchHudV2.leftStickCx(), MatchHudV2.stickCy()));
        assertTrue(MatchHudV2.inRightStick(MatchHudV2.rightStickCx(W), MatchHudV2.stickCy(), W));
        assertFalse(MatchHudV2.inLeftStick(MatchHudV2.rightStickCx(W), MatchHudV2.stickCy()));
    }

    @Test
    public void theSlotsSitAboveTheSticksAndClearOfEachOther() {
        float y = MatchHudV2.slotCy();
        assertEquals(0, MatchHudV2.slotAt(MatchHudV2.slotCx(W, 0), y, W));
        assertEquals(1, MatchHudV2.slotAt(MatchHudV2.slotCx(W, 1), y, W));
        assertEquals(MatchHudV2.NONE, MatchHudV2.slotAt(W / 2f, y, W));
        assertFalse("a slot must not overlap the aim stick",
                MatchHudV2.inRightStick(MatchHudV2.slotCx(W, 0), y, W));
    }

    @Test
    public void bothSticksCanBeHeldAtOnceByDifferentPointers() {
        MatchHudV2 hud = new MatchHudV2();

        assertTrue(hud.press(0, MatchHudV2.leftStickCx() + 40f, MatchHudV2.stickCy(), W));
        assertTrue(hud.press(1, MatchHudV2.rightStickCx(W) - 40f, MatchHudV2.stickCy() + 40f, W));

        InputFrame frame = hud.stick().frame(false, false);
        assertTrue("the left stick moved", frame.moveX() > 0.1f);
        assertTrue("the right stick aimed", frame.aimRad() != null);
    }

    @Test
    public void movingTheLeftStickNeverRewritesTheAim() {
        MatchHudV2 hud = new MatchHudV2();
        hud.press(1, MatchHudV2.rightStickCx(W), MatchHudV2.stickCy() + 50f, W);
        Double aimed = hud.stick().aimRad();

        hud.press(0, MatchHudV2.leftStickCx() - 50f, MatchHudV2.stickCy(), W);
        hud.drag(0, MatchHudV2.leftStickCx() + 50f, MatchHudV2.stickCy(), W);

        assertEquals(aimed, hud.stick().frame(false, false).aimRad());
    }

    @Test
    public void aFingerThatLeavesItsStickKeepsDrivingIt() {
        MatchHudV2 hud = new MatchHudV2();
        hud.press(3, MatchHudV2.leftStickCx(), MatchHudV2.stickCy(), W);

        hud.drag(3, MatchHudV2.leftStickCx() + 400f, MatchHudV2.stickCy(), W);

        assertEquals("the stick is clamped, not abandoned", 1f, hud.stick().moveX(), 1e-6f);
        hud.release(3);
        assertEquals(0f, hud.stick().moveX(), 1e-6f);
    }

    @Test
    public void pressingASlotReportsThatInstanceAndBlocksASecondPress() {
        MatchHudV2 hud = withTwoShields();

        assertEquals("S2", hud.slots().press(1));
        assertNull(hud.slots().press(1));
        assertTrue(hud.slots().pending(1));
        assertEquals("S1", hud.slots().press(0));
    }

    @Test
    public void aTapOnASlotIsNotSwallowedByTheStickZones() {
        MatchHudV2 hud = new MatchHudV2();
        float x = MatchHudV2.slotCx(W, 0);
        float y = MatchHudV2.slotCy();

        assertFalse("a slot tap must not start a stick", hud.press(0, x, y, W));
        assertEquals(0, MatchHudV2.slotAt(x, y, W));
    }

    @Test
    public void resetClearsBothSticksAndThePendingSlots() {
        MatchHudV2 hud = withTwoShields();
        hud.press(0, MatchHudV2.leftStickCx() + 50f, MatchHudV2.stickCy(), W);
        hud.slots().press(0);

        hud.reset();

        assertFalse(hud.stick().moving());
        assertNull(hud.stick().aimRad());
        assertFalse(hud.slots().pending(0));
    }
}
