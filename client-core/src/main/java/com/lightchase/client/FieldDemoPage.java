package com.lightchase.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.viewport.Viewport;
import com.lightchase.client.field.FieldCoordinates;
import com.lightchase.client.field.FieldEditorState;
import com.lightchase.client.field.FieldClientState;
import com.lightchase.client.field.FieldHandles;
import com.lightchase.client.field.FieldHold;
import com.lightchase.client.field.FieldSector;
import com.lightchase.client.field.SimulatedFieldPoseSource;
import com.lightchase.client.field.WallSegments;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldReady;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeRoomPlayer;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldTarget;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;

import java.util.ArrayList;
import java.util.List;

/**
 * The field page, drawn with the lobby's language: masthead, one white rule, white chips with a
 * 19 / 30 label and value, a navy primary button, underlined secondary actions.
 *
 * <p>Still a bypass - the classic flow is untouched - but every colour, size and inset comes from
 * {@link UiTheme} and {@link UiDraw}, so a field screen reads as the same product as the lobby.
 */
final class FieldDemoPage {

    private static final float CHIP_H = 76f;
    private static final float CHIP_W = 296f;
    private static final float CHIP_GAP = 44f;
    private static final Color SELF_RED = new Color(0.68f, 0.23f, 0.23f, 1f);
    private static final Color POLICE_BLUE = new Color(0.20f, 0.42f, 0.62f, 1f);

    /** The bundled rules, so the editor checks the same limits the server will. */
    private final FieldRules rules = com.lightchase.data.FieldDataFiles.bundledRules();
    private FieldEditorState editor = new FieldEditorState();
    private final SimulatedFieldPoseSource pose = new SimulatedFieldPoseSource(0L);
    private final List<PointMm> pending = new ArrayList<>();
    private boolean active;
    private boolean matchView;
    private boolean touchedLastFrame;
    /** The fit used by the last frame, so a finger can be mapped back into metres. */
    private FieldCoordinates.Fit lastFit;
    /** The handle currently under the finger, or null. */
    private FieldHandles.Hit drag;
    private String hint = "";
    private PointM blip;
    /** The same state object the real screen will use, fed from the local draft. */
    private final FieldClientState client = new FieldClientState();
    private long previewTick;

    boolean active() {
        return active;
    }

    void toggle() {
        active = !active;
        matchView = false;
        hint = active ? "TAP ADDS A CORNER" : "";
    }

