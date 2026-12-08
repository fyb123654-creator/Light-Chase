package com.lightchase.client;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.viewport.Viewport;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomPlayer;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.EffectView;
import com.lightchase.contracts.v2.GatewayListener;
import com.lightchase.contracts.v2.GroundCard;
import com.lightchase.contracts.v2.GroundItem;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.ItemInstance;
import com.lightchase.contracts.v2.ItemType;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.data.V2DataFiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;

/**
 * The v2 screen: connect, lobby, match and result in one page. It is opened from the classic
 * connect page (V2 MATCH) or with F7, owns its own {@code contracts.v2.ClientGateway}, and never
 * touches the v1 gateway/state machine.
 */
final class V2Page {

    private static final float ENTRY_W = 210f;
    private static final float ENTRY_H = 44f;
    private static final float ENTRY_TOP = 596f;
    private static final float ROLE_W = 430f;
    private static final float ROLE_H = 70f;
    private static final long BANNER_MS = 2400L;

    private final Supplier<com.lightchase.contracts.v2.ClientGateway> gatewayFactory;
    private final ConcurrentLinkedQueue<Runnable> callbacks = new ConcurrentLinkedQueue<>();
    private final V2ClientState state = new V2ClientState();
    private final MatchHudV2 hud = new MatchHudV2();
    private final Color scratch = new Color();

    private V2DataFiles data;
    private String dataError = "";
    private V2WorldLayer world;
    private com.lightchase.contracts.v2.ClientGateway gateway;
    private boolean active;
    private boolean demo;
    private boolean connecting;
    private String host = "10.0.2.2";
    private String port = "8080";
    private String room = "DEMO";
    private String message = "";
    private long messageUntil;
    private String banner = "";
    private long bannerUntil;
    private boolean interactionHeld;
    private int interactionPointer = -1;
    private boolean dropPressed;
    private V2ClientState.Stage lastStage = V2ClientState.Stage.CONNECT;

    private final GatewayListener listener = new GatewayListener() {
        @Override public void onSession(SessionInfo session) {
            post(() -> state.onSession(session));
        }

        @Override public void onControl(ControlStatus status) {
            post(() -> {
                state.onControl(status);
                if (status != null) {
                    connecting = false;
                }
            });
        }

        @Override public void onConnection(ConnectionStatus status) {
            post(() -> {
                state.onConnection(status);
                if (status != null && (ConnectionStates.CLOSED.equals(status.state)
                        || ConnectionStates.DISCONNECTED.equals(status.state))) {
                    connecting = false;
                }
            });
        }

        @Override public void onRoom(RoomState roomState) {
            post(() -> {
                state.onRoom(roomState);
                if (roomState != null && roomState.phase == RoomPhase.RUNNING) {
                    primeInput();
                }
            });
        }

        @Override public void onView(PlayerView view) {
            post(() -> state.onView(view));
        }

        @Override public void onResult(MatchResult result) {
            post(() -> state.onResult(result));
        }

        @Override public void onError(GatewayError error) {
            post(() -> {
                state.onError(error);
                connecting = false;
            });
        }

        @Override public void onAction(ActionStatus status) {
            post(() -> state.onAction(status));
        }
    };

    V2Page(Supplier<com.lightchase.contracts.v2.ClientGateway> gatewayFactory) {
        this.gatewayFactory = gatewayFactory;
    }

    boolean active() {
        return active;
    }

    void toggle() {
        if (active) {
            closePage();
        } else {
            ensureData();
            state.reset();
            demo = false;
            connecting = false;
            active = true;
            lastStage = V2ClientState.Stage.CONNECT;
        }
    }

    void pause() {
        if (active && gateway != null) {
            gateway.background();
        }
    }

    void resume() {
        // The page keeps its own state; nothing has to be rebuilt here.
    }

    void dispose() {
        closeGateway();
    }

