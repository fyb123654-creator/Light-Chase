package com.lightchase.client;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.SessionInfo;

import java.util.Locale;

/**
 * The real-world page's placeholder field view.
 *
 * <p>It draws the minimum that makes a field round inspectable without an AR session: a floor
 * gridded in metres, the player and the visible opponent as metric rectangles with a heading tick,
 * and the touch controls the simulated pose source listens to. No classic map, no joystick, no
 * minimap - the field page must not reuse the grid renderer.
 *
 * <p>Scale is metric from the start: {@value #VIEW_SPAN_METRES} m always occupies the shorter screen
 * axis, so a 1 m grid cell and a 0.8 m actor keep their real-world size relation on any device and
 * the camera simply follows the player. The mapping helpers are pure static maths, which is what
 * the tests pin down.
 */
final class FieldMatchView {

    /** Metres visible across the shorter screen axis; the rest follows from the aspect ratio. */
    static final double VIEW_SPAN_METRES = 12.0;
    /** Placeholder actor square, in metres. */
    static final double ACTOR_SIZE_METRES = 0.8;
    /** How far in front of the body centre the heading tick sits, in metres. */
    static final double HEADING_TICK_METRES = 0.55;
    /** Length of the on-screen scale bar, in metres. */
    static final float SCALE_BAR_METRES = 1f;
    /** Bottom-anchored y-up position of the scale bar. */
    static final float SCALE_BAR_WORLD_Y = 64f;

    private static final Color GRID = new Color(1f, 1f, 1f, 0.09f);
    private static final Color AXIS = new Color(1f, 1f, 1f, 0.20f);
    private static final Color SELF_POLICE = new Color(0.435f, 0.718f, 0.910f, 1f);
    private static final Color SELF_THIEF = new Color(0.878f, 0.416f, 0.353f, 1f);
    private static final Color OPPONENT = new Color(0.882f, 0.278f, 0.278f, 1f);
    private static final Color CONTROL = new Color(1f, 1f, 1f, 0.35f);
    private static final Color CONTROL_LIVE = new Color(0.76f, 0.38f, 0.33f, 0.85f);

    private FieldMatchView() {
    }

    // ------------------------------------------------------------------ metric mapping

    /** Pixels per metre for this viewport: the shorter axis always shows the full span. */
    static float pixelsPerMetre(float worldWidth, float worldHeight) {
        float shorter = Math.max(1f, Math.min(worldWidth, worldHeight));
        return (float) (shorter / VIEW_SPAN_METRES);
    }

    /** Placeholder actor edge length in pixels for a given scale. */
    static float boxSizePixels(float pixelsPerMetre) {
        return (float) (ACTOR_SIZE_METRES * pixelsPerMetre);
    }

    /** Screen x (UI space, bottom-left origin) for a metric x viewed from {@code cameraMetresX}. */
    static float screenX(double metresX, double cameraMetresX, float pixelsPerMetre,
                         float worldWidth) {
        return (float) ((metresX - cameraMetresX) * pixelsPerMetre) + worldWidth / 2f;
    }

    /** Screen y for a metric y; fields are y-up like the UI world. */
    static float screenY(double metresY, double cameraMetresY, float pixelsPerMetre,
                         float worldHeight) {
        return (float) ((metresY - cameraMetresY) * pixelsPerMetre) + worldHeight / 2f;
    }

    // ------------------------------------------------------------------ world pass

    /**
     * Draws the field under the HUD. Call inside an already-begun filled {@code ShapeRenderer} whose
     * projection is the UI camera.
     */
    static void drawWorld(ShapeRenderer shapes, PlayerView view, ViewInterpolator interpolator,
                          FieldMatchInput input, float worldWidth, float worldHeight) {
        boolean hasSnapshot = interpolator != null && interpolator.hasCurrent();
        double cameraX = hasSnapshot ? interpolator.selfX() : input.x();
        double cameraY = hasSnapshot ? interpolator.selfY() : input.y();
        float scale = pixelsPerMetre(worldWidth, worldHeight);

        drawMetricGrid(shapes, cameraX, cameraY, scale, worldWidth, worldHeight);
        drawControls(shapes, input);

        float selfHeading = hasSnapshot ? (float) interpolator.selfHeading() : (float) input.headingRad();
        Color selfColor = view != null && view.role == Role.POLICE ? SELF_POLICE : SELF_THIEF;
        drawActor(shapes, selfColor,
                screenX(cameraX, cameraX, scale, worldWidth),
                screenY(cameraY, cameraY, scale, worldHeight),
                selfHeading, scale, true);

        if (hasSnapshot && interpolator.opponentVisible()) {
            boolean opponentIsPolice = view != null && view.opponent != null
                    && view.opponent.role == Role.POLICE;
            Color foeColor = opponentIsPolice ? SELF_POLICE : OPPONENT;
            float foeHeading = view != null && view.opponent != null
                    ? (float) view.opponent.headingRad : 0f;
            drawActor(shapes, foeColor,
                    screenX(interpolator.opponentX(), cameraX, scale, worldWidth),
                    screenY(interpolator.opponentY(), cameraY, scale, worldHeight),
                    foeHeading, scale, false);
        }
    }

