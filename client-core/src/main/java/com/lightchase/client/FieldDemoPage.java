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
    /**
     * True while there is no field room, so this page runs the whole setup alone.
     *
     * <p>It exists to tune the drawing interaction without two phones and a server: every stage
     * change the room would normally send is made here instead, and the other player's
     * confirmation is simulated after a short wait.
     */
    private boolean sandbox = true;
    private float sandboxPeerWaitMs;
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
    /** The floor the server accepted, or null while we are still drawing it. */
    private java.util.List<com.lightchase.contracts.field.PointMm> remoteRing;
    /** Set when the host asks to start; drained once by the app, which owns the transport. */
    private boolean submitRequested;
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
    /** The pen the sandbox moves with a stick, in millimetres; the phone moves a real one. */
    /** False on the "map drawing phase" screen, true once the walk has started. */
    /** The drawing surface: pan and zoom live here, and every touch is mapped through it. */
    private final com.lightchase.client.field.FieldCanvas canvas =
            new com.lightchase.client.field.FieldCanvas();
    /** Where the pen is: a stick in the sandbox, the camera on a phone. */
    /** The sandbox pen; a phone swaps in the pose-driven one through usePoseSource. */
    private final com.lightchase.client.field.ManualPenSource stickPen =
            new com.lightchase.client.field.ManualPenSource();
    private com.lightchase.client.field.FieldPenSource penSource = stickPen;
    /** The three action slots and their holds; see design_single_canvas.md. */
    /** The delete button that appears beside a tapped wall. */
    private final com.lightchase.client.field.HoldBar deleteHold =
            new com.lightchase.client.field.HoldBar(800);
    private static final float DELETE_W = 260f;
    private static final float DELETE_H = 76f;
    private float deleteLeft;
    private float deleteBottom;
    private boolean deleteShown;
    /** 0 nothing drawn, 1 walking the boundary, 2 committed to the editor. */
    /** The map format forbids walls shorter than 100 mm; keep the same floor here. */
    private static final double MIN_WALL_MM = 200.0;
    private int boundaryState;
    private final com.lightchase.client.field.HoldBar boundaryHold =
            new com.lightchase.client.field.HoldBar(900);
    private final com.lightchase.client.field.HoldBar wallHold =
            new com.lightchase.client.field.HoldBar(900);
    private final com.lightchase.client.field.HoldBar confirmHold =
            new com.lightchase.client.field.HoldBar(900);
    private final com.lightchase.client.field.FieldSlot boundarySlot =
            new com.lightchase.client.field.FieldSlot("DRAW BOUNDARY");
    private final com.lightchase.client.field.FieldSlot wallSlot =
            new com.lightchase.client.field.FieldSlot("ADD A WALL");
    private final com.lightchase.client.field.FieldSlot confirmSlot =
            new com.lightchase.client.field.FieldSlot("CONFIRM");
    private float lastTouchX;
    private float lastTouchY;
    private boolean panning;
    /** True from the moment a gesture starts on the stick until that finger lifts. */
    private boolean stickOwnsTouch;
    private float pinchStartDistance;
    private double pinchStartScale;
    /** The canvas is the first screen now: READY goes straight here. */
    private boolean editorStarted = true;
    /** 0..1 press wash, approached rather than set, exactly like the classic pages. */
    private float startLit;
    /** The read bar's colour, opaque enough to read over the plate. */
    /** The classic primary ink, so the plates match the other pages. */
    private static final Color BUTTON_INK = new Color(0.13f, 0.25f, 0.40f, 1f);
    private static final Color ACCENT_FILL = new Color(0.76f, 0.38f, 0.33f, 0.92f);
    private float finishLit;
    private final HoldBar startHold = new HoldBar(900);
    private final HoldBar finishHold = new HoldBar(900);
    private PointMm penMm = new PointMm(2000, 2000);
    private boolean penStarted;
    private float stickX;
    private float stickY;
    /** The walk being recorded while the boundary pass is open. */
    private final FieldTrailRecorder trail = new FieldTrailRecorder(100);
    /** What the other player is drawing right now, as last reported by the server. */
    private java.util.List<PointMm> previewTrail;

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
        if (!submitRequested) {
            return null;
        }
        submitRequested = false;
        return new MapSubmission(fieldRoomRef != null ? fieldRoomRef.fieldRevision() : 0L,
                editor.draft());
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
        hint = active ? "DRAG THE STICK TO DRAW" : "";
    }

    // ---- input ---------------------------------------------------------------------------

    /** The stages the room would send, made locally so the interaction can be tried alone. */
    private void sandboxTick(float deltaSeconds) {
        if (!sandbox) {
            return;
        }
        if (sandboxPeerWaitMs > 0f) {
            sandboxPeerWaitMs -= deltaSeconds * 1000f;
            if (sandboxPeerWaitMs <= 0f) {
                if (drawStage == FieldDrawFlow.Stage.BOUNDARY_CONFIRMING) {
                    drawStage = FieldDrawFlow.Stage.WALL_DRAWING;
                } else if (drawStage == FieldDrawFlow.Stage.WALL_CONFIRMING) {
                    drawStage = FieldDrawFlow.Stage.READY;
                }
                passFinished = false;
                wallWalking = false;
                hint = FieldDrawFlow.status(drawStage, drawerId(), meId());
            }
        }
    }

    /** Applies a hold locally, standing in for the room. */
    private void sandboxApply() {
        if (!sandbox) {
            return;
        }
        if (pendingConfirmStage != null) {
            pendingConfirmStage = null;
            drawStage = drawStage == FieldDrawFlow.Stage.WALL_DRAWING
                    || drawStage == FieldDrawFlow.Stage.WALL_REVIEW
                    ? FieldDrawFlow.Stage.WALL_CONFIRMING
                    : FieldDrawFlow.Stage.BOUNDARY_CONFIRMING;
            sandboxPeerWaitMs = 1200f;
        }
        if (pendingRestart) {
            pendingRestart = false;
            drawStage = drawStage == FieldDrawFlow.Stage.WALL_DRAWING
                    ? FieldDrawFlow.Stage.WALL_DRAWING
                    : FieldDrawFlow.Stage.BOUNDARY_DRAWING;
        }
    }

    // ---- the three action slots at the bottom of the drawing screen ---------------------

    private static final float SLOT_H = 84f;
    private static final float SLOT_GAP = 20f;

    /** Width of one slot: three equal columns inside the page margins. */
    private float slotW(float w) {
        return (w - 2f * UiTheme.MARGIN - 2f * SLOT_GAP) / 3f;
    }

    /** Left edge of slot {@code index}, 0..2. */
    private float slotX(float w, int index) {
        return UiTheme.MARGIN + index * (slotW(w) + SLOT_GAP);
    }

    private float slotBottom() {
        return 40f;
    }

    /** Which slot a floor point falls in, or -1. */
    private int slotAt(float w, float x, float y) {
        if (y < slotBottom() || y > slotBottom() + SLOT_H) {
            return -1;
        }
        for (int i = 0; i < 3; i++) {
            float left = slotX(w, i);
            if (x >= left && x <= left + slotW(w)) {
                return i;
            }
        }
        return -1;
    }

    private float stickCx() {
        return UiTheme.MARGIN + STICK_BASE + 10f;
    }

    private float stickCy() {
        return STICK_BASE + 130f;         // clear of the three slots along the bottom
    }

    /** Off while the layout is being judged, on while the drawing is being tested. */
    private static final boolean SHOW_STICK = true;
    private static final float STICK_BASE = 150f;
    private static final float STICK_KNOB = 62f;

    /** Moves the pen while the stick is held, and records the walk it makes. */
    /** The wall under a floor point, or null. Walls are thin, so the tolerance is a hand's width. */
    private com.lightchase.contracts.field.Wall wallAt(double mmX, double mmY) {
        double toleranceMm = 400.0;
        for (com.lightchase.contracts.field.Wall wall : editor.walls()) {
            double d = distanceToSegment(mmX, mmY, wall.a().xMm(), wall.a().yMm(),
                    wall.b().xMm(), wall.b().yMm());
            if (d <= toleranceMm) {
                return wall;
            }
        }
        return null;
    }

    private static double distanceToSegment(double px, double py, double ax, double ay,
                                            double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        double t = lenSq == 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / lenSq;
        t = Math.max(0, Math.min(1, t));
        return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    /** Where the delete button sits for the selected wall: just beside its middle. */
    private void placeDeleteButton(com.lightchase.contracts.field.Wall wall) {
        float midX = (canvas.screenX(wall.a().xMm()) + canvas.screenX(wall.b().xMm())) / 2f;
        float midY = worldH - (canvas.screenY(wall.a().yMm())
                + canvas.screenY(wall.b().yMm())) / 2f;
        deleteLeft = Math.min(worldW - DELETE_W - 12f, Math.max(12f, midX - DELETE_W / 2f));
        deleteBottom = Math.min(worldH - DELETE_H - 12f, Math.max(SLOT_H + 60f, midY - DELETE_H / 2f));
        deleteShown = true;
    }

    /** True when the point is on the stick, which owns its own gestures. */
    private boolean stickHit(float x, float y) {
        return sandbox
                && Math.hypot(x - stickCx(), y - stickCy()) <= STICK_BASE * 1.15f;
    }

    private void stickTick(float deltaSeconds) {
        if (!sandbox) {
            return;
        }
        boolean walking = boundaryState == 1 || wallWalking;
        boolean held = Gdx.input.isTouched();
        if (!held || !walking) {
            stickX = 0f;
            stickY = 0f;
            return;
        }
        float tx = Gdx.input.getX() / Math.max(1f, uiWidth) * worldW;
        float ty = (1f - Gdx.input.getY() / Math.max(1f, uiHeight)) * worldH;
        float dx = tx - stickCx();
        float dy = ty - stickCy();
        float len = (float) Math.hypot(dx, dy);
        if (len > STICK_BASE) {               // outside the stick: not a stick gesture
            return;
        }
        stickX = dx;
        stickY = dy;
        if (len < 12f) {
            return;
        }
        // pushing the stick walks the pen; 3 metres a second at full tilt
        double speedMm = 3000.0 * (Math.min(len, STICK_BASE * 0.8f) / (STICK_BASE * 0.8f));
        double nx = dx / len;
        double ny = dy / len;
        stickPen.nudge(nx * speedMm * deltaSeconds, ny * speedMm * deltaSeconds);
        PointMm pen = penSource.position();
        if (pen != null && trail.add(pen)) {
            previewDirty = true;
            hint = trail.size() + " STEPS";
        }
    }

    /** The two editor screens: a start button, then the walk with a finish button. */
    /** Drag with one finger to pan, pinch with two to zoom. */
    private void canvasInput() {
        int pointers = 0;
        for (int i = 0; i < 2; i++) {
            if (Gdx.input.isTouched(i)) {
                pointers++;
            }
        }
        if (pointers >= 2) {
            float dx = Gdx.input.getX(0) - Gdx.input.getX(1);
            float dy = Gdx.input.getY(0) - Gdx.input.getY(1);
            float distance = (float) Math.hypot(dx, dy);
            if (pinchStartDistance <= 0f) {
                pinchStartDistance = distance;
                pinchStartScale = canvas.scale();
            } else if (distance > 1f && pinchStartDistance > 1f) {
                double factor = (distance / pinchStartDistance) * pinchStartScale / canvas.scale();
                canvas.zoomAt((Gdx.input.getX(0) + Gdx.input.getX(1)) / 2f,
                        (Gdx.input.getY(0) + Gdx.input.getY(1)) / 2f, factor);
            }
            panning = false;
            return;
        }
        pinchStartDistance = 0f;
        if (Gdx.input.isTouched()) {
            float x = Gdx.input.getX();
            float y = Gdx.input.getY();
            if (!panning) {
                panning = true;
                lastTouchX = x;
                lastTouchY = y;
            } else {
                canvas.pan(x - lastTouchX, y - lastTouchY);
                lastTouchX = x;
                lastTouchY = y;
            }
        } else {
            panning = false;
        }
    }

    private void editorInput(float dt) {
        float touchX = Gdx.input.getX() / Math.max(1f, uiWidth) * worldW;
        float touchY = (1f - Gdx.input.getY() / Math.max(1f, uiHeight)) * worldH;
        long step = (long) (Math.min(0.05f, Math.max(0f, dt)) * 1000f);

        confirmSlot.enabled = boundaryState == 2;
        boolean onDelete = deleteShown && Gdx.input.isTouched() && touchX >= deleteLeft
                && touchX <= deleteLeft + DELETE_W
                && touchY >= deleteBottom && touchY <= deleteBottom + DELETE_H;
        if (onDelete) {
            deleteHold.press(step);
            if (deleteHold.consumeFired()) {
                String id = editor.selectedWallId();
                if (id != null) {
                    editor.removeWall(id);
                    hint = "WALL REMOVED";
                }
                deleteShown = false;
                deleteHold.reset();
            }
        } else {
            deleteHold.release();
            deleteHold.settle(step);
        }
        if (Gdx.input.justTouched() && !onDelete) {
            double mmX = canvas.xOf(touchX);
            double mmY = canvas.yOf(worldH - touchY);
            com.lightchase.contracts.field.Wall hit = wallAt(mmX, mmY);
            if (hit != null) {
                editor.selectWall(hit.id());
                placeDeleteButton(hit);
                hint = "WALL SELECTED";
            } else if (deleteShown) {
                deleteShown = false;
                editor.selectWall(null);
            }
        }
        int slot = Gdx.input.isTouched() ? slotAt(worldW, touchX, touchY) : -1;
        if (!Gdx.input.isTouched()) {
            stickOwnsTouch = false;
        } else if (!stickOwnsTouch && slot < 0 && stickHit(touchX, touchY)) {
            stickOwnsTouch = true;
        }

        if (slot >= 0) {
            holdSlot(slot, step);
        } else {
            releaseSlots(step);
            if (!stickOwnsTouch) {
                canvasInput();
            } else {
                panning = false;
            }
        }
        if (boundaryState == 1) {
            boolean home = trail.size() >= 4 && trail.backAtStart(1500);
            boundarySlot.want(home ? "FINISH DRAWING" : "STOP DRAWING");
        }
        if (wallWalking) {
            wallSlot.want(wallLongEnough() ? "FINISH DRAWING" : "STOP DRAWING");
        }
        boundarySlot.tick(dt);
        wallSlot.tick(dt);
        confirmSlot.tick(dt);
        editorRest(dt);
    }

    /** Everything the editor did before the three slots existed. */
    private void editorRest(float dt) {
        canvasInput();
        long step = (long) (Math.min(0.05f, Math.max(0f, dt)) * 1000f);
        startHold.settle(step);
        finishHold.settle(step);
        float dtSec = Math.min(0.05f, Math.max(0f, dt));
        startLit = UiAnim.approach(startLit, startHold.progress01(), dtSec, 22f);
        finishLit = UiAnim.approach(finishLit, finishHold.progress01(), dtSec, 22f);
        float tx = Gdx.input.getX() / Math.max(1f, uiWidth) * worldW;
        float ty = (1f - Gdx.input.getY() / Math.max(1f, uiHeight)) * worldH;
        stickTick(dt);
    }

    /** Lets go of all three slots and lets their bars fall back. */
    private void releaseSlots(long step) {
        boundaryHold.release();
        wallHold.release();
        confirmHold.release();
        boundaryHold.settle(step);
        wallHold.settle(step);
        confirmHold.settle(step);
    }

    /** A finger is inside slot 0, 1 or 2: that slot accumulates. */
    private void holdSlot(int slot, long step) {
        if (slot == 0) {
            boundaryHold.press(step);
            if (boundaryHold.consumeFired()) {
                onBoundarySlot();
            }
            return;
        }
        if (slot == 1) {
            wallHold.press(step);
            if (wallHold.consumeFired()) {
                onWallSlot();
            }
            return;
        }
        if (!confirmSlot.enabled) {
            return;                       // nothing to confirm yet
        }
        confirmHold.press(step);
        if (confirmHold.consumeFired()) {
            onConfirmSlot();
        }
    }

    /**
     * The boundary slot, one state at a time: start, finish, rebuild, and round again.
     * Nothing is committed unless the walk came back near where it started.
     */
    private void onBoundarySlot() {
        if (boundaryState == 0) {
            boundaryState = 1;
            boundarySlot.want("STOP DRAWING");
            trail.clear();
            stickPen.moveTo(new PointMm(2000, 2000));
            if (penSource != stickPen) {
                hint = "WALKING - THE PEN FOLLOWS THE PHONE";
            }
            hint = "WALK THE BOUNDARY";
            return;
        }
        if (boundaryState == 1) {
            // Both words commit: FINISH DRAWING means the ring came home, STOP DRAWING means the
            // player decided this is the shape. Only an unusable outline is refused.
            java.util.List<PointMm> walked = trail.trail();
            if (walked.size() >= 3 && editor.setBoundary(walked)) {
                boundaryState = 2;
                boundarySlot.want("REBUILD THE BOUNDARY");
                hint = "BOUNDARY SET";
            } else {
                hint = walked.size() < 3 ? "WALK FURTHER BEFORE FINISHING" : "THAT OUTLINE IS NOT USABLE";
            }
            return;
        }
        editor.setBoundary(java.util.List.of());
        boundaryState = 0;
        boundarySlot.want("DRAW BOUNDARY");
        trail.clear();
        hint = "BOUNDARY REMOVED";
    }

    /** True when the walked line is long enough to be a wall at all. */
    private boolean wallLongEnough() {
        java.util.List<PointMm> walked = trail.trail();
        if (walked.size() < 2) {
            return false;
        }
        PointMm first = walked.get(0);
        PointMm last = walked.get(walked.size() - 1);
        return Math.hypot(last.xMm() - first.xMm(), last.yMm() - first.yMm()) >= MIN_WALL_MM;
    }

    /**
     * The wall slot: start a wall, then finish or abandon it. A wall is a straight run between the
     * two ends of the walk, which is what the map format stores.
     */
    private void onWallSlot() {
        if (!wallWalking) {
            wallWalking = true;
            wallSlot.want("STOP DRAWING");
            trail.clear();
            hint = "WALK THE WALL";
            return;
        }
        java.util.List<PointMm> walked = trail.trail();
        if (wallLongEnough()) {
            String id = editor.addWall(walked.get(0), walked.get(walked.size() - 1));
            hint = id != null ? "WALL ADDED" : "THAT WALL IS NOT USABLE";
        } else {
            hint = "THE WALL IS TOO SHORT TO KEEP";
        }
        wallWalking = false;
        wallSlot.want("ADD A WALL");
        trail.clear();
    }

    /** The shared confirmation. */
    private void onConfirmSlot() {
        confirmSlot.want("CANCEL");
        hint = "CONFIRMED";
    }

    private boolean insideOval(float x, float y) {
        return Math.abs(x - worldW * 0.5f) < 230f && Math.abs(y - worldH * 0.42f) < 66f;
    }

    private static final float FINISH_W = 230f;
    private static final float FINISH_H = 88f;

    private float finishLeft() {
        return worldW - UiTheme.MARGIN - FINISH_W;
    }

    private float finishBottom() {
        return 56f;
    }

    private boolean insideFinish(float x, float y) {
        return x >= finishLeft() && x <= finishLeft() + FINISH_W
                && y >= finishBottom() && y <= finishBottom() + FINISH_H;
    }

    void handleInput(Viewport ui, float deltaSeconds) {
        if (!matchView) {
            editorInput(deltaSeconds);
            return;
        }
        sandboxTick(deltaSeconds);
        stickTick(deltaSeconds);
        holdLogic(deltaSeconds);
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
            editorKeys();
        }
        touch(ui);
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
        switch (drawStage) {
            case NONE:
                return new String[] {"START DRAWING", null};
            case BOUNDARY_DRAWING:
                return passFinished
                        ? new String[] {"CONFIRM", "DRAW AGAIN"}
                        : new String[] {"END DRAWING", null};
            case WALL_DRAWING:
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
            default:
                return new String[] {null, null};
        }
    }

    private float holdX(int index) {
        return UiTheme.MARGIN + 70f + index * 150f;
    }

    private float holdY() {
        return worldH * 0.16f;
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
            // A tap that starts and ends between two frames is invisible to isTouched(), so the
            // sandbox fires from the touch-down event instead.
            if (sandbox && labels[i] != null && Gdx.input.justTouched()
                    && Math.hypot(touchX - holdX(i), touchY - holdY()) < 90f) {
                bar.reset();
                runHold(i);
                continue;
            }
            if (onButton) {
                // The sandbox fires on touch: a hold is what the real game requires, and waiting
                // 0.9 s per tap makes layout tuning miserable.
                bar.press(sandbox ? 100_000 : step);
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
                drawStage = sandbox ? FieldDrawFlow.Stage.BOUNDARY_DRAWING
                        : FieldDrawFlow.next(drawStage, FieldDrawFlow.Event.START);
                if (!sandbox) {
                    activePose().start("LC_FIELD_REF_1");
                    activePose().requestAlignment();
                }
                trail.clear();
                previewDirty = false;
                break;
            case BOUNDARY_DRAWING:
                if (passFinished) {
                    pendingConfirmStage = com.lightchase.contracts.field.FieldPreviewStage.BOUNDARY;
                    hint = "CONFIRMING...";
                    sandboxApply();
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
            default:
                break;
        }
        sandboxApply();
        hint = FieldDrawFlow.status(drawStage, drawerId(), meId());
    }

    private void touch(Viewport ui) {
        boolean touched = Gdx.input.isTouched();
        float uiX = Gdx.input.getX() / Math.max(1f, ui.getScreenWidth()) * ui.getWorldWidth();
        float uiY = (1f - Gdx.input.getY() / Math.max(1f, ui.getScreenHeight())) * ui.getWorldHeight();
        PointM metres = metresOf(lastFit, uiX, uiY);

        if (touched && !touchedLastFrame) {
            drag = null;
            if (matchView) {
                pose.placeAt(metres.x(), metres.y());
                hint = "POSITION SET";
            } else if (sandbox) {
                // The sandbox draws with the stick only; a tap must not leave a stray corner.
                touchedLastFrame = touched;
                return;
            } else if (lastFit != null) {
                if (drawStage == FieldDrawFlow.Stage.WALL_DRAWING && lastFit != null) {
                    selectedWallId = wallAt(lastFit, uiX, uiY);
                    if (selectedWallId != null) {
                        hint = "WALL " + selectedWallId + " SELECTED";
                        drag = null;
                        touchedLastFrame = Gdx.input.isTouched();
                        return;
                    }
                }
                drag = FieldHandles.at(editor.boundary(), editor.walls(), lastFit, uiX, uiY, 56f);
                if (drag.found()) {
                    hint = "DRAGGING " + drag;
                } else {
                    addPoint(metres);
                }
            }
        } else if (touched && drag != null && drag.found() && lastFit != null) {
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
            } else {
                hint = "WALL DISCARDED";
            }
            pendingWallStart = null;
            pendingWallEnd = null;
            passFinished = false;
            return;
        }
        if (wallWalking) {
            wallWalking = false;
            finishPass();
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
        if (drawStage != FieldDrawFlow.Stage.BOUNDARY_DRAWING
                && drawStage != FieldDrawFlow.Stage.WALL_DRAWING) {
            hint = "NOTHING IS BEING DRAWN";
            return;
        }
        if (!trail.backAtStart(1200)) {
            hint = "WALK BACK TO THE START BEFORE ENDING THE PASS";
            return;
        }
        List<PointMm> ring = trail.boundary(300, 2);
        if (ring.size() < 3) {
            hint = "THE WALK IS TOO SHORT TO MAKE A WALL";
            return;
        }
        if (drawStage == FieldDrawFlow.Stage.BOUNDARY_DRAWING) {
            editor.setBoundary(ring);
            hint = "BOUNDARY " + ring.size() + " CORNERS";
        } else {
            // A wall is a straight line: the walk that drew it becomes its two ends.
            List<PointMm> walked = trail.trail();
            PointMm start = walked.get(0);
            PointMm end = walked.get(walked.size() - 1);
            double length = Math.hypot(end.xMm() - start.xMm(), end.yMm() - start.yMm());
            if (length < rules.minSegmentMm()) {
                hint = "THE WALL IS TOO SHORT TO KEEP";
                return;
            }
            if (length < rules.minSegmentMm()) {
                hint = "THE WALL IS TOO SHORT TO KEEP";
                return;
            }
            pendingWallStart = start;
            pendingWallEnd = end;
            hint = "KEEP THIS WALL, OR THROW IT AWAY";
            passFinished = true;
            return;
        }
        trail.clear();
        passFinished = true;
        // The room decides the stage from here; the page only reports what it walked.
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
        submitRequested = true;         // the app sends it on the next frame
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
        return sandbox ? pose : (externalPose != null ? externalPose : pose);
    }

    void usePoseSource(com.lightchase.client.field.FieldPoseSource source) {
        this.externalPose = source;
        // on a phone the pen is where the player is standing; no stick involved
        this.penSource = source == null
                ? stickPen
                : new com.lightchase.client.field.PosePenSource(source);
    }

    com.lightchase.contracts.field.FieldPoseFrame latestPoseFrame() {
        return activePose().latest();
    }

    /** What the page wants the room to publish; the sandbox never submits anything. */
    static final class MapSubmission {
        final long baseFieldRevision;
        final com.lightchase.contracts.field.FieldMapDraft draft;

        MapSubmission(long baseFieldRevision, com.lightchase.contracts.field.FieldMapDraft draft) {
            this.baseFieldRevision = baseFieldRevision;
            this.draft = draft;
        }
    }

    private com.lightchase.contracts.field.ModeRoomState fieldRoomRef;

    /** Clears everything the page keeps between rooms. */
    void resetSession() {
        fieldRoomRef = null;
        boundaryState = 0;
        wallWalking = false;
        trail.clear();
        hint = "";
        boundarySlot.want("DRAW BOUNDARY");
        wallSlot.want("ADD A WALL");
        confirmSlot.want("CONFIRM");
    }

    /**
     * The room, as the app sees it. The sandbox draws locally, so it only remembers the room; the
     * stage/drawer/role form is used by the code that already exists below.
     */
    void updateNetworkSetup(com.lightchase.contracts.field.ModeRoomState room, String selfId) {
        fieldRoomRef = room;
    }

    com.lightchase.contracts.field.FieldIntentFrame takeIntent() {
        return null;                      // and no authority to send intents to
    }

    void updateNetworkSetup(
            com.lightchase.contracts.field.FieldSetupStage serverStage,
            String setupDrawerId,
            String selfId,
            Role selfRole) {
        this.roomSetupDrawerId = setupDrawerId;
        this.selfPlayerId = selfId;
        if (selfRole != null) {
            activePose().setRole(selfRole);
        }
        sandbox = serverStage == null
                || serverStage == com.lightchase.contracts.field.FieldSetupStage.NONE;
        if (serverStage != null && serverStage != lastServerSetupStage) {
            lastServerSetupStage = serverStage;
            drawStage = mapServerSetupStage(serverStage);
            passFinished = false;          // a new stage starts a new pass
            wallWalking = false;
            pendingWallStart = null;
            pendingWallEnd = null;
            selectedWallId = null;
            trail.clear();
            previewTrail = null;
            previewDirty = false;
            hint = FieldDrawFlow.status(drawStage, drawerId(), meId());
            if (!sandbox && FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) {
                activePose().start("LC_FIELD_REF_1");
                activePose().requestAlignment();
            }
        }
        pollActivePose();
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
        List<PointMm> raw = trail.trail();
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

    private void pollActivePose() {
        if (externalPose == null) return;
        if (drawStage == FieldDrawFlow.Stage.WALL_DRAWING && !wallWalking) {
            return;                      // standing on the wall page is not drawing a wall
        }
        if (drawStage != FieldDrawFlow.Stage.BOUNDARY_DRAWING
                && drawStage != FieldDrawFlow.Stage.WALL_DRAWING) {
            return;
        }
        if (!FieldDrawFlow.isDrawing(drawStage, drawerId(), meId())) {
            return;
        }
        com.lightchase.contracts.field.FieldPoseFrame frame = externalPose.latest();
        if (frame != null && frame.tracking() && frame.position() != null) {
            PointMm pt = FieldCoordinates.quantize(frame.position().x(), frame.position().y());
            if (trail.add(pt)) {
                previewDirty = true;
                hint = trail.size() + " STEPS   " + (trail.backAtStart(1200)
                        ? "BACK AT START - HOLD TO FINISH" : "WALK THE LINE");
            }
        }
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

    void draw(PageContext ctx, ShapeRenderer shapes, Viewport ui) {
        Batch batch = ctx.batch;
        UiFonts fonts = ctx.fonts;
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
        if (!matchView) {
            canvas.resize(w, worldH);
            drawEditor(ctx, shapes, w);
            shapes.end();
            batch.setProjectionMatrix(ui.getCamera().combined);
            batch.begin();
            drawEditorText(ctx, w);
            batch.end();
            return;
        }
        if (!matchView) {
            // The drawing page shows one thing: the area you can draw on.
            shapes.setColor(0.10f, 0.10f, 0.11f, 1f);
            shapes.rect(UiTheme.MARGIN, worldH - BAND_BOTTOM, w - 2 * UiTheme.MARGIN,
                    BAND_BOTTOM - BAND_TOP);
            shapes.setColor(UiTheme.LINE);
            shapes.rect(UiTheme.MARGIN, worldH - BAND_BOTTOM, w - 2 * UiTheme.MARGIN, 2f);
            shapes.rect(UiTheme.MARGIN, worldH - BAND_TOP, w - 2 * UiTheme.MARGIN, 2f);
        }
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
        if (!matchView) {
            // The stick is hidden while the layout is being judged; the touch area below still
            // works, it is just not drawn.
            drawBoundaryRing(shapes);
        drawWalls(shapes);
        if (deleteShown) {
            drawOvalButton(shapes, deleteLeft, deleteBottom, DELETE_W, DELETE_H,
                    deleteHold.progress01());
        }
        drawSlots(shapes, w);
        if (SHOW_STICK) {
                shapes.setColor(0.20f, 0.20f, 0.23f, 1f);
                shapes.circle(stickCx(), stickCy(), STICK_BASE, 56);
                shapes.setColor(UiTheme.TEXT);
                shapes.circle(stickCx() + stickX, stickCy() + stickY, STICK_KNOB, 48);
            }
        } else {
            PageChrome.drawSurfaces(shapes, ui, spec);
        }
        shapes.end();

        batch.setProjectionMatrix(ui.getCamera().combined);
        batch.begin();
        if (matchView) {
            PageChrome.drawText(batch, fonts, ui, spec);
        } else {
            UiDraw.text(batch, fonts.display, "MAP DRAWING", UiTheme.MARGIN, 64f, UiTheme.TEXT, 1.5f);
            if (!hint.isEmpty()) {
                UiDraw.text(batch, fonts.mono, hint, UiTheme.MARGIN, 132f, UiTheme.MUTED, 1f);
            }
        }
        if (matchView) {
            drawHoldLabel(batch, fonts, w);
        } else {
            String[] labels = holdLabels();
            for (int i = 0; i < 2; i++) {
                if (labels[i] == null) {
                    continue;
                }
                float tw = UiDraw.width(fonts.mono, labels[i], 1f);
                UiDraw.text(batch, fonts.mono, labels[i], holdX(i) - tw / 2f, worldH - holdY() + 70f,
                        UiTheme.MUTED, 1f);
            }
        }
        batch.end();
    }

    private PageChrome.Spec spec() {
        com.lightchase.contracts.field.FieldPlayerView view = fieldView();
        boolean carrying = view != null && view.thief() != null
                && view.thief().carriedMaterialId() != null;
        List<PageChrome.Chip> chips = matchView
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
        boolean canStart = matchView
                || FieldSetupFlow.canSubmit(stage, problem) || stage == FieldSetupFlow.Stage.READY;

        String footer;
        if (!matchView && drawStage != FieldDrawFlow.Stage.NONE) {
            chips = List.of(new PageChrome.Chip("STAGE", stageWord()),
                    new PageChrome.Chip("WALLS", Integer.toString(editor.walls().size())),
                    new PageChrome.Chip("RING", ringWord()));
        }
        if (matchView && view != null) {
            String exits = view.exitsOpen() ? "EXITS OPEN" : "EXITS CLOSED";
            String guard = view.thief() != null
                    && view.thief().protectionRemainingTicks() > 0
                    ? "  PROTECTED " + Math.round(view.thief().protectionRemainingTicks()
                        / (double) Math.max(1, rules.tickRate())) + "S" : "";
            footer = hint.isEmpty() ? exits + guard : hint + "   " + exits + guard;
            return new PageChrome.Spec("LIGHT \u00B7 CHASE", "FIELD MATCH", chips,
                    "BACK TO EDIT", true, "F6 POLICE", "F5 EDIT", footer);
        }
        if (problem != null) {
            footer = problem;
        } else if (!matchView) {
            footer = FieldSetupFlow.status(stage);
        } else {
            footer = hint;
        }
        if (activePose().isManualFallback()) {
            footer = footer.isEmpty() ? "POSE: MANUAL" : footer + "   POSE: MANUAL";
        }

        return new PageChrome.Spec(
                "LIGHT \u00B7 CHASE",
                matchView ? "FIELD MATCH" : "FIELD MAP",
                chips,
                matchView ? "BACK TO EDIT" : "WALK IT",
                canStart,
                matchView ? "F6 POLICE" : "F2 CLOSE",
                matchView ? "F5 EDIT" : "F8 REMOVE",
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
        // Once the room carries a floor, that floor is the truth; the draft is only for drawing it.
        List<PointMm> ring = remoteRing != null && remoteRing.size() >= 3
                ? remoteRing : editor.boundary();
        float bandH = BAND_BOTTOM - BAND_TOP;
        List<PointMm> frame = ring.size() >= 2 ? ring : java.util.List.of(
                new PointMm(0, 0), new PointMm(12000, 10000));
        FieldCoordinates.Fit fit = FieldCoordinates.fit(frame, w, bandH, 48f);
        lastFit = fit;
        float lift = worldH - BAND_BOTTOM;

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
        if (!matchView && sandbox) {
            shapes.setColor(UiTheme.ACCENT);
            dot(shapes, fit, penMm, 10f, lift);
        }
        drawWalkedTrail(shapes, fit, lift);
        drawPreview(shapes, fit, lift);
        if (matchView) {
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
    /** Screen one asks to start; screen two is the walk itself. */
    private void drawEditor(PageContext ctx, ShapeRenderer shapes, float w) {
        drawGrid(shapes, w);
        // the floor, the walk and the pen
        float bandH = BAND_BOTTOM - BAND_TOP;
        List<PointMm> ring = editor.boundary();
        List<PointMm> frame = ring.size() >= 2 ? ring : java.util.List.of(
                new PointMm(0, 0), new PointMm(12000, 10000));
        FieldCoordinates.Fit fit = FieldCoordinates.fit(frame, w, bandH, 48f);
        lastFit = fit;
        float lift = worldH - BAND_BOTTOM;
        drawWalkedTrail(shapes, fit, lift);
        if (penSource.position() != null) {
            shapes.setColor(UiTheme.ACCENT);
            shapes.circle(canvas.screenX(penSource.position().xMm()),
                    worldH - canvas.screenY(penSource.position().yMm()), 10f, 20);
        }

        drawSlots(shapes, w);
        if (SHOW_STICK) {
            shapes.setColor(0.20f, 0.20f, 0.23f, 1f);
            shapes.circle(stickCx(), stickCy(), STICK_BASE, 56);
            shapes.setColor(UiTheme.TEXT);
            shapes.circle(stickCx() + stickX, stickCy() + stickY, STICK_KNOB, 48);
        }

    }

    /** The three action slots, drawn as empty ovals until their bars and words are wired. */
    private void drawSlots(ShapeRenderer shapes, float w) {
        drawOvalButton(shapes, slotX(w, 0), slotBottom(), slotW(w), SLOT_H,
                boundaryHold.progress01());
        drawOvalButton(shapes, slotX(w, 1), slotBottom(), slotW(w), SLOT_H,
                wallHold.progress01());
        drawOvalButton(shapes, slotX(w, 2), slotBottom(), slotW(w), SLOT_H,
                confirmHold.progress01());
    }

    /** A filled stadium: a rectangle with a half circle on each end. */
    private static void drawCapsule(ShapeRenderer shapes, float x, float bottom, float w, float h,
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

    /**
     * The thief's interaction button, stretched into an oval: a white ring of one thickness, and a
     * fill that walks in from the left as the hold progresses.
     *
     * <p>The ring is stroked as short segments rather than made of two filled capsules, because two
     * capsules leave a stroke that thins out to nothing at the round ends.
     */
    private static void drawOvalButton(ShapeRenderer shapes, float x, float bottom, float w, float h,
                                       float progress) {
        float r = Math.min(h / 2f, w / 2f);
        float flat = Math.max(0f, w - 2f * r);
        float inset = 4f;


        if (progress > 0.001f) {
            // Water poured in from the left: fill the whole inside, then cover the dry part. Same
            // idea as the thief's button, which fills from the bottom, only rotated a quarter turn.
            drawCapsule(shapes, x + inset, bottom + inset, w - 2f * inset, h - 2f * inset,
                    UiTheme.ACCENT);
            float filled = (w - 2f * inset) * Math.min(1f, progress);
            shapes.setColor(UiTheme.BG);
            shapes.rect(x + inset + filled, bottom + inset, (w - 2f * inset) - filled,
                    h - 2f * inset);
        }

        // the stroke: two straight edges and two half circles, all at the same weight
        float stroke = 3f;
        shapes.setColor(UiTheme.TEXT);
        shapes.rect(x + r, bottom + h - stroke, flat, stroke);
        shapes.rect(x + r, bottom, flat, stroke);
        strokeArc(shapes, x + r, bottom + r, r - stroke / 2f, 90f, 270f, stroke);
        strokeArc(shapes, x + r + flat, bottom + r, r - stroke / 2f, -90f, 90f, stroke);
    }

    /** A half circle drawn as short segments, so its thickness matches a straight edge. */
    private static void strokeArc(ShapeRenderer shapes, float cx, float cy, float radius,
                                  float fromDeg, float toDeg, float thickness) {
        int steps = 20;
        float prevX = cx + radius * (float) Math.cos(Math.toRadians(fromDeg));
        float prevY = cy + radius * (float) Math.sin(Math.toRadians(fromDeg));
        for (int i = 1; i <= steps; i++) {
            double a = Math.toRadians(fromDeg + (toDeg - fromDeg) * i / steps);
            float nx = cx + radius * (float) Math.cos(a);
            float ny = cy + radius * (float) Math.sin(a);
            shapes.rectLine(prevX, prevY, nx, ny, thickness);
            prevX = nx;
            prevY = ny;
        }
    }

    /** All the words and buttons of the two editor screens. */
    /** The three slot words, each faded by its own slot. */
    private void drawSlotWords(PageContext ctx, float w) {
        Batch batch = ctx.batch;
        UiFonts fonts = ctx.fonts;
        com.lightchase.client.field.FieldSlot[] slots = {boundarySlot, wallSlot, confirmSlot};
        // the same face and tracking as the classic primary buttons
        float cap = UiDraw.capHeight(fonts.cta);
        float top = worldH - (slotBottom() + (SLOT_H - cap) / 2f);
        for (int i = 0; i < 3; i++) {
            float alpha = slots[i].alpha();
            if (alpha <= 0.01f) {
                continue;
            }
            boolean live = i < 2 || confirmSlot.enabled;
            String text = slots[i].label();
            float tw = UiDraw.width(fonts.cta, text, 1.5f);
            UiDraw.text(batch, fonts.cta, text, slotX(w, i) + (slotW(w) - tw) / 2f, top,
                    new Color(1f, 1f, 1f, live ? alpha : alpha * 0.35f), 1.5f);
        }
    }

    private void drawEditorText(PageContext ctx, float w) {
        // shapes for the ovals happened in the shapes pass; this only adds words
        Batch batch = ctx.batch;
        UiFonts fonts = ctx.fonts;
        float midX = w * 0.5f;
        UiDraw.text(batch, fonts.display, "DRAWING THE MAP", UiTheme.MARGIN, 64f,
                UiTheme.TEXT, 1.5f);
        if (deleteShown) {
            String label = "DELETE THE WALL";
            float tw = UiDraw.width(fonts.mono, label, 1f);
            float top = worldH - (deleteBottom + (DELETE_H - UiDraw.capHeight(fonts.mono)) / 2f);
            UiDraw.text(batch, fonts.mono, label,
                    deleteLeft + (DELETE_W - tw) / 2f, top, Color.WHITE, 1f);
        }
        drawSlotWords(ctx, w);

    }

    /** Every wall on the canvas; the selected one is drawn in the accent colour. */
    private void drawWalls(ShapeRenderer shapes) {
        java.util.List<com.lightchase.contracts.field.Wall> walls = editor.walls();
        for (com.lightchase.contracts.field.Wall wall : walls) {
            boolean selected = wall.id() != null && wall.id().equals(editor.selectedWallId());
            shapes.setColor(selected ? UiTheme.ACCENT : UiTheme.TEXT);
            shapes.rectLine(canvas.screenX(wall.a().xMm()), worldH - canvas.screenY(wall.a().yMm()),
                    canvas.screenX(wall.b().xMm()), worldH - canvas.screenY(wall.b().yMm()),
                    selected ? 7f : 5f);
        }
    }

    /** The boundary as it sits on the canvas, once it has been committed. */
    private void drawBoundaryRing(ShapeRenderer shapes) {
        List<PointMm> ring = editor.boundary();
        if (ring.size() < 3) {
            return;
        }
        shapes.setColor(UiTheme.TEXT);
        for (int i = 0; i < ring.size(); i++) {
            PointMm a = ring.get(i);
            PointMm b = ring.get((i + 1) % ring.size());
            shapes.rectLine(canvas.screenX(a.xMm()), worldH - canvas.screenY(a.yMm()),
                    canvas.screenX(b.xMm()), worldH - canvas.screenY(b.yMm()), 4f);
        }
    }

    /** One metre squares under everything, so distance is readable while walking. */
    private void drawGrid(ShapeRenderer shapes, float w) {
        double stepMm = 1000.0;
        if (canvas.scale() * stepMm < 6.0) {
            return;                        // zoomed out so far that the lines would merge
        }
        double leftMm = canvas.xOf(0f);
        double rightMm = canvas.xOf(w);
        double topMm = canvas.yOf(0f);
        double bottomMm = canvas.yOf(worldH);

        shapes.setColor(0.15f, 0.15f, 0.17f, 1f);
        for (double mm = Math.floor(leftMm / stepMm) * stepMm; mm <= rightMm; mm += stepMm) {
            float x = canvas.screenX(mm);
            shapes.rect(x, 0f, 1f, worldH);
        }
        for (double mm = Math.floor(bottomMm / stepMm) * stepMm; mm <= topMm; mm += stepMm) {
            float y = worldH - canvas.screenY(mm);
            shapes.rect(0f, y, w, 1f);
        }
    }

    /** The line being walked right now: the player must see what they are drawing. */
    private void drawWalkedTrail(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift) {
        java.util.List<PointMm> walked = trail.trail();
        if (walked.size() < 2) {
            return;
        }
        shapes.setColor(UiTheme.TEXT);
        for (int i = 0; i + 1 < walked.size(); i++) {
            PointMm a = walked.get(i);
            PointMm b = walked.get(i + 1);
            shapes.rectLine(canvas.screenX(a.xMm()), worldH - canvas.screenY(a.yMm()),
                    canvas.screenX(b.xMm()), worldH - canvas.screenY(b.yMm()), 4f);
        }
        // where the walk began, so closing the ring is something the player can aim at
        shapes.setColor(UiTheme.ACCENT);
        shapes.circle(canvas.screenX(walked.get(0).xMm()),
                worldH - canvas.screenY(walked.get(0).yMm()), 9f, 24);
        // the pen itself is drawn on the canvas; no dots at the ends
    }

    private void drawPreview(ShapeRenderer shapes, FieldCoordinates.Fit fit, float lift) {
        if (previewTrail == null || previewTrail.size() < 2) {
            return;
        }
        shapes.setColor(1f, 1f, 1f, 0.28f);
        for (int i = 0; i + 1 < previewTrail.size(); i++) {
            PointMm a = previewTrail.get(i);
            PointMm b = previewTrail.get(i + 1);
            shapes.rectLine(canvas.screenX(a.xMm()), worldH - canvas.screenY(a.yMm()),
                    canvas.screenX(b.xMm()), worldH - canvas.screenY(b.yMm()), 3f);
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
        float cy = worldH * 0.28f;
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

    private void drawHoldLabel(Batch batch, UiFonts fonts, float w) {
        String label = FieldHold.label(interaction());
        if (label.isEmpty()) {
            return;
        }
        float cx = w - UiTheme.MARGIN - 64f;
        float top = worldH - (worldH * 0.28f - 76f);
        float width = UiDraw.width(fonts.cta, label, 1.5f);
        UiDraw.text(batch, fonts.cta, label, cx - width / 2f, top,
                FieldHold.pressable(interaction()) ? UiTheme.TEXT : UiTheme.MUTED, 1.5f);
    }

    private void drawMinimap(ShapeRenderer shapes, float w, List<PointMm> ring) {
        float size = Math.min(w * 0.16f, MINIMAP_MAX);
        float left = w - UiTheme.MARGIN - size;
        float bottom = worldH - UiTheme.RULE_TOP - 24f - size;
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

    /** What the server would say this player can do where they stand. */
    private FieldInteraction interaction() {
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