    void update(float delta) {
        Runnable next;
        while ((next = callbacks.poll()) != null) {
            next.run();
        }
        if (active && demo && gateway instanceof V2DemoGateway) {
            ((V2DemoGateway) gateway).advance((long) (Math.max(0f, delta) * 1000f));
        }
        V2ClientState.Stage stage = state.stage();
        if (stage != lastStage) {
            if (stage == V2ClientState.Stage.MATCH) {
                hud.reset();
            }
            if (stage != V2ClientState.Stage.MATCH) {
                interactionHeld = false;
                interactionPointer = -1;
                dropPressed = false;
            }
            lastStage = stage;
        }
        String cue = state.consumeTransitCue();
        if (cue != null) {
            banner = "PORTAL STARTED " + cue;
            bannerUntil = nowMs() + BANNER_MS;
        }
        if (stage == V2ClientState.Stage.MATCH && gateway != null && state.connected()) {
            Double aim = state.role() == Role.POLICE ? hud.stick().aimRad() : null;
            InputFrame frame = state.frame(hud.stick().moveX(), hud.stick().moveY(),
                    aim, interactionHeld, dropPressed);
            gateway.submitInput(frame);
            dropPressed = false;
        } else {
            dropPressed = false;
        }
    }

    void touchDown(int pointer, float x, float y, float worldWidth) {
        if (active) {
            press(pointer, x, y, worldWidth);
        }
    }

    void touchDragged(int pointer, float x, float y, float worldWidth) {
        if (active) {
            drag(pointer, x, y, worldWidth);
        }
    }

    void touchUp(int pointer) {
        if (active) {
            release(pointer);
        }
    }

    void touchCancelled(int pointer) {
        if (active) {
            release(pointer);
        }
    }

    void draw(ShapeRenderer shapes, Batch batch, UiFonts fonts, Viewport ui) {
        if (!active) {
            return;
        }
        float w = ui.getWorldWidth();
        ui.apply();
        shapes.setProjectionMatrix(ui.getCamera().combined);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(UiTheme.BG);
        shapes.rect(0, 0, w, UiTheme.H);

        V2ClientState.Stage stage = state.stage();
        if (stage == V2ClientState.Stage.MATCH) {
            if (world != null && state.view() != null) {
                world.draw(shapes, state.view(), w);
            }
            drawMatchShapes(shapes, w);
        } else {
            PageChrome.Spec spec = spec(w);
            PageChrome.drawSurfaces(shapes, ui, spec);
            if (stage == V2ClientState.Stage.LOBBY) {
                drawRoleCards(shapes);
            }
        }
        shapes.end();

        batch.setProjectionMatrix(ui.getCamera().combined);
        batch.begin();
        if (stage == V2ClientState.Stage.MATCH) {
            drawMatchText(batch, fonts, w);
        } else {
            PageChrome.drawText(batch, fonts, ui, spec(w));
            if (stage == V2ClientState.Stage.LOBBY) {
                drawRoleText(batch, fonts);
            }
            String footer = footer();
            if (!footer.isEmpty()) {
                UiDraw.text(batch, fonts.mono, UiDraw.fit(fonts.mono, footer, w - 2 * UiTheme.MARGIN, 1f),
                        UiTheme.MARGIN, 686f, UiTheme.ACCENT, 1f);
            }
        }
        batch.end();
    }

    // ---------------------------------------------------------------- page specification

