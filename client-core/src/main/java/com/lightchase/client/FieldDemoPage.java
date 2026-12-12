package com.lightchase.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.viewport.Viewport;
import com.lightchase.client.field.FieldCanvas;
import com.lightchase.client.field.FieldCoordinates;
import com.lightchase.client.field.FieldEditorState;
import com.lightchase.client.field.FieldDrawFlow;
import com.lightchase.client.field.FieldPenSource;
import com.lightchase.client.field.PosePenSource;
import com.lightchase.client.field.FieldWallClipper;
import com.lightchase.client.FieldSetupControls.Action;
import com.lightchase.contracts.field.FieldPreviewStage;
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
 * <p>The board owns the drawing UI. Match rendering still uses {@link PageChrome}.
 * <p>The room drives the production page. F1 opens a local editor from the connection screen.
 */
final class FieldDemoPage {

    private static final float MATCH_BAND_TOP = UiTheme.COL1_TOP + PageChrome.CHIP_H + 12f;
    private static final float MATCH_BAND_BOTTOM = UiTheme.RULE2_TOP - 16f;
    private static final float SLOT_BOTTOM = UiTheme.yFromTop(UiTheme.CTA_TOP, UiTheme.CTA_H);
    // Match palette. The drawing board has its own inks.
    private static final Color GRID_MINOR = new Color(0.22f, 0.22f, 0.24f, 1f);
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
    private FieldPreviewStage pendingConfirmStage;
    private FieldPreviewStage pendingEditStage;
    private boolean changingTool;
    private boolean previewDirty;
    private boolean confirming;
    private boolean boundaryWalking;
    private boolean manualTrail;
    private boolean wallMode;
    private final List<PointMm> wallPoints = new ArrayList<>();
    private List<PointMm> lastWall = List.of();
    private final java.util.Map<String, String> wallStroke = new java.util.HashMap<>();
    private String selectedStroke;
    private int strokeCounter;
    private FieldBoard board = new FieldBoard();
    private boolean inkDirty = true;
    private boolean viewInitialized;
    private String feedback;
    private float feedbackSeconds;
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
    private long lastPreviewSentAtMs;
    private static final Color SELF_RED = new Color(0.68f, 0.23f, 0.23f, 1f);
    private static final Color POLICE_BLUE = new Color(0.20f, 0.42f, 0.62f, 1f);
    private static final Color ACCENT_SOFT =
            new Color(0.76f, 0.38f, 0.33f, 0.55f);
    private static final Color CONE = new Color(0.72f, 0.88f, 1f, 0.13f);

    private final FieldRules rules = com.lightchase.data.FieldDataFiles.bundledRules();
    private final SimulatedFieldPoseSource pose = new SimulatedFieldPoseSource(0L);

