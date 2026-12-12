package com.lightchase.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.utils.ScissorStack;
import com.badlogic.gdx.utils.viewport.Viewport;
import com.lightchase.client.field.FieldCanvas;
import com.lightchase.client.field.FieldCoordinates;
import com.lightchase.client.field.CameraPreviewSource;
import com.lightchase.client.field.FieldCameraPreview;
import com.lightchase.client.field.FieldEditorState;
import com.lightchase.client.field.FieldDrawFlow;
import com.lightchase.client.field.FieldPenSource;
import com.lightchase.client.field.ManualPenSource;
import com.lightchase.client.field.PosePenSource;
import com.lightchase.client.field.FieldMaterialSpawner;
import com.lightchase.client.field.FieldHold;
import com.lightchase.client.field.FieldSector;
import com.lightchase.client.field.FieldTrailRecorder;
import com.lightchase.client.field.FieldSetupFlow;
import com.lightchase.client.field.SimulatedFieldPoseSource;
import com.lightchase.client.field.WallSegments;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldTarget;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static com.lightchase.client.FieldSetupControls.Action.*;

/**
 * The field page: draw the floor, then walk it.
 *
 * <p>Every shared element - masthead, rules, chips, primary slab, underlined actions, footer - comes
 * from {@link PageChrome}. This class only knows its own content: the floor, the beam, the hold
 * button and the thumbnail. A change to the chrome lands here without touching this file.
 *
 * <p>The room drives the production page. F1 opens a local editor from the connection screen.
 */
final class FieldDemoPage {

    private static final float BAND_TOP = UiTheme.RULE_TOP + 64f;
    private static final float BAND_BOTTOM = UiTheme.RULE2_TOP - 40f;
    private static final float FLOOR_LIFT = UiTheme.H - BAND_BOTTOM;
    private static final float FLOOR_HEIGHT = BAND_BOTTOM - BAND_TOP;
    private static final float MATCH_BAND_TOP = UiTheme.COL1_TOP + PageChrome.CHIP_H + 12f;
    private static final float MATCH_BAND_BOTTOM = UiTheme.RULE2_TOP - 16f;
    private static final float SLOT_BOTTOM = UiTheme.yFromTop(UiTheme.CTA_TOP, UiTheme.CTA_H);
    private static final float SLOT_GAP = 20f;
    /** The drawing sheet: dim grey, with two weights of grid line on it. */
    private static final Color CANVAS_BG = new Color(0.16f, 0.16f, 0.17f, 1f);
    private static final Color GRID_MINOR = new Color(0.22f, 0.22f, 0.24f, 1f);
    /** The classic READY blue, straight from the lobby. */
    private static final Color READY_BLUE = new Color(0.13f, 0.25f, 0.40f, 1f);
    /** Walls are drawn in this red, and so is the ring of the wall button. */
    private static final Color WALL_INK = new Color(0.88f, 0.42f, 0.36f, 1f);
    private static final Color GRID_MAJOR = new Color(0.30f, 0.30f, 0.33f, 1f);
    /** A confirmed floor is drawn in a heavy dark yellow, so it reads as the room's outline. */
    private static final Color BOUNDARY_INK = new Color(0.80f, 0.62f, 0.13f, 1f);
    /** How close the pen must come back to its start before the ring counts as closed. */
    private static final double SOFT_CLOSE_MM = 1500.0;
    private static final float MINIMAP_MAX = 200f;
    private static final int MAX_TRAIL_POINTS = 1024;
    private static final List<PointMm> EMPTY_FRAME = List.of(new PointMm(0, 0), new PointMm(12000, 10000));

    private com.lightchase.client.field.FieldPoseSource externalPose;
    private String roomSetupDrawerId;
    private String selfPlayerId;
    private com.lightchase.contracts.field.FieldSetupStage lastServerSetupStage =
            com.lightchase.contracts.field.FieldSetupStage.NONE;
    private com.lightchase.contracts.field.FieldPreviewStage pendingConfirmStage;
    private boolean pendingRestart;
    private boolean previewDirty;
    /** True once the walker has closed the trail and is deciding what to do with it. */
    private boolean passFinished;
    /** The ring this player walked, kept so a stage change cannot lose it before it is published. */
    private List<PointMm> committedBoundary;
    /** The two slots this player owns: their own job, and the shared confirmation. */
    private final com.lightchase.client.field.FieldSlot actionSlot =
            new com.lightchase.client.field.FieldSlot("DRAW BOUNDARY");
    private final com.lightchase.client.field.FieldSlot wallSlot =
            new com.lightchase.client.field.FieldSlot("ADD A WALL");
    private final com.lightchase.client.field.FieldSlot confirmSlot =
            new com.lightchase.client.field.FieldSlot("CONFIRM");

    {
        confirmSlot.enabled = false;   // the first frame draws before any input can enable it
    }
    private final com.lightchase.client.field.HoldBar actionHold =
            new com.lightchase.client.field.HoldBar(900);
    private final com.lightchase.client.field.HoldBar wallHold =
            new com.lightchase.client.field.HoldBar(900);
    private final com.lightchase.client.field.HoldBar confirmHold =
            new com.lightchase.client.field.HoldBar(900);
    /** What the action slot will do, frozen at the moment the finger landed. */
    private String actionAtPress;
    /** A press fires once; it is re-armed only when the finger lifts. */
    private boolean actionSpent;
    private boolean wallSpent;
    /** 0..1 press wash for STEP BACK, and whether the finger is down on it. */
    private float stepBackWash;
    /** 0..1 how visible each button is; every appearance and disappearance is a fade. */
    private float actionVis = 1f;
    private float wallVis = 1f;
    private float confirmVis;
    private boolean stepBackHeld;
    private boolean confirmSpent;
    private float actionLit;
    private float confirmLit;

    private boolean boundaryWalking;
    private boolean manualTrail;
    /** True while a wall is being walked, so idle walking does not become a wall. */
    private boolean wallWalking;
    /** The wall being tapped right now: its points, in order. Empty when no wall is being drawn. */
    private final java.util.List<PointMm> wallPoints = new java.util.ArrayList<>();
    /** True while the wall pass owns the button row. */
    private boolean wallMode;
    /** Bounding box of the wall points being saved, so the view can glide onto them. */
    private double[] closedWallFrame;
    /** The wall just walked, waiting for keep or throw away. */
    private com.lightchase.contracts.field.PointMm pendingWallStart;
    private com.lightchase.contracts.field.PointMm pendingWallEnd;
    /** The wall the player tapped, offered for deletion. */
    private String selectedWallId;
    /** Wall focus glides instead of jumping: from where the view is, to where the wall is. */
    private boolean focusMoving;
    private float focusT;
    private double focusFromScale;
    private double focusFromX;
    private double focusFromY;
    private double focusToScale;
    private double focusToX;
    private double focusToY;
    private static final float FOCUS_SECONDS = 0.28f;
    private com.lightchase.contracts.field.FieldPreviewStage previewClearStage;
    private long lastPreviewSentAtMs;
    private static final Color SELF_RED = new Color(0.68f, 0.23f, 0.23f, 1f);
    private static final Color POLICE_BLUE = new Color(0.20f, 0.42f, 0.62f, 1f);
    private static final Color ACCENT_SOFT =
            new Color(0.76f, 0.38f, 0.33f, 0.55f);
    private static final Color CONE = new Color(0.72f, 0.88f, 1f, 0.13f);

    private final FieldRules rules = com.lightchase.data.FieldDataFiles.bundledRules();
    private final SimulatedFieldPoseSource pose = new SimulatedFieldPoseSource(0L);
    private final ManualPenSource manualPen = new ManualPenSource();
    private final Color slotInk = new Color();
    private FieldPenSource posePen;
    private CameraPreviewSource cameraPreviewSource;
    private final FieldCameraPreview cameraPreview = new FieldCameraPreview();
    private final Rectangle cameraPreviewBounds = new Rectangle();
    private PointMm framePen;
    private PointMm setupPen;
    private final FieldCanvas canvas = new FieldCanvas();
    private final FieldSetupControls setupControls = new FieldSetupControls();
    private final Vector2 primaryTouch = new Vector2();
    private final Vector2 canvasFirst = new Vector2();
    private final Vector2 canvasSecond = new Vector2();
    private final List<Vector2> canvasTaps = new ArrayList<>();
    private final Rectangle floorBounds = new Rectangle(0f, FLOOR_LIFT, UiTheme.W, FLOOR_HEIGHT);
    private final Rectangle floorScissor = new Rectangle();
    private boolean fitCanvas = true;
    private boolean matchCanvas;
    private int canvasPointers;
    private int firstFinger = -1;
    private int secondFinger = -1;
    private boolean canvasDragged;

    /** The room as the server last described it; the page derives every stage from it. */
    private com.lightchase.contracts.RoomSnapshot roomState;
    /** The field revision whose published map is already in the editor. */
    private long appliedMapRevision = -1;
    /** The field revision this client already tried to publish; reset when the stage moves. */
    private long publishAttemptedRevision = -1;
    /** A draft that was built and is waiting for the app to put it on the wire. */
    private long publishBaseRevision = -1;
    /** The thief's single hold button state. */
    private boolean intentHeld;
    private boolean intentDrop;
    private long intentPressedAtMs;
    private boolean liveMatch;
    private Role selfRole;

    /**
     * A completed map the host wants to publish, with the revision it was assembled against.
     *
     * <p>It is a pair rather than a bare draft because the server rejects a submission built on a
     * stale revision: carrying the revision makes the app able to send exactly what was built, or
     * drop it when the room moved on in between.
     */
    public static final class MapSubmission {
        public final long baseFieldRevision;
        public final com.lightchase.contracts.field.FieldMapDraft draft;

        MapSubmission(long baseFieldRevision, com.lightchase.contracts.field.FieldMapDraft draft) {
            this.baseFieldRevision = baseFieldRevision;
            this.draft = draft;
        }
    }

    private FieldEditorState editor = new FieldEditorState();
    private boolean active;
    /** True while the page was opened by the sandbox shortcut rather than by a room. */
    private boolean debugRoom;
    private boolean matchView;
    private boolean touchedLastFrame;
    private String hint = "";
    private PointM blip;
    /** True when this player owns the floor for the round. */
    private boolean host = true;
    /** True once the floor has been handed over and accepted. */
    private boolean floorSubmitted;
    /** The last snapshot the server sent; the page only ever draws what is here. */
    private com.lightchase.contracts.field.FieldSnapshot lastSnapshot;
    /** Which pass of the floor the room is in. */
    private FieldDrawFlow.Stage drawStage = FieldDrawFlow.Stage.NONE;
    /** The viewport actually in use; the design size is only the layout grid. */
    private float worldW = UiTheme.W;
    private float worldH = UiTheme.H;
    /** The walk being recorded while the boundary pass is open. */
    private final FieldTrailRecorder trail = new FieldTrailRecorder(100);
    /** What the other player is drawing right now, as last reported by the server. */
    private List<PointMm> previewWall = List.of();
    private List<PointMm> previewBoundary = List.of();

    boolean active() {
        return active;
    }

    /** Called by the app when the server reports a field frame. */
    void acceptSnapshot(com.lightchase.contracts.field.FieldSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        if (lastSnapshot != null
                && snapshot.serverTimeMs() < lastSnapshot.serverTimeMs()
                && snapshot.view() != null && lastSnapshot.view() != null
                && java.util.Objects.equals(snapshot.view().matchId(),
                        lastSnapshot.view().matchId())) {
            return;                                  // a late frame never rewinds the floor
        }
        lastSnapshot = snapshot;
    }

    /**
     * The draft the host wants to publish, or null. Draining it here keeps the page free of any
     * knowledge about transports: it asks, the app sends.
     */
    MapSubmission takeSubmitRequest() {
        if (publishBaseRevision < 0) {
            return null;
        }
        long base = publishBaseRevision;
        publishBaseRevision = -1;
        return new MapSubmission(base, editor.draft());
    }

    /**
     * The other player's walk, as the server forwards it.
     *
     * <p>It is drawn as a faint line and never becomes part of the draft: the player who is not
     * drawing can watch, and has no way to change what is being drawn. A null or empty trail clears
     * it immediately, because a preview that lingers after the drawer stopped is a lie.
     */
    void acceptPreview(FieldDrawPreview preview) {
        if (roomState == null || preview == null || preview.fieldRevision() != roomState.fieldRevision()) return;
        List<PointMm> points = new ArrayList<>(preview.trail().size());
        for (PointM point : preview.trail()) points.add(FieldCoordinates.quantize(point.x(), point.y()));
        switch (drawStage) {
            case BOUNDARY_DRAWING, BOUNDARY_REVIEW, BOUNDARY_CONFIRMING -> {
                if (preview.stage() != com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY) return;
                if (drawStage == FieldDrawFlow.Stage.BOUNDARY_CONFIRMING && !previewBoundary.equals(points)) {
                    fitCanvas = true;
                }
                previewBoundary = points;
            }
            case WALL_DRAWING, WALL_REVIEW, WALL_CONFIRMING -> {
                if (preview.stage() == com.lightchase.contracts.field.FieldPreviewStage.WALL) previewWall = points;
            }
            default -> { }
        }
    }