    private PageChrome.Spec spec(float w) {
        V2ClientState.Stage stage = state.stage();
        if (stage == V2ClientState.Stage.LOBBY) {
            RoomState roomState = state.room();
            RoomPlayer self = state.selfPlayer();
            List<PageChrome.Chip> chips = new ArrayList<>();
            chips.add(new PageChrome.Chip("ROOM", roomState == null ? room : roomState.roomId));
            chips.add(new PageChrome.Chip("PHASE", roomState == null ? "-" : roomState.phase.name()));
            chips.add(new PageChrome.Chip("YOU", state.role() == null ? "-" : state.role().name()));
            boolean ready = self != null && self.ready;
            return new PageChrome.Spec("LIGHT \u00b7 CHASE", "V2 LOBBY", chips,
                    ready ? "CANCEL" : "READY", state.role() != null,
                    "LEAVE", "CLOSE", "");
        }
        if (stage == V2ClientState.Stage.RESULT) {
            MatchResult result = state.result();
            List<PageChrome.Chip> chips = new ArrayList<>();
            chips.add(new PageChrome.Chip("WINNER", result == null || result.winner == null
                    ? "NONE" : result.winner.name()));
            chips.add(new PageChrome.Chip("REASON", result == null ? "-" : result.reason.name()));
            chips.add(new PageChrome.Chip("TICKS", result == null ? "-" : Long.toString(result.finalTick)));
            return new PageChrome.Spec("LIGHT \u00b7 CHASE", "V2 RESULT", chips,
                    "LOBBY", true, "LEAVE", "CLOSE", "");
        }
        List<PageChrome.Chip> chips = new ArrayList<>();
        chips.add(new PageChrome.Chip("HOST", host));
        chips.add(new PageChrome.Chip("PORT", port));
        chips.add(new PageChrome.Chip("ROOM", room));
        return new PageChrome.Spec("LIGHT \u00b7 CHASE", "V2 CONNECTION", chips,
                connecting ? "..." : "CONNECT", data != null && !connecting, "LOCAL DEMO", "BACK", "");
    }

    private String footer() {
        if (!dataError.isEmpty()) {
            return dataError;
        }
        if (!state.error().isEmpty()) {
            return "ERROR  " + state.error();
        }
        if (!state.connection().isEmpty()) {
            String value = "STATUS  " + state.connection();
            if (!state.connectionReason().isEmpty()) {
                value += " - " + state.connectionReason();
            }
            return value;
        }
        if (!message.isEmpty() && nowMs() < messageUntil) {
            return message;
        }
        return "";
    }

    // ---------------------------------------------------------------- connect / lobby actions

    private void connect() {
        ensureData();
        if (data == null) {
            toast(dataError);
            return;
        }
        if (gatewayFactory == null) {
            toast("V2 GATEWAY NOT AVAILABLE");
            return;
        }
        closeGateway();
        state.reset();
        demo = false;
        gateway = gatewayFactory.get();
        if (gateway == null) {
            toast("V2 GATEWAY NOT AVAILABLE");
            return;
        }
        connecting = true;
        message = "CONNECTING " + host + ":" + port;
        messageUntil = nowMs() + 5000;
        gateway.connect(new ConnectionOptions(host, parsePort(), room.trim(), "v2-client",
                data.mapHash, data.configHash), listener);
    }

    private void primeInput() {
        if (gateway == null || state.role() == null) {
            return;
        }
        Double aim = state.role() == Role.POLICE ? 0.0 : null;
        gateway.submitInput(new InputFrame(0, 0, aim, false, false));
    }

    private void connectDemo() {        ensureData();
        if (data == null) {
            toast(dataError);
            return;
        }
        closeGateway();
        state.reset();
        demo = true;
        gateway = new V2DemoGateway();
        connecting = false;
        gateway.connect(new ConnectionOptions(host, parsePort(), room.trim(), "v2-demo",
                data.mapHash, data.configHash), listener);
    }

    private int parsePort() {
        try {
            int value = Integer.parseInt(port.trim());
            return value >= 1 && value <= 65535 ? value : 8080;
        } catch (NumberFormatException ignored) {
            return 8080;
        }
    }

    private void selectRole(Role role) {
        if (gateway != null) {
            gateway.selectRole(role);
        }
    }

    private void toggleReady() {
        if (gateway == null) {
            return;
        }
        RoomPlayer self = state.selfPlayer();
        gateway.setReady(self == null || !self.ready);
    }

    private void leaveRoom() {
        if (gateway != null) {
            gateway.leaveRoom();
        }
    }

    private void returnToLobby() {
        if (gateway != null) {
            gateway.returnToLobby();
        }
    }

    private void closePage() {
        closeGateway();
        active = false;
    }

