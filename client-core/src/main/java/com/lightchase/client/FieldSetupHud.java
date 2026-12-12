package com.lightchase.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.lightchase.client.field.FieldDrawFlow;

/**
 * Procedural texture generator and animated HUD renderer for the field setup screen.
 *
 * <p>Every visual transition — appearance, disappearance, label swaps, color shifts, hold fills,
 * confirmation pips, and scale readouts — is interpolated continuously so no hard cut ever appears.
 */
final class FieldSetupHud {

    /** Live HUD state passed from {@link FieldDemoPage} each frame. */
    static final class Frame {
        float worldW = UiTheme.W;
        float worldH = UiTheme.H;
        float entranceAlpha = 1f;
        float clockSeconds;

        boolean hasRoom;
        boolean isDrawer = true;
        FieldDrawFlow.Stage stage = FieldDrawFlow.Stage.NONE;
        boolean boundaryWalking;
        boolean boundaryNearStart;
        boolean wallMode;
        boolean wallSelected;
        int selectedWallCount;
        int wallPointCount;

        float actionVis = 1f;
        float wallVis;
        float cancelWallVis;
        float confirmVis;
        float wallModeT;
        float deleteModeT;
        float tallyRight = FieldSetupTheme.tallyRightTarget(UiTheme.W, false);

        float actionProgress;
        float wallProgress;
        float cancelWallProgress;
        float confirmProgress;
        float stepBackWash;

        float actionFlash;
        float wallFlash;
        float cancelWallFlash;
        float confirmFlash;

        boolean actionEnabled = true;
        boolean wallEnabled = true;
        boolean cancelWallEnabled = true;
        boolean confirmEnabled = true;

        String actionLabel = "";
        float actionLabelAlpha = 1f;
        String wallLabel = "";
        float wallLabelAlpha = 1f;
        String cancelWallLabel = "CANCEL WALL";
        float cancelWallLabelAlpha = 1f;
        String confirmLabel = "";
        float confirmLabelAlpha = 1f;

        final float[] stepGlow = new float[3];
        final float[] pipFill = new float[2];
        final float[] pipPulse = new float[2];

        TextFade directiveFade;
        TextFade roleFade;
        TextFade tallyFade;
        TextFade scaleFade;
        float scaleBarPx = 80f;
    }

    private Texture grainTex;
    private Texture glowTex;
    private boolean texturesAttempted;

    private final Color tmpA = new Color();
    private final Color tmpB = new Color();
    private final Color tmpC = new Color();

    void ensureTextures() {
        if (texturesAttempted || Gdx.gl == null) {
            return;
        }
        texturesAttempted = true;
        grainTex = buildGrainTexture(128);
        glowTex = buildRadialGlowTexture(64);
    }

    void dispose() {
        if (grainTex != null) {
            grainTex.dispose();
            grainTex = null;
        }
        if (glowTex != null) {
            glowTex.dispose();
            glowTex = null;
        }
        texturesAttempted = false;
    }

    /** Draws subtle tileable slate grain and soft radial halos on the canvas layer. */
    void drawCanvasAtmosphere(Batch batch, float worldW, float worldH, float entranceAlpha,
                              float penX, float penY, boolean showPenHalo, Color penColor,
                              float startX, float startY, boolean showStartHalo,
                              float closeZoneLit, float pulseSeconds) {
        ensureTextures();
        if (grainTex == null && glowTex == null) {
            return;
        }
        if (grainTex != null) {
            batch.setColor(1f, 1f, 1f, 0.032f * entranceAlpha);
            batch.draw(grainTex, 0f, 0f, worldW, worldH, 0f, 0f,
                    worldW / 128f, worldH / 128f);
        }
        if (glowTex != null && showStartHalo) {
            float pulse = 0.78f + 0.22f * (float) Math.sin(pulseSeconds * 3.4f);
            UiAnim.mix(tmpA, FieldSetupTheme.BOUNDARY_INK, FieldSetupTheme.BOUNDARY_CLOSE, closeZoneLit);
            float radius = UiAnim.lerp(42f, 64f, closeZoneLit) * pulse;
            batch.setColor(tmpA.r, tmpA.g, tmpA.b, (0.28f + 0.24f * closeZoneLit) * entranceAlpha);
            batch.draw(glowTex, startX - radius, startY - radius, radius * 2f, radius * 2f);
        }
        if (glowTex != null && showPenHalo && penColor != null) {
            float radius = 34f;
            batch.setColor(penColor.r, penColor.g, penColor.b, 0.34f * entranceAlpha);
            batch.draw(glowTex, penX - radius, penY - radius, radius * 2f, radius * 2f);
        }
        batch.setColor(Color.WHITE);
    }

