package com.lightchase.client;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.viewport.ExtendViewport;
import com.badlogic.gdx.utils.viewport.FitViewport;

import com.lightchase.contracts.*;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.data.DataFiles;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * C's client shell: connect form, lobby, countdown, match and result.
 *
 * <p>The visible page is a pure function of the gateway state ({@link RoomSnapshot#phase()} plus the
 * connection status); the app keeps no second copy of the phase. Rendering consumes role-filtered
 * {@link PlayerView} data only — the authoritative match state is never available here, and a null
 * opponent clears every trace of the previous frame.
 */
public final class LightChaseApp extends ApplicationAdapter {

    private enum Page { CONNECT, LOBBY, COUNTDOWN, MATCH, RESULT, FIELD }
    private enum Mode { OFFLINE, LAN }

    private static final long INTERP_WINDOW_MS = 100;

    /** Quit button on the match screen. Kept clear of the stick and the action buttons. */
    // Lobby geometry, shared by the shape pass, the text pass and the hit boxes.
    private static final float ROLE_CX = Layout.ROLE_CX;
    private static final float ROLE1_TOP = Layout.ROLE1_TOP;
    private static final float ROLE2_TOP = Layout.ROLE2_TOP;
    private static final float RULE1_TOP = Layout.RULE1_TOP;
    private static final float RULE2_TOP = Layout.RULE2_TOP;
    /** One gap used everywhere: above the boxes, between them, and below them. */
    private static final float GRID_GAP = Layout.GRID_GAP;
    private static final float RULE_H = Layout.RULE_H;
    private static final float CTA_TOP = Layout.CTA_TOP;
    private static final float CTA_W = Layout.CTA_W;
    private static final float CTA_H = Layout.CTA_H;
    private static final float ICON_DX = Layout.ICON_DX;
    private static final float BOX_H = Layout.BOX_H;

    /** The scene curtain: mist grey instead of pure white, and never fully opaque. */
    private static final Color COVER = new Color(0.039f, 0.039f, 0.039f, 1f);   // #0A0A0A, the page background
    // Black must be fully opaque: at 0.92 the outgoing page still shows through and the swap
    // reads as a flicker.

    /** The curtain sinks in this fast, holds, then takes COVER_OUT to clear. */
    private static final float COVER_IN = 0.26f;
    private static final float COVER_OUT = 1.14f;

    /** A press washes the slab white in this long, then falls back navy in the same time. */

    // Layout shared by the non-lobby pages.
    private static final float PAGE_KICKER = Layout.PAGE_KICKER;
    private static final float CONNECT_RULE1 = Layout.CONNECT_RULE1;
    private static final float CONNECT_RULE2 = Layout.CONNECT_RULE2;
    private static final float CONNECT_CHIP_TOP = Layout.CONNECT_CHIP_TOP;
    /** Centred in the band between the chip row and the second rule. */
    private static final float CONNECT_ACTION_TOP = Layout.CONNECT_ACTION_TOP;

    private static final float MATCH_RULE = Layout.MATCH_RULE;
    private static final float RESULT_ACTION_TOP = Layout.RESULT_ACTION_TOP;
    private static final float BOX_RADIUS = Layout.BOX_RADIUS;

    private static final Color LOBBY_UNDER = new Color(0.30f, 0.30f, 0.30f, 1f);
    private static final Color LOBBY_INK = new Color(0.05f, 0.05f, 0.05f, 1f);
    private static final Color CAP_BLUE = new Color(0.56f, 0.78f, 0.92f, 1f);
    private static final Color CAP_DARK = new Color(0.22f, 0.40f, 0.52f, 1f);
    private static final Color BEAM_BLUE = new Color(0.72f, 0.88f, 1f, 1f);
    private static final Color GEM_BLUE = new Color(0.55f, 0.88f, 1f, 1f);
    /** The primary action: deep navy, same family as the POLICE chip colour. */
    private static final Color READY_BLUE = new Color(0.13f, 0.25f, 0.40f, 1f);

    /** Role names on the white chips: readable on white without glaring. */
    private static final Color ROLE_POLICE = new Color(0.20f, 0.42f, 0.62f, 1f);
    private static final Color ROLE_THIEF = new Color(0.68f, 0.23f, 0.23f, 1f);

    private static final float QUIT_W = Layout.QUIT_W;
    private static final float QUIT_H = Layout.QUIT_H;
    private static final float QUIT_TOP = Layout.QUIT_TOP;

    /** QUIT sits in the top-right corner, flush with the right margin. */
    private float quitX(float w) {
        return w - UiTheme.MARGIN - QUIT_W;
    }

    private float quitY() {
        return UiTheme.H - QUIT_TOP - QUIT_H;
    }

    private GameGateway gateway;
    private final GameGateway offlineGateway;
    private final java.util.function.Supplier<GameGateway> lanGatewayFactory;
    private final LanPermission permission;
    private Mode mode = Mode.OFFLINE;
    /** Which game the room is for: the classic phone game, or the field one. */
    private boolean fieldMode;
    /** 0..1 cross-fade of the GAME chip label when the mode is switched. */
    private float gameFade = 1f;
    private String gamePrev = "V1 CLASSIC";
    private final com.lightchase.client.field.FieldPoseSource poseSource;
    private long lastFieldPoseSentAtMs;
    /** The map revision the pose has already been calibrated onto; -1 means "not calibrated". */
    private long lastCalibratedFieldRevision = -1;
    private Role calibratedFieldRole;
    /** The map revision whose start already started the pose source. */
    private long poseStartedFieldRevision = -1;
    private final ConcurrentLinkedQueue<Runnable> callbacks = new ConcurrentLinkedQueue<>();
    private final OrthographicCamera worldCamera = new OrthographicCamera();
    private final OrthographicCamera uiCamera = new OrthographicCamera();
    private final FitViewport world = new FitViewport(128f / 9f, 8f, worldCamera);
    // Extend keeps the UI at 720 units tall but widens it to the device aspect, so a
    // 20:9 phone fills its screen instead of leaving black bars left and right.
    private final ExtendViewport ui = new ExtendViewport(TouchController.UI_WIDTH, TouchController.UI_HEIGHT, uiCamera);
    private final TouchController touch = new TouchController();

    private ShapeRenderer shapes;
    private SpriteBatch batch;
    private UiFonts fonts;
    private final UiRound uiRound = new UiRound();
    /** Shared text primitives; also what the extracted pages draw with. */
    private Widgets widgets;
    private PageContext pageContext;
    private BitmapFont font;
    /** Which control was touched last, and when, so the press is visible for a moment. */
    private String pressTarget = null;
    private long pressAtMs = 0L;

    // ---- lobby animation ----------------------------------------------------------------
    /** Idle clock for the wandering flashlight and the gem. */
    private float hoverPolice, hoverThief, hoverReady, hoverLeave;
    /** 0 = flashlight off, 1 = fully on. Turns off, aims, then comes back up. */
    /** Idle sweep intensity, faded separately so leaving the role does not snap the light on. */
    private float idleOn;
    /** 0 = wandering, 1 = aimed at the text: driven by the switch sequence, not by the click. */
    /** Seconds since POLICE was chosen; negative when it is not the current role. */
    private float toPoliceT = -1f;
    /** Seconds since POLICE was left; negative when it is the current role. */
    private float fromPoliceT = -1f;
    /** How far the idle beam has grown out of the lens, 0..1. */
    private float idleReach;
    /** LEAVE ROOM's rule animation: rises, holds, then falls back. */
    /** Which connection field was just tapped, and when: the chip flashes so the tap lands. */
    private int editedChip = -1;
    /** Which secondary action is mid-pulse, and how far along. */
    /** Set when the lobby must show "nothing chosen" until the player taps a role. */
    /** 0..1: how far the READY button has faded in (it only exists once a role is picked). */
    /** One press slot per button: see PressWash for the numbering. */
    private final PressWash wash = new PressWash(10);
    /** The READY button borrows the same timing as the press wash. */
    private static final float WASH_UP = PressWash.UP;
    private static final float WASH_DOWN = PressWash.DOWN;
    /** The label the READY button was showing when it was pressed; it keeps it until the
     *  wash reaches its peak, so the text never changes mid-animation. */
    /** The label that replaces it once the slab is white - hidden by the wash. */
    private long editedAtMs;
    /** READY plays its press animation first and only then sends the request. */

    /** Screen transitions: sink to opaque, swap the page, lift again. */
    private final Curtain curtain = new Curtain();
    /** Per-chip cross-fade: previous value, current value, and the blend between them. */
    private final float[] chipFade = {1f, 1f, 1f, 1f};
    /** Pointer in UI space, refreshed by mouseMoved / touchDown. */
    private float pointerX = -1f, pointerY = -1f;
    private boolean pointerSeen;
    private DataFiles data;

    private SessionInfo session;
    private RoomSnapshot room;
    private PlayerView view;
    private MatchResult result;
    private String connectionState = ConnectionStates.DISCONNECTED;
    private String connectionDetail = "";
    private String notice = "";

    // What is actually on screen for the two message lines. A change fades the old text out
    // first and only then fades the new one in, so a message never pops.
    private String noteShown = "";

    /** A rejected role pick, shown beside the role it belongs to instead of the footer. */
    /** SCENARIO only exists in OFFLINE mode; it fades with the mode instead of popping. */
    private float scenarioFade = 1f;
    private long actionDownMs;
    /** Alpha of the green fill: it fades out as a whole instead of rewinding. */
    private float fillAlpha = 1f;
    /** 0..1 icon strength: the glyph fades with the button, never pops in. */
    /** 0..1 weight of the carrying offset on the gem's height: eased, never switched. */
    /** Seconds into the success tick, or negative when it is not playing. */

    /** The countdown kicker fades in with the page instead of appearing at full strength. */
    private float countdownReveal;
    private Role rolePickPending;
    private String errorText = "";

    private String host = "10.0.2.2";
    private String port = "8080";
    private String roomId = "";
    private FakeGateway.Scenario scenario = FakeGateway.Scenario.NORMAL;
    /** Field whose editor opens once its press animation has finished. */
    private int pendingEditor = -1;
    private boolean editorOpen;
    @FunctionalInterface
    interface TextDialog {
        void show(Input.TextInputListener listener, String title, String initial, String hint,
                  Input.OnscreenKeyboardType keyboard);
    }
    TextDialog textDialog = (listener, title, initial, hint, keyboard) ->
            Gdx.input.getTextInput(listener, title, initial, hint, keyboard);

    /** What is actually on screen. It lags behind {@link #page()} until the cover is white,
     *  so a scene can never appear before the transition that hides it. */
    private Page shownPage;
    private final ViewFeed feed = new ViewFeed(INTERP_WINDOW_MS);
    /** Debug-only field map page; F1 toggles it and the classic flow is untouched. */
    private final FieldDemoPage fieldDemo = new FieldDemoPage();
    private static long nowMs() { return System.nanoTime() / 1_000_000L; }
    private final java.util.Set<String> pendingControls = new java.util.HashSet<>();
    private WorldRenderer worldRenderer;
    private final MatchQuit quit = new MatchQuit();
    /** Everything about the in-match action button lives in its own class. */
    private final ActionButton actionButton = new ActionButton();
    /** The two lobby characters. */
    private final LobbyArt lobbyArt = new LobbyArt();
    private final ConnectView.Frame connectFrame = new ConnectView.Frame();
    private final ResultView.Frame resultFrame = new ResultView.Frame();
    private final LobbyView lobbyView = new LobbyView();
    /** Everything the lobby remembers lives here. */
    private final LobbyState lobby = new LobbyState();
    private final LobbyView.Frame lobbyFrame = new LobbyView.Frame();

    /** Fills the lobby page's frame from the app's state. */
    private LobbyView.Frame lobbyFrame(float w) {
        LobbyView.Frame f = lobbyFrame;
        f.roomId = room == null ? "" : room.roomId();
        f.mapId = room == null ? "" : room.classicMapId();
        RoomMember other = opponentPlayer();
        f.youLabel = lobby.selectedRole == null ? "-" : lobby.selectedRole.name();
        f.opponentLabel = lobby.selectedRole == null || other == null || other.role() == null
                ? "-" : other.role().name();
        f.selectPolice = lobby.selectPolice;
        f.selectThief = lobby.selectThief;
        f.beamOn = lobby.beamOn;
        f.roleNoticeT = lobby.roleNoticeT;
        f.roleNoticeRole = lobby.roleNoticeRole;
        f.roleNoticeText = lobby.roleNoticeText;
        f.busy = pending("SET_READY") || pending("START_MATCH");
        f.reveal = UiAnim.smooth(lobby.readyReveal);
        f.pressLit = UiAnim.smooth(lobby.readyPress);
        f.cta = currentCta();
        f.ctaMuted = "WAITING...".equals(f.cta) || "STARTING...".equals(f.cta)
                || (isHost() && !hostCanStart());
        f.leaveHot = lobby.leaveHot;
        f.lobbyStatus = lobbyStatusFade;
        f.modeLabel = "MODE  " + mode.name();
        f.bottomShift = bottomShift();
        f.margin = UiTheme.MARGIN;
        f.worldWidth = w;
        f.kickerTop = PAGE_KICKER;
        f.roleCx = ROLE_CX;
        f.role1Top = ROLE1_TOP;
        f.role2Top = ROLE2_TOP;
        f.iconDx = ICON_DX;
        f.iconR = LobbyArt.ICON_R;
        f.ctaTop = CTA_TOP;
        f.ctaW = CTA_W;
        f.ctaH = CTA_H;
        f.boxH = BOX_H;
        f.gridGap = GRID_GAP;
        f.leaveCentreX = leaveCentre(w);
        f.footerTop = 652f;
        return f;
    }

    /** The one word the primary action shows, decided once so the view cannot disagree. */
    private String currentCta() {
        if (isHost()) {
            if (lobby.readyQueued) return lobby.readyLabelAtPress;
            if (lobby.readyReturning) return lobby.readyLabelAfter;
            if (pending("START_MATCH")) return "STARTING...";
            return "START";
        }
        if (lobby.readyQueued) return lobby.readyLabelAtPress;
        if (lobby.readyReturning) return lobby.readyLabelAfter;
        if (pending("SET_READY")) return "WAITING...";
        return isSelfReady() ? "CANCEL" : "READY";
    }

    /** Fills the connect page's frame from the app's own state; the view keeps nothing. */
    private ConnectView.Frame connectFrame() {
        float w = ui.getWorldWidth();
        ConnectView.Frame f = connectFrame;
        f.host = host;
        f.port = port;
        f.room = roomId.isEmpty() ? "-" : roomId;
        f.editedChip = editedChip;
        f.editedAtMs = editedAtMs;
        f.scenarioFade = scenarioFade;
        f.scenarioLabel = scenarioLabel();
        f.modeLabel = modeLabel();
        f.offline = mode == Mode.OFFLINE;
        f.permission = permission;
        f.status = statusFade;
        f.detail = detailFade;
        f.permissionLine = permFade;
        f.wash = this::washOf;
        f.margin = UiTheme.MARGIN;
        f.chipTop = CONNECT_CHIP_TOP;
        f.chipW = connectColumn(w);
        f.game = fieldMode ? "V3 FIELD" : "V1 CLASSIC";
        f.gamePrev = gamePrev;
        f.gameFade = gameFade;
        f.chipH = BOX_H;
        f.gap = GRID_GAP;
        f.actionTop = CONNECT_ACTION_TOP;
        f.ctaW = CTA_W;
        f.ctaH = CTA_H;
        f.joinX = f.margin;
        f.createX = f.margin + f.ctaW + f.gap;
        f.scenarioW = SCENARIO_W;
        f.scenarioX = scenarioX(w);
        f.modeW = MODE_W;
        f.modeX = modeX(w);
        f.rule2Top = CONNECT_RULE2;
        f.bottomShift = bottomShift();
        f.kickerTop = PAGE_KICKER;
        return f;
    }

    /** Fills the result page's frame the same way. */
    private ResultView.Frame resultFrame() {
        ResultView.Frame f = resultFrame;
        // A field match ends with the same kind of result as a classic one, so the page that
        // already exists renders it; only where the result came from changes.
        f.result = result;
        f.selfRole = lobby.selectedRole;
        f.data = data;
        f.ticksPerSecond = (float) ticksPerSecond();
        f.bottomShift = bottomShift();
        f.waitingForOpponent = returnedToLobby();
        f.canLeave = page() == Page.RESULT && f.result != null
                && !f.waitingForOpponent && !pending("RETURN_LOBBY");
        f.leaveWash = washOf(1);
        f.margin = UiTheme.MARGIN;
        f.boxH = BOX_H;
        f.gap = GRID_GAP;
        f.actionTop = RESULT_ACTION_TOP;
        f.actionH = CTA_H;
        f.actionW = 300f;
        f.kickerTop = PAGE_KICKER;
        return f;
    }

    public LightChaseApp(GameGateway offlineGateway) {
        this(offlineGateway, null, null, null);
    }

    public LightChaseApp(GameGateway offlineGateway,
                         java.util.function.Supplier<GameGateway> lanGatewayFactory,
                         LanPermission permission) {
        this(offlineGateway, lanGatewayFactory, permission, null);
    }

    public LightChaseApp(GameGateway offlineGateway,
                         java.util.function.Supplier<GameGateway> lanGatewayFactory,
                         LanPermission permission,
                         com.lightchase.client.field.FieldPoseSource poseSource) {
        this.offlineGateway = offlineGateway;
        this.gateway = offlineGateway;
        this.lanGatewayFactory = lanGatewayFactory;
        if (lanGatewayFactory != null) {
            mode = Mode.LAN;
            scenarioFade = 0f;
        }
        this.permission = permission;
        this.poseSource = poseSource;
    }

    /** Callbacks from a previous connection cannot change the new session. */
    private GameGatewayListener newListener(GameGateway boundGateway) {
        return new GameGatewayListener() {
            @Override public void onSession(com.lightchase.contracts.SessionInfo s) {
                callbacks.add(() -> {
                    if (gateway != boundGateway) return;
                    LightChaseApp.this.session = s;   // identity is the same concept in both modes
                    if (s == null) resetSession();
                });
            }

            @Override public void onControl(com.lightchase.contracts.ControlStatus status) {
                if (status == null) return;
                callbacks.add(() -> {
                    if (gateway != boundGateway) return;
                    onControlStatus(status);
                });
            }

            @Override public void onConnection(com.lightchase.contracts.ConnectionStatus status) {
                if (status == null || status.state == null) return;
                callbacks.add(() -> {
                    if (gateway != boundGateway) return;
                    if (ConnectionStates.isTerminal(status.state)) resetSession();
                    if ("FAILED".equals(status.state)) {
                        String reason = status.reason == null ? "CONNECTION FAILED" : status.reason;
                        errorText = reason;
                        notice = "";
                        closeQuietly(boundGateway);
                        resetSession();
                        connectionState = ConnectionStates.DISCONNECTED;
                        connectionDetail = reason;
                        return;
                    }
                    connectionState = status.state;
                    connectionDetail = status.reason == null ? "" : status.reason;
                    if (!ConnectionStates.isSessionAlive(status.state)) {
                        dropFrame();
                        touch.clear();
                    }
                });
            }

            @Override public void onRoom(com.lightchase.contracts.RoomSnapshot room) {
                callbacks.add(() -> {
                    if (gateway != boundGateway) return;
                    RoomPhase previousPhase = LightChaseApp.this.room == null
                            ? null : LightChaseApp.this.room.phase();
                    fieldMode = room.mode() == GameMode.FIELD;
                    if (!fieldMode && LightChaseApp.this.room != null
                            && LightChaseApp.this.room.mode() == GameMode.FIELD) resetFieldSetup();
                    LightChaseApp.this.room = room;
                    if (mode == Mode.LAN && room.roomId() != null && !room.roomId().isEmpty()) roomId = room.roomId();
                    if (fieldMode && session != null) fieldDemo.updateNetworkSetup(room, session.playerId);
                    if (room.phase() == RoomPhase.LOBBY
                            && (previousPhase == RoomPhase.FINISHED || previousPhase == RoomPhase.RUNNING)) {
                        lobby.suppressRoomRole = false;
                        lobby.readyQueued = false;
                        lobby.readyReturning = false;
                        lobby.readyPress = 0f;
                    }
                    if (room.phase() == RoomPhase.COUNTDOWN
                            && previousPhase != RoomPhase.COUNTDOWN) {
                        resetActionButton();
                        quit.reset();
                        java.util.Arrays.fill(countDot, 0f);
                    }
                    if (room.phase() == RoomPhase.LOBBY || room.phase() == RoomPhase.COUNTDOWN) {
                        if (shownPage != Page.RESULT) result = null;
                        dropFrame();
                        touch.clear();
                    }
                    RoomMember self = selfPlayer();
                    if (!lobby.suppressRoomRole) lobby.selectedRole = self == null ? null : self.role();
                });
            }

            @Override public void onFieldDrawPreview(com.lightchase.contracts.field.FieldDrawPreview preview) {
                callbacks.add(() -> {
                    if (gateway == boundGateway && fieldMode) fieldDemo.acceptPreview(preview);
                });
            }

            @Override public void onClassicView(PlayerView frame) {
                callbacks.add(() -> {
                    if (gateway == boundGateway && feed.accept(frame, nowMs())) view = frame;
                });
            }

            @Override public void onFieldView(com.lightchase.contracts.field.FieldSnapshot snapshot) {
                callbacks.add(() -> {
                    if (gateway != boundGateway) return;
                    fieldDemo.acceptSnapshot(snapshot);
                });
            }

            @Override public void onResult(com.lightchase.contracts.MatchResult result) {
                callbacks.add(() -> {
                    if (gateway != boundGateway) return;
                    quit.onResult(result);
                    LightChaseApp.this.result = result;
                    dropFrame();
                    touch.clear();
                });
            }

            @Override public void onError(com.lightchase.contracts.GatewayError error) {
                if (error == null) return;
                callbacks.add(() -> {
                    if (gateway != boundGateway) return;
                    handleGatewayError(error);
                });
            }
        };
    }

    // ---------------------------------------------------------------- lifecycle

    @Override public void create() {
        // Assets come from the Android asset folder (game-data/resources). Which map is loaded is
        // decided in one place, ClientAssets.MAP, so a switch to the formal map is all-or-nothing.
        data = DataFiles.read(Gdx.files.internal(ClientAssets.MAP).readBytes(),
                Gdx.files.internal(ClientAssets.RULES).readBytes());
        if (offlineGateway instanceof FakeGateway) {
            FakeGateway fixture = (FakeGateway) offlineGateway;
            fixture.configure(data);
            // The demo opponent waits a beat, so the lobby's READY -> CANCEL state is visible.
            fixture.useOpponentReadyDelay(2.0f);
        }

        // Without blending every translucent shape renders opaque, which turned the flashlight
        // beam into a solid cream wedge instead of light.
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes = new ShapeRenderer();
        batch = new SpriteBatch();
        // Blackout layout needs a real size hierarchy; the stock 15 px bitmap font cannot give it.
        fonts = UiFonts.load();
        widgets = new Widgets(batch, fonts, uiRound);
        font = fonts.mono;
        uiRound.create();
        touch.setWorldWidth(ui.getWorldWidth());
        worldRenderer = new WorldRenderer(shapes, worldCamera, uiCamera, world, ui, data);
        if (poseSource != null) {
            fieldDemo.usePoseSource(poseSource);
        }

        Gdx.input.setInputProcessor(new InputAdapter() {

            @Override public boolean touchDown(int sx, int sy, int pointer, int button) {
                Vector2 p = unproject(sx, sy);
                if (fieldSetupInputVisible()) {
                    fieldDemo.canvasTouchDown(p.x, p.y, pointer);
                    tap(p, pointer);
                    return true;
                }
                if (p.x < 0 || p.x > ui.getWorldWidth() || p.y < 0 || p.y > TouchController.UI_HEIGHT) return false;
                if (page() != Page.MATCH) return tap(p, pointer);
                actionDownMs = System.nanoTime() / 1_000_000L;
                // A page-level button on the match screen (QUIT) must win over the touch controls,
                // but every other touch still belongs to the stick/hold/drop.
                if (tap(p, pointer)) return true;
                return touch.down(pointer, p.x, p.y, lobby.selectedRole == Role.THIEF, carrying());
            }
            @Override public boolean touchDragged(int sx, int sy, int pointer) {
                if (fieldSetupInputVisible()) {
                    Vector2 p = unproject(sx, sy);
                    fieldDemo.canvasTouchDragged(p.x, p.y, pointer);
                    return true;
                }
                if (page() != Page.MATCH) return false;
                Vector2 p = unproject(sx, sy);
                return touch.drag(pointer, p.x, p.y);
            }
            @Override public boolean touchUp(int sx, int sy, int pointer, int button) {
                if (fieldSetupInputVisible()) {
                    Vector2 p = unproject(sx, sy);
                    fieldDemo.canvasTouchUp(p.x, p.y, pointer);
                    return true;
                }
                boolean wasAction = touch.holdPointer() == pointer;
                long heldMs = System.nanoTime() / 1_000_000L - actionDownMs;
                touch.up(pointer);
                // A quick tap while carrying puts the material down where the thief stands.
                boolean atTarget = view != null && view.thief != null && view.interaction != null
                        && view.interaction.candidate != null;
                if (wasAction && carrying() && heldMs < 300L && !atTarget) touch.fireDrop();
                return true;
            }
            @Override public boolean touchCancelled(int sx, int sy, int pointer, int button) {
                fieldDemo.cancelCanvasInput();
                touch.cancel(pointer);
                return true;
            }
            @Override public boolean keyDown(int key) {
                if (editorOpen) return true;
                if (key == Input.Keys.ESCAPE) { touch.clear(); returnToLobby(); return true; }
                return false;
            }
        });
    }

    @Override public void resize(int width, int height) {
        world.update(width, height);
        ui.update(width, height, true);
        touch.setWorldWidth(ui.getWorldWidth());
    }

    @Override public void pause() {
        touch.clear();
        gateway.background();
    }

    @Override public void resume() {
        if (data == null) return;
        boolean wasConnected = ConnectionStates.isSessionAlive(connectionState)
                || room != null;
        callbacks.clear();
        resetSession();
        // The previous session is already closed by pause(); without this reset the next connect()
        // would be rejected locally as ALREADY_CONNECTED and the app would sit on a dead page.
        connectionState = ConnectionStates.DISCONNECTED;
        connectionDetail = "";
        editorOpen = false;
        pendingEditor = -1;
        wash.reset();
        // Coming back from the background always starts on a fresh menu: no half-chosen role, no
        // half-played READY button, exactly the state of a first launch.
        lobby.selectedRole = null;
        lobby.suppressRoomRole = true;
        lobby.readyReveal = 0f;
        lobby.readyPress = 0f;
        lobby.readyQueued = false;
        lobby.readyReturning = false;
        shownPage = null;
        curtain.reset();
        // Keep LAN users on the Connect page when they switch apps (e.g. to copy the host IP).
        if (mode == Mode.OFFLINE || wasConnected) connect(roomId.trim().isEmpty());
    }

    @Override public void dispose() {
        touch.clear();
        gateway.close();
        if (shapes != null) shapes.dispose();
        if (batch != null) batch.dispose();
        uiRound.dispose();
        if (fonts != null) fonts.dispose();
        else if (font != null) font.dispose();
    }

    // ---------------------------------------------------------------- gateway

    private boolean isConnectionActive() {
        return ConnectionStates.isSessionAlive(connectionState)
                || ConnectionStates.CONNECTING.equals(connectionState)
                || ConnectionStates.HANDSHAKING.equals(connectionState)
                || ConnectionStates.JOINING.equals(connectionState)
                || room != null;
    }

    private static void closeQuietly(GameGateway target) {
        if (target == null) return;
        try {
            target.close();
        } catch (RuntimeException ignored) {
            // A failing close must not block a new connection or hide the original error.
        }
    }

    private void closeGatewayAndReset() {
        if (gateway != offlineGateway) {
            closeQuietly(gateway);
            gateway = offlineGateway;
        } else if (isConnectionActive()) {
            closeQuietly(gateway);
        }
        resetSession();
        connectionState = ConnectionStates.DISCONNECTED;
        connectionDetail = "";
        notice = "";
    }

    private void handleGatewayError(GatewayError e) {
        if (e == null) return;
        errorText = e.code + (e.message == null || e.message.isEmpty() ? "" : " - " + e.message);
        notice = "";
        if ("ALREADY_CONNECTED".equals(e.code)) {
            // Keep the active first connection intact when a duplicate attempt is reported.
            return;
        }
        // The transport may report failures through onError only without moving ConnectionStatus to
        // a terminal state, or return a recoverable join error while still in CONNECTING/HANDSHAKING/JOINING.
        // Force it down here so the UI's ALREADY_CONNECTED guard never locks out retries.
        boolean preSessionFailure = !ConnectionStates.isSessionAlive(connectionState);
        boolean transportFailed = !e.recoverable
                || "CONNECTION_LOST".equals(e.code)
                || "CONNECT_TIMEOUT".equals(e.code)
                || preSessionFailure;
        if (transportFailed) {
            closeQuietly(gateway);
            resetSession();
            connectionState = ConnectionStates.DISCONNECTED;
        }
    }

    private void connect(boolean create) {
        if (isConnectionActive()) {
            errorText = "ALREADY_CONNECTED - a session already exists";
            return;
        }
        int portNumber;
        try {
            portNumber = Integer.parseInt(port.trim());
            if (portNumber < 1 || portNumber > 65535) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            errorText = "INVALID_ADDRESS - port must be 1-65535";
            notice = "";
            return;
        }
        if (fieldMode) {
            // Never send a FIELD connection through the offline fixture.
            mode = Mode.LAN;
        }
        if (mode == Mode.LAN && !create && roomId.trim().isEmpty()) {
            errorText = "INVALID_ADDRESS - enter the room code first";
            notice = "";
            return;
        }
        if (mode == Mode.LAN && permission != null && !permission.granted()) {
            permission.request();
            errorText = "ACCESS_LOCAL_NETWORK " + permission.describe() + " - grant it, then connect again";
            return;
        }

        ConnectionOptions options = new ConnectionOptions(host.trim(), portNumber,
                create ? "" : mode == Mode.OFFLINE ? "DEMO" : roomId.trim(),
                "s0", data.mapHash, data.configHash,
                fieldMode ? GameMode.FIELD : GameMode.CLASSIC, create, !create);

        GameGateway next;
        if (mode == Mode.LAN) {
            if (lanGatewayFactory == null) {
                errorText = "LAN mode is not available in this build";
                return;
            }
            next = lanGatewayFactory.get();
            if (next == null) {
                // A factory that cannot build a gateway must not become a null transport.
                errorText = "LAN gateway unavailable";
                return;
            }
        } else {
            next = offlineGateway;
        }
        if (next != gateway) {
            // Two live transports would both push callbacks into the same queue; close the old one.
            closeQuietly(gateway);
            gateway = next;
        }
        if (gateway instanceof FakeGateway) {
            FakeGateway fixture = (FakeGateway) gateway;
            fixture.configure(data);
            fixture.useScenario(scenario);
        }

        errorText = "";
        notice = mode == Mode.OFFLINE ? "Starting offline demo ..." : create
                ? "Creating a room on " + host + ":" + portNumber + " ..."
                : "Joining " + roomId + " on " + host + ":" + portNumber + " ...";
        connectionState = ConnectionStates.CONNECTING;
        connectionDetail = "";
        resetSession();

        gateway.connect(options, newListener(gateway));
    }

    private void onControlStatus(ControlStatus s) {
        // §12.1: PENDING/WAITING disable the action, any terminal state re-enables it.
        if (s.state == ControlStatus.State.PENDING || s.state == ControlStatus.State.WAITING) {
            pendingControls.add(s.action);
        } else {
            pendingControls.remove(s.action);
        }
        // The gateway drives the handshake itself; reporting HELLO/JOIN_ROOM here would spam the
        // notice line with steps the player never took.
        if ("HELLO".equals(s.action) || "JOIN_ROOM".equals(s.action) || "HEARTBEAT".equals(s.action)) return;
        quit.onControl(s.action, s.state);
        if (("CONFIRM_FIELD_SETUP".equals(s.action) || "RESTART_FIELD_DRAW".equals(s.action))
                && (s.state == ControlStatus.State.FAILED || s.state == ControlStatus.State.TIMED_OUT)) {
            fieldDemo.confirmationFailed();
        }
        // A rejected role belongs next to that role, not in the footer with the ready counter.
        if ("SELECT_ROLE".equals(s.action) && s.state == ControlStatus.State.FAILED) {
            lobby.roleNoticeText = readableError(s.errorCode);
            lobby.roleNoticeRole = rolePickPending;
            lobby.roleNoticeT = 2.6f;
            pendingControls.remove(s.action);
            return;
        }
        // Only failures are worth a line. A successful SELECT_ROLE is already visible as the
        // highlighted role row - printing "SELECT_ROLE: SUCCEEDED" under it says nothing.
        switch (s.state) {
            case SUCCEEDED:
                errorText = "";
                notice = "";
                break;
            case FAILED:
                errorText = "";
                notice = readableError(s.errorCode);
                break;
            case TIMED_OUT:
                errorText = "";
                notice = "THE SERVER DID NOT ANSWER";
                break;
            default:
                break;
        }
    }

    private boolean pending(String action) { return pendingControls.contains(action); }

    /** Server error codes are shouting identifiers; the notice line speaks in sentences. */
    private static String readableError(String code) {
        if (code == null || code.isEmpty()) return "THAT DID NOT WORK";
        switch (code) {
            case "ROLE_TAKEN": return "THAT ROLE IS TAKEN";
            case "ROOM_FULL": return "THE ROOM IS FULL";
            case "NOT_CONNECTED": return "NOT CONNECTED";
            case "INVALID_PHASE": return "NOT AVAILABLE RIGHT NOW";
            case "INVALID_STATE": return "NOT AVAILABLE RIGHT NOW";
            default: return code.replace('_', ' ');
        }
    }

    /** Puts the action button back to its freshly-spawned state. */
    private void resetActionButton() {
        touch.clear();
        actionButton.reset();
        if (worldRenderer != null) worldRenderer.reset();
    }

    /** One context per frame; pages never hold state of their own. */
    private PageContext pageContext() {
        if (pageContext == null || pageContext.worldWidth != ui.getWorldWidth()) {
            pageContext = new PageContext(batch, fonts, uiRound, widgets, ui.getWorldWidth());
        }
        return pageContext;
    }

    private void resetSession() {
        session = null;
        room = null;
        resetFieldSetup();
        lobby.forgetRole();
        dropFrame();
        result = null;
        touch.clear();
        pendingControls.clear();
        quit.reset();
        resetActionButton();
    }

    /**
     * Drops the rendered frame. The interpolator must never outlive the view it belongs to, so the
     * two are always cleared together.
     */
    private void dropFrame() {
        view = null;
        feed.clear();
        marksFade.reset();
        deliveredFade.reset();
        exitsFade.reset();
    }

    // ---------------------------------------------------------------- input

    private Vector2 unproject(int screenX, int screenY) {
        return ui.unproject(new Vector2(screenX, screenY));
    }

    private boolean fieldSetupInputVisible() {
        return !curtain.busy() && !editorOpen && !lobby.leaveQueued && !pending("LEAVE_ROOM")
                && !fieldDemo.showMatchView()
                && (fieldDemo.active() || (shownPage == Page.FIELD && fieldMode
                && room != null && room.phase() == RoomPhase.LOBBY));
    }

    private void selectRole(Role role) {
        gateway.selectRole(role);
    }

    void setReady(boolean ready) {
        if (ready && fieldMode && room != null && room.fieldMap() != null && poseSource != null
                && !calibrateFieldPoseAtStart()) {
            return;
        }
        gateway.setReady(ready);
    }

    private void returnToLobby() {
        if (resultFrame().canLeave) gateway.returnToLobby();
    }

    private boolean returnedToLobby() {
        RoomMember self = selfPlayer();
        return self != null && self.returned();
    }

    private void resetFieldSetup() {
        lastCalibratedFieldRevision = -1;
        calibratedFieldRole = null;
        poseStartedFieldRevision = -1;
        lastFieldPoseSentAtMs = 0L;
        fieldDemo.resetSession();
        if (poseSource != null) {
            try {
                poseSource.stop();
            } catch (RuntimeException ignored) {
                // A failing sensor teardown must not keep the screen on the dead session.
            }
        }
    }

    /**
     * Keep tracking in the lobby so the player can calibrate at their start. Once calibrated,
     * send poses throughout the lobby, countdown and match.
     */
    private void submitFieldPoseIfDue() {
        if (!fieldMode || gateway == null || room == null || poseSource == null
                || room.mode() != com.lightchase.contracts.field.GameMode.FIELD
                || room.fieldMap() == null
                || room.phase() == com.lightchase.contracts.RoomPhase.FINISHED) {
            return;
        }
        long now = nowMs();
        if (now - lastFieldPoseSentAtMs < 50L) return;
        lastFieldPoseSentAtMs = now;
        com.lightchase.contracts.field.FieldPoseFrame frame = poseSource.latest();
        if (frame != null && room.fieldRevision() == lastCalibratedFieldRevision
                && calibratedFieldRole == selfRoleIn(room, session)) gateway.submitFieldPose(frame);
    }

    /**
     * Everything the field session does off the field page.
     *
     * <p>The floor is assembled and published while the lobby is on screen. Start tracking there
     * as soon as the map arrives so the player can align the phone before the second READY.
     */
    private void updateFieldSession() {
        String selfId = session != null ? session.playerId : null;
        fieldDemo.updateNetworkSetup(room, selfId);

        com.lightchase.client.FieldDemoPage.MapSubmission submission = fieldDemo.takeSubmitRequest();
        if (submission != null && submission.baseFieldRevision == room.fieldRevision()) {
            gateway.submitMap(submission.baseFieldRevision, submission.draft);
        }
        long now = nowMs();
        com.lightchase.contracts.field.FieldDrawPreview preview =
                fieldDemo.takePreviewToSend(now, room.fieldRevision());
        if (preview != null) {
            gateway.submitFieldDrawPreview(preview);
        }
        var target = fieldDemo.takeEditStage();
        if (target != null) gateway.editFieldStage(room.fieldRevision(), target);
        com.lightchase.contracts.field.ConfirmFieldSetup confirm = fieldDemo.takeConfirmStage();
        if (confirm != null) {
            gateway.confirmFieldSetup(confirm);
        }
        com.lightchase.contracts.field.FieldIntentFrame intent = fieldDemo.takeIntent();
        if (intent != null) {
            gateway.submitFieldIntent(intent);
        }
        startFieldPoseIfNeeded();
    }

    private void startFieldPoseIfNeeded() {
        if (poseSource == null || room.fieldMap() == null) {
            lastCalibratedFieldRevision = -1;
            calibratedFieldRole = null;
            poseStartedFieldRevision = -1;
            return;
        }
        if (poseStartedFieldRevision != room.fieldRevision()) {
            poseStartedFieldRevision = room.fieldRevision();
            poseSource.start("LC_FIELD_REF_1");
        }
    }

    /** The second READY records the phone at its own start facing the other start. */
    private boolean calibrateFieldPoseAtStart() {
        com.lightchase.contracts.field.FieldMap map = room.fieldMap();
        Role role = selfRoleIn(room, session);
        if (role == null || map.map() == null) return false;
        com.lightchase.contracts.field.PointMm own = null;
        com.lightchase.contracts.field.PointMm other = null;
        for (com.lightchase.contracts.field.RoleStart start : map.map().starts()) {
            if (start.role() == role) own = start.point();
            else other = start.point();
        }
        if (own == null || other == null) return false;
        startFieldPoseIfNeeded();
        poseSource.setRole(role);
        double heading = com.lightchase.client.field.FloorPoseMath.wrap0To2Pi(
                Math.atan2(other.yMm() - own.yMm(), other.xMm() - own.xMm()));
        poseSource.calibrate(
                new com.lightchase.contracts.field.PointM(own.xMm() / 1000.0, own.yMm() / 1000.0),
                heading);
        com.lightchase.contracts.field.FieldPoseFrame frame = poseSource.latest();
        if (frame == null || !frame.tracking() || frame.position() == null
                || (role == Role.POLICE && frame.aimRad() == null)) {
            String status = poseSource.trackingHint();
            notice = status.isEmpty() ? "WAIT FOR POSITION AND TAP READY AGAIN" : status;
            return false;
        }
        lastCalibratedFieldRevision = room.fieldRevision();
        calibratedFieldRole = role;
        lastFieldPoseSentAtMs = nowMs();
        // The server validates the supplied pose immediately when it receives SET_READY.
        gateway.submitFieldPose(frame);
        return true;
    }

    private static Role selfRoleIn(com.lightchase.contracts.RoomSnapshot room,
                                   com.lightchase.contracts.SessionInfo session) {
        if (room == null || session == null) return null;
        for (com.lightchase.contracts.RoomMember p : room.players()) {
            if (session.playerId.equals(p.playerId())) return p.role();
        }
        return null;
    }

    private Page page() {
        if (!ConnectionStates.isSessionAlive(connectionState) || session == null || room == null) {
            return Page.CONNECT;
        }
        return switch (room.phase()) {
            case LOBBY -> fieldMode && room.setupStage() != com.lightchase.contracts.field.FieldSetupStage.NONE
                    && (room.setupStage() != com.lightchase.contracts.field.FieldSetupStage.READY
                    || room.fieldMap() == null) ? Page.FIELD : Page.LOBBY;
            case COUNTDOWN -> Page.COUNTDOWN;
            case RUNNING -> fieldMode ? Page.FIELD : Page.MATCH;
            case FINISHED -> Page.RESULT;
        };
    }

    private boolean tap(Vector2 p, int pointer) {
        if (curtain.busy() || editorOpen || fieldDemo.active()) return true;
        Page page = shownPage == null ? page() : shownPage;
        float width = ui.getWorldWidth();
        int hit;
        switch (page) {
            case CONNECT:
                hit = UiHitTest.connect(hitGeometry, width, p.x, p.y, scenarioFade);
                break;
            case LOBBY:
                hit = UiHitTest.lobby(hitGeometry, width, p.x, p.y,
                        UiDraw.width(fonts.mono, "LEAVE ROOM", 1.5f));
                break;
            case RESULT:
                hit = UiHitTest.result(hitGeometry, width, p.x, p.y);
                break;
            case MATCH:
                hit = UiHitTest.match(hitGeometry, width, p.x, p.y);
                break;
            case FIELD:
                hit = UiHitTest.NONE;
                if (room != null && fieldMode) {
                    if (room.phase() == RoomPhase.RUNNING) {
                        hit = UiHitTest.match(hitGeometry, width, p.x, p.y);
                    } else if (room.phase() == RoomPhase.LOBBY && fieldDemo.leaveAt(p.x, p.y)) {
                        hit = UiHitTest.LEAVE;
                    }
                }
                break;
            default:
                hit = UiHitTest.NONE;
                break;
        }
        if (hit != UiHitTest.NONE) reactToTap(hit);
        switch (page) {
            case CONNECT:
            case LOBBY:
            case RESULT:
                return true;            // these pages swallow taps
            case MATCH:
                return hit != UiHitTest.NONE;   // otherwise the stick and buttons get it
            default:
                return false;
        }
    }

    private void tapRole(Role tapped, String pressName) {
        recordPress(pressName);
        if (pending("SELECT_ROLE")) return;
        Role target = lobby.toggleRole(tapped);
        lobby.suppressRoomRole = false;
        lobby.cancelReadyPress();
        rolePickPending = tapped;
        selectRole(target);
    }

    /** What a tap on a control does; the ids come from {@link UiHitTest}. */
    private void reactToTap(int hit) {
        switch (hit) {
            case UiHitTest.ROLE_POLICE:
                tapRole(Role.POLICE, "role-police");
                break;
            case UiHitTest.ROLE_THIEF:
                tapRole(Role.THIEF, "role-thief");
                break;
            case UiHitTest.READY:
                recordPress("ready");
                // The click starts the animation; the request goes out when it lands, so the
                // button reacts before the network does.
                if (lobby.selectedRole == null || lobby.readyReveal < 0.5f) break;
                if (isHost()) {
                    if (!hostCanStart()) {
                        notice = room != null && room.players().size() < 2
                                ? "WAITING FOR A SECOND PLAYER"
                                : "WAITING FOR THE OTHER PLAYER TO READY";
                        break;
                    }
                    if (!pending("START_MATCH") && !lobby.readyQueued) {
                        lobby.readyLabelAtPress = "START";
                        lobby.readyLabelAfter = "STARTING...";
                        lobby.readyQueued = true;
                        lobby.readyPress = 0f;
                    }
                    break;
                }
                if (!pending("SET_READY") && !lobby.readyQueued) {
                    // Two words: the one under the finger now, and the one that replaces it at the
                    // peak of the wash. Both are decided here, so the swap needs no server reply.
                    boolean wasReady = isSelfReady();
                    lobby.readyLabelAtPress = wasReady ? "CANCEL" : "READY";
                    lobby.readyLabelAfter = wasReady ? "READY" : "CANCEL";
                    lobby.readyQueued = true;
                    lobby.readyPress = 0f;
                }
                break;
            case UiHitTest.LEAVE:
                recordPress("leave");
                // The animation runs first; the request goes out once the rule is at full size,
                // otherwise the screen changes before anything can be seen.
                if (!pending("LEAVE_ROOM") && !lobby.leaveQueued) {
                    lobby.leaveQueued = true;
                    lobby.leaveT = 0f;
                }
                break;
            case UiHitTest.CONNECT_GAME:
                closeGatewayAndReset();
                gamePrev = fieldMode ? "V3 FIELD" : "V1 CLASSIC";
        fieldMode = !fieldMode;
        gameFade = 0f;                                  // cross-fade the chip label
                if (fieldMode) {
                    // The field game has no offline transport: selecting it always means LAN.
                    mode = Mode.LAN;
                    if (permission != null && !permission.granted()) permission.request();
                }
                break;
            case UiHitTest.CONNECT_MODE:
                startWash(3);
                // Switching transport drops the current one: leaving a live LAN socket behind while
                // the UI shows OFFLINE would let two transports deliver callbacks.
                closeGatewayAndReset();
                if (mode == Mode.OFFLINE && permission != null && !permission.granted()) {
                    permission.request();
                }
                break;
            case UiHitTest.CONNECT_GO:
            case UiHitTest.CONNECT_CREATE:
                if (isConnectionActive()) {
                    // Keep the first connection untouched and avoid restarting PressWash, which
                    // would otherwise delay the curtain transition into the room.
                    errorText = "ALREADY_CONNECTED - a session already exists";
                    break;
                }
                if (hit == UiHitTest.CONNECT_CREATE && mode == Mode.OFFLINE) break;
                if (!wash.pending(UiHitTest.CONNECT_GO) && !wash.pending(UiHitTest.CONNECT_CREATE)) startWash(hit);
                break;
            case UiHitTest.RETURN_LOBBY:
                if (resultFrame().canLeave) startWash(1);
                break;
            default:
                // 0..9 are press slots: the wash then plays and runs the action when it lands.
                startWash(hit);
                break;
        }
    }

    /** The positions the hit test cannot know: they follow the viewport or a label's width. */
    private final UiHitTest.Geometry hitGeometry = new UiHitTest.Geometry() {
        @Override public float connectColumn(float w) { return LightChaseApp.this.connectColumn(w); }
        @Override public float modeX(float w) { return LightChaseApp.this.modeX(w); }
        @Override public float scenarioX(float w) { return LightChaseApp.this.scenarioX(w); }
        @Override public float leaveCentre(float w) { return LightChaseApp.this.leaveCentre(w); }
        @Override public float quitX(float w) { return LightChaseApp.this.quitX(w); }
        @Override public float quitY() { return LightChaseApp.this.quitY(); }
        @Override public float bottomShift() { return LightChaseApp.this.bottomShift(); }
    };

    /**
     * Quitting mid-match is not a local disconnect: the contract turns LEAVE_ROOM in RUNNING into a
     * Departure that the server commits on the next step, then it sends GAME_OVER to both sides.
     * The connection therefore has to stay open until the result arrives.
     */
    /** What a completed press does; the slot numbering is PressWash's. */
    private void runPress(int id) {
        switch (id) {
            case UiHitTest.CONNECT_GO:
                if (mode == Mode.OFFLINE) connect(false);
                else openEditor(2, true);
                break;
            case UiHitTest.CONNECT_CREATE:
                if (mode == Mode.LAN && !editorOpen) connect(true);
                break;
            case 1: returnToLobby(); break;
            case 2: {
                FakeGateway.Scenario[] all = FakeGateway.Scenario.values();
                scenario = all[(scenario.ordinal() + 1) % all.length];
                // A failure belongs to the scenario that produced it: switching away must not
                // leave a stale red line behind.
                errorText = "";
                notice = "";
                break;
            }
            case 3:
                mode = mode == Mode.OFFLINE ? Mode.LAN : Mode.OFFLINE;
                if (mode == Mode.OFFLINE) fieldMode = false;
                errorText = "";
                notice = "";
                break;
            case 9: requestQuit(); break;
            case UiHitTest.CHIP_HOST:
            case UiHitTest.CHIP_PORT:
            case UiHitTest.CHIP_ROOM:
                pendingEditor = id - UiHitTest.CHIP_HOST;
                break;
            default: break;
        }
    }

    private void requestQuit() {
        if (pending("LEAVE_ROOM")) return;
        if (!quit.request(System.nanoTime() / 1_000_000L)) return;
        touch.clear();
        notice = "Leaving the match - waiting for the server to settle it";
        gateway.leaveRoom();
    }

    /** Uses the platform editor for selection and clipboard operations. */
    private void openEditor(int field, boolean join) {
        if (editorOpen || page() != Page.CONNECT) return;
        editorOpen = true;
        String title = join ? "JOIN ROOM" : field == 0 ? "SERVER HOST" : field == 1 ? "PORT" : "ROOM";
        String value = field == 0 ? host : field == 1 ? port : roomId;
        // The Android backend delivers these callbacks on the render thread; queueing keeps other backends safe too.
        textDialog.show(new Input.TextInputListener() {
            @Override public void input(String text) {
                callbacks.add(() -> {
                    if (!editorOpen) return;
                    editorOpen = false;
                    if (page() != Page.CONNECT) return;
                    String edited = text == null ? "" : text.trim();
                    if (field == 2 && !edited.matches("[a-zA-Z0-9]{1,8}")) {
                        errorText = "INVALID_ROOM_ID - use 1-8 letters or digits";
                        notice = "";
                        return;
                    }
                    if (edited.isEmpty()) return;
                    if (field == 0) host = edited;
                    else if (field == 1) port = edited;
                    else roomId = edited.toUpperCase(Locale.ROOT);
                    editedChip = field;
                    editedAtMs = nowMs();
                    if (join) connect(false);
                });
            }

            @Override public void canceled() {
                callbacks.add(() -> editorOpen = false);
            }
        }, title, value, field == 2 ? "Enter room code" : "", field == 1 ? Input.OnscreenKeyboardType.NumberPad
                : Input.OnscreenKeyboardType.Default);
    }

    private boolean isSelfReady() {
        RoomMember self = selfPlayer();
        return self != null && self.ready();
    }

    /** True when this client owns the room; only the host sees START instead of READY. */
    private boolean isHost() {
        return room != null && session != null && session.playerId.equals(room.hostPlayerId());
    }

    /** The host may start when the room has two players and the guest is ready. */
    private boolean hostCanStart() {
        if (!isHost() || room == null || room.phase() != RoomPhase.LOBBY) return false;
        if (room.players().size() != 2) return false;
        RoomMember guest = opponentPlayer();
        // The offline fixture has no real guest to press READY; its START is the demo button.
        if (gateway instanceof FakeGateway) return guest != null;
        return guest != null && guest.ready();
    }

    /**
     * The host's ONE button. With no map this opens the field setup; with a map it records the
     * host at their start (field) and asks the server to begin.
     */
    private void requestStart() {
        if (fieldMode && room != null && room.fieldMap() != null && poseSource != null
                && !calibrateFieldPoseAtStart()) {
            return;
        }
        gateway.startMatch();
    }

    private RoomMember selfPlayer() {
        if (room == null || session == null) return null;
        for (RoomMember p : room.players()) if (session.playerId.equals(p.playerId())) return p;
        return null;
    }

    private RoomMember opponentPlayer() {
        if (room == null || session == null) return null;
        for (RoomMember p : room.players()) if (!session.playerId.equals(p.playerId())) return p;
        return null;
    }

    // ---------------------------------------------------------------- render

    private void drainCallbacksAndSyncPage() {
        Runnable next;
        while ((next = callbacks.poll()) != null) next.run();

        if (quit.tick(System.nanoTime() / 1_000_000L)) {
            // The server never acknowledged the departure; keep the match usable rather than
            // leaving the button spinning forever.
            notice = "Quit was not acknowledged; the match is still running";
        }
        Page target = page();
        if (shownPage == null) {
            shownPage = target;                       // first frame: there is nothing to hide
        } else if (target != shownPage && !curtain.busy() && !washing()) {
            // The room moved on. Turn the screen white *while the old page is still the one on
            // screen*; the new page is only adopted once the cover is opaque. Waiting for a press
            // animation first is what keeps "wash, then white" in that order.
            coverNow();
        }
    }

    /** The connect page's chip cross-fade: out over 0.22s, in the same time. */
    private void tickConnectFades(float delta) {
        if (gameFade < 1f) {
            gameFade = Math.min(1f, gameFade + delta / 0.22f);
        }
    }

    @Override public void render() {
        tickConnectFades(Gdx.graphics.getDeltaTime());
        float dt = Gdx.graphics.getDeltaTime();
        advanceUiFrame(dt);
        boolean inMatch = shownPage == Page.MATCH;
        gateway.submitInput(inMatch ? touch.frame() : InputFrame.ZERO);
        if (gateway instanceof FakeGateway) ((FakeGateway) gateway).advance(dt);

        Gdx.gl.glClearColor(UiTheme.BG.r, UiTheme.BG.g, UiTheme.BG.b, 1f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        submitFieldPoseIfDue();
        // The field session is wired on every page, not only on the field page: the map is built and
        // published while the lobby is on screen, and READY needs the pose that the lobby page is
        // standing on. Rendering still happens only when the field page is the shown page.
        if (fieldMode && gateway != null && room != null) {
            updateFieldSession();
        }

        if (room == null && Gdx.input.isKeyJustPressed(Input.Keys.F1)) {
            fieldDemo.toggle();
        }
        if (fieldDemo.active() || shownPage == Page.FIELD) {
            if (curtain.busy() || lobby.leaveQueued || pending("LEAVE_ROOM")) fieldDemo.suspendInput();
            else fieldDemo.handleInput(ui, dt);
            fieldDemo.draw(shapes, batch, fonts, ui);
            drawText(Page.FIELD);
            return;
        }

        feed.interpolator().sample(nowMs());
        if (inMatch) worldRenderer.renderWorld(feed.current(), feed.interpolator());
        drawUi(shownPage);
        if (inMatch) worldRenderer.renderMinimap(feed.current(), feed.interpolator());
        drawText(shownPage);
    }

    private void drawUi(Page page) {
        ui.apply();
        shapes.setProjectionMatrix(uiCamera.combined);
        // ShapeRenderer does not lobby.turn blending on for itself; without this every translucent
        // beam renders as an opaque slab.
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);

        switch (page) {
            case CONNECT: {
                float w = ui.getWorldWidth();
                pageRule(shapes, w, CONNECT_RULE1);
                pageRule(shapes, w, CONNECT_RULE2 + bottomShift());
                break;
            }
            case LOBBY: {
                float w = ui.getWorldWidth();
                float bs = bottomShift();
                // Rounded, pure white, eight units: a hairline disappears on a phone.
                lobbyCapsule(shapes, UiTheme.MARGIN, RULE1_TOP, w - 2 * UiTheme.MARGIN, RULE_H, Color.WHITE);
                lobbyCapsule(shapes, UiTheme.MARGIN, RULE2_TOP + bs, w - 2 * UiTheme.MARGIN, RULE_H, Color.WHITE);
                lobbyRoleMarker(shapes, ROLE1_TOP, "POLICE", lobby.selectPolice);
                lobbyRoleMarker(shapes, ROLE2_TOP, "THIEF", lobby.selectThief);
                lobbyArt.police(shapes, ROLE_CX + ICON_DX, UiTheme.H - (ROLE1_TOP + 38f), lobby.turn,
                lobby.lobbyClock, lobby.beamOn);
                lobbyArt.thief(shapes, ROLE_CX + ICON_DX, UiTheme.H - (ROLE2_TOP + 38f), lobby.selectThief,
                lobby.lobbyClock);
                // Five slots at rest, the full label when pressed; 1.5 units under the text.
                float leaveW = UiDraw.width(fonts.mono, "LEAVE ROOM", 1.5f);
                float unit = UiDraw.width(fonts.mono, "M", 1.5f);
                float hot = UiAnim.smooth(lobby.leaveHot);
                float ctop = CTA_TOP + bs + (CTA_H - UiDraw.capHeight(fonts.cta)) / 2f;
                float leaveTop = ctop + (UiDraw.capHeight(fonts.cta) - UiDraw.capHeight(fonts.mono)) / 2f;
                // Half of the gap beneath the POLICE name (name ink ends at +35, its marker at +46).
                float policeGap = 46f - 6f - UiDraw.capHeight(fonts.displayMid);
                float ruleTop = leaveTop + UiDraw.capHeight(fonts.mono) + policeGap / 2f * 1.3f;
                float ruleW = UiAnim.lerp(unit * 5f, leaveW, hot);
                scratchColor.set(LOBBY_UNDER);
                scratchColor.lerp(UiTheme.ACCENT, hot);
                lobbyCapsule(shapes, leaveCentre(w) - ruleW / 2f, ruleTop, ruleW,
                        5f + 4f * hot, scratchColor);
                break;
            }
            case COUNTDOWN: {
                float w = ui.getWorldWidth();
                // A white page: everything else is removed, so the count is the only thing to read.
                shapes.setColor(new Color(0.949f, 0.949f, 0.941f, 1f));
                shapes.rect(0f, 0f, w, UiTheme.H);

                float dotY = UiTheme.H - 300f;
                float gap = 34f;
                float dotR = 9f;
                float firstX = w / 2f - gap;
                for (int i = 0; i < 3; i++) {
                    // Brightness, not a filled slot: each dot eases between dim and lit.
                    float lit = countDot[i];
                    shapes.setColor(0.08f, 0.08f, 0.09f, 0.20f + 0.80f * lit);
                    shapes.circle(firstX + i * gap, dotY, dotR, 28);
                }
                break;
            }
            case MATCH: {
                float w = ui.getWorldWidth();
                float progress = feed.interpolator().markProgress();
                if (progress > 0f) {
                    float barWidth = 220f;
                    float barX = (w - barWidth) / 2f;
                    lobbyCapsule(shapes, barX, 76f, barWidth, 12f, LOBBY_UNDER);
                    lobbyCapsule(shapes, barX, 76f, barWidth * progress, 12f, UiTheme.ACCENT);
                }
                // Stick: a hollow ring so the map shows through, plus a dot for the thumb.
                ShapeKit.ring(shapes, TouchController.JOY_X, TouchController.JOY_Y,
                        TouchController.JOY_R, 7.5f, new Color(1f, 1f, 1f, 0.55f));
                shapes.setColor(Color.WHITE);
                shapes.circle(TouchController.JOY_X + (float) touch.moveX() * 55f,
                        TouchController.JOY_Y + (float) touch.moveY() * 55f, 26f, 32);
                if (lobby.selectedRole == Role.THIEF) {
                    actionButton.drawShapes(shapes, touch.actionX(), touch.actionY(),
                            TouchController.HOLD_R);
                }
                // Same rounded navy slab as the menu's primary action, washed on press.
                scratchColor.set(READY_BLUE);
                scratchColor.lerp(Color.WHITE, washOf(9));
                lobbyCapsule(shapes, quitX(w), QUIT_TOP, QUIT_W, QUIT_H, scratchColor);
                break;
            }
            case RESULT: {
                float w = ui.getWorldWidth();
                pageRule(shapes, w, CONNECT_RULE1);
                pageRule(shapes, w, CONNECT_RULE2 + bottomShift());
                break;
            }
            default:
                break;
        }
        shapes.end();
    }

    /** True when the thief is holding a material, which turns the action button into DROP. */
    private boolean carrying() {
        return view != null && view.thief != null && view.thief.carriedMaterialId != null;
    }


    /** Tick rate comes from {@code RuleConfig}; hardcoding it would be a second source of truth. */
    private double ticksPerSecond() { return data.rules.tickRate; }

    private float countdownTotalMs() {
        if (data.rules.tickRate <= 0) return 1f;
        return data.rules.countdownTicks * 1000f / data.rules.tickRate;
    }

    private void drawText(Page page) {
        batch.setProjectionMatrix(uiCamera.combined);
        batch.begin();

        switch (page) {
            case CONNECT: ConnectView.draw(pageContext(), connectFrame()); break;
            case LOBBY:
                if (room != null) {
                    lobbyView.draw(pageContext(), lobbyFrame(ui.getWorldWidth()));
                }
                break;
            case COUNTDOWN: MatchViews.drawCountdown(pageContext(), countFade); break;
            case MATCH:
                MatchViews.drawHud(pageContext(), view, lobby.selectedRole, actionButton, touch,
                        marksFade, deliveredFade, exitsFade, quit, (float) ticksPerSecond(),
                        feed.interpolator().markProgress(),
                        quitX(ui.getWorldWidth()), QUIT_TOP, QUIT_W, QUIT_H);
                break;
            case FIELD:
                if (room != null && room.phase() == RoomPhase.RUNNING) {
                    String label = "QUIT MATCH";
                    float left = quitX(ui.getWorldWidth()) + (QUIT_W - UiDraw.width(fonts.cta, label, 1f)) / 2f;
                    UiDraw.text(batch, fonts.cta, label, left,
                            QUIT_TOP + (QUIT_H - UiDraw.capHeight(fonts.cta)) / 2f, UiTheme.TEXT, 1f);
                }
                break;
            case RESULT: ResultView.draw(pageContext(), resultFrame()); break;
            default: break;
        }

        // Both message lines share the left margin of every other row on every page.
        float msgMargin = UiTheme.MARGIN;
        float msgWidth = ui.getWorldWidth() - 2f * msgMargin;
        // One slot for both lines: an error outranks a notice while it is visible.
        TextFade message = errorFade.visible() && errorFade.alpha() >= noticeFade.alpha()
                ? errorFade : (noticeFade.visible() ? noticeFade : null);
        if (message != null) {
            boolean isError = message == errorFade;
            scratchColor.set(isError ? UiTheme.ACCENT : UiTheme.TEXT_SOFT);
            scratchColor.a = message.alpha();
            String line = isError ? "ERROR  " + message.shown() : message.shown();
            UiDraw.text(batch, fonts.mono, UiDraw.fit(fonts.mono, line, msgWidth, 1.5f),
                    msgMargin, UiTheme.H - (page == Page.FIELD && !fieldDemo.showMatchView() ? 134f : 60f)
                            - UiDraw.capHeight(fonts.mono), scratchColor, 1.5f);
        }

        // The cover goes last, on top of everything including the notice line: nothing may show
        // through the white while a scene changes.
        float cover = curtain.alpha();
        if (cover > 0.001f) {
            scratchColor.set(COVER);
            scratchColor.a = cover;
            uiRound.rect(batch, scratchColor, 0f, 0f,
                    ui.getWorldWidth(), ui.getWorldHeight());
        }
        batch.end();
    }



    private final Color scratchColor = new Color();

    /** 0 at rest, 1 at the bottom of the press; down fast, hold, then spring back. */
    private float pressCurve(float t) {
        if (t <= 0f) return 0f;
        if (t < 0.34f) return UiAnim.smooth(t / 0.34f);
        if (t < 0.62f) return 1f;
        return Usm(1f - (t - 0.62f) / 0.38f);
    }

    private float Usm(float t) {
        return UiAnim.smooth(t);
    }

    // ---- shared page pieces ----------------------------------------------------------------

    /** Full-width white rule with round caps. */
    private void pageRule(ShapeRenderer shapes, float w, float top) {
        lobbyCapsule(shapes, UiTheme.MARGIN, top, w - 2 * UiTheme.MARGIN, RULE_H, Color.WHITE);
    }

    /** The marker under a text-only action: a short capsule that brightens when it is live. */
    private void secondaryRule(ShapeRenderer shapes, float x, float textTop, String label,
                              boolean live, float pulse) {
        float textW = UiDraw.width(fonts.mono, label, 1.5f);
        float ruleW = UiAnim.lerp(textW * 0.5f, textW * 0.8f, pulse);
        float ruleTop = textTop + UiDraw.capHeight(fonts.mono) + 6f;
        scratchColor.set(live ? Color.WHITE : LOBBY_UNDER);
        scratchColor.lerp(UiTheme.ACCENT, pulse);
        lobbyCapsule(shapes, x + textW / 2f - ruleW / 2f, ruleTop, ruleW,
                5f + 3f * pulse, scratchColor);
    }

    /** 0..1 envelope of the tap pulse for a secondary action. */
    private float pulseOf(int id) {
        return wash.pulseOf(id);
    }

    private void startWash(int id) {
        wash.start(id);
    }

    /** 0..1 wash strength for a button; 1 means it has gone fully white. */
    private float washOf(int id) {
        return wash.alphaOf(id);
    }


    /** The global error line and the softer notice line that shares its slot. */
    private final TextFade errorFade = new TextFade();
    private final TextFade noticeFade = new TextFade();
    private final TextFade statusFade = new TextFade();
    /** The lobby's footer line: the ready count hands over to STARTING by cross-fading. */
    private final TextFade lobbyStatusFade = new TextFade();
    /** The countdown digit cross-fades: 3 out, 2 in, and so on. */
    private final TextFade countFade = new TextFade();
    /** Per-dot brightness: the current digit lights its own dot, eased. */
    private final float[] countDot = new float[3];
    private final TextFade marksFade = new TextFade();
    private final TextFade deliveredFade = new TextFade();
    private final TextFade exitsFade = new TextFade();
    private final TextFade detailFade = new TextFade();
    private final TextFade permFade = new TextFade();



    /** Top of a label that is vertically centred inside the primary button's band. */

    /** A ring, used for the hold/drop controls. */
    /**
     * HOLD: a green disc with a white rim, a clamp closed around the kept material. A pictogram
     * rather than a literal hand - at 70 px the silhouette of a hand turns into a blob.
     */

    /** DROP: a yellow disc with a white rim, the material leaving with a downward arrow. */

    /** A true ring: segments laid along the circle, so the inside stays see-through. */

    /** Fills the disc from the bottom up to {@code level}, clipping each stripe to the circle. */

    /** The success mark: white outline, blue core, drawn one stroke at a time. */


    /** Rounded rectangle in y-up shape coordinates, with an explicit corner radius. */

    /** Capsule in y-up shape coordinates (lobbyCapsule takes a top-based y). */

    private void ring(ShapeRenderer shapes, float cx, float cy, float r, float alpha) {
        shapes.setColor(1f, 1f, 1f, alpha);
        shapes.circle(cx, cy, r, 48);
        shapes.setColor(0.043f, 0.063f, 0.090f, 1f);   // the floor's own colour
        shapes.circle(cx, cy, r - 3f, 48);
    }

    /** White rounded chip with a label over a value, both centred. */

    /**
     * A white chip. {@code lit} warms it while it is being pressed: white cannot wash to white, so
     * a press tints it towards the accent instead.
     */

    /** Deep navy slab with a white label, the same primary as the lobby. */

    /** Deep navy slab that washes to white while it is being pressed, like the lobby's READY. */

    /**
     * Draws a label centred in a box, shrinking it when it would not fit. Labels are the one place
     * where a longer word must not spill outside its slab, and the boxes are fixed sizes.
     */

    /** As fitText but with a forced scale, so swapping the word never shifts the glyphs. */

    /** Text-only action with a marker underneath. */

    /** Label above a large value, aligned left. */

    /**
     * The inline editor. A light panel, a white field, and two navy buttons - the same shapes the
     * rest of the app uses, instead of the platform's own dialog.
     */

    /** Navy rounded button that washes white while it is pressed. */

    /**
     * A control drawn as an accent frame around the background: rounded outside, rounded inside,
     * so it reads as a nested border rather than a filled button.
     */


    /** The lobby footer's current wording, before it is faded onto the screen. */
    private String lobbyStatusText() {
        if (room == null) return "";
        int total = room.players().size();
        RoomMember guest = opponentPlayer();
        boolean guestReady = guest != null && guest.ready();
        if (total <= 1) return "WAITING FOR A SECOND PLAYER";
        if (isHost()) {
            if (gateway instanceof FakeGateway) return "OFFLINE DEMO \u00b7 TAP START";
            if (fieldMode && room.fieldMap() == null) {
                return guestReady
                        ? "OTHER PLAYER READY \u00b7 TAP START TO SET UP THE MAP"
                        : "WAITING FOR THE OTHER PLAYER TO READY";
            }
            return guestReady
                    ? "OTHER PLAYER READY \u00b7 TAP START"
                    : "WAITING FOR THE OTHER PLAYER TO READY";
        }
        if (isSelfReady()) return "READY \u00b7 WAITING FOR THE HOST TO START";
        if (fieldMode && room.fieldMap() != null) {
            return "AT YOUR START, FACE THE OTHER START AND TAP READY";
        }
        return "TAP READY \u00b7 THE HOST WILL START";
    }

    private String scenarioLabel() { return "SCENARIO  " + scenario; }

    private String modeLabel() { return "MODE  " + mode.name(); }

    private boolean scenarioActive() {
        return scenario != FakeGateway.Scenario.NORMAL;
    }

    private float connectColumn(float w) {
        return (w - 2 * UiTheme.MARGIN - 3 * GRID_GAP) / 4f;
    }

    private static final float MODE_W = Layout.MODE_W;
    /** Wide enough for the longest scenario name, so switching never changes the box. */
    private static final float SCENARIO_W = Layout.SCENARIO_W;

    /** MODE sits against the right margin; SCENARIO is parked immediately to its left. */
    private float modeX(float w) {
        return w - UiTheme.MARGIN - MODE_W;
    }

    private float scenarioX(float w) {
        return modeX(w) - SCENARIO_W - 24f;
    }

    /** Horizontal centre of the OPPONENT chip; LEAVE ROOM is parked under it. */
    private float leaveCentre(float w) {
        float x0 = w * 0.54f;
        float boxW = (w - UiTheme.MARGIN - x0 - GRID_GAP) / 2f;
        return x0 + boxW + GRID_GAP + boxW / 2f;
    }


    /** Role name over its hint, both centred on the column; the marker under them is a shape. */
    /**
     * Role name over its hint, both centred. When the flashlight is on, each character brightens
     * once the beam has reached it, so the words light up from right to left as the light travels.
     */

    /**
     * Draws a centred string character by character, mixing in the lit colour for the glyphs the
     * beam has already passed. {@code lit} is 0..1 of how far across the string the light reached.
     */


    private final Color scratchLit = new Color();

    /**
     * White chip with black text. When the value changes, the old string fades out while the new
     * one fades in, so a role swap reads as a change rather than a flicker.
     */



    private static final Color scratchAlpha = new Color();

    /**
     * Like {@link #centered} but pulls 'A' closer after 'M'. Varela Round has no kerning pair there
     * and MAP read as "M AP" at this size.
     */
    private static void centeredKerned(Batch batch, BitmapFont font, String s, float cx, float top,
                                       Color color, float tracking) {
        float width = 0f;
        for (int i = 0; i < s.length(); i++) {
            width += advanceOf(font, s.charAt(i), tracking);
            if (i > 0 && s.charAt(i - 1) == 'M' && s.charAt(i) == 'A') width -= 3.0f;
        }
        float x = cx - width / 2f;
        font.setColor(color);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (i > 0 && s.charAt(i - 1) == 'M' && c == 'A') x -= 3.0f;
            font.setColor(color);
            font.draw(batch, String.valueOf(c), x, UiTheme.H - top);
            x += advanceOf(font, c, tracking);
        }
    }

    private static float advanceOf(BitmapFont font, char c, float tracking) {
        BitmapFont.Glyph g = font.getData().getGlyph(c);
        return (g != null ? g.xadvance : font.getSpaceXadvance()) + tracking;
    }

    private static void centered(Batch batch, BitmapFont font, String s, float cx, float top,
                                 Color color, float tracking) {
        UiDraw.text(batch, font, s, cx - UiDraw.width(font, s, tracking) / 2f, top, color, tracking);
    }

    /** Rounded marker under the role name: grey by default, red once chosen. */
    private void lobbyRoleMarker(ShapeRenderer shapes, float top, String name, float selected) {
        float nameW = UiDraw.width(fonts.displayMid, name, 1f);
        float grow = UiAnim.smooth(selected);
        float w = UiAnim.lerp(nameW * 0.5f, nameW, grow);
        float h = UiAnim.lerp(5f, 7f, grow);
        scratchColor.set(LOBBY_UNDER);
        scratchColor.lerp(UiTheme.ACCENT, grow);
        lobbyCapsule(shapes, ROLE_CX - w / 2f, top + 46f, w, h, scratchColor);
    }

    // ---- rounded geometry -------------------------------------------------------------------

    /** A rule with round caps: rectangle body plus a circle at each end. */
    private void lobbyCapsule(ShapeRenderer shapes, float x, float top, float w, float h, Color color) {
        ShapeKit.capsule(shapes, x, UiTheme.yFromTop(top, h), w, h, color);
    }

    // ---- characters -------------------------------------------------------------------------

    /**
     * Police cap from above with a flashlight in front.
     *
     * <p>Idle: the light sweeps slowly across the room. Chosen: it cuts out, the cap swings round,
     * and the beam grows back out towards the words. Brightness falls off with distance, so the
     * beam is strongest at the lens.
     */

    /** Triangle with a different alpha at each vertex: the whole gradient without stair steps. */

    /**
     * Ninja from above, drawn with the same recipe as the match badge: scarf tails, white rim,
     * dark hood, headband. Selection only grows the halo.
     */

    // ---- press feedback -------------------------------------------------------------------

    /**
     * How much taller the world became because the device is narrower than 16:9. The top group
     * stays anchored to the top edge; everything below the middle rides this offset so the CTA
     * keeps the same distance from the bottom on a tablet.
     */
    private float bottomShift() {
        return ui.getWorldHeight() - TouchController.UI_HEIGHT;
    }

    /**
     * Covers the screen with white. Only page changes do this: a press is a personal action whose
     * result the player must be able to see, while the white screen hides a change of scene, which
     * in a real match is decided by the room (both players ready, both returned) and not by one
     * player's tap.
     */
    private void coverNow() {
        boolean countdown = page() == Page.COUNTDOWN || shownPage == Page.COUNTDOWN;
        curtain.arm(countdown);
    }

    /** Swaps in the page the room has been asking for; called only while the screen is white. */
    private void adoptPage() {
        Page target = page();
        if (target == shownPage) return;
        String summary = quit.takeSummary();
        notice = summary == null ? "" : summary;
        if (shownPage == Page.CONNECT && target != Page.CONNECT) {
            errorText = "";
        }
        touch.clear();
        if (shownPage == Page.RESULT) {
            result = null;
        }
        shownPage = target;
    }

    /**
     * True while a press is in flight, in either direction. The white cover waits for the whole
     * press - up and back down - so a scene change can never cut a button off mid-animation.
     */
    private boolean washing() {
        return lobby.readyQueued || lobby.readyReturning || wash.busy();
    }

    private void updateTransition(float dt) {
        // Opaque now, so the swap is invisible - and the destination starts rendering behind the
        // curtain while it holds, which is what lets its entrance settle.
        if (curtain.update(dt)) adoptPage();
    }

    private void updateLobby(float dt) {

        updateTransition(dt);
        errorFade.step(dt, errorText);
        // The two share one slot on screen: while an error is present the notice waits its lobby.turn.
        noticeFade.step(dt, errorFade.shown().isEmpty() ? notice : "");
        statusFade.step(dt, connectionState);
        lobbyStatusFade.step(dt, lobbyStatusText());
        if (view != null) {
            marksFade.step(dt, Integer.toString(view.marks));
            deliveredFade.step(dt, Integer.toString(view.deliveredCount));
            exitsFade.step(dt, view.exitsOpen ? "OPEN" : "CLOSED");
        }
        detailFade.step(dt, connectionDetail);
        permFade.step(dt, mode == Mode.LAN
                ? "ACCESS_LOCAL_NETWORK  " + (permission == null ? "N/A" : permission.describe())
                : "");
        lobby.readyReveal = UiAnim.approach(lobby.readyReveal, lobby.selectedRole == null ? 0f : 1f, dt, 4.5f);
        if (shownPage == Page.COUNTDOWN) {
            int secs = Math.max(1, Math.min(3, room == null ? 3
                    : (int) Math.ceil(room.countdownRemainingMs() / 1000.0)));
            countFade.step(dt, Integer.toString(secs));
            // They fill in order and stay lit: 3 lights one, 2 lights two, 1 lights all three.
            for (int i = 0; i < countDot.length; i++) {
                countDot[i] = UiAnim.approach(countDot[i], (3 - i) >= secs ? 1f : 0f, dt, 6f);
            }
        }
        // Reaching white sends the request; the button then falls back to navy on its own, and the
        // room may answer and cover the screen while that return trip runs.
        int reached = wash.update(dt);
        if (reached >= 0) runPress(reached);
        int settled = wash.takeSettled();
        // The editor opens only after the whole press has played out, so the player sees their tap
        // acknowledged before a panel covers the page.
        if (pendingEditor >= 0 && pendingEditor == settled - UiHitTest.CHIP_HOST) {
            int field = pendingEditor;
            pendingEditor = -1;
            openEditor(field, false);
        }
        lobby.lobbyClock += dt;
        // Touch only: there is no pointer to hover with on a phone, so the state machine is
        // driven entirely by what is selected.
        int hover = 0;
        lobby.selectPolice = UiAnim.approach(lobby.selectPolice, lobby.selectedRole == Role.POLICE ? 1f : 0f, dt, 5.5f);
        lobby.selectThief = UiAnim.approach(lobby.selectThief, lobby.selectedRole == Role.THIEF ? 1f : 0f, dt, 6f);

        // Three beats, in both directions: lobby.turn the head first, then switch the lamp on. Lighting
        // before the head has moved would shine the torch at whatever the cap happened to face.
        if (lobby.selectedRole == Role.POLICE) {
            if (toPoliceT < 0f) toPoliceT = 0f;
            toPoliceT += dt;
            fromPoliceT = -1f;
            lobby.turn = UiAnim.clamp01((toPoliceT - 0.08f) / 0.30f);
            lobby.beamOn = toPoliceT > 0.40f
                    ? UiAnim.approach(lobby.beamOn, 1f, dt, 3.4f)
                    : UiAnim.approach(lobby.beamOn, 0f, dt, 18f);
        } else {
            toPoliceT = -1f;
            if (fromPoliceT < 0f) fromPoliceT = 0f;
            fromPoliceT += dt;
            lobby.beamOn = UiAnim.approach(lobby.beamOn, 0f, dt, 16f);
            lobby.turn = 1f - UiAnim.clamp01((fromPoliceT - 0.04f) / 0.28f);
        }


        boolean actionHeld = touch.holdPointer() != -1;
        actionButton.update(dt, view, actionHeld, data.rules.interactTicks,
                data.rules.tickRate);

        scenarioFade = UiAnim.approach(scenarioFade, mode == Mode.LAN ? 0f : 1f, dt, 6f);
        countdownReveal = UiAnim.approach(countdownReveal,
                shownPage == Page.COUNTDOWN ? 1f : 0f, dt, 3.2f);
        if (lobby.roleNoticeT > 0f) lobby.roleNoticeT = Math.max(0f, lobby.roleNoticeT - dt);

        // LEAVE ROOM's rule: 0.14s up, 0.10s hold, 0.26s back down. One shot, no loop.
        if (lobby.leaveT >= 0f) {
            lobby.leaveT += dt;
            if (lobby.leaveT < 0.14f) {
                lobby.leaveHot = lobby.leaveT / 0.14f;
            } else if (lobby.leaveT < 0.30f) {
                lobby.leaveHot = 1f;
            } else if (lobby.leaveT < 0.62f) {
                lobby.leaveHot = 1f - (lobby.leaveT - 0.30f) / 0.32f;
            } else {
                lobby.leaveHot = 0f;
                lobby.leaveT = -1f;
            }
            if (lobby.leaveQueued && lobby.leaveT >= 0.34f) {
                lobby.leaveQueued = false;
                touch.clear();
                gateway.leaveRoom();
            }
        } else {
            lobby.leaveHot = 0f;
        }

        lobbyView.step(dt);

        if (lobby.readyQueued) {
            lobby.readyPress = Math.min(1f, lobby.readyPress + dt / WASH_UP);
            if (lobby.readyPress >= 1f) {
                lobby.readyQueued = false;
                lobby.readyReturning = true;
                if (isHost()) requestStart();
                else if (!pending("SET_READY")) setReady(!isSelfReady());
            }
        } else if (lobby.readyReturning) {
            lobby.readyPress = Math.max(0f, lobby.readyPress - dt / WASH_DOWN);
            if (lobby.readyPress <= 0f) {
                lobby.readyPress = 0f;
                lobby.readyReturning = false;
            }
        } else {
            lobby.readyPress = UiAnim.approach(lobby.readyPress, 0f, dt, 6f);
        }
    }

    private void advanceUiFrame(float dt) {
        drainCallbacksAndSyncPage();
        updateLobby(dt);
    }
    private void recordPress(String target) {
        pressTarget = target;
        pressAtMs = System.nanoTime() / 1_000_000L;
    }

    private boolean pressed(String target) {
        return target.equals(pressTarget) && System.nanoTime() / 1_000_000L - pressAtMs < UiTheme.PRESS_MS;
    }


    private String describe(RoomMember player) {
        String role = player.role() == null ? "-" : player.role().name();
        String ready = player.ready() ? "READY" : "not ready";
        String connection = ConnectionStates.CONNECTED.equals(player.connection()) ? "" : "   [" + player.connection() + "]";
        // The lobby column has ~300 px: the id is noise, role and state are the useful facts.
        return role + "  /  " + ready + connection;
    }



    /** One scale for every CTA word, measured against the longest one, so text never shifts. */

    private static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }

    /** One faded caption under the action button. */

    /** One compact row under the minimap: grey label, white value, same baseline. */

    /** White rounded plate: a grey caption over a dark value, both centred. */

    /** One grey label followed by a white value on the same line; the gap follows the label. */


    // ---------------------------------------------------------------- helpers



    private void button(float x, float y, float w, float h, boolean highlight) {
        button(x, y, w, h, highlight, true);
    }

    private void button(float x, float y, float w, float h, boolean highlight, boolean enabled) {
        Color color;
        if (!enabled) color = new Color(0.07f, 0.11f, 0.16f, 1f);
        else if (highlight) color = new Color(0.14f, 0.40f, 0.47f, 1f);
        else color = new Color(0.10f, 0.18f, 0.26f, 1f);
        shapes.setColor(color);
        shapes.rect(x, y, w, h);
    }

    // ---- package-private test seams --------------------------------------------------------

    void configureForTest(DataFiles testData, boolean lan, boolean field) {
        this.data = testData;
        this.mode = lan ? Mode.LAN : Mode.OFFLINE;
        this.fieldMode = field;
        this.shownPage = page();
    }

    void tapConnectForTest() {
        if (curtain.busy() || editorOpen) return;
        reactToTap(UiHitTest.CONNECT_GO);
    }

    void tapCreateForTest() {
        if (curtain.busy() || editorOpen) return;
        reactToTap(UiHitTest.CONNECT_CREATE);
    }

    void tapGameForTest() {
        if (curtain.busy() || editorOpen) return;
        reactToTap(UiHitTest.CONNECT_GAME);
    }

    void tapModeForTest() {
        if (curtain.busy() || editorOpen) return;
        reactToTap(UiHitTest.CONNECT_MODE);
    }

    void tapLeaveForTest() {
        if (curtain.busy() || editorOpen) return;
        reactToTap(UiHitTest.LEAVE);
    }

    void stepHeadlessForTest(float dt) {
        advanceUiFrame(dt);
        if (gateway instanceof FakeGateway) ((FakeGateway) gateway).advance(dt);
    }

    String connectionStateForTest() { return connectionState; }
    String errorTextForTest() { return errorText; }
    String shownPageForTest() { return shownPage == null ? null : shownPage.name(); }
    String targetPageForTest() { return page().name(); }

}