    private FieldPenSource posePen;
    private PointMm setupPen;
    /** The pose read once per frame; the controls and the pen share it. */
    private PointMm framePen;
    private final FieldCanvas canvas = new FieldCanvas();
    private final Vector2 primaryTouch = new Vector2();
    private final Vector2 canvasFirst = new Vector2();
    private final Vector2 canvasSecond = new Vector2();
    private final List<Vector2> canvasTaps = new ArrayList<>();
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
     * the target immediately. The old strokes remain in the renderer only while they fade.
     */
    void acceptPreview(FieldDrawPreview preview) {
        if (roomState == null || preview == null || preview.fieldRevision() != roomState.fieldRevision()) return;
        List<PointMm> points = new ArrayList<>(preview.trail().size());
        for (PointM point : preview.trail()) points.add(FieldCoordinates.quantize(point.x(), point.y()));
        inkDirty = true;
        switch (drawStage) {
            case BOUNDARY_DRAWING, BOUNDARY_REVIEW, BOUNDARY_CONFIRMING -> {
                if (preview.stage() != FieldPreviewStage.BOUNDARY) return;
                if (drawStage == FieldDrawFlow.Stage.BOUNDARY_CONFIRMING && !previewBoundary.equals(points)) {
                    fitCanvas = true;
                }
                if (points.isEmpty()) previewWall = List.of();
                previewBoundary = points;
            }
            case WALL_DRAWING, WALL_REVIEW, WALL_CONFIRMING -> {
                if (preview.stage() == FieldPreviewStage.WALL) previewWall = points;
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
        board.controls.cancel(down);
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

    float penScreenX() { return setupPen == null ? 0f : canvas.screenX(setupPen.xMm()); }

    float penScreenY() { return setupPen == null ? 0f : worldH - canvas.screenY(setupPen.yMm()); }

    private void keepPenOnScreen(float dt) {
        if (setupPen == null || canvasPointers != 0) return;
        float px = penScreenX();
        float py = penScreenY();
        float dx = Math.max(110f, Math.min(worldW - 110f, px)) - px;
        float dy = Math.max(166f, Math.min(worldH - 210f, py)) - py;
        // Ease back after tracking resumes, even if the AR origin moved a long way.
        float follow = 1f - (float) Math.exp(-10f * dt);
        canvas.pan(dx * follow, -dy * follow);
    }

    private boolean manualSetup() {
        return roomState == null || externalPose == null || externalPose.isManualFallback();
    }

    private void recordStep(PointMm point, boolean manual) {
        if (point == null) return;
        if (trail.size() == 0) manualTrail = manual;
        if (manualTrail != manual || trail.size() >= MAX_TRAIL_POINTS) return;
        if (trail.add(point)) {
            inkDirty = true;
            previewDirty = true;
            feedback = null;
        }
    }

    private void editorKeys() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.F2) || Gdx.input.isKeyJustPressed(Input.Keys.F3)
                || Gdx.input.isKeyJustPressed(Input.Keys.F8)) inkDirty = true;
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

    private boolean drawsBoundary() {
        return FieldDrawFlow.isDrawer(drawerId(), meId());
    }

    private boolean boundaryPass() {
        return drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING
                || drawStage == FieldDrawFlow.Stage.BOUNDARY_REVIEW
                || (roomState == null && drawStage == FieldDrawFlow.Stage.NONE);
    }

    private boolean wallPass() {
        return drawStage == FieldDrawFlow.Stage.WALL_DRAWING
                || drawStage == FieldDrawFlow.Stage.WALL_REVIEW;
    }

    private boolean nearStart() {
        return trail.size() >= 4 && trail.backAtStart(SOFT_CLOSE_MM);
    }

    private boolean canClose() {
        return boundaryWalking && nearStart() && manualTrail == manualSetup()
                && (manualSetup() || framePen != null);
    }

    private boolean ready() {
        return drawStage == FieldDrawFlow.Stage.WALL_CONFIRMING || drawStage == FieldDrawFlow.Stage.READY;
    }

    private boolean canConfirm() {
        if (confirming || changingTool || wallMode || selectedStroke != null) return false;
        if (drawsBoundary()) return wallPass() && editor.boundaryClosed();
        return drawStage == FieldDrawFlow.Stage.WALL_CONFIRMING
                && FieldDrawFlow.mayConfirm(drawStage, drawerId(), meId());
    }

    private Action bottomAction() {
        if (confirming || changingTool) return null;
        if (canConfirm()) return CONFIRM;
        if (!drawsBoundary()) return null;
        if (boundaryPass() && !boundaryWalking && editor.boundaryClosed()) return WALLS;
        if (ready() && (roomState == null || roomState.fieldMap() == null)) return UNREADY;
        return null;
    }

    /** In the staged protocol there is no count field. A confirming stage means one vote. */
    int confirmedTally() {
        if (roomState != null && roomState.confirmedCount() != null) {
            return Math.max(0, Math.min(2, roomState.confirmedCount()));
        }
        return switch (drawStage) {
            case WALL_CONFIRMING -> 1;
            case READY -> 2;
            default -> 0;
        };
    }

    void confirmationFailed() {
        changingTool = false;
        confirming = false;
    }

    private void refreshSetupControls() {
        Action left = null;
        Action right = null;
        boolean tracked = manualSetup() || framePen != null;
        boolean leftEnabled = true;
        boolean rightEnabled = true;
        if (drawsBoundary() && !confirming && !changingTool) {
            if (boundaryPass()) {
                if (boundaryWalking) {
                    left = FINISH;
                    leftEnabled = canClose();
                    right = CANCEL;
                } else {
                    left = editor.boundaryClosed() ? REDRAW : START;
                    leftEnabled = tracked;
                }
            } else if (wallPass() && editor.boundaryClosed()) {
                if (wallMode) {
                    left = DISCARD;
                    right = SAVE_WALL;
                    rightEnabled = wallPoints.size() >= 2;
                } else if (selectedStroke != null) {
                    right = DELETE;
                } else {
                    left = BOUNDARY;
                    right = ADD_WALL;
                }
            }
        }
        board.controls.left.show(left, leftEnabled);
        board.controls.right.show(right, rightEnabled);
        board.controls.confirm.show(bottomAction(), true);
    }

    void setupInput(float x, float y, boolean down, boolean multiple, float dt) {
        dt = Math.max(0f, Math.min(0.05f, dt));
        tickFocus(dt);
        if ((feedbackSeconds -= dt) <= 0f) feedback = null;
        // latest() drives ARCore Session.update(). Read it once, only for the walking player.
        framePen = drawsBoundary() && boundaryPass() && !manualSetup() ? posePen.position() : null;
        setupPen = boundaryWalking ? framePen : null;
        if (setupPen != null) recordStep(setupPen, false);
        for (Vector2 point : canvasTaps) tapFloor(point.x, point.y);
        canvasTaps.clear();
        refreshSetupControls();
        Action action = board.controls.update(x, y, down, multiple, dt);
        if (action != null) runSetupAction(action);
        keepPenOnScreen(dt);
        if (inkDirty) {
            board.ink.sync(editor, wallStroke, selectedStroke, boundaryWalking, trail.trail(),
                    wallPoints, previewBoundary, previewWall,
                    drawStage != FieldDrawFlow.Stage.BOUNDARY_DRAWING);
            inkDirty = false;
        }
        boolean empty = boundaryPass() && !boundaryWalking && !editor.boundaryClosed()
                && previewBoundary.isEmpty();
        int stage = ready() ? 2 : wallPass() ? 1 : 0;
        board.tick(dt, stage, roomState != null, empty, confirmedTally(), headline(),
                instruction(), canvas.scale(), setupPen, canClose());
    }

    private String headline() {
        if (confirming) return "Sending confirmation";
        if (drawStage == FieldDrawFlow.Stage.READY) return "Map confirmed";
        if (ready()) return drawsBoundary() ? "Ready" : "Review the map";
        if (boundaryPass() && !boundaryWalking && editor.boundaryClosed()) return "Boundary set";
        if (wallPass() && drawsBoundary() && !wallMode && selectedStroke == null) return "Walls";
        if (!drawsBoundary()) return "Live preview";
        if (boundaryPass()) {
            if (!manualSetup() && framePen == null) return "Finding the floor";
            if (!boundaryWalking) return manualSetup() ? "Touch input" : "Walk to draw";
            if (nearStart()) return "Back at the start";
            return trail.size() == 0 ? "Place the first point" : "Trace the boundary";
        }
        if (selectedStroke != null) return "Wall selected";
        if (wallMode) return "Place a wall";
        return "Waiting for partner";
    }

    private String instruction() {
        if (feedback != null) return feedback;
        if (confirming) return "Waiting for the room to respond.";
        if (drawStage == FieldDrawFlow.Stage.READY) {
            if (!drawsBoundary()) return "Waiting for the finished floor plan.";
            return "THE WALKED FLOOR CANNOT HOLD A ROUND".equals(hint)
                    ? "Cancel to edit the room and try again." : "Saving your floor plan.";
        }
        if (ready() && drawsBoundary()) return roomState == null
                ? "Tap Cancel to return to wall editing."
                : "Waiting for your partner. Tap Cancel to edit the map.";
        if (!drawsBoundary()) {
            if (canConfirm()) return "Check the outline and walls, then tap Confirm.";
            return "Your partner is drawing. You can pan and zoom.";
        }
        if (boundaryPass()) {
            if (!manualSetup() && framePen == null) return "Pause and point the camera at the floor.";
            if (!boundaryWalking) return editor.boundaryClosed()
                    ? "Tap Walls to continue or hold Redraw to try again." : "Drag to pan. Pinch to zoom.";
            if (trail.size() > 0 && manualTrail != manualSetup()) return "Input changed. Cancel and start again.";
            if (nearStart()) return "Hold Finish to set the boundary.";
            if (trail.size() >= MAX_TRAIL_POINTS) return "Path full. Hold Cancel to start again.";
            return manualSetup() ? "Tap each corner, then tap the starting point."
                    : "Walk around the room and return to your start.";
        }
        if (selectedStroke != null) return "Tap away to clear the selection or hold Delete.";
        if (wallMode) return wallPoints.size() < 2 ? "Tap at least two points inside the boundary."
                : "Tap to extend the wall or hold Save wall.";
        if (wallPass()) return "Add a wall, tap one to edit, or confirm to finish.";
        return "Your partner needs to confirm this step.";
    }

    private void notifyBoard(String text) {
        feedback = text;
        feedbackSeconds = 2.1f;
    }

    private void runSetupAction(Action action) {
        feedback = null;
        inkDirty = true;
        switch (action) {
            case START, REDRAW -> {
                if (drawStage == FieldDrawFlow.Stage.NONE) drawStage = FieldDrawFlow.Stage.BOUNDARY_DRAWING;
                // Leave the editor intact until replacement succeeds. An empty preview hides the
                // old ring on the peer too, without resetting the server's drawing pass.
                boundaryWalking = true;
                focusMoving = false;
                trail.clear();
                setupPen = framePen;
                if (setupPen != null) recordStep(setupPen, false);
                previewDirty = editor.boundaryClosed() || trail.size() > 0;
            }
            case CANCEL -> {
                endBoundary();
                if (editor.boundaryClosed()) {
                    focusOnRing(editor.boundary());
                    notifyBoard("Previous boundary restored. Tap Walls to continue.");
                }
            }
            case FINISH -> {
                if (!canClose()) return;
                List<PointMm> ring = trail.boundary(300, manualTrail ? 0 : 2);
                if (!editor.setBoundary(ring)) {
                    notifyBoard("Trace at least three distinct corners.");
                    return;
                }
                for (Wall wall : editor.walls()) editor.removeWall(wall.id());
                wallStroke.clear();
                lastWall = List.of();
                endBoundary();
                focusOnRing(ring);
            }
            case ADD_WALL -> {
                wallMode = true;
                wallPoints.clear();
            }
            case DISCARD -> {
                wallPoints.clear();
                wallMode = false;
                previewDirty = true;
                notifyBoard("Stroke discarded. Add a wall or confirm.");
            }
            case SAVE_WALL -> finishWallPass();
            case WALLS, BOUNDARY, UNREADY -> {
                if (action == BOUNDARY) {
                    if (!wallPass() || wallMode || selectedStroke != null || !drawsBoundary()) return;
                } else if (bottomAction() != action) return;
                boolean back = action == BOUNDARY;
                if (roomState == null) {
                    drawStage = back ? FieldDrawFlow.Stage.BOUNDARY_DRAWING : FieldDrawFlow.Stage.WALL_DRAWING;
                } else {
                    pendingEditStage = back ? FieldPreviewStage.BOUNDARY : FieldPreviewStage.WALL;
                    changingTool = true;
                }
            }
            case DELETE -> {
                for (Wall wall : editor.walls()) {
                    if (strokeOf(wall.id()).equals(selectedStroke)) {
                        editor.removeWall(wall.id());
                        wallStroke.remove(wall.id());
                    }
                }
                selectedStroke = null;
                lastWall = latestWallPreview();
                previewDirty = true;
                focusOnRing(editor.boundary());
                notifyBoard("Wall removed. Add a wall or confirm.");
            }
            case CONFIRM -> {
                if (!canConfirm()) return;
                if (roomState == null) {
                    // Local preview represents this player's vote, never a synthetic peer vote.
                    drawStage = FieldDrawFlow.Stage.WALL_CONFIRMING;
                    spawnMaterials();
                } else {
                    pendingConfirmStage = FieldPreviewStage.WALL;
                    confirming = true;
                }
            }
        }
        refreshSetupControls();
    }

    private void endBoundary() {
        boundaryWalking = false;
        setupPen = null;
        trail.clear();
        previewDirty = true;
        fitCanvas = false;
    }

    private String strokeOf(String id) {
        return wallStroke.getOrDefault(id, id);
    }

    private void finishWallPass() {
        String stroke = "stroke-" + (++strokeCounter);
        List<PointMm> ring = editor.boundary();
        for (int i = 1; i < wallPoints.size(); i++) {
            PointMm[] kept = FieldWallClipper.clip(wallPoints.get(i - 1), wallPoints.get(i), ring);
            if (kept == null) continue;
            String id = editor.addWall(kept[0], kept[1]);
            if (id != null) wallStroke.put(id, stroke);
        }
        if (!wallStroke.containsValue(stroke)) {
            notifyBoard("No segment inside the boundary. Add points or discard.");
            return;
        }
        lastWall = latestWallPreview();
        previewDirty = true;
        wallPoints.clear();
        wallMode = false;
        notifyBoard("Wall saved. Tap a segment to select the whole wall.");
    }

    /** The wire preview is one polyline. Never bridge a gap between two separate walls. */
    private List<PointMm> latestWallPreview() {
        List<Wall> walls = editor.walls();
        if (walls.isEmpty()) return List.of();
        String stroke = strokeOf(walls.get(walls.size() - 1).id());
        List<PointMm> line = new ArrayList<>();
        for (Wall wall : walls) {
            if (!strokeOf(wall.id()).equals(stroke)) continue;
            if (!line.isEmpty() && !line.get(line.size() - 1).equals(wall.a())) line.clear();
            if (line.isEmpty()) line.add(wall.a());
            line.add(wall.b());
        }
        return line;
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

    boolean leaveAt(float x, float y) {
        return roomState != null && !showMatchView() && board.controls.leave.contains(x, y);
    }

    // Take each tap from the input events. Several taps can start and finish between rendered frames.
    void canvasTouchDown(float x, float y, int pointer) {
        if (canvasPointers == 0) {
            boolean button = board.controls.hit(x, y) != null || leaveAt(x, y);
            firstFinger = !button && onFloor(x, y) ? pointer : -1;
            Action action = board.controls.begin(x, y);
            if (action != null) runSetupAction(action);
            canvasFirst.set(x, y);
            canvasDragged = false;
        } else {
            board.controls.cancel(true);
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
            focusMoving = false;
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
            focusMoving = false;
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
        if (canvasPointers == 0) board.controls.cancel(false);
    }

    void cancelCanvasInput() {
        board.controls.cancel(canvasPointers != 0);
        canvasTaps.clear();
        canvasPointers = 0;
        firstFinger = -1;
        secondFinger = -1;
    }

    private void tapFloor(float x, float y) {
        if (!drawsBoundary() || confirming || changingTool || board.controls.hit(x, y) != null || leaveAt(x, y)) return;
        PointMm point = new PointMm((int) Math.round(canvas.xOf(x)),
                (int) Math.round(canvas.yOf(canvasY(y))));
        if (boundaryWalking && manualSetup()) {
            recordStep(point, true);
        } else if (wallMode) {
            if (!wallPoints.isEmpty()) {
                PointMm last = wallPoints.get(wallPoints.size() - 1);
                if (Math.hypot(point.xMm() - last.xMm(), point.yMm() - last.yMm()) < 60.0) return;
            }
            wallPoints.add(point);
            inkDirty = true;
            previewDirty = true;
            feedback = null;
        } else if (wallPass()) {
            String hit = wallAt(x, y);
            String stroke = hit == null ? null : strokeOf(hit);
            selectedStroke = Objects.equals(stroke, selectedStroke) ? null : stroke;
            // Keep the line under the finger so a second tap at the same spot deselects it.
            inkDirty = true;
            feedback = null;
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

    /** Glides the view so a box of the floor plan fills the screen with some room around it. */
    private void beginFocus(double minX, double minY, double maxX, double maxY, double padMm) {
        focusFromScale = canvas.scale();
        focusFromX = canvas.centre().xMm();
        focusFromY = canvas.centre().yMm();

        double px = Math.max(1.0, maxX - minX);
        double py = Math.max(1.0, maxY - minY);
        double usableW = Math.max(1f, worldW - 2f * 120f);
        double usableH = Math.max(1f, worldH - 2f * 156f);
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
        cancelCanvasInput();
        boundaryWalking = false;
        wallMode = false;
        wallPoints.clear();
        selectedStroke = null;
        pendingConfirmStage = null;
        pendingEditStage = null;
        changingTool = false;
        confirming = false;
        feedback = null;
        previewDirty = false;
        inkDirty = true;
        setupPen = null;
        trail.clear();
    }

    private void clearPlan() {
        editor.clear();
        wallStroke.clear();
        lastWall = List.of();
        inkDirty = true;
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
        board = new FieldBoard();
        viewInitialized = false;
        focusMoving = false;
        fitCanvas = true;
        intentHeld = false;
        intentDrop = false;
        touchedLastFrame = false;
        lastPreviewSentAtMs = 0;
        previewWall = List.of();
        previewBoundary = List.of();
        floorSubmitted = false;
        blip = null;
        clearPlan();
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
            if (previousStage != drawStage || drawerChanged) fitCanvas = true;
            boolean returning = !drawerChanged && drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING
                    && (previousStage == FieldDrawFlow.Stage.WALL_DRAWING
                    || previousStage == FieldDrawFlow.Stage.WALL_REVIEW);
            if (drawStage == FieldDrawFlow.Stage.NONE || (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING && !returning)
                    || (drawStage == FieldDrawFlow.Stage.READY && room.fieldMap() != null)) {
                previewBoundary = List.of();
                previewWall = List.of();
            } else if (drawStage == FieldDrawFlow.Stage.WALL_DRAWING) {
                previewDirty = drawsBoundary();
            }
            if (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING && !returning) {
                // A new floor is walked from scratch; last round's walls do not belong on it.
                clearPlan();
                if (FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) startDrawingPose();
            } else if (drawStage == FieldDrawFlow.Stage.NONE && room.fieldMap() == null) {
                clearPlan();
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
        wallStroke.clear();
        inkDirty = true;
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
        inkDirty = true;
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

    FieldPreviewStage takeEditStage() {
        FieldPreviewStage target = pendingEditStage;
        pendingEditStage = null;
        return target;
    }

    com.lightchase.contracts.field.ConfirmFieldSetup takeConfirmStage() {
        FieldPreviewStage s = pendingConfirmStage;
        pendingConfirmStage = null;
        return s == null ? null : new com.lightchase.contracts.field.ConfirmFieldSetup(s);
    }

    com.lightchase.contracts.field.FieldDrawPreview takePreviewToSend(long nowMs, long fieldRevision) {
        if (!previewDirty || (pendingConfirmStage == null && pendingEditStage == null && nowMs - lastPreviewSentAtMs < 80L)) {
            return null;
        }
        FieldPreviewStage stageName;
        if (boundaryPass()) {
            stageName = FieldPreviewStage.BOUNDARY;
        } else if (wallPass()) {
            stageName = FieldPreviewStage.WALL;
        } else {
            return null;
        }
        List<PointMm> raw = boundaryPass()
                ? (boundaryWalking ? trail.trail() : editor.boundary())
                : (wallMode ? wallPoints : lastWall);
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

    /**
     * Debug entry: shows the drawing screen with an empty floor, no room and no server.
     * The sandbox uses it to look at the slots and the canvas without a second player.
     */
    void debugEnter() {
        debugRoom = true;
        active = true;                     // without this the page draws nothing and the app leaves
        editor = new FieldEditorState();
        matchView = false;
        fitCanvas = true;
        drawStage = FieldDrawFlow.Stage.BOUNDARY_DRAWING;
        boundaryWalking = false;
        inkDirty = true;
        trail.clear();
        hint = "DEBUG ROOM - DRAW A FLOOR";
    }

    private void demoRoom() {
        FieldEditorState fresh = new FieldEditorState();
        fresh.addRectangleBoundary(new PointMm(0, 0), new PointMm(12000, 10000));
        fresh.addWall(new PointMm(6000, 0), new PointMm(6000, 4000));
        fresh.addDoor(new PointMm(6000, 1000), new PointMm(6000, 1900));
        editor = fresh;
        inkDirty = true;
        matchView = false;
        fitCanvas = true;
        hint = "DEMO ROOM 12 x 10 M";
    }

    // ---- drawing -------------------------------------------------------------------------

    void draw(ShapeRenderer shapes, Batch batch, UiFonts fonts, Viewport ui) {
        ui.apply();
        layoutCanvas(ui.getWorldWidth(), ui.getWorldHeight());
        boolean match = showMatchView();
        PageChrome.Spec spec = match ? spec() : null;

        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(ui.getCamera().combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(UiTheme.BG);
        shapes.rect(0, 0, worldW, worldH);
        if (match) {
            drawGrid(shapes, worldW);
            drawFloor(shapes);
            drawBeam(shapes);
            drawActors(shapes);
            if (selfRole == Role.THIEF || matchView) drawHold(shapes);
            drawMinimap(shapes, worldW, editor.boundary());
        } else {
            board.draw(shapes, canvas);
        }
        if (match) PageChrome.drawSurfaces(shapes, ui, spec);
        shapes.end();

        batch.setProjectionMatrix(ui.getCamera().combined);
        batch.begin();
        if (match) {
            PageChrome.drawText(batch, fonts, ui, spec);
            drawHoldLabel(batch, fonts);
        } else {
            board.drawWords(batch, fonts, worldW, worldH);
        }
        batch.end();
    }

    void layoutCanvas(float width, float height) {
        boolean match = showMatchView();
        if (worldW != width || worldH != height || matchCanvas != match) fitCanvas = true;
        if (matchCanvas != match) viewInitialized = false;
        board.controls.layout(width, height);
        worldW = width;
        worldH = height;
        matchCanvas = match;
        float canvasWidth = match ? width - MINIMAP_MAX - UiTheme.MARGIN : width;
        float canvasHeight = match ? MATCH_BAND_BOTTOM - MATCH_BAND_TOP : height;
        canvas.resize(canvasWidth, canvasHeight);
        if (fitCanvas) {
            List<PointMm> frame = editor.boundary();
            if (frame.size() < 2) frame = previewBoundary;
            if (frame.size() < 2) frame = EMPTY_FRAME;
            if (match || !viewInitialized) {
                canvas.fit(frame, match ? 16f : 36f);
                viewInitialized = true;
            } else {
                focusOnRing(frame);
            }
            fitCanvas = false;
        }
    }

    /** A thick line with round ends, so two segments meeting at a point look continuous. */
    private void roundLine(ShapeRenderer shapes, float x1, float y1, float x2, float y2,
                           float thickness, Color ink) {
        shapes.setColor(ink);
        shapes.rectLine(x1, y1, x2, y2, thickness);
        shapes.circle(x1, y1, thickness / 2f, 16);
        shapes.circle(x2, y2, thickness / 2f, 16);
    }

    /** Grid spacing in millimetres, chosen so the lines never crowd or vanish while zooming. */
    private double gridStepMm() {
        double step = 1000.0;
        while (step * canvas.scale() < 28.0 && step < 20000.0) step *= 2.0;
        while (step * canvas.scale() > 140.0 && step > 50.0) step /= 2.0;
        return step;
    }

    /** The canvas grid: two weights of line, redrawn on top of the sheet and under everything else. */
    private void drawGrid(ShapeRenderer shapes, float w) {
        double step = gridStepMm();
        if (step <= 0) {
            return;
        }
        long first = (long) Math.floor(canvas.xOf(0f) / step);
        long last = (long) Math.ceil(canvas.xOf(w) / step);
        for (long i = first; i <= last; i++) {
            shapes.setColor(i % 5 == 0 ? GRID_MAJOR : GRID_MINOR);
            shapes.rect(canvas.screenX(i * step), 0f, i % 5 == 0 ? 2f : 1f, worldH);
        }
        long firstY = (long) Math.floor(canvas.yOf(worldH) / step);
        long lastY = (long) Math.ceil(canvas.yOf(0f) / step);
        for (long i = firstY; i <= lastY; i++) {
            shapes.setColor(i % 5 == 0 ? GRID_MAJOR : GRID_MINOR);
            shapes.rect(0f, worldH - canvas.screenY(i * step), w, i % 5 == 0 ? 2f : 1f);
        }
    }

    private PageChrome.Spec spec() {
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

    private void drawFloor(ShapeRenderer shapes) {
        List<PointMm> ring = editor.boundary();
        for (int i = 0; i < ring.size(); i++) {
            PointMm a = ring.get(i);
            PointMm b = ring.get((i + 1) % ring.size());
            roundLine(shapes, canvas.screenX(a.xMm()), worldH - canvas.screenY(a.yMm()),
                    canvas.screenX(b.xMm()), worldH - canvas.screenY(b.yMm()),
                    7f, BOUNDARY_INK);
        }
        for (Wall wall : editor.walls()) {
            shapes.setColor(WALL_INK);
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