    /** Draws corner framing brackets, top telemetry cards, and bottom drafting dock shapes. */
    void drawSurfaces(ShapeRenderer shapes, Frame f) {
        float a = f.entranceAlpha;
        if (a <= 0.01f) {
            return;
        }
        drawCornerBrackets(shapes, f.worldW, f.worldH, a);
        drawPhaseBeaconShapes(shapes, f, a);
        drawScaleBarShapes(shapes, f, a);
        drawTallyChipShapes(shapes, f, a);
        if (f.hasRoom) {
            drawLeaveRoomBacking(shapes, f.worldW, a);
        }
        drawDockShapes(shapes, f, a);
    }

    /** Draws all crisp HUD labels, stepper text, directives, tally digits, and capsule captions. */
    void drawText(Batch batch, UiFonts fonts, Frame f) {
        float a = f.entranceAlpha;
        if (a <= 0.01f) {
            return;
        }
        drawPhaseBeaconText(batch, fonts, f, a);
        drawScaleBarText(batch, fonts, f, a);
        drawTallyChipText(batch, fonts, f, a);
        drawDockText(batch, fonts, f, a);
        batch.setColor(Color.WHITE);
    }

    // ---- Corner Framing Brackets ---------------------------------------------------------

    private void drawCornerBrackets(ShapeRenderer shapes, float w, float h, float alpha) {
        float inset = FieldSetupTheme.BRACKET_INSET;
        float arm = FieldSetupTheme.BRACKET_ARM;
        float t = 1.5f;
        tmpA.set(FieldSetupTheme.HAIRLINE);
        tmpA.a = 0.55f * alpha;
        shapes.setColor(tmpA);

        // Top-left, top-right, bottom-left, bottom-right L-ticks
        shapes.rect(inset, h - inset - t, arm, t);
        shapes.rect(inset, h - inset - arm, t, arm);

        shapes.rect(w - inset - arm, h - inset - t, arm, t);
        shapes.rect(w - inset - t, h - inset - arm, t, arm);

        shapes.rect(inset, inset, arm, t);
        shapes.rect(inset, inset, t, arm);

        shapes.rect(w - inset - arm, inset, arm, t);
        shapes.rect(w - inset - t, inset, t, arm);
    }

    // ---- Phase Beacon (Top-Left) ---------------------------------------------------------

    private void drawPhaseBeaconShapes(ShapeRenderer shapes, Frame f, float alpha) {
        float bx = FieldSetupTheme.BEACON_X;
        float by = FieldSetupTheme.beaconBottom(f.worldH);
        float bw = FieldSetupTheme.BEACON_W;
        float bh = FieldSetupTheme.BEACON_H;
        float slideY = (1f - alpha) * 10f;
        by += slideY;

        tmpA.set(FieldSetupTheme.SLATE_SURFACE);
        tmpA.a *= alpha;
        ShapeKit.rounded(shapes, bx, by, bw, bh, FieldSetupTheme.BEACON_RADIUS, tmpA);

        // Border shifts tint with active stage (boundary amber -> wall coral -> ready cerulean)
        stageAccent(tmpB, f);
        UiAnim.mix(tmpC, FieldSetupTheme.HAIRLINE, tmpB, 0.45f);
        tmpC.a = 0.85f * alpha;
        ShapeKit.roundedOutline(shapes, bx, by, bw, bh, FieldSetupTheme.BEACON_RADIUS, 1.5f, tmpC);

        // 3 Step pills on Row 1
        float pillH = 24f;
        float pillY = by + bh - 12f - pillH;
        float pillX = bx + 16f;
        float[] pillWidths = {168f, 132f, 120f};
        float connectorW = 18f;
        Color[] stepColors = {
                FieldSetupTheme.BOUNDARY_INK,
                FieldSetupTheme.WALL_INK,
                FieldSetupTheme.CONFIRM_GLOW
        };

        for (int i = 0; i < 3; i++) {
            float pw = pillWidths[i];
            float glow = UiAnim.clamp01(f.stepGlow[i]);
            UiAnim.mix(tmpA, FieldSetupTheme.SLATE_ELEVATED, stepColors[i], glow * 0.24f);
            tmpA.a = alpha;
            ShapeKit.capsule(shapes, pillX, pillY, pw, pillH, tmpA);

            // Leading indicator dot inside pill
            UiAnim.mix(tmpB, FieldSetupTheme.TEXT_MUTED, stepColors[i], glow);
            tmpB.a = alpha;
            shapes.setColor(tmpB);
            shapes.circle(pillX + 13f, pillY + pillH / 2f, 3.5f + 1.2f * glow, 14);

            if (i < 2) {
                float cx = pillX + pw + 3f;
                float cy = pillY + pillH / 2f - 1f;
                UiAnim.mix(tmpC, FieldSetupTheme.HAIRLINE, stepColors[i], glow * 0.7f);
                tmpC.a = alpha;
                shapes.setColor(tmpC);
                shapes.rect(cx, cy, connectorW - 6f, 2f);
            }
            pillX += pw + connectorW;
        }

        // Role badge on right of Row 1
        float roleX = bx + bw - 130f;
        float roleW = 114f;
        UiAnim.mix(tmpA, FieldSetupTheme.SLATE_ELEVATED, tmpB, f.isDrawer ? 0.16f : 0.08f);
        tmpA.a = alpha;
        ShapeKit.capsule(shapes, roleX, pillY, roleW, pillH, tmpA);
    }