    void handleInput(Viewport ui) {
        if (Gdx.input.isKeyJustPressed(Input.Keys.F4)) {
            demoRoom();
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.F5)) {
            toggleMatch();
        }
        if (matchView) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.F6)) {
                blip = blip == null ? new PointM(9.0, 7.0) : null;
                hint = blip == null ? "POLICE HIDDEN" : "POLICE VISIBLE";
            }
        } else {
            if (Gdx.input.isKeyJustPressed(Input.Keys.F2)) {
                hint = editor.closeBoundary() ? "RING CLOSED" : "NEED THREE CORNERS";
            }
            if (Gdx.input.isKeyJustPressed(Input.Keys.F3)) {
                editor.undo();
                hint = "UNDONE";
            }
            if (Gdx.input.isKeyJustPressed(Input.Keys.F8)) {
                hint = editor.deleteBoundaryPoint(editor.boundary().size() - 1)
                        ? "CORNER REMOVED" : "THREE CORNERS ARE THE MINIMUM";
            }
        }
        boolean touched = Gdx.input.isTouched();
        float uiX = Gdx.input.getX() / Math.max(1f, ui.getScreenWidth()) * ui.getWorldWidth();
        float uiY = (1f - Gdx.input.getY() / Math.max(1f, ui.getScreenHeight())) * ui.getWorldHeight();
        PointM metres = toMetres(ui, Gdx.input.getX(), Gdx.input.getY());

        if (touched && !touchedLastFrame) {
            drag = null;
            if (matchView) {
                pose.placeAt(metres.x(), metres.y());
                hint = "POSITION SET";
            } else if (lastFit != null) {
                drag = FieldHandles.at(editor.boundary(), editor.walls(), lastFit, uiX, uiY, 56f);
                if (drag.found()) {
                    hint = "DRAGGING " + drag;
                } else {
                    onTap(metres);
                }
            }
        } else if (touched && drag != null && drag.found() && lastFit != null) {
            moveHandle(FieldCoordinates.quantize(
                    FieldCoordinates.worldX(lastFit, uiX), FieldCoordinates.worldY(lastFit, uiY)));
        } else if (!touched && drag != null) {
            drag = null;
        }
        touchedLastFrame = touched;
    }

    /** Applies a drag to whichever handle was grabbed. */
    private void moveHandle(PointMm point) {
        switch (drag.kind) {
            case CORNER:
                editor.moveBoundaryPoint(drag.cornerIndex, point);
                break;
            case WALL_A:
                if (!editor.moveWallPoint(drag.wallId, false, point)) {
                    hint = "WALL HAS A DOOR - DELETE IT FIRST";
                }
                break;
            case WALL_B:
                if (!editor.moveWallPoint(drag.wallId, true, point)) {
                    hint = "WALL HAS A DOOR - DELETE IT FIRST";
                }
                break;
            default:
                break;
        }
    }

    private void onTap(PointM metres) {
        PointMm point = FieldCoordinates.quantize(metres.x(), metres.y());
        if (!editor.boundaryClosed()) {
            editor.addBoundaryPoint(point);
            hint = "CORNER ADDED";
            return;
        }
        pending.add(point);
        if (pending.size() == 2) {
            editor.addWall(pending.get(0), pending.get(1));
            pending.clear();
            hint = "WALL ADDED";
        } else {
            hint = "WALL START SET";
        }
    }

    private void toggleMatch() {
        if (!editor.boundaryClosed()) {
            hint = "CLOSE THE RING FIRST";
            return;
        }
        matchView = !matchView;
        if (matchView) {
            pose.start("LC_FIELD_REF_1");
            pose.setRole(Role.THIEF);
            pose.requestAlignment();
            pose.placeAt(2.0, 2.0);
            blip = null;
            publishPreview();
            hint = "TAP TO WALK";
        } else {
            pose.stop();
            blip = null;
            hint = "BACK TO EDITING";
        }
    }

    /** Feeds the state object the way a server would, so the page reads real contract types. */
    private void publishPreview() {
        FieldMap map = new FieldMap(editor.draft(), "preview-hash", new FieldGeometry(List.of()));
        ModeRoomState room = new ModeRoomState("R-FIELD", 1, RoomPhase.RUNNING, GameMode.FIELD,
                "p-self", 1, 1, "classic", "h", "h", map, rules, "m-preview", 0,
                List.of(new ModeRoomPlayer("p-self", Role.THIEF, true, "CONNECTED", false,
                        new FieldReady(PoseStatus.VALID, true, false))));
        client.applyRoom(room);
        client.applySnapshot(new FieldSnapshot(0, 0, snapshot(map)));
    }

    /** What the server would say this player can do where they stand. */
    private FieldInteraction previewInteraction(PointM self) {
        double reach = rules.interactionRangeM();
        String bestId = null;
        InteractionType bestType = null;
        double bestDistance = reach;
        for (MaterialSite site : editor.materials()) {
            if (site.pickup() != null) {
                double d = distance(self, site.pickup());
                if (d <= bestDistance) {
                    bestDistance = d;
                    bestId = site.id();
                    bestType = InteractionType.PICKUP;
                }
            }
            if (site.delivery() != null) {
                double d = distance(self, site.delivery());
                if (d < bestDistance) {
                    bestDistance = d;
                    bestId = site.id();
                    bestType = InteractionType.DELIVER;
                }
            }
        }
        if (bestId == null) {
            return new FieldInteraction(null, null, 0, rules.interactionTicks(), false,
                    FieldBlock.NO_TARGET);
        }
        return new FieldInteraction(new FieldTarget(bestType, bestId), null, 0,
                rules.interactionTicks(), false, FieldBlock.NONE);
    }

    private static double distance(PointM self, PointMm point) {
        return Math.hypot(self.x() - point.xMm() / 1000.0, self.y() - point.yMm() / 1000.0);
    }

    private FieldPlayerView snapshot(FieldMap map) {
        PointM self = pose.latest().position() == null ? new PointM(0, 0) : pose.latest().position();
        return new FieldPlayerView("m-preview", ++previewTick, 1, map.map() == null ? "" : "preview-hash",
                Role.THIEF, (int) Math.max(0, (180 - previewTick) * 30), 0, 0, false,
                new FieldSelf("p-self", self, PoseStatus.VALID, pose.latest().aimRad(),
                        AimStatus.NOT_APPLICABLE),
                blip == null ? null : new PoliceBlip(blip),
                null, List.of(),
                new FieldThief(null, Protection.NORMAL, 0, List.of(), List.of(),
                        previewInteraction(self)));
    }

    private void demoRoom() {
        FieldEditorState fresh = new FieldEditorState();
        fresh.addRectangleBoundary(new PointMm(0, 0), new PointMm(12000, 10000));
        fresh.addWall(new PointMm(6000, 0), new PointMm(6000, 4000));
        fresh.addDoor(new PointMm(6000, 1000), new PointMm(6000, 1900));
        editor = fresh;
        pending.clear();
        matchView = false;
        hint = "DEMO ROOM 12 x 10 M";
    }

    // ---- drawing -------------------------------------------------------------------------

    void draw(ShapeRenderer shapes, Batch batch, UiFonts fonts, Viewport ui) {
        ui.apply();
        float w = ui.getWorldWidth();

        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(ui.getCamera().combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(UiTheme.BG);
        shapes.rect(0, 0, w, ui.getWorldHeight());
        UiDraw.rule(shapes, UiTheme.MARGIN, UiTheme.RULE_TOP, w - 2 * UiTheme.MARGIN);
        UiDraw.rule(shapes, UiTheme.MARGIN, UiTheme.RULE2_TOP, w - 2 * UiTheme.MARGIN);

        drawChips(shapes, w);
        drawMap(shapes, w);
        ShapeKit.rounded(shapes, UiTheme.MARGIN, UiTheme.yFromTop(UiTheme.CTA_TOP, UiTheme.CTA_H),
                UiTheme.CTA_W, UiTheme.CTA_H, 8f, problem() == null ? UiTheme.TEXT : UiTheme.FAINT);
        UiDraw.underline(shapes, secondaryX(w), UiTheme.CTA_TOP + 34f, 132f);
        UiDraw.underline(shapes, secondaryX(w) + 196f, UiTheme.CTA_TOP + 34f, 78f);
        shapes.end();

        batch.setProjectionMatrix(ui.getCamera().combined);
        batch.begin();
        UiDraw.text(batch, fonts.display, "LIGHT · CHASE", UiTheme.MARGIN, UiTheme.TITLE_TOP,
                UiTheme.TEXT, 1.5f);
        UiDraw.text(batch, fonts.cta, matchView ? "FIELD MATCH" : "FIELD MAP", UiTheme.MARGIN,
                UiTheme.KICKER_TOP, UiTheme.ACCENT);
        drawChipText(batch, fonts, w);
        drawActionText(batch, fonts, w);
        if (matchView) {
            drawHoldLabel(batch, fonts, w);
        }
        String footer = problem() == null ? hint : problem();
        UiDraw.text(batch, fonts.mono, footer, UiTheme.MARGIN, UiTheme.FOOTER_TOP,
                problem() == null ? UiTheme.MUTED : UiTheme.ACCENT, 1f);
        batch.end();
    }

    private String problem() {
        return editor.firstProblem(rules);
    }

    private String[] chipLabels() {
        return matchView
                ? new String[] {"TIME", "MARKS", "DELIVERED"}
                : new String[] {"CORNERS", "WALLS", "RING"};
    }

    private String[] chipValues() {
        if (matchView) {
            return new String[] {
                    String.format(java.util.Locale.ROOT, "%.1f", client.secondsLeft()),
                    client.marks() + " / 3",
                    client.delivered() + " / 3"};
        }
        return new String[] {
                Integer.toString(editor.boundary().size()),
                Integer.toString(editor.walls().size()),
                problem() == null ? (editor.boundaryClosed() ? "CLOSED" : "OPEN") : "CHECK"};
    }

    private void drawChips(ShapeRenderer shapes, float w) {
        int count = chipValues().length;
        float x = w - UiTheme.MARGIN - CHIP_W;
        for (int i = count - 1; i >= 0; i--) {
            ShapeKit.rounded(shapes, x, UiTheme.yFromTop(UiTheme.COL1_TOP, CHIP_H), CHIP_W, CHIP_H, 18f, Color.WHITE);
            x -= CHIP_W + CHIP_GAP;
        }
    }

    private void drawChipText(Batch batch, UiFonts fonts, float w) {
        String[] labels = chipLabels();
        String[] values = chipValues();
        float x = w - UiTheme.MARGIN - CHIP_W;
        float pad = (CHIP_H - UiDraw.capHeight(fonts.mono) - UiDraw.capHeight(fonts.displaySmall)) / 3f;
        for (int i = values.length - 1; i >= 0; i--) {
            float labelW = UiDraw.width(fonts.mono, labels[i], 1f);
            UiDraw.text(batch, fonts.mono, labels[i], x + (CHIP_W - labelW) / 2f,
                    UiTheme.COL1_TOP + pad, UiTheme.ON_LIGHT, 1f);
            float valueW = UiDraw.width(fonts.displaySmall, values[i], 0.5f);
            UiDraw.text(batch, fonts.displaySmall, values[i], x + (CHIP_W - valueW) / 2f,
                    UiTheme.COL1_TOP + pad * 2f + UiDraw.capHeight(fonts.mono), UiTheme.ON_LIGHT, 0.5f);
            x -= CHIP_W + CHIP_GAP;
        }
    }

    private float secondaryX(float w) {
        return UiTheme.MARGIN + UiTheme.CTA_W + 96f;
    }

    /** The word on the hold button, centred under it, exactly as the server named the action. */
    private void drawHoldLabel(Batch batch, UiFonts fonts, float w) {
        String label = FieldHold.label(client.interaction());
        if (label.isEmpty()) {
            return;
        }
        float cx = w - UiTheme.MARGIN - 64f;
        float top = UiTheme.H - (UiTheme.H * 0.28f - 76f);
        float width = UiDraw.width(fonts.cta, label, 1.5f);
        UiDraw.text(batch, fonts.cta, label, cx - width / 2f, top,
                FieldHold.pressable(client.interaction()) ? UiTheme.TEXT : UiTheme.MUTED, 1.5f);
    }

    private void drawActionText(Batch batch, UiFonts fonts, float w) {
        String primary = matchView ? "BACK TO EDIT" : "WALK IT";
        float primaryW = UiDraw.width(fonts.cta, primary, 1.5f);
        UiDraw.text(batch, fonts.cta, primary,
                UiTheme.MARGIN + (UiTheme.CTA_W - primaryW) / 2f, UiTheme.CTA_TOP + 16f, UiTheme.ON_LIGHT, 1.5f);
        String first = matchView ? "POLICE" : "CLOSE RING";
        UiDraw.text(batch, fonts.mono, first, secondaryX(w), UiTheme.CTA_TOP + 16f, UiTheme.MUTED, 1f);
        String second = matchView ? "EDIT" : "UNDO";
        UiDraw.text(batch, fonts.mono, second, secondaryX(w) + 196f, UiTheme.CTA_TOP + 16f,
                UiTheme.MUTED, 1f);
    }

    private void drawMap(ShapeRenderer shapes, float w) {
        List<PointMm> ring = editor.boundary();
        if (ring.size() < 2) {
            return;
        }
        float bandTop = UiTheme.RULE_TOP + 64f;
        float bandBottom = UiTheme.RULE2_TOP - 40f;
        float bandH = bandBottom - bandTop;
        FieldCoordinates.Fit fit = FieldCoordinates.fit(ring, w, bandH, 48f);
        lastFit = fit;
        float lift = UiTheme.H - bandBottom;

        shapes.setColor(UiTheme.LINE);
        for (int i = 0; i < ring.size(); i++) {
            thickLine(shapes, fit, ring.get(i), ring.get((i + 1) % ring.size()), 2f, lift);
        }
        shapes.setColor(UiTheme.ACCENT);
        for (Wall wall : editor.walls()) {
            for (WallSegments.Piece piece : WallSegments.solid(wall)) {
                thickLine(shapes, fit, piece.a, piece.b, 6f, lift);
            }
        }
        shapes.setColor(UiTheme.TEXT);
        for (PointMm p : ring) {
            dot(shapes, fit, p, 5f, lift);
        }
        for (PointMm p : pending) {
            dot(shapes, fit, p, 7f, lift);
        }
        if (matchView) {
            drawBeam(shapes, fit, lift);
            drawHoldButton(shapes, w);
            drawMinimap(shapes, w, ring, fit, lift);
            if (blip != null) {
                shapes.setColor(POLICE_BLUE);
                dot(shapes, fit, new PointMm((int) (blip.x() * 1000), (int) (blip.y() * 1000)), 11f, lift);
            }
            PointM self = pose.latest().position();
            if (self != null) {
                shapes.setColor(SELF_RED);
                dot(shapes, fit, new PointMm((int) (self.x() * 1000), (int) (self.y() * 1000)), 11f, lift);
            }
        }
    }

    /** The cone in front of the player, drawn from the same range and angle the rules use. */
    /**
     * The same floor at thumbnail size in the top right, drawn from the same ring and wall bands so
     * the two views cannot disagree about the shape of the room.
     */
    private void drawMinimap(ShapeRenderer shapes, float w, List<PointMm> ring,
                             FieldCoordinates.Fit fit, float lift) {
        float size = Math.min(w * 0.16f, 200f);
        float left = w - UiTheme.MARGIN - size;
        float bottom = UiTheme.H - UiTheme.RULE_TOP - 24f - size;

        shapes.setColor(0.10f, 0.11f, 0.13f, 0.92f);
        shapes.rect(left, bottom, size, size);

        FieldCoordinates.Fit mini = FieldCoordinates.fit(ring, size, size, size * 0.08f);
        shapes.setColor(UiTheme.LINE);
        for (int i = 0; i < ring.size(); i++) {
            thickLineMini(shapes, mini, ring.get(i), ring.get((i + 1) % ring.size()), 1.2f, left, bottom);
        }
        shapes.setColor(UiTheme.ACCENT);
        for (Wall wall : editor.walls()) {
            for (WallSegments.Piece piece : WallSegments.solid(wall)) {
                thickLineMini(shapes, mini, piece.a, piece.b, 2.4f, left, bottom);
            }
        }
        if (blip != null) {
            shapes.setColor(POLICE_BLUE);
            dotMini(shapes, mini, new PointMm((int) (blip.x() * 1000), (int) (blip.y() * 1000)),
                    4f, left, bottom);
        }
        PointM self = pose.latest().position();
        if (self != null) {
            shapes.setColor(SELF_RED);
            dotMini(shapes, mini, new PointMm((int) (self.x() * 1000), (int) (self.y() * 1000)),
                    4f, left, bottom);
        }
    }

    private static void dotMini(ShapeRenderer shapes, FieldCoordinates.Fit fit, PointMm p,
                                float radius, float left, float bottom) {
        shapes.circle(left + FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(p.xMm())),
                bottom + FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(p.yMm())),
                radius, 12);
    }

    private static void thickLineMini(ShapeRenderer shapes, FieldCoordinates.Fit fit,
                                      PointMm a, PointMm b, float thickness,
                                      float left, float bottom) {
        float ax = left + FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(a.xMm()));
        float ay = bottom + FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(a.yMm()));
        float bx = left + FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(b.xMm()));
        float by = bottom + FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(b.yMm()));
        shapes.rectLine(ax, ay, bx, by, thickness);
    }

    /** The single hold button, bottom right, the way the classic match draws HOLD. */
    private void drawHoldButton(ShapeRenderer shapes, float w) {
        float cx = w - UiTheme.MARGIN - 64f;
        float cy = UiTheme.H * 0.28f;
        FieldInteraction interaction = client.interaction();
        boolean live = FieldHold.pressable(interaction);

        shapes.setColor(UiTheme.LINE);
        shapes.circle(cx, cy, 64f, 48);
        shapes.setColor(live ? UiTheme.TEXT : UiTheme.FAINT);
        shapes.circle(cx, cy, 56f, 48);
        double progress = FieldHold.progress01(interaction);
        if (progress > 0.01) {
            shapes.setColor(UiTheme.ACCENT);
            shapes.circle(cx, cy, (float) (56 * progress), 48);
        }
    }

    private void drawBeam(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift) {
        PointM self = pose.latest().position();
        Double aim = pose.latest().aimRad();
        if (self == null || aim == null) {
            return;
        }
        float originX = FieldCoordinates.screenX(fit, self.x());
        float originY = FieldCoordinates.screenY(fit, self.y()) + lift;
        float range = (float) (rules.beamRangeM() * fit.scale());
        float[] fan = FieldSector.fan(originX, originY, aim, range, rules.beamHalfAngleRad(), 24);

        shapes.setColor(0.72f, 0.88f, 1f, 0.13f);
        for (int i = 2; i + 3 < fan.length; i += 2) {
            shapes.triangle(fan[0], fan[1], fan[i], fan[i + 1], fan[i + 2], fan[i + 3]);
        }
        shapes.setColor(0.72f, 0.88f, 1f, 0.35f);
        for (int i = 2; i + 3 < fan.length; i += 2) {
            shapes.rectLine(fan[i], fan[i + 1], fan[i + 2], fan[i + 3], 1.2f);
        }
    }

    private static void dot(ShapeRenderer shapes, FieldCoordinates.Fit fit, PointMm p, float r, float lift) {
        shapes.circle(FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(p.xMm())),
                FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(p.yMm())) + lift, r, 20);
    }

    private static void thickLine(ShapeRenderer shapes, FieldCoordinates.Fit fit,
                                  PointMm a, PointMm b, float thickness, float lift) {
        float ax = FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(a.xMm()));
        float ay = FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(a.yMm())) + lift;
        float bx = FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(b.xMm()));
        float by = FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(b.yMm())) + lift;
        float dx = bx - ax;
        float dy = by - ay;
        float length = (float) Math.hypot(dx, dy);
        if (length < 0.001f) {
            return;
        }
        float nx = -dy / length * thickness / 2f;
        float ny = dx / length * thickness / 2f;
        shapes.triangle(ax + nx, ay + ny, bx + nx, by + ny, bx - nx, by - ny);
        shapes.triangle(ax + nx, ay + ny, bx - nx, by - ny, ax - nx, ay - ny);
    }

    private static PointM toMetres(Viewport ui, float screenX, float screenY) {
        float worldX = screenX / Math.max(1f, ui.getScreenWidth()) * ui.getWorldWidth();
        float worldY = (1f - screenY / Math.max(1f, ui.getScreenHeight())) * ui.getWorldHeight();
        return new PointM(worldX / 100.0, (worldY - 200.0) / 100.0);
    }
}
