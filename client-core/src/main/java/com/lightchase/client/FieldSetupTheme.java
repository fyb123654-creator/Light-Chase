package com.lightchase.client;

import com.badlogic.gdx.graphics.Color;

/**
 * Visual tokens and 1280x720 layout geometry for the "Darkroom Drafting Slate" setup screen.
 *
 * <p>All coordinates are anchored on the 1280x720 design baseline and adapt symmetrically when
 * {@link com.badlogic.gdx.utils.viewport.ExtendViewport} widens {@code worldW}. Hit-testing and
 * drawing share these exact bounds so touch targets and rendered capsules cannot drift apart.
 */
final class FieldSetupTheme {

    private FieldSetupTheme() {
    }

    // ---- Palette (0..1 float RGB) --------------------------------------------------------

    /** Full-screen drafting slate background (#1D2026). */
    static final Color SLATE_BG = new Color(0.114f, 0.125f, 0.149f, 1f);
    /** Frosted dark slate bed for HUD capsules and beacons (#262A32). */
    static final Color SLATE_SURFACE = new Color(0.149f, 0.165f, 0.196f, 0.94f);
    /** Elevated slate for inactive step pills and recessed tracks (#323741). */
    static final Color SLATE_ELEVATED = new Color(0.196f, 0.216f, 0.255f, 1f);
    /** 1 m minor grid line (#2A2E36). */
    static final Color GRID_MINOR = new Color(0.165f, 0.180f, 0.212f, 1f);
    /** 5 m major grid line and scale bar ticks (#3C424D). */
    static final Color GRID_MAJOR = new Color(0.235f, 0.259f, 0.302f, 1f);
    /** Hairline borders and corner drafting brackets (#4A515E). */
    static final Color HAIRLINE = new Color(0.290f, 0.318f, 0.369f, 1f);

    /** Primary HUD text and selected stroke core (#ECF0F4). */
    static final Color TEXT_PRIMARY = new Color(0.925f, 0.941f, 0.957f, 1f);
    /** Secondary labels, inactive step text, and scale readouts (#949EAE). */
    static final Color TEXT_MUTED = new Color(0.580f, 0.620f, 0.682f, 1f);

    /** Semantic color 1 — Boundary: warm amber brass (#E5AC38). */
    static final Color BOUNDARY_INK = new Color(0.898f, 0.675f, 0.220f, 1f);
    /** Settled interior wash tint (#E5AC38 at low opacity). */
    static final Color BOUNDARY_FILL = new Color(0.898f, 0.675f, 0.220f, 1f);
    /** Soft-close beacon ready & hold-complete emerald highlight (#52CF91). */
    static final Color BOUNDARY_CLOSE = new Color(0.322f, 0.812f, 0.569f, 1f);

    /** Semantic color 2 — Walls: terracotta coral (#E06957). */
    static final Color WALL_INK = new Color(0.878f, 0.412f, 0.341f, 1f);
    /** Selected whole-stroke wall highlight (#F5F7FA). */
    static final Color WALL_SELECTED = new Color(0.961f, 0.969f, 0.980f, 1f);

    /** Semantic color 3 — Sync / Confirm: cerulean steel (#25588C & #59A8EB). */
    static final Color CONFIRM_BLUE = new Color(0.145f, 0.345f, 0.549f, 1f);
    static final Color CONFIRM_GLOW = new Color(0.349f, 0.659f, 0.922f, 1f);

    /** Contextual Delete Stroke mode on the primary confirm pod (#B03937 & #F06B63). */
    static final Color DELETE_RED = new Color(0.690f, 0.224f, 0.216f, 1f);
    static final Color DELETE_GLOW = new Color(0.941f, 0.420f, 0.388f, 1f);

    /** Partner live preview ghost line (#C2CFDF). */
    static final Color PREVIEW_GHOST = new Color(0.760f, 0.810f, 0.880f, 1f);

    // ---- Layout Constants (1280x720 baseline) ------------------------------------------

    static final float EDGE_MARGIN = 40f;
    static final float BRACKET_INSET = 20f;
    static final float BRACKET_ARM = 22f;

    /** Top-left Phase Beacon & Directive Capsule. */
    static final float BEACON_X = EDGE_MARGIN;
    static final float BEACON_TOP = 28f;
    static final float BEACON_W = 656f;
    static final float BEACON_H = 84f;
    static final float BEACON_RADIUS = 14f;

    /** Dynamic scale bar directly beneath the Phase Beacon. */
    static final float SCALE_X = EDGE_MARGIN + 4f;
    static final float SCALE_TOP = BEACON_TOP + BEACON_H + 14f;

    /** Top-right Sync Tally Chip (clears LEAVE ROOM at worldW - 312..worldW - 72). */
    static final float TALLY_W = 232f;
    static final float TALLY_H = 56f;
    static final float TALLY_TOP = Layout.QUIT_TOP;
    static final float TALLY_RADIUS = 14f;

    /** Bottom Drafting Dock & Confirm Pod. */
    static final float DOCK_BOTTOM = 32f;
    static final float DOCK_H = 76f;
    static final float DOCK_RADIUS = 16f;
    static final float DOCK_GAP = 14f;

    static final float BOUNDARY_X = EDGE_MARGIN;
    static final float BOUNDARY_W_IDLE = 268f;
    static final float BOUNDARY_W_WALL = 192f;

    static final float CANCEL_WALL_X = BOUNDARY_X + BOUNDARY_W_WALL + DOCK_GAP;
    static final float CANCEL_WALL_W = 208f;

    static final float WALL_X_IDLE = BOUNDARY_X + BOUNDARY_W_IDLE + 16f;
    static final float WALL_X_ACTIVE = CANCEL_WALL_X + CANCEL_WALL_W + DOCK_GAP;
    static final float WALL_W = 220f;

    static final float CONFIRM_W = 264f;
    static final float CONFIRM_H = DOCK_H;

    // ---- Geometry helpers ----------------------------------------------------------------

    static float beaconBottom(float worldH) {
        return worldH - BEACON_TOP - BEACON_H;
    }

    static float tallyRightTarget(float worldW, boolean hasRoom) {
        return hasRoom ? worldW - UiTheme.MARGIN - Layout.QUIT_W - 20f : worldW - EDGE_MARGIN;
    }

    static float tallyBottom(float worldH) {
        return worldH - TALLY_TOP - TALLY_H;
    }

    static float boundaryWidth(float wallModeT) {
        return UiAnim.lerp(BOUNDARY_W_IDLE, BOUNDARY_W_WALL, UiAnim.smooth(wallModeT));
    }

    static float wallX(float wallModeT) {
        return UiAnim.lerp(WALL_X_IDLE, WALL_X_ACTIVE, UiAnim.smooth(wallModeT));
    }

    static float confirmX(float worldW) {
        return worldW - EDGE_MARGIN - CONFIRM_W;
    }

    /** Returns true when (x, y) in y-up coordinates falls inside a y-up rectangle. */
    static boolean inside(float x, float y, float rx, float ry, float rw, float rh) {
        return x >= rx && x <= rx + rw && y >= ry && y <= ry + rh;
    }
}