    private void drawPhaseBeaconText(Batch batch, UiFonts fonts, Frame f, float alpha) {
        float bx = FieldSetupTheme.BEACON_X;
        float slideTop = (1f - alpha) * -10f;
        float row1Top = FieldSetupTheme.BEACON_TOP + 15f + slideTop;
        float row2Top = FieldSetupTheme.BEACON_TOP + 50f + slideTop;

        String[] labels = {"01 BOUNDARY", "02 WALLS", "03 READY"};
        float[] pillWidths = {168f, 132f, 120f};
        float connectorW = 18f;
        float pillX = bx + 16f;
        for (int i = 0; i < 3; i++) {
            float glow = UiAnim.clamp01(f.stepGlow[i]);
            UiAnim.mix(tmpA, FieldSetupTheme.TEXT_MUTED, FieldSetupTheme.TEXT_PRIMARY, glow);
            tmpA.a = alpha;
            UiDraw.text(batch, fonts.mono, labels[i], pillX + 23f, row1Top, tmpA, 0.25f);
            pillX += pillWidths[i] + connectorW;
        }

        if (f.roleFade != null && f.roleFade.visible()) {
            float roleX = bx + FieldSetupTheme.BEACON_W - 130f;
            float roleW = 114f;
            String roleText = f.roleFade.shown();
            float rw = UiDraw.width(fonts.mono, roleText, 0.5f);
            UiAnim.mix(tmpA, FieldSetupTheme.TEXT_MUTED, FieldSetupTheme.TEXT_PRIMARY,
                    f.isDrawer ? 0.9f : 0.65f);
            tmpA.a = alpha * f.roleFade.alpha();
            UiDraw.text(batch, fonts.mono, roleText, roleX + (roleW - rw) / 2f, row1Top, tmpA, 0.5f);
        }

        if (f.directiveFade != null && f.directiveFade.visible()) {
            String msg = UiDraw.fit(fonts.mono, f.directiveFade.shown(),
                    FieldSetupTheme.BEACON_W - 32f, 0.6f);
            tmpA.set(FieldSetupTheme.TEXT_PRIMARY);
            tmpA.a = alpha * f.directiveFade.alpha();
            UiDraw.text(batch, fonts.mono, msg, bx + 16f, row2Top, tmpA, 0.6f);
        }
    }

    // ---- Scale Bar (below Phase Beacon) --------------------------------------------------

    private void drawScaleBarShapes(ShapeRenderer shapes, Frame f, float alpha) {
        float sx = FieldSetupTheme.SCALE_X;
        float sy = f.worldH - FieldSetupTheme.SCALE_TOP - 14f;
        float len = Math.max(30f, f.scaleBarPx);

        tmpA.set(FieldSetupTheme.TEXT_MUTED);
        tmpA.a = 0.72f * alpha;
        shapes.setColor(tmpA);
        shapes.rect(sx, sy, len, 2f);
        shapes.rect(sx, sy - 4f, 2f, 10f);
        shapes.rect(sx + len - 2f, sy - 4f, 2f, 10f);
    }