    private void closeGateway() {
        if (gateway != null) {
            try {
                gateway.close();
            } catch (RuntimeException ignored) {
                // A failing close must not trap the page.
            }
            gateway = null;
        }
        demo = false;
        connecting = false;
        state.reset();
        hud.reset();
        interactionHeld = false;
        interactionPointer = -1;
        dropPressed = false;
        banner = "";
        lastStage = V2ClientState.Stage.CONNECT;
    }

    private void ensureData() {
        if (data != null || !dataError.isEmpty()) {
            return;
        }
        try {
            data = V2DataFiles.bundled();
            world = new V2WorldLayer(data.map, data.rules);
        } catch (RuntimeException ex) {
            dataError = "V2 DATA UNAVAILABLE";
            data = null;
            world = null;
        }
    }

    private void toast(String value) {
        message = value;
        messageUntil = nowMs() + 4000;
    }

    // ---------------------------------------------------------------- input

    private void press(int pointer, float x, float y, float w) {
        V2ClientState.Stage stage = state.stage();
        if (stage == V2ClientState.Stage.MATCH) {
            if (hud.press(pointer, x, y, w)) {
                return;
            }
            int slot = MatchHudV2.slotAt(x, y, w);
            if (slot != MatchHudV2.NONE) {
                useItem(slot);
                return;
            }
            if (V2MatchControls.inAction(x, y, w)) {
                interactionHeld = true;
                interactionPointer = pointer;
                return;
            }
            if (state.role() == Role.THIEF && V2MatchControls.inDrop(x, y, w)) {
                dropPressed = true;
                return;
            }
            if (V2MatchControls.inQuit(x, y, w)) {
                leaveRoom();
                closeGateway();
                return;
            }
            return;
        }
        if (stage == V2ClientState.Stage.CONNECT) {
            for (int i = 0; i < 3; i++) {
                if (insideChip(x, y, w, i)) {
                    editField(i);
                    return;
                }
            }
            if (insidePrimary(x, y)) {
                connect();
                return;
            }
            if (insideSecondary(x, y, 0)) {
                connectDemo();
                return;
            }
            if (insideSecondary(x, y, 1)) {
                closePage();
                return;
            }
            return;
        }
        if (stage == V2ClientState.Stage.LOBBY) {
            if (insideRoleCard(x, y, 0)) {
                selectRole(Role.POLICE);
                return;
            }
            if (insideRoleCard(x, y, 1)) {
                selectRole(Role.THIEF);
                return;
            }
            if (insidePrimary(x, y)) {
                toggleReady();
                return;
            }
            if (insideSecondary(x, y, 0)) {
                leaveRoom();
                return;
            }
            if (insideSecondary(x, y, 1)) {
                closePage();
                return;
            }
            return;
        }
        if (stage == V2ClientState.Stage.RESULT) {
            if (insidePrimary(x, y)) {
                returnToLobby();
                return;
            }
            if (insideSecondary(x, y, 0)) {
                leaveRoom();
                return;
            }
            if (insideSecondary(x, y, 1)) {
                closePage();
            }
        }
    }

    private void drag(int pointer, float x, float y, float w) {
        if (state.stage() == V2ClientState.Stage.MATCH) {
            hud.drag(pointer, x, y, w);
        }
    }

    private void release(int pointer) {
        hud.release(pointer);
        if (pointer == interactionPointer) {
            interactionHeld = false;
            interactionPointer = -1;
        }
    }

    private void useItem(int slot) {
        String expected = state.itemIdForSlot(slot);
        if (expected != null && gateway != null) {
            gateway.useItem(slot, expected);
        }
    }

    private void editField(int index) {
        String title;
        String value;
        String hint;
        if (index == 0) {
            title = "V2 SERVER HOST";
            value = host;
            hint = "10.0.2.2";
        } else if (index == 1) {
            title = "V2 SERVER PORT";
            value = port;
            hint = "8080";
        } else {
            title = "V2 ROOM";
            value = room;
            hint = "DEMO";
        }
        Gdx.input.getTextInput(new Input.TextInputListener() {
            @Override public void input(String text) {
                String clean = text == null ? "" : text.trim();
                if (clean.isEmpty()) {
                    return;
                }
                if (index == 0) {
                    host = clean;
                } else if (index == 1) {
                    port = clean;
                } else {
                    room = clean;
                }
            }

            @Override public void canceled() {
            }
        }, title, value, hint);
    }

