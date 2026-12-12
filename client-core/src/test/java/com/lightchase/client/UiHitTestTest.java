package com.lightchase.client;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Which control a tap lands on, and that the edges between two controls have no gap. */
public class UiHitTestTest {

    private static final float W = TouchController.UI_WIDTH;

    /** The viewport-dependent positions, fixed for the test. */
    private static final UiHitTest.Geometry GEOMETRY = new UiHitTest.Geometry() {
        @Override public float connectColumn(float worldWidth) {
            return (worldWidth - 2 * UiTheme.MARGIN - 2 * Layout.GRID_GAP) / 3f;
        }
        @Override public float modeX(float worldWidth) {
            return worldWidth - UiTheme.MARGIN - Layout.MODE_W;
        }
        @Override public float scenarioX(float worldWidth) {
            return modeX(worldWidth) - Layout.SCENARIO_W - 24f;
        }
        @Override public float leaveCentre(float worldWidth) {
            float x0 = worldWidth * 0.54f;
            float boxW = (worldWidth - UiTheme.MARGIN - x0 - Layout.GRID_GAP) / 2f;
            return x0 + boxW + Layout.GRID_GAP + boxW / 2f;
        }
        @Override public float quitX(float worldWidth) {
            return worldWidth - UiTheme.MARGIN - Layout.QUIT_W;
        }
        @Override public float quitY() {
            return UiTheme.H - Layout.QUIT_TOP - Layout.QUIT_H;
        }
        @Override public float bottomShift() {
            return 0f;
        }
    };

    private static float yFromTop(float top, float height) {
        return UiTheme.yFromTop(top, height);
    }

    private static int connectAt(float x, float y) {
        return UiHitTest.connect(GEOMETRY, W, x, y, 1f);
    }

    @Test
    public void theThreeConnectionChipsAreSeparateTargets() {
        float column = GEOMETRY.connectColumn(W);
        float y = yFromTop(Layout.CONNECT_CHIP_TOP, Layout.BOX_H) + Layout.BOX_H / 2f;
        assertEquals(UiHitTest.CHIP_HOST,
                connectAt(UiTheme.MARGIN + column / 2f, y));
        assertEquals(UiHitTest.CHIP_PORT,
                connectAt(UiTheme.MARGIN + column + Layout.GRID_GAP + column / 2f, y));
        assertEquals(UiHitTest.CHIP_ROOM,
                connectAt(UiTheme.MARGIN + 2f * (column + Layout.GRID_GAP) + column / 2f, y));
    }

    @Test
    public void theGoButtonIsBelowTheChips() {
        float y = yFromTop(Layout.CONNECT_ACTION_TOP, Layout.CTA_H) + Layout.CTA_H / 2f;
        assertEquals(UiHitTest.CONNECT_GO, connectAt(UiTheme.MARGIN + Layout.CTA_W / 2f, y));
        assertEquals(UiHitTest.CONNECT_CREATE, connectAt(
                UiTheme.MARGIN + Layout.CTA_W + Layout.GRID_GAP + Layout.CTA_W / 2f, y));
    }

    @Test
    public void theModeControlIsAlwaysTappableButTheScenarioOneWaitsForItsFade() {
        float y = yFromTop(Layout.CONNECT_ACTION_TOP, Layout.CTA_H) + Layout.CTA_H / 2f;
        float modeCx = GEOMETRY.modeX(W) + Layout.MODE_W / 2f;
        assertEquals(UiHitTest.CONNECT_MODE, connectAt(modeCx, y));

        float scenarioCx = GEOMETRY.scenarioX(W) + Layout.SCENARIO_W / 2f;
        assertEquals(UiHitTest.NONE, UiHitTest.connect(GEOMETRY, W, scenarioCx, y, 0f));
        assertEquals(UiHitTest.CONNECT_SCENARIO, UiHitTest.connect(GEOMETRY, W, scenarioCx, y, 1f));
    }

    @Test
    public void theRoleRowsCoverTheWholeRowNotJustTheName() {
        float y1 = yFromTop(Layout.ROLE1_TOP - 8f, 108f) + 54f;
        assertEquals(UiHitTest.ROLE_POLICE,
                UiHitTest.lobby(GEOMETRY, W, Layout.ROLE_CX + 180f, y1, 160f));
        float y2 = yFromTop(Layout.ROLE2_TOP - 8f, 108f) + 54f;
        assertEquals(UiHitTest.ROLE_THIEF,
                UiHitTest.lobby(GEOMETRY, W, Layout.ROLE_CX - 180f, y2, 160f));
    }

