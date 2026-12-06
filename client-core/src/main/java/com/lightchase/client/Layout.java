package com.lightchase.client;

/**
 * The one place the UI geometry lives. Both the drawing pass and the hit test read these, so a
 * button can never be drawn in one place and tapped in another.
 *
 * <p>All values are UI-space units (1280 x 720 design, extended to the device aspect by
 * {@link com.badlogic.gdx.utils.viewport.ExtendViewport}). Tops are measured from the top edge;
 * {@link UiTheme#yFromTop(float, float)} converts them to the bottom-up space the shapes use.
 */
final class Layout {

    private Layout() {
    }

    // ---- lobby -------------------------------------------------------------------------
    /** Centre column of the role cards. */
    static final float ROLE_CX = 250f;
    static final float ROLE1_TOP = 234f;
    static final float ROLE2_TOP = 397f;
    static final float RULE1_TOP = 176f;
    static final float RULE2_TOP = 528f;
    /** One gap used everywhere: above the boxes, between them, and below them. */
    static final float GRID_GAP = 44f;
    static final float RULE_H = 8f;
    /** The main call-to-action row: READY, LEAVE ROOM. */
    static final float CTA_TOP = 560f;
    static final float CTA_W = 228f;
    static final float CTA_H = 64f;
    static final float ICON_DX = 232f;
    static final float BOX_H = 76f;

    // ---- connection page ----------------------------------------------------------------
    static final float PAGE_KICKER = 136f;
    static final float CONNECT_RULE1 = 176f;
    static final float CONNECT_RULE2 = 470f;
    static final float CONNECT_CHIP_TOP = 210f;
    /** Centred in the band between the chip row and the second rule. */
    static final float CONNECT_ACTION_TOP = 346f;
    /** Width of the MODE control; the SCENARIO control sits to its left. */
    static final float MODE_W = 210f;
    static final float SCENARIO_W = 320f;

    // ---- inline editor ------------------------------------------------------------------
    // The on-screen keyboard eats the bottom half of a landscape phone, so the whole modal lives
    // in the top band: title, field and buttons stacked in ~165 units.
    static final float EDITOR_W = 780f;
    static final float EDITOR_H = 164f;
    static final float EDITOR_TOP = 8f;
    static final float EDITOR_BTN_W = 150f;
    static final float EDITOR_BTN_H = 44f;
    static final float EDITOR_BTN_TOP = 108f;

    // ---- match and result ---------------------------------------------------------------
    static final float MATCH_RULE = 96f;
    static final float RESULT_ACTION_TOP = 552f;
    static final float BOX_RADIUS = 0.0f;

    /** Quit button on the match screen; kept clear of the stick and the action buttons. */
    static final float QUIT_W = 240f;
    static final float QUIT_H = 56f;
    static final float QUIT_TOP = 40f;
}
