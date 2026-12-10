package com.lightchase.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.viewport.Viewport;
import com.lightchase.client.field.FieldCoordinates;
import com.lightchase.client.field.FieldEditorState;
import com.lightchase.client.field.FieldDrawFlow;
import com.lightchase.client.field.FieldHandles;
import com.lightchase.client.field.HoldBar;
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

/**
 * The field page: draw the floor, then walk it.
 *
 * <p>Every shared element - masthead, rules, chips, primary slab, underlined actions, footer - comes
 * from {@link PageChrome}. This class only knows its own content: the floor, the beam, the hold
 * button and the thumbnail. A change to the chrome lands here without touching this file.
 *
 * <p>Still a bypass: the classic flow is untouched and the page is reached with F1.
 */
final class FieldDemoPage {

    private static final float BAND_TOP = UiTheme.RULE_TOP + 64f;
    private static final float BAND_BOTTOM = UiTheme.RULE2_TOP - 40f;
    private static final float FLOOR_LIFT = UiTheme.H - BAND_BOTTOM;
    private static final float MINIMAP_MAX = 200f;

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
    private final List<PointMm> pending = new ArrayList<>();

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
    private FieldCoordinates.Fit lastFit;
    private FieldHandles.Hit drag;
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
    /** The hold that starts a drawing pass; every irreversible step is a hold. */
    /** Two on-screen holds: the left one acts, the right one throws the pass away. */
    private final HoldBar[] holdBars = {new HoldBar(900), new HoldBar(900)};
    private float uiWidth = 1600f;
    private float uiHeight = 900f;
    /** The viewport actually in use; the design size is only the layout grid. */
    private float worldW = UiTheme.W;
    private float worldH = UiTheme.H;
    /** The walk being recorded while the boundary pass is open. */
    private final FieldTrailRecorder trail = new FieldTrailRecorder(100);
    /** What the other player is drawing right now, as last reported by the server. */
    private java.util.List<PointMm> previewTrail;
    private List<PointMm> previewBoundary;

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
    void acceptPreview(java.util.List<PointMm> trail) {
        this.previewTrail = trail == null || trail.isEmpty() ? null
                : java.util.List.copyOf(trail);
    }












    void toggle() {
        active = !active;
        matchView = false;
        drag = null;
        hint = active ? "TAP ADDS A CORNER" : "";
    }

    // ---- input ---------------------------------------------------------------------------