    @Test
    public void readyAndLeaveAreSeparateTargetsOnTheSameRow() {
        float y = yFromTop(Layout.CTA_TOP, Layout.CTA_H) + Layout.CTA_H / 2f;
        assertEquals(UiHitTest.READY,
                UiHitTest.lobby(GEOMETRY, W, UiTheme.MARGIN + Layout.CTA_W / 2f, y, 160f));
        assertEquals(UiHitTest.LEAVE,
                UiHitTest.lobby(GEOMETRY, W, GEOMETRY.leaveCentre(W), y, 160f));
    }

    @Test
    public void theBottomRowMovesWithTheViewportShiftOnATallScreen() {
        // A 16:10 tablet extends the viewport vertically, so LobbyView draws the primary slab and
        // LEAVE ROOM at CTA_TOP + bottomShift. The hit row has to move with them or the whole
        // bottom row is dead on a tablet.
        float shift = 50f;
        UiHitTest.Geometry tablet = new UiHitTest.Geometry() {
            @Override public float connectColumn(float worldWidth) {
                return GEOMETRY.connectColumn(worldWidth);
            }
            @Override public float modeX(float worldWidth) {
                return GEOMETRY.modeX(worldWidth);
            }
            @Override public float scenarioX(float worldWidth) {
                return GEOMETRY.scenarioX(worldWidth);
            }
            @Override public float leaveCentre(float worldWidth) {
                return GEOMETRY.leaveCentre(worldWidth);
            }
            @Override public float quitX(float worldWidth) {
                return GEOMETRY.quitX(worldWidth);
            }
            @Override public float quitY() {
                return GEOMETRY.quitY();
            }
            @Override public float bottomShift() {
                return shift;
            }
        };
        float drawnY = yFromTop(Layout.CTA_TOP + shift, Layout.CTA_H) + Layout.CTA_H / 2f;
        assertEquals(UiHitTest.READY,
                UiHitTest.lobby(tablet, W, UiTheme.MARGIN + Layout.CTA_W / 2f, drawnY, 160f));
        assertEquals(UiHitTest.LEAVE,
                UiHitTest.lobby(tablet, W, tablet.leaveCentre(W), drawnY, 160f));
        // Where the unshifted row would have been, the tap must miss.
        float staleY = yFromTop(Layout.CTA_TOP, Layout.CTA_H) + Layout.CTA_H / 2f;
        assertEquals(UiHitTest.NONE,
                UiHitTest.lobby(tablet, W, UiTheme.MARGIN + Layout.CTA_W / 2f, staleY, 160f));
    }

    @Test
    public void theLeaveBoxGrowsWithTheLabel() {
        float y = yFromTop(Layout.CTA_TOP, Layout.CTA_H) + Layout.CTA_H / 2f;
        float centre = GEOMETRY.leaveCentre(W);
        float wide = 300f;
        // A point that is inside the wide box and outside the narrow one.
        float probe = centre - wide / 2f - 10f;
        assertEquals(UiHitTest.NONE, UiHitTest.lobby(GEOMETRY, W, probe, y, 160f));
        assertEquals(UiHitTest.LEAVE, UiHitTest.lobby(GEOMETRY, W, probe, y, wide));
    }

    @Test
    public void theResultActionAndTheQuitButtonAreWhereThePagesDrawThem() {
        float y = yFromTop(Layout.RESULT_ACTION_TOP, Layout.CTA_H) + Layout.CTA_H / 2f;
        assertEquals(UiHitTest.RETURN_LOBBY,
                UiHitTest.result(GEOMETRY, W, UiTheme.MARGIN + 150f, y));

        assertEquals(UiHitTest.QUIT,
                UiHitTest.match(GEOMETRY, W, GEOMETRY.quitX(W) + 10f,
                        GEOMETRY.quitY() + 10f));
    }

    @Test
    public void emptySpaceHitsNothing() {
        assertEquals(UiHitTest.NONE, UiHitTest.connect(GEOMETRY, W, 5f, 5f, 1f));
        assertEquals(UiHitTest.NONE, UiHitTest.lobby(GEOMETRY, W, 5f, 5f, 160f));
        assertEquals(UiHitTest.NONE, UiHitTest.result(GEOMETRY, W, 5f, 5f));
        assertEquals(UiHitTest.NONE, UiHitTest.match(GEOMETRY, W, 5f, 5f));
    }
}