    private static void drawMetricGrid(ShapeRenderer shapes, double cameraX, double cameraY,
                                       float scale, float worldWidth, float worldHeight) {
        double halfWidthM = worldWidth / 2.0 / scale;
        double halfHeightM = worldHeight / 2.0 / scale;
        long firstX = (long) Math.floor(cameraX - halfWidthM);
        long lastX = (long) Math.ceil(cameraX + halfWidthM);
        shapes.setColor(GRID);
        for (long m = firstX; m <= lastX; m++) {
            float sx = screenX(m, cameraX, scale, worldWidth);
            shapes.rect(sx - 1f, 0f, 2f, worldHeight);
        }
        long firstY = (long) Math.floor(cameraY - halfHeightM);
        long lastY = (long) Math.ceil(cameraY + halfHeightM);
        for (long m = firstY; m <= lastY; m++) {
            float sy = screenY(m, cameraY, scale, worldHeight);
            shapes.rect(0f, sy - 1f, worldWidth, 2f);
        }

        // The metric origin: one visible anchor that says "the field is in metres, not tiles".
        shapes.setColor(AXIS);
        shapes.rect(screenX(0, cameraX, scale, worldWidth) - 18f,
                screenY(0, cameraY, scale, worldHeight) - 2f, 36f, 4f);
        shapes.rect(screenX(0, cameraX, scale, worldWidth) - 2f,
                screenY(0, cameraY, scale, worldHeight) - 18f, 4f, 36f);

        // Scale bar: exactly 1 m wide, so the metric size is readable without text.
        float barLength = SCALE_BAR_METRES * scale;
        float barX = worldWidth - UiTheme.MARGIN - barLength;
        shapes.setColor(CONTROL);
        shapes.rect(barX, SCALE_BAR_WORLD_Y, barLength, 5f);
        shapes.rect(barX, SCALE_BAR_WORLD_Y - 6f, 4f, 17f);
        shapes.rect(barX + barLength - 4f, SCALE_BAR_WORLD_Y - 6f, 4f, 17f);
    }

    private static void drawActor(ShapeRenderer shapes, Color color, float centreX, float centreY,
                                  float headingRad, float scale, boolean filled) {
        float size = boxSizePixels(scale);
        float half = size / 2f;
        if (filled) {
            shapes.setColor(color);
            shapes.rect(centreX - half, centreY - half, size, size);
        } else {
            // Hollow square: the visible opponent reads as an outline over the player's solid box.
            float rim = Math.max(3f, size * 0.16f);
            shapes.setColor(color);
            shapes.rect(centreX - half, centreY - half, size, rim);
            shapes.rect(centreX - half, centreY + half - rim, size, rim);
            shapes.rect(centreX - half, centreY - half, rim, size);
            shapes.rect(centreX + half - rim, centreY - half, rim, size);
        }
        float tick = (float) (HEADING_TICK_METRES * scale);
        float tickSize = Math.max(4f, size * 0.28f);
        shapes.setColor(Color.WHITE);
        shapes.rect((float) (centreX + Math.cos(headingRad) * tick) - tickSize / 2f,
                (float) (centreY + Math.sin(headingRad) * tick) - tickSize / 2f,
                tickSize, tickSize);
    }

    private static void drawControls(ShapeRenderer shapes, FieldMatchInput input) {
        ShapeKit.ring(shapes, FieldMatchInput.JOY_CX, FieldMatchInput.JOY_CY,
                FieldMatchInput.JOY_RADIUS, 5f, CONTROL);
        shapes.setColor(Color.WHITE);
        shapes.circle(FieldMatchInput.JOY_CX + (float) input.joystickX() * 55f,
                FieldMatchInput.JOY_CY + (float) input.joystickY() * 55f, 20f, 24);

        float holdX = input.holdX();
        if (input.held()) {
            shapes.setColor(CONTROL_LIVE);
            shapes.circle(holdX, FieldMatchInput.HOLD_CY, FieldMatchInput.HOLD_RADIUS, 40);
        }
        ShapeKit.ring(shapes, holdX, FieldMatchInput.HOLD_CY, FieldMatchInput.HOLD_RADIUS, 5f,
                input.held() ? Color.WHITE : CONTROL);
    }

    // ------------------------------------------------------------------ HUD pass