    // ---------------------------------------------------------------- hit boxes

    private static boolean insideChip(float x, float y, float w, int index) {
        float left = PageChrome.chipLeft(w, 3, index);
        float top = PageChrome.chipTop();
        float bottom = UiTheme.H - top - PageChrome.CHIP_H;
        return x >= left && x <= left + PageChrome.CHIP_W
                && y >= bottom && y <= bottom + PageChrome.CHIP_H;
    }

    private static boolean insidePrimary(float x, float y) {
        float bottom = UiTheme.H - UiTheme.CTA_TOP - UiTheme.CTA_H;
        return x >= UiTheme.MARGIN && x <= UiTheme.MARGIN + UiTheme.CTA_W
                && y >= bottom && y <= bottom + UiTheme.CTA_H;
    }

    private static boolean insideSecondary(float x, float y, int index) {
        float left = PageChrome.secondaryLeft() + (index == 0 ? 0f : 196f);
        float width = index == 0 ? 132f : 78f;
        float bottom = UiTheme.H - UiTheme.CTA_TOP - UiTheme.CTA_H;
        return x >= left && x <= left + width
                && y >= bottom && y <= bottom + UiTheme.CTA_H;
    }

    private static boolean insideRoleCard(float x, float y, int index) {
        float top = UiTheme.COL1_TOP + 100f + index * 88f;
        float bottom = UiTheme.H - top - ROLE_H;
        return x >= UiTheme.MARGIN && x <= UiTheme.MARGIN + ROLE_W
                && y >= bottom && y <= bottom + ROLE_H;
    }

    // ---------------------------------------------------------------- role cards

    private void drawRoleCards(ShapeRenderer shapes) {
        Role selected = state.role();
        for (int i = 0; i < 2; i++) {
            Role role = i == 0 ? Role.POLICE : Role.THIEF;
            float top = UiTheme.COL1_TOP + 100f + i * 88f;
            float bottom = UiTheme.H - top - ROLE_H;
            shapes.setColor(selected == role ? UiTheme.TEXT : new Color(0.18f, 0.18f, 0.18f, 1f));
            ShapeKit.rounded(shapes, UiTheme.MARGIN, bottom, ROLE_W, ROLE_H, 14f,
                    selected == role ? UiTheme.TEXT : new Color(0.18f, 0.18f, 0.18f, 1f));
        }
    }

    private void drawRoleText(Batch batch, UiFonts fonts) {
        Role selected = state.role();
        for (int i = 0; i < 2; i++) {
            Role role = i == 0 ? Role.POLICE : Role.THIEF;
            float top = UiTheme.COL1_TOP + 100f + i * 88f;
            Color ink = selected == role ? UiTheme.ON_LIGHT : UiTheme.TEXT;
            UiDraw.text(batch, fonts.displayMid, role.name(), UiTheme.MARGIN + 28f,
                    top + 14f, ink, 1f);
            String caption = role == Role.POLICE
                    ? "flashlight / mark three times"
                    : "two slots / card / escape";
            UiDraw.text(batch, fonts.mono, caption, UiTheme.MARGIN + 28f, top + 44f,
                    selected == role ? UiTheme.ON_LIGHT : UiTheme.MUTED, 1f);
        }
    }

    // ---------------------------------------------------------------- match drawing