    private void drawScaleBarText(Batch batch, UiFonts fonts, Frame f, float alpha) {
        if (f.scaleFade == null || !f.scaleFade.visible()) {
            return;
        }
        float sx = FieldSetupTheme.SCALE_X + Math.max(30f, f.scaleBarPx) + 10f;
        float top = FieldSetupTheme.SCALE_TOP + 2f;
        tmpA.set(FieldSetupTheme.TEXT_MUTED);
        tmpA.a = 0.85f * alpha * f.scaleFade.alpha();
        UiDraw.text(batch, fonts.mono, f.scaleFade.shown(), sx, top, tmpA, 0.8f);
    }

    // ---- Top-Right Sync Tally Chip & Leave Room Backing ----------------------------------

    private void drawTallyChipShapes(ShapeRenderer shapes, Frame f, float alpha) {
        float w = FieldSetupTheme.TALLY_W;
        float h = FieldSetupTheme.TALLY_H;
        float x = f.tallyRight - w;
        float y = FieldSetupTheme.tallyBottom(f.worldH) + (1f - alpha) * 10f;

        tmpA.set(FieldSetupTheme.SLATE_SURFACE);
        tmpA.a *= alpha;
        ShapeKit.rounded(shapes, x, y, w, h, FieldSetupTheme.TALLY_RADIUS, tmpA);

        float bothLit = Math.min(f.pipFill[0], f.pipFill[1]);
        UiAnim.mix(tmpB, FieldSetupTheme.HAIRLINE, FieldSetupTheme.CONFIRM_GLOW, 0.25f + 0.65f * bothLit);
        tmpB.a = 0.85f * alpha;
        ShapeKit.roundedOutline(shapes, x, y, w, h, FieldSetupTheme.TALLY_RADIUS, 1.5f, tmpB);

        // Two confirmation pips
        float pipY = y + h / 2f;
        for (int i = 0; i < 2; i++) {
            float px = x + 98f + i * 26f;
            float fill = UiAnim.clamp01(f.pipFill[i]);
            float pulse = UiAnim.clamp01(f.pipPulse[i]);

            if (pulse > 0.01f) {
                tmpC.set(FieldSetupTheme.CONFIRM_GLOW);
                tmpC.a = 0.45f * pulse * alpha;
                shapes.setColor(tmpC);
                shapes.circle(px, pipY, 9f + 8f * (1f - pulse), 20);
            }

            tmpA.set(FieldSetupTheme.SLATE_ELEVATED);
            tmpA.a = alpha;
            shapes.setColor(tmpA);
            shapes.circle(px, pipY, 8.5f, 20);

            if (fill > 0.01f) {
                UiAnim.mix(tmpB, FieldSetupTheme.CONFIRM_BLUE, FieldSetupTheme.CONFIRM_GLOW, fill);
                tmpB.a = fill * alpha;
                shapes.setColor(tmpB);
                shapes.circle(px, pipY, 8.5f * fill, 20);

                tmpC.set(FieldSetupTheme.TEXT_PRIMARY);
                tmpC.a = fill * alpha;
                shapes.setColor(tmpC);
                shapes.circle(px, pipY, 3.2f * fill, 16);
            }
        }
    }

    private void drawTallyChipText(Batch batch, UiFonts fonts, Frame f, float alpha) {
        float x = f.tallyRight - FieldSetupTheme.TALLY_W;
        float top = FieldSetupTheme.TALLY_TOP + 18f + (1f - alpha) * -10f;
        tmpA.set(FieldSetupTheme.TEXT_MUTED);
        tmpA.a = alpha;
        UiDraw.text(batch, fonts.mono, "SYNC", x + 16f, top, tmpA, 1.0f);

        if (f.tallyFade != null && f.tallyFade.visible()) {
            String txt = f.tallyFade.shown();
            float tw = UiDraw.width(fonts.mono, txt, 1f);
            float lit = Math.max(f.pipFill[0], f.pipFill[1]);
            UiAnim.mix(tmpB, FieldSetupTheme.TEXT_MUTED, FieldSetupTheme.TEXT_PRIMARY, 0.5f + 0.5f * lit);
            tmpB.a = alpha * f.tallyFade.alpha();
            UiDraw.text(batch, fonts.mono, txt, x + FieldSetupTheme.TALLY_W - 16f - tw, top, tmpB, 1f);
        }
    }