    /**
     * Draws the field page's text: mode/room, the shared three readouts, the metric pose the
     * simulator is reporting, the control legend and the quit label. Text only - every shape is
     * already in the world pass.
     */
    static void drawHud(PageContext ctx, PlayerView view, RoomFlow roomFlow, SessionInfo session,
                        MatchQuit quit, FieldMatchInput input, float ticksPerSecond,
                        float quitX, float quitTop, float quitW, float quitH) {
        float w = ctx.worldWidth;
        float m = UiTheme.MARGIN;

        UiDraw.text(ctx.batch, ctx.fonts.monoBig, "FIELD MATCH", m + 2f, 136f,
                UiTheme.ACCENT, 2.5f);

        String modeLine = roomFlow.lobbyModeLabel(session == null ? null : session.playerId);
        right(ctx, ctx.fonts.mono, modeLine, w - m, 136f, UiTheme.MUTED, 1f);
        String roomLine = "ROOM  " + (roomFlow.roomId() == null ? "----" : roomFlow.roomId());
        right(ctx, ctx.fonts.mono, roomLine, w - m, 168f, UiTheme.MUTED, 1f);

        String time = view == null ? "--" : String.format(Locale.ROOT, "%.1f",
                view.remainingTicks / Math.max(1f, ticksPerSecond));
        ctx.widgets.centered(ctx.fonts.displayMid, time, w / 2f, 24f, UiTheme.TEXT, 1f);

        UiDraw.text(ctx.batch, ctx.fonts.mono, "WASD / ARROWS  MOVE", m, 174f,
                UiTheme.MUTED, 1f);
        UiDraw.text(ctx.batch, ctx.fonts.mono, "Q / E  TURN", m, 202f, UiTheme.MUTED, 1f);
        UiDraw.text(ctx.batch, ctx.fonts.mono, "SPACE / RIGHT BUTTON  HOLD", m, 230f,
                UiTheme.MUTED, 1f);
        UiDraw.text(ctx.batch, ctx.fonts.mono, "TOUCH LEFT RING  MOVE", m, 258f,
                UiTheme.MUTED, 1f);

        String marks = "MARKS  " + (view == null ? "-" : view.marks);
        String delivered = "DELIVERED  " + (view == null ? "-" : view.deliveredCount);
        String exits = "EXITS  " + (view == null ? "-" : view.exitsOpen ? "OPEN" : "CLOSED");
        right(ctx, ctx.fonts.mono, marks, w - m, 174f, UiTheme.TEXT, 1f);
        right(ctx, ctx.fonts.mono, delivered, w - m, 202f, UiTheme.TEXT, 1f);
        right(ctx, ctx.fonts.mono, exits, w - m, 230f, UiTheme.TEXT, 1f);

        // Bottom-anchored readouts use y-up baselines so they sit on the controls on any aspect.
        UiDraw.text(ctx.batch, ctx.fonts.mono, "MOVE",
                FieldMatchInput.JOY_CX - UiDraw.width(ctx.fonts.mono, "MOVE", 1f) / 2f,
                topForWorldY(FieldMatchInput.JOY_CY, ctx.fonts.mono), UiTheme.MUTED, 1f);
        String holdLabel = input.held() ? "HOLDING" : "HOLD";
        UiDraw.text(ctx.batch, ctx.fonts.mono, holdLabel,
                input.holdX() - UiDraw.width(ctx.fonts.mono, holdLabel, 1f) / 2f,
                topForWorldY(FieldMatchInput.HOLD_CY, ctx.fonts.mono), UiTheme.MUTED, 1f);

        String scaleLabel = "1 M";
        UiDraw.text(ctx.batch, ctx.fonts.mono, scaleLabel,
                w - m - UiDraw.width(ctx.fonts.mono, scaleLabel, 1f) / 2f,
                topForWorldY(SCALE_BAR_WORLD_Y - 24f, ctx.fonts.mono), UiTheme.MUTED, 1f);

        String pose = String.format(Locale.ROOT, "SIM POSE  %.1f m , %.1f m   HEADING %d\u00b0",
                input.x(), input.y(), Math.round(Math.toDegrees(input.headingRad())));
        String fitted = UiDraw.fit(ctx.fonts.mono, pose, w - 2f * m, 1f);
        UiDraw.text(ctx.batch, ctx.fonts.mono, fitted,
                (w - UiDraw.width(ctx.fonts.mono, fitted, 1f)) / 2f,
                topForWorldY(310f, ctx.fonts.mono), UiTheme.TEXT_SOFT, 1f);

        String quitLabel = quit.active() ? "LEAVING..." : "QUIT MATCH";
        float baseline = quitTop + (quitH - UiDraw.capHeight(ctx.fonts.mono)) / 2f;
        UiDraw.text(ctx.batch, ctx.fonts.mono, quitLabel,
                quitX + (quitW - UiDraw.width(ctx.fonts.mono, quitLabel, 1.5f)) / 2f,
                baseline, Color.WHITE, 1.5f);
    }

    /** Right-aligns a string on the page's right margin. */
    private static void right(PageContext ctx, com.badlogic.gdx.graphics.g2d.BitmapFont font,
                              String text, float rightX, float top, Color color, float tracking) {
        UiDraw.text(ctx.batch, font, text,
                rightX - UiDraw.width(font, text, tracking), top, color, tracking);
    }

    /** Converts a y-up world position into {@code UiDraw.text}'s top-based coordinate. */
    private static float topForWorldY(float worldY, com.badlogic.gdx.graphics.g2d.BitmapFont font) {
        return UiTheme.H - worldY + UiDraw.capHeight(font) / 2f;
    }
}