    private void drawMatchShapes(ShapeRenderer shapes, float w) {
        // Header strip so the words stay readable over the map.
        shapes.setColor(0f, 0f, 0f, 0.55f);
        shapes.rect(0, UiTheme.H - 150f, w, 150f);

        float stickCy = MatchHudV2.stickCy();
        shapes.setColor(1f, 1f, 1f, 0.10f);
        shapes.circle(MatchHudV2.leftStickCx(), stickCy, MatchHudV2.STICK_RADIUS, 48);
        if (state.role() == Role.POLICE) {
            shapes.circle(MatchHudV2.rightStickCx(w), stickCy, MatchHudV2.STICK_RADIUS, 48);
            shapes.setColor(1f, 0.86f, 0.55f, 0.45f);
            Double aim = hud.stick().aimRad();
            float knobX = MatchHudV2.rightStickCx(w);
            float knobY = stickCy;
            if (aim != null) {
                knobX += (float) Math.cos(aim) * MatchHudV2.STICK_TRAVEL;
                knobY += (float) Math.sin(aim) * MatchHudV2.STICK_TRAVEL;
            }
            shapes.circle(knobX, knobY, MatchHudV2.STICK_RADIUS / 3f, 28);
        }
        shapes.setColor(1f, 1f, 1f, 0.30f);
        shapes.circle(MatchHudV2.leftStickCx() + hud.stick().moveX() * MatchHudV2.STICK_TRAVEL,
                stickCy + hud.stick().moveY() * MatchHudV2.STICK_TRAVEL,
                MatchHudV2.STICK_RADIUS / 3f, 28);

        for (int slot = 0; slot < ItemSlots.SLOTS; slot++) {
            float cx = MatchHudV2.slotCx(w, slot);
            float cy = MatchHudV2.slotCy();
            boolean empty = state.slots().empty(slot);
            shapes.setColor(empty ? new Color(1f, 1f, 1f, 0.08f)
                    : new Color(0.30f, 0.62f, 0.86f, state.slots().pending(slot) ? 0.35f : 0.75f));
            shapes.rect(cx - MatchHudV2.SLOT_SIZE / 2f, cy - MatchHudV2.SLOT_SIZE / 2f,
                    MatchHudV2.SLOT_SIZE, MatchHudV2.SLOT_SIZE);
        }

        shapes.setColor(interactionHeld ? new Color(0.85f, 0.85f, 0.85f, 0.9f)
                : new Color(1f, 1f, 1f, 0.18f));
        shapes.circle(V2MatchControls.actionCx(w), V2MatchControls.actionCy(),
                V2MatchControls.ACTION_RADIUS, 40);
        if (state.role() == Role.THIEF) {
            shapes.setColor(0.88f, 0.42f, 0.35f, 0.55f);
            shapes.circle(V2MatchControls.dropCx(w), V2MatchControls.actionCy(),
                    V2MatchControls.DROP_RADIUS, 32);
        }
        shapes.setColor(0.13f, 0.25f, 0.40f, 0.85f);
        shapes.rect(V2MatchControls.quitX(w),
                UiTheme.H - V2MatchControls.QUIT_TOP - V2MatchControls.QUIT_H,
                V2MatchControls.QUIT_W, V2MatchControls.QUIT_H);
    }

