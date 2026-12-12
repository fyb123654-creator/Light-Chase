package com.lightchase.client;

/**
 * Which control a screen-space tap lands on. Pure geometry: it reads {@link Layout} and the
 * few positions that depend on the viewport or a label width, and returns an id. It never sends a
 * request or starts an animation - the caller does that, so this can be asserted headlessly.
 */
final class UiHitTest {

    static final int NONE = -1;

    // Ids match the press slots in the application: the caller feeds them straight to startWash.
    /** Prompt for a room code, or launch the offline demo. */
    static final int CONNECT_GO = 0;
    /** Create a fresh room and become its host. */
    static final int CONNECT_CREATE = 8;
    static final int RETURN_LOBBY = 1;
    static final int CONNECT_SCENARIO = 2;
    static final int CONNECT_MODE = 3;
    /** Fourth chip: which game the room is for. */
    static final int CONNECT_GAME = 7;
    static final int CHIP_HOST = 4;
    static final int CHIP_PORT = 5;
    static final int CHIP_ROOM = 6;
    static final int QUIT = 9;

    static final int ROLE_POLICE = 10;
    static final int ROLE_THIEF = 11;
    static final int READY = 12;
    static final int LEAVE = 13;

    /** The few positions that are not constants: they depend on the viewport or on a label. */
    interface Geometry {
        float connectColumn(float worldWidth);

        float modeX(float worldWidth);

        float scenarioX(float worldWidth);

        float leaveCentre(float worldWidth);

        float quitX(float worldWidth);

        float quitY();

        float bottomShift();
    }

    private UiHitTest() {
    }

    static boolean inside(float px, float py, float x, float y, float w, float h) {
        return px >= x && px <= x + w && py >= y && py <= y + h;
    }

    /**
     * @param scenarioFade 0..1; the scenario control only takes taps once it has faded in
     */
    static int connect(Geometry g, float width, float px, float py, float scenarioFade) {
        float column = g.connectColumn(width);
        float chipY = UiTheme.yFromTop(Layout.CONNECT_CHIP_TOP, Layout.BOX_H);
        if (inside(px, py, UiTheme.MARGIN, chipY, column, Layout.BOX_H)) {
            return CHIP_HOST;
        }
        if (inside(px, py, UiTheme.MARGIN + column + Layout.GRID_GAP, chipY, column, Layout.BOX_H)) {
            return CHIP_PORT;
        }
        if (inside(px, py, UiTheme.MARGIN + 2f * (column + Layout.GRID_GAP), chipY, column,
                Layout.BOX_H)) {
            return CHIP_ROOM;
        }
        if (inside(px, py, UiTheme.MARGIN + 3f * (column + Layout.GRID_GAP), chipY, column,
                Layout.BOX_H)) {
            return CONNECT_GAME;
        }
        float actionY = UiTheme.yFromTop(Layout.CONNECT_ACTION_TOP, Layout.CTA_H);
        if (inside(px, py, UiTheme.MARGIN, actionY, Layout.CTA_W, Layout.CTA_H)) {
            return CONNECT_GO;
        }
        if (inside(px, py, UiTheme.MARGIN + Layout.CTA_W + Layout.GRID_GAP, actionY,
                Layout.CTA_W, Layout.CTA_H)) {
            return CONNECT_CREATE;
        }
        if (scenarioFade > 0.5f
                && inside(px, py, g.scenarioX(width), actionY, Layout.SCENARIO_W, Layout.CTA_H)) {
            return CONNECT_SCENARIO;
        }
        if (inside(px, py, g.modeX(width), actionY, Layout.MODE_W, Layout.CTA_H)) {
            return CONNECT_MODE;
        }
        return NONE;
    }

    /**
     * The role rows are tappable as a whole, not just the name, and the LEAVE ROOM box is as wide
     * as its label plus padding.
     *
     * @param leaveLabelWidth width of "LEAVE ROOM" in the label font
     */
    static int lobby(Geometry g, float width, float px, float py, float leaveLabelWidth) {
        if (inside(px, py, Layout.ROLE_CX - 200f,
                UiTheme.yFromTop(Layout.ROLE1_TOP - 8f, 108f), 420f, 108f)) {
            return ROLE_POLICE;
        }
        if (inside(px, py, Layout.ROLE_CX - 200f,
                UiTheme.yFromTop(Layout.ROLE2_TOP - 8f, 108f), 420f, 108f)) {
            return ROLE_THIEF;
        }
        // The primary slab and LEAVE ROOM are drawn at CTA_TOP + bottomShift (LobbyView), so the
        // hit row has to move with them. Without this the bottom row was dead on any screen whose
        // aspect makes the viewport extend vertically - exactly the tablets, and exactly READY and
        // LEAVE ROOM.
        float rowY = UiTheme.yFromTop(Layout.CTA_TOP + g.bottomShift(), Layout.CTA_H);
        if (inside(px, py, UiTheme.MARGIN, rowY, Layout.CTA_W, Layout.CTA_H)) {
            return READY;
        }
        float leaveX = g.leaveCentre(width) - leaveLabelWidth / 2f - 24f;
        if (inside(px, py, leaveX, rowY, leaveLabelWidth + 48f, Layout.CTA_H)) {
            return LEAVE;
        }
        return NONE;
    }

    static int result(Geometry g, float width, float px, float py) {
        float y = UiTheme.yFromTop(Layout.RESULT_ACTION_TOP + g.bottomShift(), Layout.CTA_H);
        if (inside(px, py, UiTheme.MARGIN, y, 300f, Layout.CTA_H)) {
            return RETURN_LOBBY;
        }
        return NONE;
    }

    static int match(Geometry g, float width, float px, float py) {
        if (inside(px, py, g.quitX(width), g.quitY(), Layout.QUIT_W, Layout.QUIT_H)) {
            return QUIT;
        }
        return NONE;
    }
}