    private void drawLeaveRoomBacking(ShapeRenderer shapes, float worldW, float alpha) {
        float x = worldW - UiTheme.MARGIN - Layout.QUIT_W;
        float y = FieldSetupTheme.tallyBottom(UiTheme.H);
        tmpA.set(FieldSetupTheme.SLATE_SURFACE);
        tmpA.a = 0.88f * alpha;
        ShapeKit.rounded(shapes, x, y, Layout.QUIT_W, Layout.QUIT_H, FieldSetupTheme.TALLY_RADIUS, tmpA);
        tmpB.set(FieldSetupTheme.HAIRLINE);
        tmpB.a = 0.8f * alpha;
        ShapeKit.roundedOutline(shapes, x, y, Layout.QUIT_W, Layout.QUIT_H, FieldSetupTheme.TALLY_RADIUS, 1.5f, tmpB);
    }

    // ---- Bottom Drafting Dock & Confirm/Delete Pod ---------------------------------------

    private void drawDockShapes(ShapeRenderer shapes, Frame f, float alpha) {
        float wm = UiAnim.smooth(f.wallModeT);

        // Slot 0: Boundary / Step Back
        if (f.actionVis > 0.02f) {
            float vis = f.actionVis * alpha;
            float x = FieldSetupTheme.BOUNDARY_X;
            float y = FieldSetupTheme.DOCK_BOTTOM - (1f - f.actionVis) * 14f;
            float w = FieldSetupTheme.boundaryWidth(f.wallModeT);
            float h = FieldSetupTheme.DOCK_H;

            UiAnim.mix(tmpA, FieldSetupTheme.BOUNDARY_INK, FieldSetupTheme.TEXT_MUTED, wm);
            if (f.boundaryNearStart && f.boundaryWalking) {
                UiAnim.mix(tmpA, FieldSetupTheme.BOUNDARY_INK, FieldSetupTheme.BOUNDARY_CLOSE, 0.85f);
            }
            float wash = Math.max(f.stepBackWash, f.actionFlash);
            drawInteractivePod(shapes, x, y, w, h, vis, f.actionEnabled,
                    f.actionProgress, wash, tmpA, FieldSetupTheme.SLATE_SURFACE);

            // Icon on left of capsule
            float ix = x + 28f;
            float iy = y + h / 2f;
            UiAnim.mix(tmpB, tmpA, FieldSetupTheme.TEXT_PRIMARY, wash * 0.8f);
            tmpB.a = (f.actionEnabled ? 0.95f : 0.45f) * vis;
            if (wm < 0.5f) {
                drawBoundaryIcon(shapes, ix, iy, tmpB);
            } else {
                drawStepBackIcon(shapes, ix, iy, tmpB);
            }
        }

        // Slot 3: Cancel Wall (only fades in during wallMode)
        if (f.cancelWallVis > 0.02f) {
            float vis = f.cancelWallVis * alpha;
            float x = FieldSetupTheme.CANCEL_WALL_X;
            float y = FieldSetupTheme.DOCK_BOTTOM - (1f - f.cancelWallVis) * 14f;
            float w = FieldSetupTheme.CANCEL_WALL_W;
            float h = FieldSetupTheme.DOCK_H;

            drawInteractivePod(shapes, x, y, w, h, vis, f.cancelWallEnabled,
                    f.cancelWallProgress, f.cancelWallFlash, FieldSetupTheme.DELETE_GLOW,
                    FieldSetupTheme.SLATE_SURFACE);

            tmpB.set(FieldSetupTheme.DELETE_GLOW);
            tmpB.a = vis * 0.9f;
            drawCancelIcon(shapes, x + 26f, y + h / 2f, tmpB);
        }

        // Slot 1: Add Wall / Save Wall
        if (f.wallVis > 0.02f) {
            float vis = f.wallVis * alpha;
            float x = FieldSetupTheme.wallX(f.wallModeT);
            float y = FieldSetupTheme.DOCK_BOTTOM - (1f - f.wallVis) * 14f;
            float w = FieldSetupTheme.WALL_W;
            float h = FieldSetupTheme.DOCK_H;

            drawInteractivePod(shapes, x, y, w, h, vis, f.wallEnabled,
                    f.wallProgress, f.wallFlash, FieldSetupTheme.WALL_INK,
                    FieldSetupTheme.SLATE_SURFACE);

            tmpB.set(FieldSetupTheme.WALL_INK);
            tmpB.a = (f.wallEnabled ? 0.95f : 0.45f) * vis;
            drawWallIcon(shapes, x + 28f, y + h / 2f, tmpB);
        }

        // Slot 2: Bottom-Right Contextual Confirm / Delete Pod
        if (f.confirmVis > 0.02f) {
            float vis = f.confirmVis * alpha;
            float x = FieldSetupTheme.confirmX(f.worldW);
            float y = FieldSetupTheme.DOCK_BOTTOM - (1f - f.confirmVis) * 14f;
            float w = FieldSetupTheme.CONFIRM_W;
            float h = FieldSetupTheme.CONFIRM_H;
            float del = UiAnim.smooth(f.deleteModeT);

            UiAnim.mix(tmpA, FieldSetupTheme.CONFIRM_BLUE, FieldSetupTheme.DELETE_RED, del);
            UiAnim.mix(tmpB, FieldSetupTheme.CONFIRM_GLOW, FieldSetupTheme.DELETE_GLOW, del);

            drawInteractivePod(shapes, x, y, w, h, vis, f.confirmEnabled,
                    f.confirmProgress, f.confirmFlash, tmpB, tmpA);

            tmpC.set(FieldSetupTheme.TEXT_PRIMARY);
            tmpC.a = vis * 0.95f;
            if (del < 0.5f) {
                drawConfirmIcon(shapes, x + 30f, y + h / 2f, tmpC);
            } else {
                drawDeleteIcon(shapes, x + 30f, y + h / 2f, tmpC);
            }
        }
    }

