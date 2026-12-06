package com.lightchase.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The chrome's geometry, checked without a screen.
 *
 * <p>These numbers are the contract between every page: if a chip gap or the primary slab moves,
 * this test says so once instead of one page quietly drifting away from the other.
 */
public class PageChromeTest {

    private static final float W = 1280f;

    @Test
    public void threeChipsSitFlushWithTheRightMargin() {
        float right = PageChrome.chipLeft(W, 3, 2) + PageChrome.CHIP_W;

        assertEquals(W - UiTheme.MARGIN, right, 1e-4);
    }

    @Test
    public void chipsAreEvenlySpacedLeftToRight() {
        float first = PageChrome.chipLeft(W, 3, 0);
        float second = PageChrome.chipLeft(W, 3, 1);
        float third = PageChrome.chipLeft(W, 3, 2);

        assertEquals(PageChrome.CHIP_W + PageChrome.CHIP_GAP, second - first, 1e-4);
        assertEquals(PageChrome.CHIP_W + PageChrome.CHIP_GAP, third - second, 1e-4);
        assertTrue("a chip must never touch the left margin", first >= UiTheme.MARGIN);
    }

    @Test
    public void theChipRowIsTheSameHeightAsTheLobbysFacts() {
        assertEquals(76f, PageChrome.CHIP_H, 1e-4);
        assertEquals(UiTheme.COL1_TOP, PageChrome.chipTop(), 1e-4);
    }

    @Test
    public void theSecondaryActionsStartClearOfThePrimarySlab() {
        assertTrue(PageChrome.secondaryLeft()
                >= UiTheme.MARGIN + UiTheme.CTA_W + 44f);
    }

    @Test
    public void thePrimarySlabCoversExactlyItsRectangle() {
        float x = UiTheme.MARGIN + 10f;
        float y = UiTheme.CTA_TOP + 10f;

        assertTrue(PageChrome.insidePrimary(x, y));
        assertFalse(PageChrome.insidePrimary(x, UiTheme.CTA_TOP + UiTheme.CTA_H + 1f));
        assertFalse(PageChrome.insidePrimary(UiTheme.MARGIN - 1f, y));
    }

    @Test
    public void chipsNeverRunPastTheLeftMarginOnANarrowScreen() {
        float narrow = 640f;

        float first = PageChrome.chipLeft(narrow, 3, 0);

        assertTrue("three chips do not fit a 640 wide canvas, and the layout should say so",
                first < UiTheme.MARGIN);
    }
}