    private void drawMatchText(Batch batch, UiFonts fonts, float w) {
        PlayerView view = state.view();
        if (view == null) {
            UiDraw.text(batch, fonts.mono, "WAITING FOR THE FIRST SNAPSHOT",
                    UiTheme.MARGIN, 340f, UiTheme.TEXT, 1f);
            return;
        }
        float headerTop = 24f;
        UiDraw.text(batch, fonts.monoBig, "V2 MATCH", UiTheme.MARGIN, headerTop, UiTheme.ACCENT, 1f);
        String summary = "MARKS " + view.marks() + "/3   DELIVERED " + view.deliveredCount()
                + "/3   EXITS " + (view.exitsOpen() ? "OPEN" : "CLOSED")
                + "   TICK " + view.tick();
        UiDraw.text(batch, fonts.mono, UiDraw.fit(fonts.mono, summary, w * 0.5f, 1f),
                UiTheme.MARGIN, headerTop + 38f, UiTheme.TEXT, 1f);
        UiDraw.text(batch, fonts.mono, "QUIT", V2MatchControls.quitX(w) + 34f,
                V2MatchControls.QUIT_TOP + 12f, UiTheme.TEXT, 1f);

        float infoTop = 90f;
        List<EffectView> effects = view.effects();
        StringBuilder effectLine = new StringBuilder();
        for (EffectView effect : effects) {
            String label = V2MatchControls.effectLabel(effect, view.tick(),
                    data == null ? 30 : data.rules.tickRate());
            if (!label.isEmpty()) {
                if (effectLine.length() > 0) {
                    effectLine.append("   ");
                }
                effectLine.append(label);
            }
        }
        if (effectLine.length() > 0) {
            UiDraw.text(batch, fonts.mono, effectLine.toString(), UiTheme.MARGIN, infoTop,
                    UiTheme.TEXT, 1f);
        }
        if (view.role() == Role.THIEF && view.thief() != null) {
            String card = view.thief().card() == null ? "CARD -"
                    : "CARD " + view.thief().card().cardId() + " -> "
                    + view.thief().card().portalId();
            UiDraw.text(batch, fonts.mono, card, UiTheme.MARGIN, infoTop + 24f,
                    UiTheme.TEXT, 1f);
        }

        for (int slot = 0; slot < ItemSlots.SLOTS; slot++) {
            float cx = MatchHudV2.slotCx(w, slot);
            float cy = MatchHudV2.slotCy();
            if (!state.slots().empty(slot)) {
                UiDraw.text(batch, fonts.monoBold, V2MatchControls.itemInitial(state.slots().type(slot)),
                        cx - 10f, UiTheme.H - cy - 10f, UiTheme.TEXT, 0f);
            }
        }

        String action = actionLabel(view);
        float actionWidth = UiDraw.width(fonts.monoBold, action, 1f);
        boolean actionable = view.interaction() != null
                && (view.interaction().candidate() != null || view.interaction().active() != null);
        UiDraw.text(batch, fonts.monoBold, action,
                V2MatchControls.actionCx(w) - actionWidth / 2f,
                UiTheme.H - V2MatchControls.actionCy() - 12f,
                actionable ? UiTheme.ON_LIGHT : UiTheme.MUTED, 1f);
        if (view.role() == Role.THIEF) {
            UiDraw.text(batch, fonts.mono, "DROP", V2MatchControls.dropCx(w) - 22f,
                    UiTheme.H - V2MatchControls.actionCy() - 12f, UiTheme.TEXT, 1f);
        }

        if (banner != null && !banner.isEmpty() && nowMs() < bannerUntil) {
            float bannerWidth = UiDraw.width(fonts.monoBold, banner, 1f);
            UiDraw.text(batch, fonts.monoBold, banner, (w - bannerWidth) / 2f, 184f,
                    UiTheme.ACCENT, 1f);
        }
        String status = state.error().isEmpty() ? state.notice() : state.error();
        if (!status.isEmpty()) {
            UiDraw.text(batch, fonts.mono, UiDraw.fit(fonts.mono, status, w - 2 * UiTheme.MARGIN, 1f),
                    UiTheme.MARGIN, 156f, UiTheme.ACCENT, 1f);
        }
    }

    private String actionLabel(PlayerView view) {
        String itemWord = null;
        if (view.interaction() != null && view.interaction().candidate() != null
                && view.interaction().candidate().type() == com.lightchase.contracts.v2.InteractionType.PICKUP_ITEM) {
            String id = view.interaction().candidate().targetId();
            for (GroundItem item : view.groundItems()) {
                if (item.itemId().equals(id)) {
                    itemWord = V2MatchControls.itemWord(item.type());
                    break;
                }
            }
        }
        return V2MatchControls.interactionLabel(view.interaction(), itemWord);
    }

    // ---------------------------------------------------------------- thread marshalling

    private void post(Runnable runnable) {
        callbacks.add(runnable);
    }

    private static long nowMs() {
        return System.nanoTime() / 1_000_000L;
    }

    /** The rect used by the classic connect page for its V2 MATCH action, in bottom-up UI space. */
    static float entryLeft(float worldWidth) {
        return worldWidth - UiTheme.MARGIN - ENTRY_W;
    }

    static float entryBottom() {
        return UiTheme.H - ENTRY_TOP - ENTRY_H;
    }

    static float entryWidth() {
        return ENTRY_W;
    }

    static float entryHeight() {
        return ENTRY_H;
    }
}