    private void drawInteractivePod(ShapeRenderer shapes, float x, float y, float w, float h,
                                    float alpha, boolean enabled, float progress, float wash,
                                    Color accentColor, Color bedColor) {
        float r = FieldSetupTheme.DOCK_RADIUS;
        float clampedAlpha = UiAnim.clamp01(alpha) * (enabled ? 1f : 0.55f);

        // Soft drop shadow
        tmpC.set(0.04f, 0.05f, 0.06f, 0.40f * clampedAlpha);
        ShapeKit.rounded(shapes, x, y - 3f, w, h, r, tmpC);

        // Base capsule bed
        UiAnim.mix(tmpC, bedColor, Color.WHITE, UiAnim.clamp01(wash) * 0.85f);
        tmpC.a = bedColor.a * clampedAlpha;
        ShapeKit.rounded(shapes, x, y, w, h, r, tmpC);

        // Hold fill pouring left-to-right clipped strictly to the rounded outline
        if (progress > 0.005f) {
            UiAnim.mix(tmpC, accentColor, Color.WHITE, 0.18f + 0.55f * wash);
            tmpC.a = 0.36f * clampedAlpha;
            leftToRightRoundedFill(shapes, x, y, w, h, r, progress, tmpC);

            // Crisp bright progress bar along bottom inside edge
            float barW = Math.max(0f, (w - 2f * r) * UiAnim.clamp01(progress));
            if (barW > 1f) {
                tmpC.set(accentColor);
                tmpC.a = 0.95f * clampedAlpha;
                shapes.setColor(tmpC);
                shapes.rect(x + r, y + 3f, barW, 3.5f);
            }
        }

        // Border stroke
        UiAnim.mix(tmpC, accentColor, Color.WHITE, UiAnim.clamp01(Math.max(wash, progress * 0.4f)));
        tmpC.a = (enabled ? 0.90f : 0.45f) * clampedAlpha;
        ShapeKit.roundedOutline(shapes, x, y, w, h, r, 2f, tmpC);
    }

