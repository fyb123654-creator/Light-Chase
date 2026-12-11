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
            new com.lightchase.client.field.FieldSlot("START");
    private final com.lightchase.client.field.FieldSlot confirmSlot =
            new com.lightchase.client.field.FieldSlot("CONFIRM");
    private final com.lightchase.client.field.HoldBar actionHold =
            new com.lightchase.client.field.HoldBar(900);
    private final com.lightchase.client.field.HoldBar confirmHold =
            new com.lightchase.client.field.HoldBar(900);
    /** What the action slot will do, frozen at the moment the finger landed. */
    private String actionAtPress;
    /** A press fires once; it is re-armed only when the finger lifts. */
    private boolean actionSpent;
    private boolean confirmSpent;
    private float actionLit;
    private float confirmLit;

    private boolean boundaryWalking;
    private boolean manualTrail;
    /** True while a wall is being walked, so idle walking does not become a wall. */
    private boolean wallWalking;
    /** The wall just walked, waiting for keep or throw away. */
    private com.lightchase.contracts.field.PointMm pendingWallStart;
    private com.lightchase.contracts.field.PointMm pendingWallEnd;
    /** The wall the player tapped, offered for deletion. */
    private String selectedWallId;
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
        setupPen = posePen.position();
        if (setupPen == null && wasTracking) hint = "TRACKING LOST - PAUSE THE WALK";
        else if (setupPen != null && !wasTracking) {
            hint = boundaryWalking ? "WALK THE BOUNDARY AND RETURN TO THE START" : "WALK TO THE OTHER WALL END";
        }
        recordStep(setupPen, false);
    }

    /** Two slots share the row: this player's own job on the left, CONFIRM on the right. */
    private float slotWidth(float w) {
        return (w - 2f * UiTheme.MARGIN - SLOT_GAP) / 2f;
    }

    private float slotLeft(float w, int index) {
        return UiTheme.MARGIN + index * (slotWidth(w) + SLOT_GAP);
    }

    private int slotAt(float w, float x, float y) {
        if (y < SLOT_BOTTOM || y > SLOT_BOTTOM + UiTheme.CTA_H) {
            return -1;
        }
        for (int i = 0; i < 2; i++) {
            float left = slotLeft(w, i);
            if (x >= left && x <= left + slotWidth(w)) {
                return i;
            }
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
        drawHoldButton(shapes, slotLeft(w, 0), SLOT_BOTTOM, slotWidth(w), UiTheme.CTA_H,
                actionHold.progress01(), true);
        drawHoldButton(shapes, slotLeft(w, 1), SLOT_BOTTOM, slotWidth(w), UiTheme.CTA_H,
                confirmHold.progress01(), confirmSlot.enabled);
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
        refreshSetupControls();
        runSlots(x, y, down, multiple, dt);
        for (Vector2 point : canvasTaps) tapFloor(point.x, point.y);
        canvasTaps.clear();
        sampleSetupPen();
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
        confirmSlot.enabled = confirmWanted;



        boolean onAction = down && slot == 0;
        boolean onConfirm = down && slot == 1 && confirmSlot.enabled;
        if (onAction) {
            if (!actionHold.pressing()) {
                actionAtPress = nextActionName();     // freeze the decision on touch down
            }
            if (!actionSpent) {
                actionHold.press(step);
                if (actionHold.consumeFired()) {
                    actionSpent = true;               // one fire per finger down
                    onActionSlot();
                }
            }
        } else {
            actionHold.release();
            actionHold.reset();
            actionSpent = false;
            actionAtPress = null;
        }
        if (onConfirm) {
            if (!confirmSpent) {
                confirmHold.press(step);
                if (confirmHold.consumeFired()) {
                    confirmSpent = true;
                    onConfirmSlot();
                }
            }
        } else {
            confirmHold.release();
            confirmHold.reset();
            confirmSpent = false;
        }
        actionHold.settle(step);
        confirmHold.settle(step);

        float dtSec = Math.min(0.05f, Math.max(0f, dt));
        actionLit = com.lightchase.client.UiAnim.approach(actionLit, actionHold.progress01(),
                dtSec, 22f);
        confirmLit = com.lightchase.client.UiAnim.approach(confirmLit, confirmHold.progress01(),
                dtSec, 22f);

        actionSlot.want(drawsBoundary()
                ? (boundaryWalking
                        ? (boundaryNearStart() ? "FINISH DRAWING" : "STOP DRAWING")
                        : editor.boundary().size() >= 3 ? "REBUILD THE BOUNDARY" : "DRAW BOUNDARY")
                : (wallWalking ? "STOP DRAWING"
                        : pendingWallStart != null && pendingWallEnd != null ? "KEEP THE WALL"
                                : "ADD A WALL"));
        confirmSlot.want("CONFIRM");
        actionSlot.tick(dt);
        confirmSlot.tick(dt);
    }

    /** What this player's own slot means right now. */
    private void onActionSlot() {
        String action = actionAtPress != null ? actionAtPress : nextActionName();
        switch (action) {
            case "NONE" -> hint = "WAIT FOR THE FLOOR FIRST";
            case "STOP" -> abandonBoundary();
            case "FINISH" -> commitBoundaryNow();
            case "REBUILD" -> runSetupAction(REDRAW_BOUNDARY);
            case "WALL_STOP" -> runSetupAction(FINISH_WALL);
            case "WALL_KEEP" -> runSetupAction(KEEP_WALL);
            case "WALL_START" -> runSetupAction(START_WALL);
            default -> runSetupAction(START_BOUNDARY);
        }
    }

    /** True when the walk has come back near where it started, so it can be closed. */
    private boolean boundaryNearStart() {
        if (trail.size() < 3) {
            return false;
        }
        // Taps are deliberate corners, so a tapped ring is already closed. A walked ring only
        // counts once it has come back near where it started; before that STOP is the way out.
        return manualTrail || trail.backAtStart(1500);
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
        trail.clear();
        boundaryWalking = false;
        passFinished = true;
        previewDirty = true;
        fitCanvas = true;
    }

    /** The word this player's slot carries right now, and therefore what it will do. */
    private String nextActionName() {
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
                if (drawStage == FieldDrawFlow.Stage.NONE) {
                    drawStage = FieldDrawFlow.Stage.BOUNDARY_DRAWING;
                }
                boundaryWalking = true;
                trail.clear();
                hint = manualSetup() ? "TAP THE CORNERS AND RETURN TO THE FIRST"
                        : "WALK THE BOUNDARY AND RETURN TO THE START";
            }
            case FINISH_BOUNDARY -> finishPass();
            case REDRAW_BOUNDARY -> {
                resetDrawingPass();
                editor.clear();
                fitCanvas = true;
                previewClearStage = com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY;
                pendingRestart = roomState != null;
                if (roomState == null) drawStage = FieldDrawFlow.Stage.BOUNDARY_DRAWING;
                hint = "START THE BOUNDARY AGAIN";
            }
            case START_WALL -> {
                wallWalking = true;
                trail.clear();
                hint = manualSetup() ? "TAP THE TWO WALL ENDS" : "WALK TO THE OTHER WALL END";
            }
            case FINISH_WALL -> finishWall();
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
        return matchCanvas ? UiTheme.H - MATCH_BAND_BOTTOM : FLOOR_LIFT;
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
    }

    private void startDrawingPose() {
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
            drawSetupSlots(shapes);
        }
        PageChrome.drawSurfaces(shapes, ui, spec);
        shapes.end();

        batch.setProjectionMatrix(ui.getCamera().combined);
        batch.begin();
        PageChrome.drawText(batch, fonts, ui, spec);
        if (match) {
            drawSlotWords(batch, fonts);
        drawHoldLabel(batch, fonts);
        } else {
            drawSetupLabels(batch, fonts);
        }
        batch.end();
    }

    void layoutCanvas(float width, float height) {
        boolean match = showMatchView();
        if (worldW != width || matchCanvas != match) fitCanvas = true;
        worldW = width;
        worldH = height;
        matchCanvas = match;
        float canvasWidth = match ? width - MINIMAP_MAX - UiTheme.MARGIN : width;
        float canvasHeight = match ? MATCH_BAND_BOTTOM - MATCH_BAND_TOP : FLOOR_HEIGHT;
        canvas.resize(canvasWidth, canvasHeight);
        if (fitCanvas) {
            List<PointMm> frame = editor.boundary();
            if (frame.size() < 2) frame = previewBoundary;
            canvas.fit(frame.size() < 2 ? EMPTY_FRAME : frame, match ? 16f : 36f);
            fitCanvas = false;
        }
    }

    private void drawSetupFloor(ShapeRenderer shapes, Viewport ui) {
        shapes.flush();
        floorBounds.width = worldW;
        ui.calculateScissors(shapes.getTransformMatrix(), floorBounds, floorScissor);
        if (!ScissorStack.pushScissors(floorScissor)) return;
        try {
            shapes.setColor(0.075f, 0.075f, 0.08f, 1f);
            shapes.rect(0, FLOOR_LIFT, worldW, FLOOR_HEIGHT);
            drawFloor(shapes);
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

    /** The two slot words, faded by their own slot. */
    private void drawSlotWords(Batch batch, UiFonts fonts) {
        com.lightchase.client.field.FieldSlot[] slots = {actionSlot, confirmSlot};
        float cap = UiDraw.capHeight(fonts.cta);
        float top = worldH - (SLOT_BOTTOM + (UiTheme.CTA_H - cap) / 2f);
        for (int i = 0; i < 2; i++) {
            float alpha = slots[i].alpha();
            if (alpha <= 0.01f) {
                continue;
            }
            boolean live = i == 0 || confirmSlot.enabled;
            String text = UiDraw.fit(fonts.cta, slots[i].label(), slotWidth(worldW) - 24f, 1.5f);
            float tw = UiDraw.width(fonts.cta, text, 1.5f);
            batch.setColor(1f, 1f, 1f, live ? alpha : alpha * 0.35f);
            UiDraw.text(batch, fonts.cta, text, slotLeft(worldW, i) + (slotWidth(worldW) - tw) / 2f,
                    top, Color.WHITE, 1.5f);
            batch.setColor(Color.WHITE);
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
            String footer = manualSetup() ? message + "   /   MANUAL INPUT" : message;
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
        shapes.setColor(UiTheme.LINE);
        for (int i = 0; i < ring.size(); i++) {
            thickLine(shapes, ring.get(i), ring.get((i + 1) % ring.size()), 2f);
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