    void handleInput(Viewport ui, float deltaSeconds) {
        holdLogic(deltaSeconds);
        if (Gdx.input.isKeyJustPressed(Input.Keys.F4)) {
            demoRoom();
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.F5) && !liveMatch) {
            toggleMatch();
        }
        if (showMatchView()) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.F6)) {
                blip = blip == null ? new PointM(9.0, 7.0) : null;
                hint = blip == null ? "POLICE HIDDEN" : "POLICE VISIBLE";
            }
            matchHoldInput();
        } else {
            editorKeys();
        }
        touch(ui);
        sampleWalkFromPose();
    }

    /** True while a real match is running; the room, not a key press, decides this. */
    private boolean liveMatch() {
        return liveMatch;
    }

    /** The match presentation: the debug preview or a real round. */
    private boolean showMatchView() {
        return matchView || liveMatch;
    }

    /**
     * The single match button: hold it to work the target under the player, tap it to drop what is
     * being carried. Only the thief has a hold; the police only aims.
     */
    private void matchHoldInput() {
        long now = System.nanoTime() / 1_000_000L;
        float touchX = Gdx.input.getX() / Math.max(1f, uiWidth) * worldW;
        float touchY = (1f - Gdx.input.getY() / Math.max(1f, uiHeight)) * worldH;
        boolean onButton = Gdx.input.isTouched()
                && Math.hypot(touchX - holdButtonX(), touchY - holdButtonY()) < 70f;
        if (onButton) {
            if (!intentHeld) {
                intentHeld = true;
                intentPressedAtMs = now;
            }
            return;
        }
        if (intentHeld) {
            intentHeld = false;
            com.lightchase.contracts.field.FieldPlayerView view = fieldView();
            boolean carrying = view != null && view.thief() != null
                    && view.thief().carriedMaterialId() != null;
            if (carrying && now - intentPressedAtMs < 350L) {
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
     * Draw from the live position instead of from the map. With ARCore the trail is the real walk;
     * the touch fallback remains only for the manual pose source used by emulators.
     */
    private void sampleWalkFromPose() {
        boolean walking = drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING
                || (drawStage == FieldDrawFlow.Stage.WALL_DRAWING && wallWalking);
        if (!walking || activePose().isManualFallback()
                || !FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) {
            return;
        }
        com.lightchase.contracts.field.FieldPoseFrame frame = activePose().latest();
        if (activePose().isManualFallback() || frame == null || !frame.tracking() || frame.position() == null) {
            return;
        }
        PointMm point = FieldCoordinates.quantize(frame.position().x(), frame.position().y());
        if (trail.add(point)) {
            previewDirty = true;
            hint = trail.size() + " STEPS   " + (trail.backAtStart(1200)
                    ? "BACK AT THE START - END THE PASS" : "");
        }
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
        if (Gdx.input.isKeyJustPressed(Input.Keys.F12)) {
            runHold(0);                          // same as tapping the left hold
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.F9)) {
            finishPass();
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.F10)) {
            pendingConfirmStage = drawStage == FieldDrawFlow.Stage.WALL_REVIEW
                    || drawStage == FieldDrawFlow.Stage.WALL_CONFIRMING
                    ? com.lightchase.contracts.field.FieldPreviewStage.WALL
                    : com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY;
            hint = "CONFIRMING...";
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.F11)) {
            pendingRestart = true;
            trail.clear();
            passFinished = false;
            hint = "REDRAWING...";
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
        return roomSetupDrawerId != null ? roomSetupDrawerId : "drawer";
    }

    private String meId() {
        return selfPlayerId != null ? selfPlayerId : (host ? "drawer" : "walker");
    }

    /**
     * The two actions a pass ever offers, as holds.
     *
     * <p>Which action sits under which thumb depends only on the stage, so the page describes the
     * two labels and one dispatcher instead of a button object per screen.
     */
    private String[] holdLabels() {
        if (liveMatch) {
            return new String[] {null, null};      // a running round has its own single hold
        }
        switch (drawStage) {
            case NONE:
                return new String[] {"START DRAWING", null};
            case BOUNDARY_DRAWING:
                if (!FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) {
                    return new String[] {null, null};   // watching is not participating
                }
                return passFinished
                        ? new String[] {"CONFIRM", "DRAW AGAIN"}
                        : new String[] {"END DRAWING", null};
            case WALL_DRAWING:
                if (!FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) {
                    return new String[] {null, null};
                }
                if (selectedWallId != null) {
                    return new String[] {"DELETE WALL", "DESELECT"};
                }
                if (pendingWallStart != null) {
                    return new String[] {"KEEP WALL", "DISCARD WALL"};
                }
                return wallWalking
                        ? new String[] {"END WALL", null}
                        : new String[] {"START WALL", "END WALLS"};
            case BOUNDARY_REVIEW:
                return new String[] {"CONFIRM", "DRAW AGAIN"};
            case WALL_REVIEW:
                return new String[] {"KEEP WALL", "CANCEL WALL"};
            case BOUNDARY_CONFIRMING:
            case WALL_CONFIRMING:
                return FieldDrawFlow.mayConfirm(drawStage, drawerId(), meId())
                        ? new String[] {"CONFIRM", null} : new String[] {null, null};
            case READY:
                // Walls confirmed but no floor published yet: the submission was rejected, and
                // walking it again is the only recovery. Both players may start that.
                return roomState != null && roomState.fieldMap() == null
                        ? new String[] {"REDRAW MAP", null} : new String[] {null, null};
            default:
                return new String[] {null, null};
        }
    }

    private float holdX(int index) {
        return UiTheme.MARGIN + 70f + index * 150f;
    }

    private float holdY() {
        return UiTheme.H * 0.16f;
    }

    private void holdLogic(float deltaSeconds) {
        long step = (long) (deltaSeconds * 1000f);
        String[] labels = holdLabels();
        for (int i = 0; i < 2; i++) {
            HoldBar bar = holdBars[i];
            float touchX = Gdx.input.getX() / Math.max(1f, uiWidth) * worldW;
            float touchY = (1f - Gdx.input.getY() / Math.max(1f, uiHeight)) * worldH;
            boolean onButton = labels[i] != null && Gdx.input.isTouched()
                    && Math.hypot(touchX - holdX(i), touchY - holdY()) < 70f;
            if (onButton) {
                bar.press(step);
                if (bar.consumeFired()) {
                    runHold(i);
                }
            } else {
                bar.release();
            }
        }
    }

    /** Runs whatever the hold at {@code index} means right now. */
    private void runHold(int index) {
        switch (drawStage) {
            case NONE:
                drawStage = FieldDrawFlow.next(drawStage, FieldDrawFlow.Event.START);
                activePose().start("LC_FIELD_REF_1");
                activePose().requestAlignment();
                trail.clear();
                previewDirty = false;
                break;
            case BOUNDARY_DRAWING:
                if (passFinished) {
                    pendingConfirmStage = com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY;
                    hint = "CONFIRMING...";
                } else {
                    finishPass();
                }
                break;
            case WALL_DRAWING:
                holdWall(index);
                break;
            case BOUNDARY_REVIEW:
            case WALL_REVIEW:
                if (index == 0) {
                    pendingConfirmStage = drawStage == FieldDrawFlow.Stage.WALL_REVIEW
                            ? com.lightchase.contracts.field.FieldPreviewStage.WALL
                            : com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY;
                    hint = "CONFIRMING...";
                } else {
                    pendingRestart = true;
                    trail.clear();
                    passFinished = false;
                    hint = "REDRAWING...";
                }
                break;
            case BOUNDARY_CONFIRMING:
            case WALL_CONFIRMING:
                pendingConfirmStage = drawStage == FieldDrawFlow.Stage.WALL_CONFIRMING
                        ? com.lightchase.contracts.field.FieldPreviewStage.WALL
                        : com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY;
                hint = "CONFIRMING...";
                break;
            case READY:
                if (roomState != null && roomState.fieldMap() == null) {
                    pendingRestart = true;
                    hint = "REDRAWING THE FLOOR...";
                }
                break;
            default:
                break;
        }
        hint = FieldDrawFlow.status(drawStage, drawerId(), meId());
    }

    private void touch(Viewport ui) {
        boolean touched = Gdx.input.isTouched();
        float uiX = Gdx.input.getX() / Math.max(1f, ui.getScreenWidth()) * ui.getWorldWidth();
        float uiY = (1f - Gdx.input.getY() / Math.max(1f, ui.getScreenHeight())) * ui.getWorldHeight();
        float floorY = uiY - FLOOR_LIFT;
        boolean onFloor = lastFit != null && floorY >= 0f && floorY <= BAND_BOTTOM - BAND_TOP;
        PointM metres = metresOf(lastFit, uiX, floorY);

        // justTouched() catches a tap that went down and up between two frames, which is
        // exactly what a quick click on a phone-sized screen is.
        if ((touched && !touchedLastFrame) || Gdx.input.justTouched()) {
            drag = null;
            boolean onHoldButton = liveMatch
                    && Math.hypot(uiX - holdButtonX(), uiY - holdButtonY()) < 70f;
            if (matchView && onFloor) {
                pose.placeAt(metres.x(), metres.y());
                hint = "POSITION SET";
            } else if (liveMatch) {
                if (!onHoldButton && onFloor && activePose().isManualFallback()) {
                    // No ARCore means no real position: tapping the map steps the player there so a
                    // round can be played on an emulator.
                    com.lightchase.contracts.field.FieldPoseFrame frame = activePose().latest();
                    PointM at = frame != null && frame.position() != null ? frame.position() : new PointM(0, 0);
                    activePose().nudgeManual(metres.x() - at.x(), metres.y() - at.y());
                    hint = "POSITION SET";
                }
            } else if (onFloor) {
                boolean mine = FieldDrawFlow.isDrawing(drawStage, drawerId(), meId());
                if (mine && drawStage == FieldDrawFlow.Stage.WALL_DRAWING) {
                    selectedWallId = wallAt(lastFit, uiX, floorY);
                    if (selectedWallId != null) {
                        hint = "WALL " + selectedWallId + " SELECTED";
                        drag = null;
                        touchedLastFrame = Gdx.input.isTouched();
                        return;
                    }
                }
                boolean walking = mine && (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING
                        || (drawStage == FieldDrawFlow.Stage.WALL_DRAWING && wallWalking));
                if (walking) {
                    // A real pose drives the trail; only the manual source may be tapped in.
                    if (activePose().isManualFallback()) addPoint(metres);
                } else if (mine) {
                    drag = FieldHandles.at(editor.boundary(), editor.walls(), lastFit, uiX, floorY, 56f);
                    if (drag.found()) {
                        hint = "DRAGGING " + drag;
                    } else {
                        addPoint(metres);
                    }
                }
            }
        } else if (touched && onFloor && drag != null && drag.found()) {
            moveHandle(FieldCoordinates.quantize(metres.x(), metres.y()));
        } else if (!touched) {
            drag = null;
        }
        touchedLastFrame = touched;
    }

    private PointM metresOf(FieldCoordinates.Fit fit, float uiX, float uiY) {
        if (fit == null) {
            return new PointM(0, 0);
        }
        return new PointM(FieldCoordinates.worldX(fit, uiX), FieldCoordinates.worldY(fit, uiY));
    }

    private void addPoint(PointM metres) {
        PointMm point = FieldCoordinates.quantize(metres.x(), metres.y());
        boolean walking = drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING
                || (drawStage == FieldDrawFlow.Stage.WALL_DRAWING && wallWalking);
        if (walking) {
            // While a pass is open every position is a step of the walk, not a corner.
            if (trail.add(point)) {
                previewDirty = true;
                hint = trail.size() + " STEPS   " + (trail.backAtStart(1200)
                        ? "BACK AT THE START - END THE PASS" : "");
            }
            return;
        }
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

    /** Closing the walk: the trail becomes the floor, and the pass moves to review. */
    /** The wall under the finger, if any; the midpoint test is enough at thumb scale. */
    private String wallAt(FieldCoordinates.Fit fit, float uiX, float uiY) {
        for (Wall wall : editor.walls()) {
            float ax = FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(wall.a().xMm()));
            float ay = FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(wall.a().yMm()));
            float bx = FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(wall.b().xMm()));
            float by = FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(wall.b().yMm()));
            if (com.lightchase.client.field.FieldMaterialSpawner.distanceToSegmentMm(
                    new com.lightchase.contracts.field.PointMm((int) uiX, (int) uiY),
                    new com.lightchase.contracts.field.PointMm((int) ax, (int) ay),
                    new com.lightchase.contracts.field.PointMm((int) bx, (int) by)) <= 40) {
                return wall.id();
            }
        }
        return null;
    }

    /** One wall is walked, then kept or thrown away, then the pass ends or repeats. */
    private void holdWall(int index) {
        if (selectedWallId != null) {
            if (index == 0) {
                editor.removeWall(selectedWallId);
                hint = "WALL DELETED";
            } else {
                hint = "SELECTION CLEARED";
            }
            selectedWallId = null;
            return;
        }
        if (pendingWallStart != null) {
            if (index == 0) {
                String id = editor.addWall(pendingWallStart, pendingWallEnd);
                hint = id == null ? "THE WALL WAS REFUSED" : "WALL " + id + " KEPT";
                if (id == null) previewClearStage = com.lightchase.contracts.field.FieldPreviewStage.WALL;
            } else {
                previewClearStage = com.lightchase.contracts.field.FieldPreviewStage.WALL;
                hint = "WALL DISCARDED";
            }
            pendingWallStart = null;
            pendingWallEnd = null;
            passFinished = false;
            return;
        }
        if (wallWalking) {
            finishWall();
            return;
        }
        if (index == 0) {
            wallWalking = true;
            trail.clear();
            passFinished = false;
            hint = "WALK THE WALL, THEN END IT";
        } else {
            pendingConfirmStage = com.lightchase.contracts.field.FieldPreviewStage.WALL;
            hint = "ENDING THE WALL PASS...";
        }
    }

    private void finishPass() {
        if (drawStage != FieldDrawFlow.Stage.BOUNDARY_DRAWING) {
            hint = "NOTHING IS BEING DRAWN";
            return;
        }
        if (!trail.backAtStart(1200)) {
            hint = "WALK BACK TO THE START BEFORE ENDING THE PASS";
            return;
        }
        // Manual taps specify deliberate corners, while tracked walks need noise smoothing.
        List<PointMm> ring = trail.boundary(300, activePose().isManualFallback() ? 0 : 2);
        if (ring.size() < 3) {
            hint = "THE FLOOR NEEDS AT LEAST THREE CORNERS";
            return;
        }
        editor.setBoundary(ring);
        hint = "BOUNDARY " + ring.size() + " CORNERS";
        trail.clear();
        passFinished = true;
        previewDirty = true;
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
        if (externalPose == null) {
            pose.placeAt(2.0, 2.0);
        }
        blip = null;
        hint = "TAP TO WALK";
        return;
    }



    private com.lightchase.client.field.FieldPoseSource activePose() {
        return externalPose != null ? externalPose : pose;
    }

    void usePoseSource(com.lightchase.client.field.FieldPoseSource source) {
        this.externalPose = source;
    }

    /** Forgets the room this page was drawing for; the next session starts from nothing. */
    void resetSession() {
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
        passFinished = false;
        wallWalking = false;
        pendingWallStart = null;
        pendingWallEnd = null;
        selectedWallId = null;
        pendingConfirmStage = null;
        pendingRestart = false;
        previewClearStage = null;
        intentHeld = false;
        intentDrop = false;
        trail.clear();
        previewTrail = null;
        previewBoundary = null;
        previewDirty = false;
        pending.clear();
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
        if (room == null) {
            return;
        }
        roomState = room;
        roomSetupDrawerId = room.setupDrawerId();
        selfPlayerId = selfId;
        liveMatch = room.phase() == com.lightchase.contracts.RoomPhase.RUNNING
                || room.phase() == com.lightchase.contracts.RoomPhase.COUNTDOWN;
        Role role = roleOf(room, selfId);
        if (role != null) {
            selfRole = role;
            activePose().setRole(role);
        }
        applyPublishedMap(room);
        if (room.setupStage() != lastServerSetupStage) {
            FieldDrawFlow.Stage previousStage = drawStage;
            lastServerSetupStage = room.setupStage();
            publishAttemptedRevision = -1;
            drawStage = mapServerSetupStage(room.setupStage());
            passFinished = false;          // a new stage starts a new pass
            wallWalking = false;
            pendingWallStart = null;
            pendingWallEnd = null;
            selectedWallId = null;
            pending.clear();
            trail.clear();
            if (previousStage == FieldDrawFlow.Stage.BOUNDARY_CONFIRMING
                    && drawStage == FieldDrawFlow.Stage.WALL_DRAWING) {
                previewBoundary = previewTrail;
            }
            if (drawStage != FieldDrawFlow.Stage.BOUNDARY_CONFIRMING
                    && drawStage != FieldDrawFlow.Stage.WALL_CONFIRMING) {
                previewTrail = null;
            }
            if (drawStage == FieldDrawFlow.Stage.NONE || drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING
                    || drawStage == FieldDrawFlow.Stage.READY) {
                previewBoundary = null;
            }
            previewDirty = false;
            if (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING) {
                // A new floor is walked from scratch; last round's walls do not belong on it.
                editor.clear();
            }
            hint = FieldDrawFlow.status(drawStage, drawerId(), meId());
            if (FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) {
                activePose().start("LC_FIELD_REF_1");
                activePose().requestAlignment();
            }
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
        previewTrail = null;
        previewBoundary = null;
        previewDirty = false;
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
        if (!previewDirty || nowMs - lastPreviewSentAtMs < 80L) {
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
        pending.clear();
        matchView = false;
        drag = null;
        hint = "DEMO ROOM 12 x 10 M";
    }

    // ---- drawing -------------------------------------------------------------------------

    void draw(ShapeRenderer shapes, Batch batch, UiFonts fonts, Viewport ui) {
        ui.apply();
        float w = ui.getWorldWidth();
        uiWidth = ui.getScreenWidth();
        uiHeight = ui.getScreenHeight();
        worldW = ui.getWorldWidth();
        worldH = ui.getWorldHeight();
        PageChrome.Spec spec = spec();

        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(ui.getCamera().combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(UiTheme.BG);
        shapes.rect(0, 0, w, ui.getWorldHeight());
        drawFloor(shapes, w);
        String[] shapeLabels = holdLabels();
        for (int i = 0; i < 2; i++) {
            if (shapeLabels[i] == null) {
                continue;
            }
            float cy = holdY();
            shapes.setColor(UiTheme.LINE);
            shapes.circle(holdX(i), cy, 54f, 40);
            shapes.setColor(holdBars[i].progress01() > 0f ? UiTheme.TEXT : UiTheme.FAINT);
            shapes.circle(holdX(i), cy, 46f, 40);
            shapes.setColor(UiTheme.ACCENT);
            shapes.circle(holdX(i), cy, 46f * holdBars[i].progress01(), 40);
        }
        PageChrome.drawSurfaces(shapes, ui, spec);
        shapes.end();

        batch.setProjectionMatrix(ui.getCamera().combined);
        batch.begin();
        PageChrome.drawText(batch, fonts, ui, spec);
        if (showMatchView()) {
            drawHoldLabel(batch, fonts, w);
        } else {
            String[] labels = holdLabels();
            for (int i = 0; i < 2; i++) {
                if (labels[i] == null) {
                    continue;
                }
                float tw = UiDraw.width(fonts.mono, labels[i], 1f);
                UiDraw.text(batch, fonts.mono, labels[i], holdX(i) - tw / 2f, UiTheme.H - holdY() + 70f,
                        UiTheme.MUTED, 1f);
            }
        }
        batch.end();
    }

    private PageChrome.Spec spec() {
        com.lightchase.contracts.field.FieldPlayerView view = fieldView();
        boolean carrying = view != null && view.thief() != null
                && view.thief().carriedMaterialId() != null;
        boolean match = showMatchView();
        List<PageChrome.Chip> chips = match
                ? List.of(new PageChrome.Chip("MARKS",
                            (view == null ? 0 : view.marks()) + " / 3"),
                          new PageChrome.Chip("CARRIED", carrying ? "1" : "NONE"),
                          new PageChrome.Chip("DELIVERED",
                            (view == null ? 0 : view.deliveredCount()) + " / 3"))
                : List.of(new PageChrome.Chip("CORNERS", Integer.toString(editor.boundary().size())),
                          new PageChrome.Chip("WALLS", Integer.toString(editor.walls().size())),
                          new PageChrome.Chip("RING", ringWord()));

        String problem = editor.firstProblem(rules);
        FieldSetupFlow.Stage stage = FieldSetupFlow.stage(host, floorSubmitted);
        boolean canStart = match
                || FieldSetupFlow.canSubmit(stage, problem) || stage == FieldSetupFlow.Stage.READY;

        String footer;
        if (!match && drawStage != FieldDrawFlow.Stage.NONE) {
            chips = List.of(new PageChrome.Chip("STAGE", stageWord()),
                    new PageChrome.Chip("WALLS", Integer.toString(editor.walls().size())),
                    new PageChrome.Chip("RING", ringWord()));
        }
        if (match && view != null) {
            String exits = view.exitsOpen() ? "EXITS OPEN" : "EXITS CLOSED";
            String guard = view.thief() != null
                    && view.thief().protectionRemainingTicks() > 0
                    ? "  PROTECTED " + Math.round(view.thief().protectionRemainingTicks()
                        / (double) Math.max(1, rules.tickRate())) + "S" : "";
            String clock = liveMatch
                    ? "  " + (view.remainingTicks() / Math.max(1, rules.tickRate())) + "S"
                    : "";
            footer = hint.isEmpty() ? exits + guard + clock : hint + "   " + exits + guard + clock;
            return new PageChrome.Spec("LIGHT \u00B7 CHASE", "FIELD MATCH", chips,
                    selfRole == Role.THIEF ? "THIEF" : "POLICE", true, "", "", footer);
        }
        if (match) {
            // The room says a round is on but no frame has arrived yet.
            footer = hint.isEmpty() ? "WAITING FOR THE FIRST FRAME" : hint;
            if (activePose().isManualFallback()) {
                footer = footer + "   POSE: MANUAL";
            }
            return new PageChrome.Spec("LIGHT \u00B7 CHASE", "FIELD MATCH", chips,
                    selfRole == Role.THIEF ? "THIEF" : "POLICE", true, "", "", footer);
        }
        if (problem != null) {
            footer = problem;
        } else {
            footer = FieldSetupFlow.status(stage);
        }
        if (activePose().isManualFallback()) {
            footer = footer.isEmpty() ? "POSE: MANUAL" : footer + "   POSE: MANUAL";
        }

        return new PageChrome.Spec(
                "LIGHT \u00B7 CHASE",
                "FIELD MAP",
                chips,
                "WALK IT",
                canStart,
                "F2 CLOSE",
                "F8 REMOVE",
                footer);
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

    private String ringWord() {
        if (editor.firstProblem(rules) != null) {
            return "CHECK";
        }
        return editor.boundaryClosed() ? "CLOSED" : "OPEN";
    }

    private void drawFloor(ShapeRenderer shapes, float w) {
        // Once the room carries a floor, the server's copy is already in the editor and is the truth.
        List<PointMm> ring = editor.boundary();
        float bandH = BAND_BOTTOM - BAND_TOP;
        // An empty floor still needs a coordinate frame, otherwise the first tap has nowhere to go
        // and the walk being recorded cannot be drawn.
        List<PointMm> frame = ring.size() >= 2 ? ring : java.util.List.of(
                new PointMm(0, 0), new PointMm(12000, 10000));
        if (ring.isEmpty() && previewBoundary != null && previewBoundary.size() >= 2) {
            frame = previewBoundary;
        } else if (ring.isEmpty() && drawStage == FieldDrawFlow.Stage.BOUNDARY_CONFIRMING
                && previewTrail != null && previewTrail.size() >= 3) {
            frame = previewTrail;
        }
        FieldCoordinates.Fit fit = FieldCoordinates.fit(frame, w, bandH, 48f);
        lastFit = fit;
        float lift = FLOOR_LIFT;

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
        drawProps(shapes, fit, lift);
        drawWalkedTrail(shapes, fit, lift);
        drawPreview(shapes, fit, lift);
        if (showMatchView()) {
            drawBeam(shapes, fit, lift);
            drawActors(shapes, fit, lift);
            drawHold(shapes, w);
            drawMinimap(shapes, w, ring);
        } else {
            shapes.setColor(UiTheme.TEXT);
            for (PointMm p : ring) {
                dot(shapes, fit, p, 5f, lift);
            }
            shapes.setColor(UiTheme.ACCENT);
            for (PointMm p : pending) {
                dot(shapes, fit, p, 7f, lift);
            }
        }
    }

    /**
     * The task points on the floor: a hollow ring for where loot is picked up, a filled ring for
     * where it is dropped, and a square for each exit. Shapes rather than colours alone, so the two
     * kinds stay apart for a colour-blind player.
     */
    private void drawProps(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift) {
        com.lightchase.contracts.field.FieldPlayerView view = fieldView();
        if (view != null) {
            drawContractProps(shapes, fit, lift, view);
            return;
        }
        for (MaterialSite site : editor.materials()) {
            if (site.pickup() != null) {
                shapes.setColor(UiTheme.MUTED);
                dot(shapes, fit, site.pickup(), 7f, lift);
            }
            if (site.delivery() != null) {
                shapes.setColor(SELF_RED);
                dot(shapes, fit, site.delivery(), 7f, lift);
            }
        }
        for (ExitSite exit : editor.exits()) {
            if (exit.point() == null) {
                continue;
            }
            float x = FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(exit.point().xMm()));
            float y = FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(exit.point().yMm())) + lift;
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
    private void drawContractProps(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift,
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
                dot(shapes, fit, site.pickup(), taken ? 4f : 7f, lift);
            }
            if (site.delivery() != null) {
                shapes.setColor(SELF_RED);
                dot(shapes, fit, site.delivery(), 7f, lift);
            }
        }
        if (view.role() == Role.THIEF && view.thief() != null) {
            for (com.lightchase.contracts.field.FieldGround ground : view.thief().groundMaterials()) {
                if (ground.position() != null) {
                    shapes.setColor(UiTheme.TEXT);
                    dot(shapes, fit, millimetres(ground.position()), 6f, lift);
                }
            }
        }
    }

    /** The other player's line in progress, faint and thin so it cannot be mistaken for the floor. */
    /** The line being walked right now: the player must see what they are drawing. */
    private void drawWalkedTrail(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift) {
        java.util.List<PointMm> walked = trail.trail();
        if (walked.size() < 2) {
            return;
        }
        shapes.setColor(UiTheme.TEXT);
        for (int i = 0; i + 1 < walked.size(); i++) {
            thickLine(shapes, fit, walked.get(i), walked.get(i + 1), 4f, lift);
        }
        shapes.setColor(UiTheme.ACCENT);
        dot(shapes, fit, walked.get(0), 9f, lift);                       // where it started
        dot(shapes, fit, walked.get(walked.size() - 1), 7f, lift);       // and where we are now
    }

    private void drawPreview(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift) {
        shapes.setColor(1f, 1f, 1f, 0.28f);
        drawPreviewLine(shapes, fit, lift, previewBoundary, true);
        drawPreviewLine(shapes, fit, lift, previewTrail, drawStage == FieldDrawFlow.Stage.BOUNDARY_CONFIRMING);
    }

    private void drawPreviewLine(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift,
                                 List<PointMm> points, boolean closed) {
        if (points == null || points.size() < 2) return;
        for (int i = 1; i < points.size(); i++) {
            thickLine(shapes, fit, points.get(i - 1), points.get(i), 3f, lift);
        }
        if (closed && points.size() >= 3) {
            thickLine(shapes, fit, points.get(points.size() - 1), points.get(0), 3f, lift);
        }
    }

    private void drawBeam(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift) {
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
        float ox = FieldCoordinates.screenX(fit, self.x());
        float oy = FieldCoordinates.screenY(fit, self.y()) + lift;
        float range = (float) (rules.beamRangeM() * fit.scale());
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

    private void drawActors(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift) {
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
            dot(shapes, fit, millimetres(seenPolice), 11f, lift);
        }
        if (self != null) {
            shapes.setColor(SELF_RED);
            dot(shapes, fit, millimetres(self), 11f, lift);
        }
    }

    private void drawHold(ShapeRenderer shapes, float w) {
        FieldInteraction interaction = interaction();
        float cx = w - UiTheme.MARGIN - 64f;
        float cy = UiTheme.H * 0.28f;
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
        return UiTheme.H * 0.28f;
    }

    private void drawHoldLabel(Batch batch, UiFonts fonts, float w) {
        String label = FieldHold.label(interaction());
        if (label.isEmpty()) {
            return;
        }
        float cx = w - UiTheme.MARGIN - 64f;
        float top = UiTheme.H - (UiTheme.H * 0.28f - 76f);
        float width = UiDraw.width(fonts.cta, label, 1.5f);
        UiDraw.text(batch, fonts.cta, label, cx - width / 2f, top,
                FieldHold.pressable(interaction()) ? UiTheme.TEXT : UiTheme.MUTED, 1.5f);
    }

    private void drawMinimap(ShapeRenderer shapes, float w, List<PointMm> ring) {
        float size = Math.min(w * 0.16f, MINIMAP_MAX);
        float left = w - UiTheme.MARGIN - size;
        float bottom = UiTheme.H - UiTheme.RULE_TOP - 24f - size;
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

    private static void dot(ShapeRenderer shapes, FieldCoordinates.Fit fit, PointMm p,
                            float radius, float lift) {
        shapes.circle(FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(p.xMm())),
                FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(p.yMm())) + lift, radius, 20);
    }

    private static void thickLine(ShapeRenderer shapes, FieldCoordinates.Fit fit, PointMm a, PointMm b,
                                  float thickness, float lift) {
        float ax = FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(a.xMm()));
        float ay = FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(a.yMm())) + lift;
        float bx = FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(b.xMm()));
        float by = FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(b.yMm())) + lift;
        shapes.rectLine(ax, ay, bx, by, thickness);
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