    private void drawDockText(Batch batch, UiFonts fonts, Frame f, float alpha) {
        float textTopOffset = (FieldSetupTheme.DOCK_H - UiDraw.capHeight(fonts.mono)) / 2f;

        if (f.actionVis > 0.02f && f.actionLabel != null && !f.actionLabel.isEmpty()) {
            float vis = f.actionVis * f.actionLabelAlpha * alpha * (f.actionEnabled ? 1f : 0.55f);
            float x = FieldSetupTheme.BOUNDARY_X;
            float w = FieldSetupTheme.boundaryWidth(f.wallModeT);
            float slide = (1f - f.actionVis) * 14f;
            float top = f.worldH - FieldSetupTheme.DOCK_BOTTOM - FieldSetupTheme.DOCK_H + textTopOffset + slide;
            drawPodLabel(batch, fonts, f.actionLabel, x + 48f, w - 62f, top, vis,
                    Math.max(f.stepBackWash, f.actionFlash));
        }

        if (f.cancelWallVis > 0.02f && f.cancelWallLabel != null && !f.cancelWallLabel.isEmpty()) {
            float vis = f.cancelWallVis * f.cancelWallLabelAlpha * alpha;
            float x = FieldSetupTheme.CANCEL_WALL_X;
            float w = FieldSetupTheme.CANCEL_WALL_W;
            float slide = (1f - f.cancelWallVis) * 14f;
            float top = f.worldH - FieldSetupTheme.DOCK_BOTTOM - FieldSetupTheme.DOCK_H + textTopOffset + slide;
            drawPodLabel(batch, fonts, f.cancelWallLabel, x + 42f, w - 50f, top, vis, f.cancelWallFlash);
        }

        if (f.wallVis > 0.02f && f.wallLabel != null && !f.wallLabel.isEmpty()) {
            float vis = f.wallVis * f.wallLabelAlpha * alpha * (f.wallEnabled ? 1f : 0.55f);
            float x = FieldSetupTheme.wallX(f.wallModeT);
            float w = FieldSetupTheme.WALL_W;
            float slide = (1f - f.wallVis) * 14f;
            float top = f.worldH - FieldSetupTheme.DOCK_BOTTOM - FieldSetupTheme.DOCK_H + textTopOffset + slide;
            drawPodLabel(batch, fonts, f.wallLabel, x + 48f, w - 62f, top, vis, f.wallFlash);
        }

        if (f.confirmVis > 0.02f && f.confirmLabel != null && !f.confirmLabel.isEmpty()) {
            float vis = f.confirmVis * f.confirmLabelAlpha * alpha * (f.confirmEnabled ? 1f : 0.55f);
            float x = FieldSetupTheme.confirmX(f.worldW);
            float w = FieldSetupTheme.CONFIRM_W;
            float slide = (1f - f.confirmVis) * 14f;
            float top = f.worldH - FieldSetupTheme.DOCK_BOTTOM - FieldSetupTheme.DOCK_H + textTopOffset + slide;
            drawPodLabel(batch, fonts, f.confirmLabel, x + 52f, w - 68f, top, vis, f.confirmFlash);
        }
    }

    private void drawPodLabel(Batch batch, UiFonts fonts, String label, float areaX, float areaW,
                              float top, float alpha, float wash) {
        if (alpha <= 0.01f) {
            return;
        }
        String fitted = UiDraw.fit(fonts.mono, label, areaW, 0.45f);
        float tw = UiDraw.width(fonts.mono, fitted, 0.45f);
        UiAnim.mix(tmpA, FieldSetupTheme.TEXT_PRIMARY, FieldSetupTheme.SLATE_BG, UiAnim.clamp01(wash) * 0.7f);
        tmpA.a = alpha;
        UiDraw.text(batch, fonts.mono, fitted, areaX + Math.max(0f, (areaW - tw) / 2f), top, tmpA, 0.45f);
    }

    // ---- Geometric Vector Icons (ShapeRenderer) ------------------------------------------