    void toggle() {
        boolean open = !active;
        resetSession();
        pose.stop();
        active = open;
        hint = open ? "HOLD START BOUNDARY" : "";
    }

    // ---- input ---------------------------------------------------------------------------






    void handleInput(Viewport ui, float dt) {
        layoutCanvas(ui.getWorldWidth(), ui.getWorldHeight());
        if (roomState == null) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.F4)) demoRoom();
            if (Gdx.input.isKeyJustPressed(Input.Keys.F5)) toggleMatch();
            if (matchView && Gdx.input.isKeyJustPressed(Input.Keys.F6)) {
                blip = blip == null ? new PointM(9.0, 7.0) : null;
            }
            if (!showMatchView()) editorKeys();
        }
        Vector2 touch = ui.unproject(primaryTouch.set(Gdx.input.getX(), Gdx.input.getY()));
        boolean down = Gdx.input.isTouched(0);
        boolean tap = Gdx.input.justTouched();
        if (showMatchView()) {
            matchTouch(touch.x, touch.y, down, tap);
            return;
        }
        boolean multiple = Gdx.input.isTouched(1);
        setupInput(touch.x, touch.y, down, multiple, dt);
    }

    void suspendInput() {
        boolean down = Gdx.input.isTouched();
        setupControls.cancel(down);
        cancelCanvasInput();
        touchedLastFrame = down;
        intentHeld = false;
        intentDrop = false;
    }

    /** The match presentation: the debug preview or a real round. */
    boolean showMatchView() {
        return matchView || liveMatch;
    }

    /**
     * The single match button: hold it to work the target under the player, tap it to drop what is
     * being carried. Only the thief has a hold; the police only aims.
     */

    private void matchHoldInput(float x, float y, boolean down, boolean tap) {
        long now = System.nanoTime() / 1_000_000L;
        boolean onButton = selfRole == Role.THIEF && onMatchHold(x, y);
        if (onButton && down) {
            if (!intentHeld && (!touchedLastFrame || tap)) {
                intentHeld = true;
                intentPressedAtMs = now;
            }
            return;
        }
        if (intentHeld || (onButton && tap)) {
            intentHeld = false;
            com.lightchase.contracts.field.FieldPlayerView view = fieldView();
            boolean carrying = view != null && view.thief() != null
                    && view.thief().carriedMaterialId() != null;
            if (carrying && (tap || now - intentPressedAtMs < 350L)) {
                intentDrop = true;
            }
        }
    }

    /** The thief's current intent, or null outside a real match. Draining keeps it edge-triggered. */
    com.lightchase.contracts.field.FieldIntentFrame takeIntent() {
        if (!liveMatch) {
            return null;
        }
        boolean drop = intentDrop;
        intentDrop = false;
        return new com.lightchase.contracts.field.FieldIntentFrame(intentHeld, drop);
    }


    /**
     * Keeps a walking pen on screen. Without this a player who walks further than a screen width
     * keeps drawing off canvas, and everything they draw afterwards lands in the wrong place
     * relative to what they can see.
     */
    private void keepPenOnScreen() {
        PointMm pen = setupPen;
        if (pen == null || !drawingPassOpen()) {
            return;
        }
        float px = penScreenX();
        float py = penScreenY();
        float margin = 90f;
        float dx = 0f;
        float dy = 0f;
        if (px < margin) dx = margin - px;
        else if (px > worldW - margin) dx = (worldW - margin) - px;
        if (py < margin + UiTheme.CTA_H) dy = (margin + UiTheme.CTA_H) - py;
        else if (py > worldH - margin) dy = (worldH - margin) - py;
        if (dx != 0f || dy != 0f) {
            // pan moves the sheet with the finger. Only its top-down Y needs inversion.
            canvas.pan(dx, -dy);
            fitCanvas = false;
        }
    }

    private void sampleSetupPen() {
        boolean manual = manualSetup();
        if (!drawingPassOpen() || manual) {
            setupPen = null;
            if (drawingPassOpen() && trail.size() > 0 && !manualTrail) {
                hint = "POSE SOURCE CHANGED - DRAW THIS PASS AGAIN";
            }
            return;
        }
        boolean wasTracking = setupPen != null;
        setupPen = framePen;
        if (setupPen == null && wasTracking) {
            hint = activePose().needsRedraw()
                    ? "AR SESSION LOST - DRAW THIS PASS AGAIN"
                    : "TRACKING LOST - HOLD STILL, WAITING FOR THE CAMERA";
        } else if (setupPen != null && !wasTracking) {
            if (trail.size() == 0) {
                // The first point of the pass, not a recovery: nothing has been walked yet.
                hint = boundaryWalking
                        ? "WALK THE BOUNDARY AND RETURN TO THE START"
                        : "WALK TO THE OTHER WALL END";
            } else {
                hint = boundaryWalking
                        ? "TRACKING BACK - CONTINUE THE WALK"
                        : "TRACKING BACK - CONTINUE TO THE OTHER WALL END";
                noteRecoveredGap();
            }
        }
        recordStep(setupPen, false);
        keepPenOnScreen();
    }

    /** The two drawing buttons are the thief's action buttons: circles, top right, stacked. */
    private static final float HOLD_R = 70f;
    private static final float HOLD_RING = 7.5f;
    private static final float CIRCLE_GAP = 24f;
    private static final float CIRCLE_TOP = 56f;
    private static final float CONFIRM_W = 228f;
    private static final float CONFIRM_H = 64f;
    private static final float CONFIRM_BOTTOM = 44f;

    private float circleCx(float w) {
        return w - UiTheme.MARGIN - HOLD_R;
    }

    private float circleCy(int index) {
        float top = CIRCLE_TOP + index * (2f * HOLD_R + CIRCLE_GAP);
        return worldH - top - HOLD_R;
    }

    private float confirmLeft(float w) {
        return w - UiTheme.MARGIN - CONFIRM_W;
    }

    private int slotAt(float w, float x, float y) {
        for (int i = 0; i < 2; i++) {
            float dx = x - circleCx(w);
            float dy = y - circleCy(i);
            if (Math.hypot(dx, dy) <= HOLD_R) {
                return i;
            }
        }
        if (x >= confirmLeft(w) && x <= confirmLeft(w) + CONFIRM_W
                && y >= CONFIRM_BOTTOM && y <= CONFIRM_BOTTOM + CONFIRM_H) {
            return 2;
        }
        return -1;
    }

    /** True when this player is the one the room asked to draw the boundary. */
    private boolean drawsBoundary() {
        return roomSetupDrawerId == null || roomSetupDrawerId.equals(selfPlayerId);
    }

    /** A stadium shape: rectangle plus a half circle at each end. */
    private static void capsule(ShapeRenderer shapes, float x, float bottom, float w, float h,
                                Color color) {
        if (w <= 0.5f) {
            return;
        }
        float r = Math.min(h / 2f, w / 2f);
        float flat = Math.max(0f, w - 2f * r);
        shapes.setColor(color);
        shapes.rect(x + r, bottom, flat, h);
        shapes.circle(x + r, bottom + h / 2f, r, 48);
        shapes.circle(x + r + flat, bottom + h / 2f, r, 48);
    }

    /** Half circle drawn as short segments, so the stroke keeps one thickness. */
    private static void strokeArc(ShapeRenderer shapes, float cx, float cy, float radius,
                                  float fromDeg, float toDeg, float thickness) {
        int steps = 20;
        float px = cx + radius * (float) Math.cos(Math.toRadians(fromDeg));
        float py = cy + radius * (float) Math.sin(Math.toRadians(fromDeg));
        for (int i = 1; i <= steps; i++) {
            double a = Math.toRadians(fromDeg + (toDeg - fromDeg) * i / steps);
            float nx = cx + radius * (float) Math.cos(a);
            float ny = cy + radius * (float) Math.sin(a);
            shapes.rectLine(px, py, nx, ny, thickness);
            px = nx;
            py = ny;
        }
    }

    /**
     * A hold button: one thickness white ring, and a fill that pours in from the left as the hold
     * progresses. Disabled buttons are drawn dimmer and never fill.
     */
    private void drawHoldButton(ShapeRenderer shapes, float x, float bottom, float w, float h,
                                float progress, boolean enabled) {
        float r = Math.min(h / 2f, w / 2f);
        float flat = Math.max(0f, w - 2f * r);
        float inset = 4f;
        capsule(shapes, x, bottom, w, h, CANVAS_BG);   // opaque: the line stops at the pill
        if (progress > 0.001f) {
            float filled = (w - 2f * inset) * Math.min(1f, progress);
            capsule(shapes, x + inset, bottom + inset, filled, h - 2f * inset, UiTheme.ACCENT);
        }
        float stroke = 3f;
        Color ink = enabled ? UiTheme.TEXT : new Color(0.35f, 0.35f, 0.38f, 1f);
        shapes.setColor(ink);
        shapes.rect(x + r, bottom + h - stroke, flat, stroke);
        shapes.rect(x + r, bottom, flat, stroke);
        strokeArc(shapes, x + r, bottom + r, r - stroke / 2f, 90f, 270f, stroke);
        strokeArc(shapes, x + r + flat, bottom + r, r - stroke / 2f, -90f, 90f, stroke);
    }

    /** The two slots, drawn every frame on the drawing screen. */
    private void drawSlots(ShapeRenderer shapes, float w) {
        if (wallMode) {
            if (!wallPoints.isEmpty()) {
                drawActionCircle(shapes, w, 0, actionHold.progress01(), true, stepBackWash, actionVis);
            }
            drawActionCircle(shapes, w, 1, wallHold.progress01(), true, 0f, wallVis);
            return;
        }
        drawActionCircle(shapes, w, 0, actionHold.progress01(), true, 0f, actionVis);
        if (wallVis > 0.02f) {
            drawActionCircle(shapes, w, 1, wallHold.progress01(), true, 0f, wallVis);
        }
        if (confirmVis > 0.02f) {
            drawReadySlab(shapes, w, confirmHold.progress01(), true, confirmVis);
        }
    }

    /**
     * The thief's action button, exactly as the match draws it: a white ring, a bed that brightens
     * when it can be used, and a fill that rises from the bottom. Only the inside is ours.
     */
    private void drawActionCircle(ShapeRenderer shapes, float w, int index, float fill,
                                  boolean enabled) {
        drawActionCircle(shapes, w, index, fill, enabled, 0f, 1f);
    }

    /**
     * The ring, the bed and the fill. {@code wash} turns the bed white while a button is pressed,
     * which is what STEP BACK uses instead of a rising bar.
     */
    private void drawActionCircle(ShapeRenderer shapes, float w, int index, float fill,
                                  boolean enabled, float wash, float alpha) {
        float cx = circleCx(w);
        float cy = circleCy(index);
        float r = HOLD_R;

        // the ring is the colour of what it draws; the inside is a dark grey plate
        Color ring = index == 0 ? BOUNDARY_INK : WALL_INK;
        Color bed = new Color(0.145f, 0.150f, 0.165f, 1f);
        bed.lerp(new Color(0.94f, 0.95f, 0.96f, 1f), wash);

        Color ringInk = new Color(ring);
        ringInk.a = alpha;
        Color bedInk = new Color(bed);
        bedInk.a = alpha;
        shapes.setColor(ringInk);
        shapes.circle(cx, cy, r, 48);
        shapes.setColor(bedInk);
        shapes.circle(cx, cy, r - HOLD_RING, 48);

        ShapeKit.bottomUpFill(shapes, cx, cy, r - HOLD_RING, fill,
                new Color(0.36f, 0.86f, 0.55f, 0.95f * alpha));
    }

    /** The V1 READY slab: dark blue, washed towards white while held, white word on top. */
    private void drawReadySlab(ShapeRenderer shapes, float w, float wash, boolean enabled) {
        drawReadySlab(shapes, w, wash, enabled, 1f);
    }

    private void drawReadySlab(ShapeRenderer shapes, float w, float wash, boolean enabled,
                               float alpha) {
        Color fill = new Color(enabled ? READY_BLUE : UiTheme.LINE);
        fill.lerp(Color.WHITE, wash);
        fill.a = alpha;
        ShapeKit.rounded(shapes, confirmLeft(w), CONFIRM_BOTTOM, CONFIRM_W, CONFIRM_H, 8f, fill);
    }

    /**
     * The pen is live again. The trail skipped everything the phone passed while tracking was gone,
     * and the next point is joined to the last one with a straight line; a long gap is a shortcut
     * across the room, so say it out loud instead of silently accepting it.
     */
    private void noteRecoveredGap() {
        List<PointMm> walked = trail.trail();
        if (walked.isEmpty() || setupPen == null) return;
        PointMm last = walked.get(walked.size() - 1);
        double gapM = Math.hypot(setupPen.xMm() - last.xMm(), setupPen.yMm() - last.yMm()) / 1000.0;
        if (gapM >= 1.0) {
            hint = "TRACKING BACK - CHECK THE LINE, "
                    + String.format(java.util.Locale.US, "%.1f", gapM) + " M GAP";
        }
    }

    private boolean manualSetup() {
        return roomState == null || externalPose == null || externalPose.isManualFallback();
    }

    private boolean drawingPassOpen() {
        return FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())
                && (boundaryWalking || wallWalking);
    }

    private void recordStep(PointMm point, boolean manual) {
        if (point == null) return;
        if (trail.size() == 0) manualTrail = manual;
        else if (manualTrail != manual) {
            hint = "POSE SOURCE CHANGED - DRAW THIS PASS AGAIN";
            return;
        }
        if (trail.size() >= MAX_TRAIL_POINTS) {
            hint = "TRAIL FULL - END THE PASS OR DRAW AGAIN";
            return;
        }
        if (trail.add(point)) previewDirty = true;
    }

    private void editorKeys() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.F2)) {
            boolean closed = editor.closeBoundary();
            hint = closed ? "RING CLOSED, TASK POINTS DRAWN" : "NEED THREE CORNERS";
            if (closed) {
                spawnMaterials();
            }
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.F3)) {
            editor.undo();
            hint = "UNDONE";
        }


        if (Gdx.input.isKeyJustPressed(Input.Keys.F8)) {
            hint = editor.deleteBoundaryPoint(editor.boundary().size() - 1)
                    ? "CORNER REMOVED" : "THREE CORNERS ARE THE MINIMUM";
        }
        if (activePose().isManualFallback()) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.UP) || Gdx.input.isKeyJustPressed(Input.Keys.W)) {
                activePose().nudgeManual(0.0, 1.0);
            } else if (Gdx.input.isKeyJustPressed(Input.Keys.DOWN) || Gdx.input.isKeyJustPressed(Input.Keys.S)) {
                activePose().nudgeManual(0.0, -1.0);
            } else if (Gdx.input.isKeyJustPressed(Input.Keys.LEFT) || Gdx.input.isKeyJustPressed(Input.Keys.A)) {
                activePose().nudgeManual(-1.0, 0.0);
            } else if (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT) || Gdx.input.isKeyJustPressed(Input.Keys.D)) {
                activePose().nudgeManual(1.0, 0.0);
            } else if (Gdx.input.isKeyJustPressed(Input.Keys.Q)) {
                activePose().turnManual(Math.PI / 4.0);
            } else if (Gdx.input.isKeyJustPressed(Input.Keys.E)) {
                activePose().turnManual(-Math.PI / 4.0);
            }
        }
    }

    /** The drawer is whoever the server picked; for now the host is the one who walks first. */
    private String drawerId() {
        return roomState == null ? "drawer" : roomSetupDrawerId;
    }

    private String meId() {
        return roomState == null ? "drawer" : selfPlayerId;
    }


    private void refreshSetupControls() {
        boolean drawer = FieldDrawFlow.isDrawer(drawerId(), meId());
        boolean mayConfirm = FieldDrawFlow.mayConfirm(drawStage, drawerId(), meId());
        FieldSetupControls.Action left = null;
        FieldSetupControls.Action middle = null;
        FieldSetupControls.Action right = null;
        switch (drawStage) {
            case NONE -> {
                if (roomState == null && active) left = START_BOUNDARY;
            }
            case BOUNDARY_DRAWING -> {
                if (drawer) {
                    left = passFinished ? REDRAW_BOUNDARY : boundaryWalking ? FINISH_BOUNDARY : START_BOUNDARY;
                    if (passFinished) right = CONFIRM_BOUNDARY;
                    else if (boundaryWalking) right = REDRAW_BOUNDARY;
                }
            }
            case BOUNDARY_REVIEW -> {
                if (mayConfirm) {
                    left = REDRAW_BOUNDARY;
                    right = CONFIRM_BOUNDARY;
                }
            }
            case BOUNDARY_CONFIRMING -> {
                if (mayConfirm) right = CONFIRM_BOUNDARY;
            }
            case WALL_DRAWING -> {
                if (drawer) {
                    if (selectedWallId != null) {
                        left = DESELECT_WALL;
                        middle = DELETE_WALL;
                    } else if (pendingWallStart != null) {
                        left = DISCARD_WALL;
                        middle = KEEP_WALL;
                    } else if (wallWalking) {
                        left = DISCARD_WALL;
                        middle = FINISH_WALL;
                    } else {
                        middle = START_WALL;
                        right = FINISH_WALLS;
                    }
                }
            }
            case WALL_REVIEW, WALL_CONFIRMING -> {
                if (mayConfirm) right = CONFIRM_WALLS;
            }
            case READY -> {
                if (roomState != null && roomState.fieldMap() == null) left = REDRAW_MAP;
            }
        }
        setupControls.set(left, middle, right);
    }

    // Rendering uses these same bounds for the three slots.
    private float slotWidth() {
        return (worldW - 2f * UiTheme.MARGIN - 2f * SLOT_GAP) / FieldSetupControls.COUNT;
    }

    private float slotLeft(int index) {
        return UiTheme.MARGIN + index * (slotWidth() + SLOT_GAP);
    }

    private int slotAt(float x, float y) {
        if (y < SLOT_BOTTOM || y > SLOT_BOTTOM + UiTheme.CTA_H) return -1;
        for (int i = 0; i < FieldSetupControls.COUNT; i++) {
            float left = slotLeft(i);
            if (x >= left && x <= left + slotWidth()) return i;
        }
        return -1;
    }

    void setupInput(float x, float y, boolean down, boolean multiple, float dt) {
        tickFocus(dt);
        // latest() drives ARCore Session.update(). Share one position across the controls and pen.
        framePen = manualSetup() ? null : posePen.position();
        refreshSetupControls();
        runSlots(x, y, down, multiple, dt);
        for (Vector2 point : canvasTaps) tapFloor(point.x, point.y);
        canvasTaps.clear();
        sampleSetupPen();
    }

    /** A finger on one of the two slots fills that slot; both words fade when they change. */
    private void runSlots(float x, float y, boolean down, boolean multiple, float dt) {
        long step = (long) (Math.min(0.05f, Math.max(0f, dt)) * 1000f);
        int slot = multiple ? -1 : slotAt(worldW, x, y);
        // the room says whether a confirmation is wanted right now; the floor says whether there
        // is anything to confirm at all
        boolean confirmWanted = FieldDrawFlow.mayConfirm(drawStage, drawerId(), meId())
                || (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING && passFinished)
                || drawStage == FieldDrawFlow.Stage.WALL_DRAWING;
        confirmSlot.enabled = confirmWanted || selectedWallId != null;



        boolean onAction = down && slot == 0;
        boolean onWall = down && slot == 1 && !boundaryWalking;
        boolean onConfirm = down && slot == 2 && confirmSlot.enabled && !boundaryWalking;
        if (onAction) {
            if (!actionHold.pressing()) {
                actionHold.reset();                 // a new press starts from empty
                actionAtPress = wallMode ? "STEP_BACK" : nextActionName();
            }
            if (!actionSpent) {
                actionHold.press(step);
                if (actionHold.consumeFired()) {
                    actionSpent = true;               // one fire per finger down
                    onActionSlot();
                }
            }
        } else {
            actionHold.release();          // no reset here: settle() winds the bar back down
            actionSpent = false;
            actionAtPress = null;
        }
        if (onConfirm) {
            if (!confirmSpent) {
                confirmHold.press(step);
                if (confirmHold.consumeFired()) {
                    confirmSpent = true;
                    if (selectedWallId != null) {
                        editor.removeWall(selectedWallId);
                        selectedWallId = null;
                        hint = "WALL DELETED";
                    } else {
                        onConfirmSlot();
                    }
                }
            }
        } else {
            confirmHold.release();
            confirmSpent = false;
        }
        boolean onStepBack = wallMode && down && slot == 0;
        if (onStepBack) {
            stepBackHeld = true;
            stepBackWash = com.lightchase.client.UiAnim.approach(stepBackWash, 1f,
                    Math.min(0.05f, Math.max(0f, dt)), 14f);
        } else {
            stepBackWash = com.lightchase.client.UiAnim.approach(stepBackWash, 0f,
                    Math.min(0.05f, Math.max(0f, dt)), 14f);
            if (stepBackHeld) {
                stepBackHeld = false;
                if (wallMode && !wallPoints.isEmpty()) {
                    stepWallBack();       // the press is the action; the wash is the feedback
                }
            }
        }
        if (wallMode && slot == 0) {
            // STEP BACK does not accumulate: it washes and fires on release
            actionHold.release();
        }
        if (onWall) {
            if (!wallSpent) {
                wallHold.press(step);
                if (wallHold.consumeFired()) {
                    wallSpent = true;
                    if (wallMode) {
                        finishWallPass();          // the second pill of the wall pass
                    } else {
                        onWallSlot();              // ADD A WALL, the first pill of the row
                    }
                }
            }
        } else {
            wallHold.release();
            wallSpent = false;
        }
        actionHold.settle(step);
        wallHold.settle(step);
        float dtVis = Math.min(0.05f, Math.max(0f, dt));
        actionVis = com.lightchase.client.UiAnim.approach(actionVis, 1f, dtVis, 3.5f);
        wallVis = com.lightchase.client.UiAnim.approach(wallVis, boundaryWalking ? 0f : 1f, dtVis, 3.5f);
        confirmVis = com.lightchase.client.UiAnim.approach(confirmVis,
                confirmSlot.enabled ? 1f : 0f, dtVis, 3.5f);
        confirmHold.settle(step);

        float dtSec = Math.min(0.05f, Math.max(0f, dt));
        actionLit = com.lightchase.client.UiAnim.approach(actionLit, actionHold.progress01(),
                dtSec, 22f);
        confirmLit = com.lightchase.client.UiAnim.approach(confirmLit, confirmHold.progress01(),
                dtSec, 22f);

        actionSlot.want(!boundaryWalking && !manualSetup() && !poseTracking() && !activePose().needsRedraw()
                ? "WAITING FOR TRACKING"
                : boundaryWalking
                        ? (boundaryNearStart() ? "FINISH DRAWING" : "STOP DRAWING")
                        : editor.boundary().size() >= 3 ? "REBUILD THE BOUNDARY" : "DRAW BOUNDARY");
        if (wallMode) {
            actionSlot.want("STEP BACK");
            wallSlot.want("FINISH DRAWING");
        } else {
            wallSlot.want("ADD A WALL");
        }
        confirmSlot.want(selectedWallId != null ? "DELETE THE WALL" : "CONFIRM");
        actionSlot.tick(dt);
        wallSlot.tick(dt);
        confirmSlot.tick(dt);
    }

    /** What this player's own slot means right now. */
    private void onActionSlot() {
        String action = actionAtPress != null ? actionAtPress : nextActionName();
        switch (action) {
            case "NONE" -> hint = "WAIT FOR THE FLOOR FIRST";
            case "WAIT_TRACKING" -> hint = "WAITING FOR TRACKING - POINT THE CAMERA AT A TEXTURED SURFACE";
            case "STEP_BACK" -> stepWallBack();
            case "STOP" -> abandonBoundary();
            case "FINISH" -> commitBoundaryNow();
            case "REBUILD" -> {
                runSetupAction(REDRAW_BOUNDARY);
                boundaryWalking = true;      // straight back into drawing, other slots hidden
                trail.clear();
            }
            case "WALL_STOP" -> runSetupAction(FINISH_WALL);
            case "WALL_KEEP" -> runSetupAction(KEEP_WALL);
            case "WALL_START" -> runSetupAction(START_WALL);
            default -> runSetupAction(START_BOUNDARY);
        }
    }

    /**
     * True when the camera is really tracking. Drawing before this only produces the tap fallback,
     * which looks to the player like the floor must be drawn by hand.
     */
    private boolean poseTracking() {
        return debugRoom || framePen != null;
    }

    /** True when the walk has come back near where it started, so it can be closed. */
    private boolean boundaryNearStart() {
        // FINISH only when the pen is actually near where this pass began; walking away again
        // takes the word back to STOP.
        return trail.size() >= 3 && trail.backAtStart(SOFT_CLOSE_MM);
    }

    /** Throws the pass away: nothing is committed, and the slot goes back to DRAW BOUNDARY. */
    private void abandonBoundary() {
        trail.clear();
        boundaryWalking = false;
        passFinished = false;
        hint = "DRAWING ABANDONED";
    }

    /**
     * Commits the walked ring. The old path insisted the walk came back to its start, but a tap on
     * the start point is dropped by the recorder's dedupe, so the ring is closed here instead.
     */
    private void commitBoundaryNow() {
        if (!manualSetup() && !poseTracking()) {
            hint = activePose().needsRedraw() ? "AR SESSION LOST - REDRAW" : "TRACKING LOST - HOLD STILL";
            return;
        }
        if (trail.size() < 3) {
            hint = "WALK THE BOUNDARY FIRST";
            return;
        }
        List<PointMm> ring = trail.boundary(300, manualTrail ? 0 : 2);
        if (!editor.setBoundary(ring)) {
            hint = "THE FLOOR NEEDS AT LEAST THREE CORNERS";
            return;
        }
        hint = "BOUNDARY " + ring.size() + " CORNERS";
        committedBoundary = List.copyOf(ring);
        reclipWalls();
        fitCanvas = false;                 // the glide below is the only thing that moves the view
        focusOnRing(ring);                 // glide onto the finished floor
        trail.clear();
        boundaryWalking = false;
        passFinished = true;
        previewDirty = true;
        fitCanvas = true;
    }

    /** The word this player's slot carries right now, and therefore what it will do. */
    private String nextActionName() {
        if (drawsBoundary() && !boundaryWalking && !manualSetup() && !poseTracking() && !activePose().needsRedraw()) {
            return "WAIT_TRACKING";
        }
        // once the room is on its walls, the action slot is about walls whoever walked the floor
        if (drawStage == FieldDrawFlow.Stage.WALL_DRAWING) {
            if (pendingWallStart != null && pendingWallEnd != null) {
                return "WALL_KEEP";
            }
            return wallWalking ? "WALL_STOP" : "WALL_START";
        }
        if (!drawsBoundary()) {
            return "NONE";                     // nothing to do until the floor exists
        }
        if (drawsBoundary()) {
            if (boundaryWalking) {
                return boundaryNearStart() ? "FINISH" : "STOP";
            }
            return editor.boundary().size() >= 3 ? "REBUILD" : "START";
        }
        return "NONE";
    }

    /** The wall slot: start a wall, or keep the two ends that were tapped. */
    private void onWallSlot() {
        if (!wallMode) {
            wallMode = true;
            wallWalking = true;
            wallPoints.clear();
            selectedWallId = null;             // adding a wall lets go of whatever was selected
            hint = "TAP THE WALL POINTS";
            return;
        }
        finishWallPass();
    }

    /** Puts the last tapped point back; the pass keeps going until it is finished. */
    /**
     * Adds a wall, cut to the floor first. The boundary is what decides which side of it is inside,
     * so a wall that pokes out is trimmed rather than refused.
     */
    private boolean addWallClipped(PointMm a, PointMm b) {
        List<PointMm> ring = editor.boundary();
        if (ring.size() < 3) {
            return editor.addWall(a, b) != null;      // no floor yet: keep the wall as it is
        }
        PointMm[] kept = com.lightchase.client.field.FieldWallClipper.clip(a, b, ring);
        if (kept == null || kept[0].xMm() == kept[1].xMm() && kept[0].yMm() == kept[1].yMm()) {
            return false;
        }
        return editor.addWall(kept[0], kept[1]) != null;
    }

    /** Re-cuts every existing wall after the floor changed; a new boundary can orphan a wall. */
    private void reclipWalls() {
        List<PointMm> ring = editor.boundary();
        if (ring.size() < 3) {
            return;
        }
        java.util.List<Wall> existing = new java.util.ArrayList<>(editor.walls());
        for (Wall wall : existing) {
            editor.removeWall(wall.id());
            addWallClipped(wall.a(), wall.b());
        }
    }

    private void stepWallBack() {
        if (!wallPoints.isEmpty()) {
            wallPoints.remove(wallPoints.size() - 1);
            hint = wallPoints.isEmpty() ? "NO POINTS YET" : "ONE POINT BACK";
        }
    }

    /**
     * Finishes the wall pass. A pass with fewer than two points saves nothing: a wall needs a
     * length, and a single tap is not a wall.
     */
    private void finishWallPass() {
        int saved = 0;
        if (wallPoints.size() >= 2) {
            double minX = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE;
            double minY = Double.MAX_VALUE;
            double maxY = -Double.MAX_VALUE;
            for (PointMm point : wallPoints) {
                minX = Math.min(minX, point.xMm());
                maxX = Math.max(maxX, point.xMm());
                minY = Math.min(minY, point.yMm());
                maxY = Math.max(maxY, point.yMm());
            }
            closedWallFrame = new double[]{minX, minY, maxX, maxY};
        }
        for (int i = 0; i + 1 < wallPoints.size(); i++) {
            if (addWallClipped(wallPoints.get(i), wallPoints.get(i + 1))) {
                saved++;
            }
        }
        hint = saved == 0 ? "NO WALL SAVED" : "WALL " + saved + " SEGMENT(S) SAVED";
        if (saved > 0 && closedWallFrame != null) {
            beginFocus(closedWallFrame[0], closedWallFrame[1],
                    closedWallFrame[2], closedWallFrame[3], 1500.0);
        }
        closedWallFrame = null;
        wallPoints.clear();
        wallMode = false;
        wallWalking = false;
        pendingWallStart = null;
        pendingWallEnd = null;
    }

    /** The shared confirmation, once there is a floor to confirm. */
    private void onConfirmSlot() {
        // the room expects a different confirmation for the floor and for the walls on it, and the
        // room's stage is the only thing that knows which one is being asked for
        if (wallsAreTheSubject()) {
            runSetupAction(CONFIRM_WALLS);
        } else {
            runSetupAction(CONFIRM_BOUNDARY);
        }
    }

    /** True once the floor exists and the room has moved on to its walls. */
    private boolean wallsAreTheSubject() {
        if (drawStage == FieldDrawFlow.Stage.WALL_DRAWING
                || drawStage == FieldDrawFlow.Stage.READY) {
            return true;
        }
        if (roomState == null) {
            return false;
        }
        com.lightchase.contracts.field.FieldSetupStage stage = roomState.setupStage();
        return stage == com.lightchase.contracts.field.FieldSetupStage.WALL_DRAWING
                || stage == com.lightchase.contracts.field.FieldSetupStage.WALL_CONFIRMING
                || stage == com.lightchase.contracts.field.FieldSetupStage.WALL_REVIEW
                || stage == com.lightchase.contracts.field.FieldSetupStage.READY;
    }

    private void runSetupAction(FieldSetupControls.Action action) {
        switch (action) {
            case START_BOUNDARY -> {
                if (!manualSetup() && !poseTracking()) {
                    if (activePose().needsRedraw()) {
                        // The AR frame itself was lost before this pass started; build a new one
                        // instead of blocking the player behind a camera that cannot come back.
                        startDrawingPose();
                        hint = "AR SESSION LOST - RESTARTING, TRY AGAIN";
                    } else {
                        hint = "WAITING FOR TRACKING - POINT THE CAMERA AT A TEXTURED SURFACE";
                    }
                    return;
                }
                if (drawStage == FieldDrawFlow.Stage.NONE) {
                    drawStage = FieldDrawFlow.Stage.BOUNDARY_DRAWING;
                }
                boundaryWalking = true;
                trail.clear();
                hint = manualSetup() ? "TAP THE CORNERS AND RETURN TO THE FIRST"
                        : "WALK THE BOUNDARY AND RETURN TO THE START";
            }
            case FINISH_BOUNDARY -> {
                if (!manualSetup() && !poseTracking()) {
                    hint = activePose().needsRedraw()
                            ? "AR SESSION LOST - DRAW THIS PASS AGAIN"
                            : "TRACKING LOST - WAIT FOR THE CAMERA BEFORE ENDING";
                    return;
                }
                finishPass();
            }
            case REDRAW_BOUNDARY -> {
                resetDrawingPass();
                editor.clear();
                fitCanvas = true;
                previewClearStage = com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY;
                pendingRestart = roomState != null;
                if (roomState == null) drawStage = FieldDrawFlow.Stage.BOUNDARY_DRAWING;
                // A redraw starts a new floor; give the pose source a fresh anchor too, so a lost
                // AR session or a start-up manual fallback does not poison the second attempt.
                startDrawingPose();
                hint = "START THE BOUNDARY AGAIN";
            }
            case START_WALL -> {
                if (!manualSetup() && !poseTracking()) {
                    if (activePose().needsRedraw()) {
                        startDrawingPose();
                        hint = "AR SESSION LOST - RESTARTING, TRY AGAIN";
                    } else {
                        hint = "WAITING FOR TRACKING - POINT THE CAMERA AT A TEXTURED SURFACE";
                    }
                    return;
                }
                wallWalking = true;
                trail.clear();
                hint = manualSetup() ? "TAP THE TWO WALL ENDS" : "WALK TO THE OTHER WALL END";
            }
            case FINISH_WALL -> {
                if (!manualSetup() && !poseTracking()) {
                    hint = activePose().needsRedraw()
                            ? "AR SESSION LOST - DRAW THIS WALL AGAIN"
                            : "TRACKING LOST - WAIT FOR THE CAMERA BEFORE ENDING";
                    return;
                }
                finishWall();
            }
            case KEEP_WALL, DISCARD_WALL -> keepOrDiscardWall(action == KEEP_WALL);
            case DELETE_WALL, DESELECT_WALL -> {
                if (action == DELETE_WALL) {
                    editor.removeWall(selectedWallId);
                    clearWallPreview();
                    hint = "WALL DELETED";
                }
                selectedWallId = null;
            }
            case CONFIRM_BOUNDARY, FINISH_WALLS, CONFIRM_WALLS -> {
                if (roomState == null) {
                    resetDrawingPass();
                    drawStage = action == CONFIRM_BOUNDARY ? FieldDrawFlow.Stage.WALL_DRAWING
                            : FieldDrawFlow.Stage.READY;
                    if (drawStage == FieldDrawFlow.Stage.READY) spawnMaterials();
                    hint = FieldDrawFlow.status(drawStage, drawerId(), meId());
                } else {
                    pendingConfirmStage = action == CONFIRM_BOUNDARY
                            ? com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY
                            : com.lightchase.contracts.field.FieldPreviewStage.WALL;
                    hint = "CONFIRMING...";
                }
            }
            case REDRAW_MAP -> {
                pendingRestart = true;
                hint = "REDRAWING THE FLOOR...";
            }
        }
    }

    private boolean onFloor(float x, float y) {
        return x >= 0f && x <= canvas.viewWidth()
                && y >= floorBottom() && y <= floorBottom() + canvas.viewHeight();
    }

    private float canvasY(float y) {
        return floorBottom() + canvas.viewHeight() - y;
    }

    private float floorBottom() {
        return matchCanvas ? UiTheme.H - MATCH_BAND_BOTTOM : 0f;
    }

    // Take each tap from the input events. Several taps can start and finish between rendered frames.
    void canvasTouchDown(float x, float y, int pointer) {
        if (canvasPointers == 0) {
            firstFinger = onFloor(x, y) ? pointer : -1;
            canvasFirst.set(x, y);
            canvasDragged = false;
        } else {
            canvasDragged = true;
            if (firstFinger >= 0 && secondFinger < 0 && onFloor(x, y)) {
                secondFinger = pointer;
                canvasSecond.set(x, y);
            }
        }
        canvasPointers |= 1 << pointer;
    }

    void canvasTouchDragged(float x, float y, int pointer) {
        if (pointer != firstFinger && pointer != secondFinger) return;
        if (secondFinger >= 0) {
            Vector2 moving = pointer == firstFinger ? canvasFirst : canvasSecond;
            float oldDistance = canvasFirst.dst(canvasSecond);
            canvas.pan((x - moving.x) / 2f, (moving.y - y) / 2f);
            moving.set(x, y);
            float distance = canvasFirst.dst(canvasSecond);
            if (oldDistance > 1f && distance > 1f) {
                canvas.zoomAt((canvasFirst.x + canvasSecond.x) / 2f,
                        canvasY((canvasFirst.y + canvasSecond.y) / 2f), distance / oldDistance);
            }
        } else if (canvasDragged || canvasFirst.dst2(x, y) >= 144f) {
            canvas.pan(x - canvasFirst.x, canvasFirst.y - y);
            canvasFirst.set(x, y);
            canvasDragged = true;
        }
    }

    void canvasTouchUp(float x, float y, int pointer) {
        if (pointer == firstFinger && !canvasDragged && canvasFirst.dst2(x, y) < 144f && onFloor(x, y)) {
            canvasTaps.add(new Vector2(x, y));
        }
        if (pointer == firstFinger || pointer == secondFinger) {
            firstFinger = -1;
            secondFinger = -1;
        }
        canvasPointers &= ~(1 << pointer);
    }

    void cancelCanvasInput() {
        canvasTaps.clear();
        canvasPointers = 0;
        firstFinger = -1;
        secondFinger = -1;
    }

    private void tapFloor(float x, float y) {
        // a touch on a button is a button press, never a corner: the press that starts a pass
        // would otherwise land as its first point
        if (slotAt(worldW, x, y) >= 0) {
            return;
        }
        if (wallMode) {
            wallPoints.add(new PointMm((int) Math.round(canvas.xOf(x)),
                    (int) Math.round(canvas.yOf(canvasY(y)))));
            hint = wallPoints.size() == 1 ? "ONE POINT - TAP ANOTHER" : "TAP ANOTHER, OR FINISH";
            return;
        }
        if (!boundaryWalking) {
            String hit = wallAt(x, y);
            if (hit != null) {
                if (hit.equals(selectedWallId)) {
                    selectedWallId = null;                 // same wall again: let go
                    hint = "";
                    return;
                }
                selectedWallId = hit;
                focusOnWall(hit);
                hint = "WALL SELECTED - HOLD DELETE TO REMOVE IT";
                return;
            }
            if (selectedWallId != null) {
                selectedWallId = null;
                hint = "";
            }
        }
        if (!FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) return;
        if (drawStage == FieldDrawFlow.Stage.WALL_DRAWING
                && FieldDrawFlow.isDrawer(drawerId(), meId())) {
            // walls are tapped, not walked: the first tap is one end, the second is the other
            PointMm at = new PointMm((int) Math.round(canvas.xOf(x)),
                    (int) Math.round(canvas.yOf(canvasY(y))));
            if (pendingWallStart == null) {
                pendingWallStart = at;
                hint = "TAP THE OTHER END OF THE WALL";
            } else {
                pendingWallEnd = at;
                hint = "KEEP THE WALL, OR THROW IT AWAY";
            }
        } else if (drawingPassOpen() && manualSetup()) {
            manualPen.moveTo(new PointMm((int) Math.round(canvas.xOf(x)),
                    (int) Math.round(canvas.yOf(canvasY(y)))));
            recordStep(manualPen.position(), true);
        }
    }

    private void matchTouch(float x, float y, boolean down, boolean tap) {
        if (liveMatch) matchHoldInput(x, y, down, tap);
        boolean onHold = liveMatch && selfRole == Role.THIEF && onMatchHold(x, y);
        if ((tap || (down && !touchedLastFrame)) && onFloor(x, y) && !onHold) {
            double mapX = canvas.xOf(x) / 1000.0;
            double mapY = canvas.yOf(canvasY(y)) / 1000.0;
            if (matchView) {
                pose.placeAt(mapX, mapY);
            } else if (activePose().isManualFallback()) {
                com.lightchase.contracts.field.FieldPoseFrame frame = activePose().latest();
                PointM at = frame != null && frame.position() != null ? frame.position() : new PointM(0, 0);
                activePose().nudgeManual(mapX - at.x(), mapY - at.y());
                hint = "POSITION SET";
            }
        }
        touchedLastFrame = down;
    }

    private boolean onMatchHold(float x, float y) {
        return Math.hypot(x - holdButtonX(), y - holdButtonY()) < 70f;
    }

    /** Centres the view on one wall and zooms so that wall fills a comfortable part of screen. */
    private void focusOnWall(String wallId) {
        for (Wall wall : editor.walls()) {
            if (!wall.id().equals(wallId)) {
                continue;
            }
            beginFocus(Math.min(wall.a().xMm(), wall.b().xMm()),
                    Math.min(wall.a().yMm(), wall.b().yMm()),
                    Math.max(wall.a().xMm(), wall.b().xMm()),
                    Math.max(wall.a().yMm(), wall.b().yMm()), 2500.0);
            return;
        }
    }

    /** Glides the view so a box of the floor plan fills the screen with some room around it. */
    private void beginFocus(double minX, double minY, double maxX, double maxY, double padMm) {
        focusFromScale = canvas.scale();
        focusFromX = canvas.centre().xMm();
        focusFromY = canvas.centre().yMm();

        double px = Math.max(1.0, maxX - minX);
        double py = Math.max(1.0, maxY - minY);
        double usableW = Math.max(1f, worldW - 2f * 120f);
        double usableH = Math.max(1f, worldH - 2f * 160f);      // leave the button row clear
        focusToScale = Math.min(usableW / (px + 2 * padMm), usableH / (py + 2 * padMm));
        focusToX = (minX + maxX) / 2.0;
        focusToY = (minY + maxY) / 2.0;
        focusT = 0f;
        focusMoving = true;
    }

    /** Glides the view onto the whole floor after it was walked. */
    private void focusOnRing(List<PointMm> ring) {
        if (ring.size() < 2) {
            return;
        }
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (PointMm point : ring) {
            minX = Math.min(minX, point.xMm());
            maxX = Math.max(maxX, point.xMm());
            minY = Math.min(minY, point.yMm());
            maxY = Math.max(maxY, point.yMm());
        }
        beginFocus(minX, minY, maxX, maxY, 800.0);
    }

    /** Advances the wall focus animation; called once per frame. */
    private void tickFocus(float dtSeconds) {
        if (!focusMoving) {
            return;
        }
        focusT = Math.min(1f, focusT + dtSeconds / FOCUS_SECONDS);
        float e = focusT * focusT * (3f - 2f * focusT);      // smooth start and stop
        canvas.setView(focusFromScale + (focusToScale - focusFromScale) * e,
                focusFromX + (focusToX - focusFromX) * e,
                focusFromY + (focusToY - focusFromY) * e);
        if (focusT >= 1f) {
            focusMoving = false;
        }
    }

    private String wallAt(float x, float y) {
        PointMm touch = new PointMm(Math.round(x), Math.round(y));
        String nearest = null;
        double limit = 40;
        for (Wall wall : editor.walls()) {
            double distance = FieldMaterialSpawner.distanceToSegmentMm(touch,
                    new PointMm(Math.round(screenX(wall.a().xMm())), Math.round(screenY(wall.a().yMm()))),
                    new PointMm(Math.round(screenX(wall.b().xMm())), Math.round(screenY(wall.b().yMm()))));
            if (distance <= limit) {
                nearest = wall.id();
                limit = distance;
            }
        }
        return nearest;
    }


    private void keepOrDiscardWall(boolean keep) {
        String id = keep ? editor.addWall(pendingWallStart, pendingWallEnd) : null;
        hint = !keep ? "WALL DISCARDED" : id == null ? "THE WALL WAS REFUSED" : "WALL " + id + " KEPT";
        if (id == null) clearWallPreview();
        wallWalking = false;
        pendingWallStart = null;
        pendingWallEnd = null;
    }

    private void clearWallPreview() {
        trail.clear();
        previewDirty = false;
        previewClearStage = com.lightchase.contracts.field.FieldPreviewStage.WALL;
    }

    private void finishPass() {
        if (!trail.backAtStart(1200)) {
            hint = "WALK BACK TO THE START BEFORE ENDING THE PASS";
            return;
        }
        // Manual taps specify deliberate corners, while tracked walks need noise smoothing.
        List<PointMm> ring = trail.boundary(300, manualTrail ? 0 : 2);
        if (!editor.setBoundary(ring)) {
            hint = "THE FLOOR NEEDS AT LEAST THREE CORNERS";
            return;
        }
        hint = "BOUNDARY " + ring.size() + " CORNERS";
        trail.clear();
        boundaryWalking = false;
        passFinished = true;
        previewDirty = true;
        fitCanvas = true;
        // The room decides the stage from here; the page only reports what it walked.
    }

    private void finishWall() {
        List<PointMm> walked = trail.trail();
        if (walked.size() < 2) {
            hint = "WALK TO THE OTHER END OF THE WALL";
            return;
        }
        PointMm start = walked.get(0);
        PointMm end = walked.get(walked.size() - 1);
        if (Math.hypot(end.xMm() - start.xMm(), end.yMm() - start.yMm()) < rules.minSegmentMm()) {
            hint = "THE WALL IS TOO SHORT TO KEEP";
            return;
        }
        wallWalking = false;
        pendingWallStart = start;
        pendingWallEnd = end;
        trail.clear();
        trail.add(start);
        trail.add(end);
        previewDirty = true;
        hint = "KEEP THIS WALL, OR THROW IT AWAY";
    }







    private void toggleMatch() {
        String problem = editor.firstProblem(rules);
        FieldSetupFlow.Stage stage = FieldSetupFlow.stage(host, floorSubmitted);
        if (matchView) {
            matchView = false;
            activePose().stop();
            blip = null;
            hint = "BACK TO EDITING";
            return;
        }
        if (!FieldSetupFlow.canSubmit(stage, problem) && stage != FieldSetupFlow.Stage.READY) {
            hint = problem == null ? FieldSetupFlow.status(stage) : problem;
            return;
        }
        floorSubmitted = true;          // the floor is handed over on the way in
        matchView = true;
        activePose().start("LC_FIELD_REF_1");
        activePose().setRole(Role.THIEF);
        activePose().requestAlignment();
        pose.placeAt(2.0, 2.0);
        blip = null;
        hint = "TAP TO WALK";
        return;
    }



    private com.lightchase.client.field.FieldPoseSource activePose() {
        return roomState != null && externalPose != null ? externalPose : pose;
    }

    void usePoseSource(com.lightchase.client.field.FieldPoseSource source) {
        this.externalPose = source;
        this.posePen = source == null ? null : new PosePenSource(source);
        this.cameraPreviewSource = source instanceof CameraPreviewSource
                ? (CameraPreviewSource) source : null;
        if (source == null) cameraPreview.dispose();
    }

    private void startDrawingPose() {
        framePen = null;
        activePose().start("LC_FIELD_REF_1");
        activePose().requestAlignment();
    }

    private void resetDrawingPass() {
        setupControls.cancel();
        cancelCanvasInput();
        boundaryWalking = false;
        passFinished = false;
        wallWalking = false;
        pendingWallStart = null;
        pendingWallEnd = null;
        selectedWallId = null;
        pendingConfirmStage = null;
        pendingRestart = false;
        previewClearStage = null;
        previewDirty = false;
        setupPen = null;
        trail.clear();
    }

    /** Forgets the room this page was drawing for; the next session starts from nothing. */
    void resetSession() {
        if (debugRoom) {
            return;                        // the sandbox room is not a session to be reset
        }
        active = false;
        roomState = null;
        liveMatch = false;
        matchView = false;
        lastSnapshot = null;
        appliedMapRevision = -1;
        publishAttemptedRevision = -1;
        publishBaseRevision = -1;
        lastServerSetupStage = com.lightchase.contracts.field.FieldSetupStage.NONE;
        drawStage = FieldDrawFlow.Stage.NONE;
        selfRole = null;
        roomSetupDrawerId = null;
        selfPlayerId = null;
        resetDrawingPass();
        setupControls.set(null, null, null);
        setupControls.cancel(true);
        fitCanvas = true;
        intentHeld = false;
        intentDrop = false;
        touchedLastFrame = false;
        lastPreviewSentAtMs = 0;
        previewWall = List.of();
        previewBoundary = List.of();
        floorSubmitted = false;
        blip = null;
        editor.clear();
        hint = "";
    }

    com.lightchase.contracts.field.FieldPoseFrame latestPoseFrame() {
        return activePose().latest();
    }

    /**
     * Takes the authoritative room and rewrites the page's own stage from it.
     *
     * <p>The room is the only thing that decides which pass is open, which map is real and whether a
     * match is running; the page never advances a networked stage by itself. The local editor only
     * collects what the drawer walked until the server accepts it - and once the map is published,
     * the server's canonical copy replaces the local one, because that is what both phones render.
     */
    void updateNetworkSetup(com.lightchase.contracts.RoomSnapshot room, String selfId) {
        if (room == null || (roomState == room && Objects.equals(selfPlayerId, selfId))) return;
        boolean drawerChanged = !Objects.equals(roomSetupDrawerId, room.setupDrawerId())
                || !Objects.equals(selfPlayerId, selfId);
        boolean revisionChanged = roomState != null && room.fieldRevision() != roomState.fieldRevision();
        boolean enteringMatch = !liveMatch && (room.phase() == com.lightchase.contracts.RoomPhase.RUNNING
                || room.phase() == com.lightchase.contracts.RoomPhase.COUNTDOWN);
        roomState = room;
        active = false;
        matchView = false;
        roomSetupDrawerId = room.setupDrawerId();
        selfPlayerId = selfId;
        liveMatch = room.phase() == com.lightchase.contracts.RoomPhase.RUNNING
                || room.phase() == com.lightchase.contracts.RoomPhase.COUNTDOWN;
        Role role = roleOf(room, selfId);
        if (role != null && role != selfRole) activePose().setRole(role);
        selfRole = role;
        if (enteringMatch) fitCanvas = true;
        if (room.phase() == com.lightchase.contracts.RoomPhase.LOBBY
                || room.phase() == com.lightchase.contracts.RoomPhase.COUNTDOWN) lastSnapshot = null;
        applyPublishedMap(room);
        if (room.setupStage() != lastServerSetupStage || drawerChanged || revisionChanged) {
            FieldDrawFlow.Stage previousStage = drawStage;
            // reaching READY means both players confirmed: hand the finished floor to the app once
            if (room.setupStage() == com.lightchase.contracts.field.FieldSetupStage.READY
                    && lastServerSetupStage != com.lightchase.contracts.field.FieldSetupStage.READY) {
                if (drawsBoundary()) {
                    publishBaseRevision = room.fieldRevision();
                }
            }
            lastServerSetupStage = room.setupStage();
            publishAttemptedRevision = -1;
            drawStage = mapServerSetupStage(room.setupStage());
            resetDrawingPass();
            if (room.fieldMap() == null && committedBoundary != null
                    && editor.boundary().isEmpty()) {
                // the room has no floor yet: keep the one this player walked
                editor.setBoundary(committedBoundary);
            }
            if (previousStage != drawStage || drawerChanged) fitCanvas = true;
            if (drawStage == FieldDrawFlow.Stage.NONE || drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING
                    || drawStage == FieldDrawFlow.Stage.READY) {
                previewBoundary = List.of();
                previewWall = List.of();
            } else if (drawStage == FieldDrawFlow.Stage.WALL_DRAWING) {
                previewWall = List.of();
            }
            if (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING) {
                // A new floor is walked from scratch; last round's walls do not belong on it.
                editor.clear();
                if (FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) startDrawingPose();
            } else if (drawStage == FieldDrawFlow.Stage.NONE && room.fieldMap() == null) {
                editor.clear();
                intentHeld = false;
                intentDrop = false;
            }
            hint = FieldDrawFlow.status(drawStage, drawerId(), meId());
        }
        maybePublishMap(room);
    }

    /** Puts the server's accepted floor into the editor, once per field revision. */
    private void applyPublishedMap(com.lightchase.contracts.RoomSnapshot room) {
        com.lightchase.contracts.field.FieldMap map = room.fieldMap();
        if (map == null || map.map() == null || room.fieldRevision() == appliedMapRevision) {
            return;
        }
        appliedMapRevision = room.fieldRevision();
        editor.applyDraft(map.map());
        trail.clear();
        previewWall = List.of();
        previewBoundary = List.of();
        previewDirty = false;
        fitCanvas = true;
        hint = "FLOOR ACCEPTED";
    }

    /**
     * Builds and hands over the complete map once both passes are confirmed.
     *
     * <p>Only the host may publish, and the server names the host the drawer, so the phone that
     * walked the floor is the phone that assembles it. The task points are not walked: they are
     * generated from the floor in {@link com.lightchase.client.field.FieldMapBuilder}, so the room
     * gets a playable map without anyone stopping to tap coordinates in.
     */
    private void maybePublishMap(com.lightchase.contracts.RoomSnapshot room) {
        if (liveMatch || room.phase() != com.lightchase.contracts.RoomPhase.LOBBY
                || room.setupStage() != com.lightchase.contracts.field.FieldSetupStage.READY
                || room.fieldMap() != null
                || selfPlayerId == null || !selfPlayerId.equals(room.hostPlayerId())
                || room.fieldRevision() == publishAttemptedRevision) {
            return;
        }
        publishAttemptedRevision = room.fieldRevision();
        if (editor.boundary().size() < 3) {
            hint = "NO FLOOR TO PUBLISH";
            return;
        }
        com.lightchase.contracts.field.FieldMapDraft draft =
                com.lightchase.client.field.FieldMapBuilder.build(
                        editor.boundary(), editor.walls(), rules);
        if (draft == null) {
            hint = "THE WALKED FLOOR CANNOT HOLD A ROUND";
            return;
        }
        // Show the starts and task points before the authority answers, so a rejection is not the
        // first time the drawer sees what was submitted.
        editor.applyDraft(draft);
        publishBaseRevision = room.fieldRevision();
        hint = "PUBLISHING THE FLOOR";
    }

    private static Role roleOf(com.lightchase.contracts.RoomSnapshot room, String selfId) {
        if (room == null || selfId == null) {
            return null;
        }
        for (com.lightchase.contracts.RoomMember p : room.players()) {
            if (selfId.equals(p.playerId())) {
                return p.role();
            }
        }
        return null;
    }

    /** The redraw the player asked for, drained once by the app that owns the transport. */
    boolean takeRestartToSend() {
        boolean v = pendingRestart;
        pendingRestart = false;
        return v;
    }

    com.lightchase.contracts.field.ConfirmFieldSetup takeConfirmStage() {
        com.lightchase.contracts.field.FieldPreviewStage s = pendingConfirmStage;
        pendingConfirmStage = null;
        return s == null ? null : new com.lightchase.contracts.field.ConfirmFieldSetup(s);
    }


    com.lightchase.contracts.field.FieldDrawPreview takePreviewToSend(long nowMs, long fieldRevision) {
        if (previewClearStage != null) {
            com.lightchase.contracts.field.FieldPreviewStage s = previewClearStage;
            previewClearStage = null;
            previewDirty = false;
            return new com.lightchase.contracts.field.FieldDrawPreview(fieldRevision, s, List.of());
        }
        if (!previewDirty || (pendingConfirmStage == null && nowMs - lastPreviewSentAtMs < 80L)) {
            return null;
        }
        com.lightchase.contracts.field.FieldPreviewStage stageName;
        if (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING) {
            stageName = com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY;
        } else if (drawStage == FieldDrawFlow.Stage.WALL_DRAWING) {
            stageName = com.lightchase.contracts.field.FieldPreviewStage.WALL;
        } else {
            return null;
        }
        List<PointMm> raw = drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING && passFinished
                ? editor.boundary() : trail.trail();
        int maxPoints = 40;
        List<PointM> pts;
        if (raw.size() <= maxPoints) {
            pts = new ArrayList<>(raw.size());
            for (PointMm p : raw) {
                pts.add(new PointM(p.xMm() / 1000.0, p.yMm() / 1000.0));
            }
        } else {
            pts = new ArrayList<>(maxPoints);
            for (int i = 0; i < maxPoints; i++) {
                int idx = (int) Math.round(i * (raw.size() - 1.0) / (maxPoints - 1.0));
                PointMm p = raw.get(idx);
                pts.add(new PointM(p.xMm() / 1000.0, p.yMm() / 1000.0));
            }
        }
        previewDirty = false;
        lastPreviewSentAtMs = nowMs;
        return new com.lightchase.contracts.field.FieldDrawPreview(fieldRevision, stageName, pts);
    }

    private static FieldDrawFlow.Stage mapServerSetupStage(com.lightchase.contracts.field.FieldSetupStage stage) {
        switch (stage) {
            case BOUNDARY_DRAWING: return FieldDrawFlow.Stage.BOUNDARY_DRAWING;
            case BOUNDARY_REVIEW: return FieldDrawFlow.Stage.BOUNDARY_REVIEW;
            case BOUNDARY_CONFIRMING: return FieldDrawFlow.Stage.BOUNDARY_CONFIRMING;
            case WALL_DRAWING: return FieldDrawFlow.Stage.WALL_DRAWING;
            case WALL_REVIEW: return FieldDrawFlow.Stage.WALL_REVIEW;
            case WALL_CONFIRMING: return FieldDrawFlow.Stage.WALL_CONFIRMING;
            case READY: return FieldDrawFlow.Stage.READY;
            default: return FieldDrawFlow.Stage.NONE;
        }
    }

    /** The server's view of this match, or null while nothing has arrived. */
    private com.lightchase.contracts.field.FieldPlayerView fieldView() {
        return lastSnapshot == null ? null : lastSnapshot.view();
    }

    /**
     * Places the pickups and drops once the floor exists. The host never decides where the loot is,
     * so this runs off the room's own shape and a seed derived from it.
     */
    private void spawnMaterials() {
        if (editor.boundary().size() < 3) {
            return;
        }
        java.util.List<java.util.List<com.lightchase.contracts.field.PointMm>> walls =
                new java.util.ArrayList<>();
        for (Wall wall : editor.walls()) {
            walls.add(java.util.List.of(wall.a(), wall.b()));
        }
        long seed = editor.boundary().size() * 1000L + editor.walls().size();
        double span = FieldMaterialSpawner.span(editor.boundary());
        // The band scales with the room, so a small floor does not ask for a cross-building walk.
        int minPair = (int) Math.round(span * 0.30);
        int maxPair = (int) Math.round(span * 0.70);
        java.util.List<FieldMaterialSpawner.Site> sites = FieldMaterialSpawner.generate(
                editor.boundary(), walls, 3, 800, minPair, maxPair, seed);
        for (int i = 0; i < sites.size(); i++) {
            editor.placeMaterial(i, sites.get(i).pickup, sites.get(i).delivery);
        }

        java.util.List<com.lightchase.contracts.field.PointMm> exits = FieldMaterialSpawner.exits(
                editor.boundary(), walls, 2, 800, (int) Math.round(span * 0.45), seed + 1);
        for (int i = 0; i < exits.size(); i++) {
            editor.placeExit(i, exits.get(i));
        }
    }

    private void demoRoom() {
        FieldEditorState fresh = new FieldEditorState();
        fresh.addRectangleBoundary(new PointMm(0, 0), new PointMm(12000, 10000));
        fresh.addWall(new PointMm(6000, 0), new PointMm(6000, 4000));
        fresh.addDoor(new PointMm(6000, 1000), new PointMm(6000, 1900));
        editor = fresh;
        matchView = false;
        fitCanvas = true;
        hint = "DEMO ROOM 12 x 10 M";
    }

    // ---- drawing -------------------------------------------------------------------------


    void draw(ShapeRenderer shapes, Batch batch, UiFonts fonts, Viewport ui) {
        ui.apply();
        layoutCanvas(ui.getWorldWidth(), ui.getWorldHeight());
        boolean match = showMatchView();
        PageChrome.Spec spec = spec();

        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(ui.getCamera().combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(UiTheme.BG);
        shapes.rect(0, 0, worldW, worldH);
        if (match) {
            drawFloor(shapes);
            drawBeam(shapes);
            drawActors(shapes);
            if (selfRole == Role.THIEF || matchView) drawHold(shapes);
            drawMinimap(shapes, worldW, editor.boundary());
        } else {
            drawSetupFloor(shapes, ui);
            drawGrid(shapes, worldW);
            drawSetupSlots(shapes);
            drawCameraPreviewFrame(shapes);
        }
        if (match) {
            PageChrome.drawSurfaces(shapes, ui, spec);   // the setup screen is canvas only
        }
        shapes.end();

        batch.setProjectionMatrix(ui.getCamera().combined);
        batch.begin();
        if (match) {
            PageChrome.drawText(batch, fonts, ui, spec);
            drawHoldLabel(batch, fonts);
        } else {
            drawSlotWords(batch, fonts);      // the slots carry the words in the setup view
            if (hint != null && !hint.isEmpty()) {
                UiDraw.text(batch, fonts.mono, hint, UiTheme.MARGIN,
                        worldH - 34f, UiTheme.MUTED, 1f);
            }
            if (editor.boundary().size() >= 3) {
                String tally = confirmedTally() + "/2 CONFIRMED";
                float tw = UiDraw.width(fonts.mono, tally, 1f);
                UiDraw.text(batch, fonts.mono, tally, worldW - UiTheme.MARGIN - tw,
                        worldH - 34f, UiTheme.MUTED, 1f);
            }
        }
        batch.end();
        if (!match) drawCameraPreview(ui);
    }

    /** True when the drawer's camera is available and the page should show its thumbnail. */
    private boolean showCameraPreview() {
        return !showMatchView() && !manualSetup() && cameraPreviewSource != null
                && cameraPreview.available() && cameraPreviewSource.cameraPreviewReady();
    }

    private Rectangle cameraPreviewBounds() {
        float width = Math.min(180f, worldW * 0.22f);
        float height = width * 0.75f;
        cameraPreviewBounds.set(worldW - UiTheme.MARGIN - width - 2f * HOLD_R - 16f,
                FLOOR_LIFT + FLOOR_HEIGHT - height - 10f, width, height);
        return cameraPreviewBounds;
    }

    /** A dark bed under the camera image, drawn with the rest of the map so the frame has an edge. */
    private void drawCameraPreviewFrame(ShapeRenderer shapes) {
        if (!showCameraPreview()) return;
        Rectangle r = cameraPreviewBounds();
        shapes.setColor(0f, 0f, 0f, 0.72f);
        shapes.rect(r.x - 3f, r.y - 3f, r.width + 6f, r.height + 6f);
    }

    private void drawCameraPreview(Viewport ui) {
        if (!showCameraPreview()) return;
        Rectangle r = cameraPreviewBounds();
        cameraPreview.draw(cameraPreviewSource.cameraPreviewTexture(),
                cameraPreviewSource.cameraPreviewUv(),
                r.x, r.y, r.width, r.height, ui.getCamera().combined);
    }

    float penScreenX() { return canvas.screenX(setupPen.xMm()); }
    float penScreenY() { return worldH - canvas.screenY(setupPen.yMm()); }

    void layoutCanvas(float width, float height) {
        boolean match = showMatchView();
        if (worldW != width || matchCanvas != match) fitCanvas = true;
        worldW = width;
        worldH = height;
        matchCanvas = match;
        float canvasWidth = match ? width - MINIMAP_MAX - UiTheme.MARGIN : width;
        float canvasHeight = match ? MATCH_BAND_BOTTOM - MATCH_BAND_TOP : height;
        canvas.resize(canvasWidth, canvasHeight);
        if (fitCanvas) {
            List<PointMm> frame = editor.boundary();
            if (frame.size() < 2) frame = previewBoundary;
            canvas.fit(frame.size() < 2 ? EMPTY_FRAME : frame, match ? 16f : 36f);
            fitCanvas = false;
        }
    }

    /** The wall being tapped: its points so far, joined, so the player sees what they placed. */
    private void drawWallPoints(ShapeRenderer shapes) {
        if (wallPoints.isEmpty()) {
            return;
        }
        shapes.setColor(UiTheme.ACCENT);
        for (int i = 0; i + 1 < wallPoints.size(); i++) {
            PointMm a = wallPoints.get(i);
            PointMm b = wallPoints.get(i + 1);
            shapes.rectLine(canvas.screenX(a.xMm()), worldH - canvas.screenY(a.yMm()),
                    canvas.screenX(b.xMm()), worldH - canvas.screenY(b.yMm()), 5f);
        }
        for (PointMm point : wallPoints) {
            shapes.circle(canvas.screenX(point.xMm()), worldH - canvas.screenY(point.yMm()),
                    8f, 20);
        }
    }

    private void drawSetupFloor(ShapeRenderer shapes, Viewport ui) {
        shapes.flush();
        // the whole screen is the canvas now: no band, no scissors smaller than the viewport
        floorBounds.set(0f, 0f, worldW, worldH);
        ui.calculateScissors(shapes.getTransformMatrix(), floorBounds, floorScissor);
        if (!ScissorStack.pushScissors(floorScissor)) return;
        try {
            shapes.setColor(CANVAS_BG);           // a dim grey sheet, not the near black page
            shapes.rect(0f, 0f, worldW, worldH);
            drawFloor(shapes);
            drawWallPoints(shapes);
            drawWalkedTrail(shapes);
            boolean closed = drawStage != FieldDrawFlow.Stage.BOUNDARY_DRAWING;
            shapes.setColor(1f, 1f, 1f, 0.40f);
            drawPreviewLine(shapes, previewBoundary, closed);
            drawPreviewLine(shapes, previewWall, false);
            PointMm pen = manualSetup() && drawingPassOpen() && manualTrail && trail.size() > 0
                    ? manualPen.position() : setupPen;
            if (pen != null) {
                shapes.setColor(UiTheme.ACCENT);
                dot(shapes, pen, 9f);
            }
        } finally {
            shapes.flush();
            ScissorStack.popScissors();
        }
    }

    /** The words: inside the two circles, and on the READY slab. */
    private void drawSlotWords(Batch batch, UiFonts fonts) {
        if (wallMode) {
            if (!wallPoints.isEmpty()) {
                drawCircleWord(batch, fonts, 0, actionSlot.label(), actionSlot.alpha());
            }
            drawCircleWord(batch, fonts, 1, wallSlot.label(), wallSlot.alpha());
            return;
        }
        drawCircleWord(batch, fonts, 0, actionSlot.label(),
                actionVis * actionSlot.alpha());
        if (wallVis > 0.02f) {
            drawCircleWord(batch, fonts, 1, wallSlot.label(), wallVis * wallSlot.alpha());
            if (confirmVis <= 0.02f) {
                return;                     // nothing to confirm: the slab is not there either
            }
            String confirm = selectedWallId != null ? "DELETE" : "CONFIRM";
            float confirmAlpha = confirmVis * confirmSlot.alpha();
            float cap = UiDraw.capHeight(fonts.cta);
            String fitted = UiDraw.fit(fonts.cta, confirm, CONFIRM_W - 24f, 1.5f);
            float tw = UiDraw.width(fonts.cta, fitted, 1.5f);
            batch.setColor(1f, 1f, 1f, confirmAlpha);
            UiDraw.text(batch, fonts.cta, fitted, confirmLeft(worldW) + (CONFIRM_W - tw) / 2f,
                    worldH - (CONFIRM_BOTTOM + CONFIRM_H) + (CONFIRM_H - cap) / 2f,
                    Color.WHITE, 1.5f);
            batch.setColor(Color.WHITE);
        }
    }

    /** A label inside a circle: as many lines as the words need, each fitted to the diameter. */
    private void drawCircleWord(Batch batch, UiFonts fonts, int index, String text, float alpha) {
        if (text == null || text.isEmpty() || alpha <= 0.01f) {
            return;
        }
        float cx = circleCx(worldW);
        float cy = circleCy(index);
        float maxWidth = 2f * HOLD_R - 26f;

        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (UiDraw.width(fonts.mono, candidate, 1f) <= maxWidth || line.length() == 0) {
                line.setLength(0);
                line.append(candidate);
            } else {
                lines.add(line.toString());
                line.setLength(0);
                line.append(word);
            }
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }

        float cap = UiDraw.capHeight(fonts.mono);
        float lineH = cap + 4f;
        float top = worldH - cy - (lines.size() * lineH) / 2f + 2f;
        for (int i = 0; i < lines.size(); i++) {
            String shown = UiDraw.fit(fonts.mono, lines.get(i), maxWidth, 1f);
            float tw = UiDraw.width(fonts.mono, shown, 1f);
            batch.setColor(1f, 1f, 1f, alpha);
            UiDraw.text(batch, fonts.mono, shown, cx - tw / 2f, top + i * lineH, Color.WHITE, 1f);
            batch.setColor(Color.WHITE);
        }
    }

    /** How many players have confirmed, as far as the room has told us. */
    private int confirmedTally() {
        if (roomState == null || roomState.confirmedCount() == null) {
            return 0;
        }
        return Math.max(0, Math.min(2, roomState.confirmedCount()));
    }

    /** Grid spacing in millimetres, chosen so the lines never crowd or vanish while zooming. */
    private double gridStepMm() {
        double step = 1000.0;
        while (step * canvas.scale() < 28.0 && step < 20000.0) step *= 2.0;
        while (step * canvas.scale() > 140.0 && step > 50.0) step /= 2.0;
        return step;
    }

    // gridStepMm targets at least 28 screen units between lines, plus one edge on each side.
    private static int gridLineLimit(float extent) {
        return 2 + (int) Math.ceil(extent / 28.0);
    }

    /** The canvas sheet: dim grey, with a finer grid and a brighter line every five steps. */
    private void drawGrid(ShapeRenderer shapes, float w) {
        double step = gridStepMm();
        if (step <= 0) {
            return;
        }
        double leftMm = canvas.xOf(0f);
        double rightMm = canvas.xOf(w);
        double topMm = canvas.yOf(0f);
        double bottomMm = canvas.yOf(worldH);

        // Bound work by viewport size even if a corrupt coordinate saturates a long.
        // An inclusive loop ending at Long.MAX_VALUE would wrap around and never finish.
        double first = Math.floor(leftMm / step);
        double firstY = Math.floor(bottomMm / step);
        if (!Double.isFinite(first) || !Double.isFinite(firstY)) return;
        int columns = gridLineLimit(w);
        int rows = gridLineLimit(worldH);
        for (int offset = 0; offset < columns; offset++) {
            long i = (long) (first + offset);
            if (i * step > rightMm) break;
            float x = canvas.screenX(i * step);
            shapes.setColor(i % 5 == 0 ? GRID_MAJOR : GRID_MINOR);
            shapes.rect(x, 0f, i % 5 == 0 ? 2f : 1f, worldH);
        }
        for (int offset = 0; offset < rows; offset++) {
            long i = (long) (firstY + offset);
            if (i * step > topMm) break;
            float y = worldH - canvas.screenY(i * step);
            shapes.setColor(i % 5 == 0 ? GRID_MAJOR : GRID_MINOR);
            shapes.rect(0f, y, w, i % 5 == 0 ? 2f : 1f);
        }
    }

    private void drawSetupSlots(ShapeRenderer shapes) {
        drawSlots(shapes, worldW);
    }

    /** The old three slot renderer, kept until the labels are fully ported. */
    private void drawSetupSlotsLegacy(ShapeRenderer shapes) {
        for (int i = 0; i < FieldSetupControls.COUNT; i++) {
            var slot = setupControls.slot(i);
            if (slot.label().isEmpty() && !slot.enabled) continue;
            float left = slotLeft(i);
            float width = slotWidth();
            ShapeKit.rounded(shapes, left, SLOT_BOTTOM, width, UiTheme.CTA_H, 8f, UiTheme.LINE);
            float fill = width * setupControls.progress(i);
            if (fill > 0f) {
                shapes.setColor(UiTheme.ACCENT);
                shapes.rect(left + 5f, SLOT_BOTTOM + 5f, Math.min(width - 10f, fill), UiTheme.CTA_H - 10f);
            }
        }
    }

    private void drawSetupLabels(Batch batch, UiFonts fonts) {
        for (int i = 0; i < FieldSetupControls.COUNT; i++) {
            var slot = setupControls.slot(i);
            if (slot.label().isEmpty()) continue;
            String label = UiDraw.fit(fonts.cta, " ", slotWidth() - 20f, 1f);
            float width = UiDraw.width(fonts.cta, label, 1f);
            Color color = slot.enabled ? UiTheme.TEXT : UiTheme.MUTED;
            slotInk.set(color.r, color.g, color.b, slot.alpha());
            UiDraw.text(batch, fonts.cta, label, slotLeft(i) + (slotWidth() - width) / 2f,
                    UiTheme.CTA_TOP + (UiTheme.CTA_H - UiDraw.capHeight(fonts.cta)) / 2f, slotInk, 1f);
        }
    }

    private PageChrome.Spec spec() {
        if (!showMatchView()) {
            String message = hint.isEmpty() ? FieldDrawFlow.status(drawStage, drawerId(), meId()) : hint;
            boolean showTracking = !manualSetup()
                    && (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING
                        || drawStage == FieldDrawFlow.Stage.WALL_DRAWING)
                    && FieldDrawFlow.isDrawing(drawStage, drawerId(), meId());
            String inputStatus = showTracking ? activePose().trackingHint() : "";
            if (inputStatus.isEmpty() && manualSetup()) inputStatus = "MANUAL INPUT";
            String footer = inputStatus.isEmpty() ? message : message + "  /  " + inputStatus;
            return new PageChrome.Spec("LIGHT \u00B7 CHASE", "FIELD MAP / " + stageWord(),
                    List.of(), "", false, "", "", footer);
        }

        com.lightchase.contracts.field.FieldPlayerView view = fieldView();
        boolean carrying = view != null && view.thief() != null
                && view.thief().carriedMaterialId() != null;
        List<PageChrome.Chip> chips = List.of(new PageChrome.Chip("MARKS",
                        (view == null ? 0 : view.marks()) + " / 3"),
                new PageChrome.Chip("CARRIED", carrying ? "1" : "NONE"),
                new PageChrome.Chip("DELIVERED", (view == null ? 0 : view.deliveredCount()) + " / 3"));
        String footer = hint.isEmpty() ? "WAITING FOR THE FIRST FRAME" : hint;
        if (view != null) {
            String exits = view.exitsOpen() ? "EXITS OPEN" : "EXITS CLOSED";
            String guard = view.thief() != null && view.thief().protectionRemainingTicks() > 0
                    ? "  PROTECTED " + Math.round(view.thief().protectionRemainingTicks()
                        / (double) Math.max(1, rules.tickRate())) + "S" : "";
            String clock = liveMatch ? "  " + view.remainingTicks() / Math.max(1, rules.tickRate()) + "S" : "";
            footer = (hint.isEmpty() ? "" : hint + "   ") + exits + guard + clock;
        }
        if (liveMatch) {
            String inputStatus = activePose().trackingHint();
            if (inputStatus.isEmpty() && activePose().isManualFallback()) inputStatus = "MANUAL INPUT";
            if (!inputStatus.isEmpty()) footer = inputStatus + "  /  " + footer;
        }
        return new PageChrome.Spec("LIGHT \u00B7 CHASE", "FIELD MATCH", chips,
                selfRole == Role.THIEF ? "THIEF" : "POLICE", true, "", "", footer);
    }

    private String stageWord() {
        switch (drawStage) {
            case BOUNDARY_DRAWING: return "BOUNDARY";
            case BOUNDARY_REVIEW:
            case BOUNDARY_CONFIRMING: return "REVIEW";
            case WALL_DRAWING: return "WALLS";
            case WALL_REVIEW:
            case WALL_CONFIRMING: return "REVIEW";
            case READY: return "READY";
            default: return "IDLE";
        }
    }


    private void drawFloor(ShapeRenderer shapes) {
        List<PointMm> ring = editor.boundary();
        shapes.setColor(BOUNDARY_INK);
        for (int i = 0; i < ring.size(); i++) {
            thickLine(shapes, ring.get(i), ring.get((i + 1) % ring.size()), 7f);
        }
        for (Wall wall : editor.walls()) {
            shapes.setColor(wall.id().equals(selectedWallId) ? UiTheme.TEXT : UiTheme.ACCENT);
            for (WallSegments.Piece piece : WallSegments.solid(wall)) {
                thickLine(shapes, piece.a, piece.b, 6f);
            }
        }
        if (showMatchView()) drawProps(shapes);
    }

    /**
     * The task points on the floor: a hollow ring for where loot is picked up, a filled ring for
     * where it is dropped, and a square for each exit. Shapes rather than colours alone, so the two
     * kinds stay apart for a colour-blind player.
     */
    private void drawProps(ShapeRenderer shapes) {
        com.lightchase.contracts.field.FieldPlayerView view = fieldView();
        if (view != null) {
            drawContractProps(shapes, view);
            return;
        }
        for (MaterialSite site : editor.materials()) {
            if (site.pickup() != null) {
                shapes.setColor(UiTheme.MUTED);
                dot(shapes, site.pickup(), 7f);
            }
            if (site.delivery() != null) {
                shapes.setColor(SELF_RED);
                dot(shapes, site.delivery(), 7f);
            }
        }
        for (ExitSite exit : editor.exits()) {
            if (exit.point() == null) {
                continue;
            }
            float x = screenX(exit.point().xMm());
            float y = screenY(exit.point().yMm());
            shapes.setColor(ACCENT_SOFT);
            shapes.rect(x - 9f, y - 9f, 18f, 18f);
        }
    }

    /**
     * The task points as the server describes them.
     *
     * <p>Both roles see the static points; only the thief is told where a dropped item actually is,
     * because a police player who could see that would simply walk to it.
     */
    private void drawContractProps(ShapeRenderer shapes,
                                   com.lightchase.contracts.field.FieldPlayerView view) {
        java.util.Set<String> picked = new java.util.HashSet<>();
        for (com.lightchase.contracts.field.MaterialOrigin origin : view.origins()) {
            if (origin.everPicked()) {
                picked.add(origin.materialId());
            }
        }
        for (MaterialSite site : editor.materials()) {
            boolean taken = picked.contains(site.id());
            if (site.pickup() != null) {
                shapes.setColor(taken ? UiTheme.FAINT : UiTheme.MUTED);
                dot(shapes, site.pickup(), taken ? 4f : 7f);
            }
            if (site.delivery() != null) {
                shapes.setColor(SELF_RED);
                dot(shapes, site.delivery(), 7f);
            }
        }
        if (view.role() == Role.THIEF && view.thief() != null) {
            for (com.lightchase.contracts.field.FieldGround ground : view.thief().groundMaterials()) {
                if (ground.position() != null) {
                    shapes.setColor(UiTheme.TEXT);
                    dot(shapes, millimetres(ground.position()), 6f);
                }
            }
        }
    }

    /** The other player's line in progress, faint and thin so it cannot be mistaken for the floor. */
    /** The line being walked right now: the player must see what they are drawing. */
    private void drawWalkedTrail(ShapeRenderer shapes) {
        java.util.List<PointMm> walked = trail.trail();
        if (walked.size() < 2) {
            return;
        }
        shapes.setColor(UiTheme.TEXT);
        for (int i = 0; i + 1 < walked.size(); i++) {
            thickLine(shapes, walked.get(i), walked.get(i + 1), 4f);
        }
        shapes.setColor(UiTheme.ACCENT);
        dot(shapes, walked.get(0), 9f);                       // where it started
        dot(shapes, walked.get(walked.size() - 1), 7f);       // and where we are now
    }



    private void drawPreviewLine(ShapeRenderer shapes,
                                 List<PointMm> points, boolean closed) {
        if (points == null || points.size() < 2) return;
        for (int i = 1; i < points.size(); i++) {
            thickLine(shapes, points.get(i - 1), points.get(i), 3f);
        }
        if (closed && points.size() >= 3) {
            thickLine(shapes, points.get(points.size() - 1), points.get(0), 3f);
        }
    }

    private void drawBeam(ShapeRenderer shapes) {
        // The cone is the server's, not ours: its aim decides where the beam points and its
        // FieldBeam decides how far the marking has got. A local guess here would show a player a
        // beam the authority does not agree exists.
        com.lightchase.contracts.field.FieldPlayerView view = fieldView();
        if (view != null && view.role() == Role.THIEF) {
            return;                      // the thief is never sent a beam; drawing one would be a lie
        }
        PointM self = view != null && view.self() != null && view.self().position() != null
                ? view.self().position() : activePose().latest().position();
        Double aim = view != null && view.self() != null && view.self().aimRad() != null
                ? view.self().aimRad() : activePose().latest().aimRad();
        if (self == null || aim == null) {
            return;
        }
        float ox = screenX(self.x() * 1000.0);
        float oy = screenY(self.y() * 1000.0);
        float range = (float) (rules.beamRangeM() * 1000 * canvas.scale());
        float[] fan = FieldSector.fan(ox, oy, aim, range, rules.beamHalfAngleRad(), 24);
        // A beam that is making progress brightens, so the player sees the mark filling up.
        float progress = 0f;
        if (view != null && view.beam() != null && view.beam().requiredTicks() > 0) {
            progress = Math.min(1f, view.beam().progressTicks() / (float) view.beam().requiredTicks());
        }
        shapes.setColor(CONE.r, CONE.g, CONE.b, CONE.a + 0.35f * progress);
        for (int i = 2; i + 3 < fan.length; i += 2) {
            shapes.triangle(fan[0], fan[1], fan[i], fan[i + 1], fan[i + 2], fan[i + 3]);
        }
    }

    private void drawActors(ShapeRenderer shapes) {
        com.lightchase.contracts.field.FieldPlayerView view = fieldView();
        // Only the thief is ever sent a police blip, and only while the server decides it is visible.
        // The local toggle exists for the editor preview alone.
        PointM seenPolice;
        if (view != null) {
            seenPolice = view.role() == Role.THIEF && view.policeBlip() != null
                    ? view.policeBlip().position() : null;
        } else {
            seenPolice = blip;
        }
        PointM self = view != null && view.self() != null && view.self().position() != null
                ? view.self().position() : activePose().latest().position();

        if (seenPolice != null) {
            shapes.setColor(POLICE_BLUE);
            dot(shapes, millimetres(seenPolice), 11f);
        }
        if (self != null) {
            shapes.setColor(SELF_RED);
            dot(shapes, millimetres(self), 11f);
        }
    }

    private void drawHold(ShapeRenderer shapes) {
        FieldInteraction interaction = interaction();
        float cx = holdButtonX();
        float cy = holdButtonY();
        shapes.setColor(UiTheme.LINE);
        shapes.circle(cx, cy, 64f, 48);
        shapes.setColor(FieldHold.pressable(interaction) ? UiTheme.TEXT : UiTheme.FAINT);
        shapes.circle(cx, cy, 56f, 48);
        double progress = FieldHold.progress01(interaction);
        if (progress > 0.01) {
            shapes.setColor(UiTheme.ACCENT);
            shapes.circle(cx, cy, (float) (56 * progress), 48);
        }
    }

    /** The match hold's centre, in the same coordinates the page is drawn in. */
    private float holdButtonX() {
        return worldW - UiTheme.MARGIN - 64f;
    }

    private float holdButtonY() {
        return SLOT_BOTTOM + UiTheme.CTA_H / 2f;
    }

    private void drawHoldLabel(Batch batch, UiFonts fonts) {
        String label = FieldHold.label(interaction());
        if (label.isEmpty()) {
            return;
        }
        float cx = holdButtonX();
        float top = UiTheme.H - holdButtonY() + 76f;
        float width = UiDraw.width(fonts.cta, label, 1.5f);
        UiDraw.text(batch, fonts.cta, label, cx - width / 2f, top,
                FieldHold.pressable(interaction()) ? UiTheme.TEXT : UiTheme.MUTED, 1.5f);
    }

    private void drawMinimap(ShapeRenderer shapes, float w, List<PointMm> ring) {
        float size = Math.min(MINIMAP_MAX, canvas.viewHeight());
        float left = w - UiTheme.MARGIN - size;
        float bottom = floorBottom();
        shapes.setColor(0.10f, 0.11f, 0.13f, 0.92f);
        shapes.rect(left, bottom, size, size);

        FieldCoordinates.Fit mini = FieldCoordinates.fit(ring, size, size, size * 0.08f);
        shapes.setColor(UiTheme.LINE);
        for (int i = 0; i < ring.size(); i++) {
            miniLine(shapes, mini, ring.get(i), ring.get((i + 1) % ring.size()), 1.2f, left, bottom);
        }
        shapes.setColor(UiTheme.ACCENT);
        for (Wall wall : editor.walls()) {
            for (WallSegments.Piece piece : WallSegments.solid(wall)) {
                miniLine(shapes, mini, piece.a, piece.b, 2.4f, left, bottom);
            }
        }
        PointM self = activePose().latest().position();
        if (self != null) {
            shapes.setColor(SELF_RED);
            miniDot(shapes, mini, millimetres(self), 4f, left, bottom);
        }
        if (blip != null) {
            shapes.setColor(POLICE_BLUE);
            miniDot(shapes, mini, millimetres(blip), 4f, left, bottom);
        }
    }

    /**
     * What the server says this player can do where they stand, or null when there is nothing.
     *
     * <p>In a real round the answer is the snapshot's, never a local guess: only the authority knows
     * whether a target is in reach, blocked or still being held. The local estimate below exists
     * only for the offline editor preview, where no server exists to ask.
     */
    private FieldInteraction interaction() {
        com.lightchase.contracts.field.FieldPlayerView view = fieldView();
        if (view != null) {
            return view.thief() == null ? null : view.thief().interaction();
        }
        PointM self = activePose().latest().position();
        if (!matchView || self == null) {
            return null;
        }
        double reach = rules.interactionRangeM();
        String bestId = null;
        InteractionType bestType = null;
        double best = reach;
        for (MaterialSite site : editor.materials()) {
            if (site.pickup() != null) {
                double d = distance(self, site.pickup());
                if (d <= best) {
                    best = d;
                    bestId = site.id();
                    bestType = InteractionType.PICKUP;
                }
            }
            if (site.delivery() != null) {
                double d = distance(self, site.delivery());
                if (d < best) {
                    best = d;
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

    private static PointMm millimetres(PointM point) {
        return new PointMm((int) Math.round(point.x() * 1000), (int) Math.round(point.y() * 1000));
    }

    private static double distance(PointM self, PointMm point) {
        return Math.hypot(self.x() - point.xMm() / 1000.0, self.y() - point.yMm() / 1000.0);
    }


    private float screenX(double xMm) {
        return canvas.screenX(xMm);
    }

    private float screenY(double yMm) {
        return floorBottom() + canvas.viewHeight() - canvas.screenY(yMm);
    }

    private void dot(ShapeRenderer shapes, PointMm p, float radius) {
        shapes.circle(screenX(p.xMm()), screenY(p.yMm()), radius, 20);
    }

    private void thickLine(ShapeRenderer shapes, PointMm a, PointMm b, float thickness) {
        shapes.rectLine(screenX(a.xMm()), screenY(a.yMm()), screenX(b.xMm()), screenY(b.yMm()), thickness);
    }

    private static void miniLine(ShapeRenderer shapes, FieldCoordinates.Fit fit, PointMm a, PointMm b,
                                 float thickness, float left, float bottom) {
        shapes.rectLine(left + FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(a.xMm())),
                bottom + FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(a.yMm())),
                left + FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(b.xMm())),
                bottom + FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(b.yMm())),
                thickness);
    }

    private static void miniDot(ShapeRenderer shapes, FieldCoordinates.Fit fit, PointMm p,
                                float radius, float left, float bottom) {
        shapes.circle(left + FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(p.xMm())),
                bottom + FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(p.yMm())),
                radius, 12);
    }
}