    private static void drawBoundaryIcon(ShapeRenderer shapes, float cx, float cy, Color c) {
        shapes.setColor(c);
        float r = 8f;
        float[] px = {cx, cx + r, cx + r * 0.65f, cx - r * 0.75f};
        float[] py = {cy + r, cy + r * 0.15f, cy - r * 0.85f, cy - r * 0.45f};
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            shapes.rectLine(px[i], py[i], px[j], py[j], 2.2f);
        }
        for (int i = 0; i < 4; i++) {
            shapes.circle(px[i], py[i], 2.4f, 10);
        }
    }

    private static void drawWallIcon(ShapeRenderer shapes, float cx, float cy, Color c) {
        shapes.setColor(c);
        float[] px = {cx - 8f, cx - 1f, cx + 8f};
        float[] py = {cy - 6f, cy + 6f, cy - 2f};
        shapes.rectLine(px[0], py[0], px[1], py[1], 2.6f);
        shapes.rectLine(px[1], py[1], px[2], py[2], 2.6f);
        for (int i = 0; i < 3; i++) {
            shapes.circle(px[i], py[i], 3f, 12);
        }
    }

    private static void drawStepBackIcon(ShapeRenderer shapes, float cx, float cy, Color c) {
        shapes.setColor(c);
        shapes.rectLine(cx - 7f, cy, cx + 7f, cy, 2.4f);
        shapes.rectLine(cx - 7f, cy, cx - 1f, cy + 5.5f, 2.4f);
        shapes.rectLine(cx - 7f, cy, cx - 1f, cy - 5.5f, 2.4f);
    }

    private static void drawCancelIcon(ShapeRenderer shapes, float cx, float cy, Color c) {
        shapes.setColor(c);
        shapes.rectLine(cx - 6f, cy - 6f, cx + 6f, cy + 6f, 2.4f);
        shapes.rectLine(cx - 6f, cy + 6f, cx + 6f, cy - 6f, 2.4f);
    }

    private static void drawConfirmIcon(ShapeRenderer shapes, float cx, float cy, Color c) {
        shapes.setColor(c);
        shapes.rectLine(cx - 7f, cy - 1f, cx - 2f, cy - 6f, 2.6f);
        shapes.rectLine(cx - 2f, cy - 6f, cx + 8f, cy + 6f, 2.6f);
    }

    private static void drawDeleteIcon(ShapeRenderer shapes, float cx, float cy, Color c) {
        shapes.setColor(c);
        // Struck-through wall segment glyph
        shapes.rectLine(cx - 8f, cy, cx + 8f, cy, 2.6f);
        shapes.circle(cx - 8f, cy, 2.6f, 10);
        shapes.circle(cx + 8f, cy, 2.6f, 10);
        shapes.rectLine(cx - 6f, cy - 7f, cx + 6f, cy + 7f, 2.2f);
    }

    // ---- Analytical Rounded-Rect Left-to-Right Clip Fill ---------------------------------

    private static void leftToRightRoundedFill(ShapeRenderer shapes, float x, float y, float w, float h,
                                               float radius, float progress01, Color color) {
        float r = Math.max(0f, Math.min(radius, Math.min(w, h) / 2f));
        float fillW = Math.max(0f, Math.min(1f, progress01)) * w;
        if (fillW <= 0.5f) {
            return;
        }
        shapes.setColor(color);
        int slices = 28;
        float sliceW = fillW / slices;
        for (int i = 0; i < slices; i++) {
            float sx = x + i * sliceW;
            float midX = sx + sliceW * 0.5f;
            float insetY = 0f;
            if (midX < x + r) {
                float dx = (x + r) - midX;
                insetY = r - (float) Math.sqrt(Math.max(0f, r * r - dx * dx));
            } else if (midX > x + w - r) {
                float dx = midX - (x + w - r);
                insetY = r - (float) Math.sqrt(Math.max(0f, r * r - dx * dx));
            }
            float sh = Math.max(0f, h - 2f * insetY);
            if (sh > 0.5f) {
                shapes.rect(sx, y + insetY, sliceW + 0.5f, sh);
            }
        }
    }

    private static void stageAccent(Color out, Frame f) {
        if (f.wallSelected) {
            out.set(FieldSetupTheme.DELETE_GLOW);
            return;
        }
        if (f.wallMode) {
            out.set(FieldSetupTheme.WALL_INK);
            return;
        }
        switch (f.stage) {
            case WALL_DRAWING, WALL_REVIEW, WALL_CONFIRMING -> out.set(FieldSetupTheme.WALL_INK);
            case READY -> out.set(FieldSetupTheme.CONFIRM_GLOW);
            default -> out.set(FieldSetupTheme.BOUNDARY_INK);
        }
    }

    // ---- Procedural Texture Generators ---------------------------------------------------

    private static Texture buildGrainTexture(int size) {
        Pixmap pm = new Pixmap(size, size, Pixmap.Format.RGBA8888);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                // Deterministic 2D hash — repeatable paper/slate grain, zero external assets
                int h = x * 374761393 + y * 668265263;
                h = (h ^ (h >>> 13)) * 1274126177;
                int v = (h >>> 24) & 0xFF;
                float lum = 0.42f + 0.58f * (v / 255f);
                pm.setColor(lum, lum, lum, 1f);
                pm.drawPixel(x, y);
            }
        }
        Texture tex = new Texture(pm);
        tex.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
        tex.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        pm.dispose();
        return tex;
    }

    private static Texture buildRadialGlowTexture(int size) {
        Pixmap pm = new Pixmap(size, size, Pixmap.Format.RGBA8888);
        float half = (size - 1) / 2f;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float dx = (x - half) / half;
                float dy = (y - half) / half;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                float a = d >= 1f ? 0f : (float) Math.pow(1f - d, 2.2);
                pm.setColor(1f, 1f, 1f, a);
                pm.drawPixel(x, y);
            }
        }
        Texture tex = new Texture(pm);
        tex.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        pm.dispose();
        return tex;
    }
}
