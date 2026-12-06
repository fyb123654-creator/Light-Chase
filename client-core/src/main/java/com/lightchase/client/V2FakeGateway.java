package com.lightchase.client;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomPlayer;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.v2.ActionState;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.ActorPose;
import com.lightchase.contracts.v2.ClientGateway;
import com.lightchase.contracts.v2.GatewayListener;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.InteractionBlock;
import com.lightchase.contracts.v2.InteractionView;
import com.lightchase.contracts.v2.ItemInstance;
import com.lightchase.contracts.v2.ItemType;
import com.lightchase.contracts.v2.Motion;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.ThiefPrivate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A scripted v2 gateway: it drives the shared snapshots without a server, so the match screen and
 * its input can be developed and asserted before the real engine is connected.
 *
 * <p>It is a test double, not a rule implementation: it never decides what a mark, a shield or a
 * portal means. It only mirrors the inventory it was seeded with and answers a use request by
 * checking the slot and the expected instance id, which is the one thing the client must get right.
 */
final class V2FakeGateway implements ClientGateway {

    static final String MATCH_ID = "m-ext-001";

    /** One recorded use request, in the order it was sent. */
    record Use(int slot, String expectedItemId) {}

    private final List<ItemInstance> inventory = new ArrayList<>();
    private final List<Use> uses = new ArrayList<>();
    private final List<InputFrame> inputs = new ArrayList<>();

    private GatewayListener listener;
    private Role role = Role.THIEF;
    private long actionId = 0;
    private long tick = 300;
    private boolean inMatch;

    /** Seeds the two-slot inventory; pass the same type twice to get two identical items. */
    V2FakeGateway withInventory(ItemInstance... items) {
        inventory.clear();
        Collections.addAll(inventory, items);
        return this;
    }

    /** The two same-type shields the shared snapshot uses. */
    static V2FakeGateway twoShields() {
        return new V2FakeGateway().withInventory(
                new ItemInstance("S1", ItemType.SHIELD),
                new ItemInstance("S2", ItemType.SHIELD));
    }

    List<Use> uses() {
        return Collections.unmodifiableList(uses);
    }

    List<InputFrame> inputs() {
        return Collections.unmodifiableList(inputs);
    }

    InputFrame lastInput() {
        return inputs.isEmpty() ? null : inputs.get(inputs.size() - 1);
    }

    boolean inMatch() {
        return inMatch;
    }

    @Override
    public void connect(ConnectionOptions options, GatewayListener listener) {
        this.listener = listener;
        listener.onConnection(new ConnectionStatus("CONNECTED", null));
        listener.onSession(new SessionInfo("s-fake", playerId()));
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void selectRole(Role role) {
        this.role = role;
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void setReady(boolean ready) {
        if (!ready) {
            emitRoom(RoomPhase.LOBBY);
            return;
        }
        emitRoom(RoomPhase.COUNTDOWN);
        emitRoom(RoomPhase.RUNNING);
        inMatch = true;
        emitView();
    }

    @Override
    public void submitInput(InputFrame frame) {
        inputs.add(frame);
    }

    /**
     * Answers a use request the way the contract does: a wrong instance id fails and the slot keeps
     * its item, a matching one consumes it and the next snapshot shows the slot empty.
     */
    @Override
    public void useItem(int slot, String expectedItemId) {
        if (listener == null) {
            return;
        }
        long id = ++actionId;
        listener.onAction(new ActionStatus(MATCH_ID, id, slot, expectedItemId,
                ActionState.PENDING, null, null));

        boolean inRange = slot >= 0 && slot < inventory.size();
        boolean matches = inRange && inventory.get(slot).itemId().equals(expectedItemId);
        if (!matches) {
            listener.onAction(new ActionStatus(MATCH_ID, id, slot, expectedItemId,
                    ActionState.FAILED, "ITEM_MISMATCH", null));
            return;
        }
        uses.add(new Use(slot, expectedItemId));
        inventory.remove(slot);
        listener.onAction(new ActionStatus(MATCH_ID, id, slot, expectedItemId,
                ActionState.SUCCEEDED, null, tick));
        emitView();
    }

    @Override
    public void returnToLobby() {
        inMatch = false;
        listener.onControl(new ControlStatus("r-1", "RETURN_LOBBY", ControlStatus.State.SUCCEEDED, null));
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void leaveRoom() {
        inMatch = false;
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void background() {
        // Nothing to release in the double.
    }

    @Override
    public void close() {
        inMatch = false;
        if (listener != null) {
            listener.onConnection(new ConnectionStatus("DISCONNECTED", null));
        }
    }

    // ---- scripted traffic ----------------------------------------------------------------

    private String playerId() {
        return role == Role.THIEF ? "p-thief" : "p-police";
    }

    private void emitRoom(RoomPhase phase) {
        if (listener == null) {
            return;
        }
        List<RoomPlayer> players = List.of(
                new RoomPlayer(playerId(), role, phase != RoomPhase.LOBBY, "CONNECTED", false));
        listener.onRoom(new RoomState("DEMO", 0, phase, "extension-v2", "hash", "hash",
                phase == RoomPhase.RUNNING ? MATCH_ID : null, 0, players));
    }

    private void emitView() {
        if (listener != null) {
            listener.onView(view());
        }
    }

    /** A minimal but complete role view; only the fields this milestone displays are populated. */
    PlayerView view() {
        boolean thief = role == Role.THIEF;
        ActorPose self = new ActorPose(playerId(), 2.0, 2.0, 0.0, null, null, Motion.GROUND);
        ThiefPrivate priv = thief
                ? new ThiefPrivate(null, Protection.INVISIBLE, 150, 450, 420,
                        List.of(), List.of(), null)
                : null;
        return new PlayerView(MATCH_ID, tick++, 10000L, 20, role, 5100, 1, 0, false,
                self, null, List.of(), priv,
                new ArrayList<>(inventory), List.of(),
                new InteractionView(null, null, 0, 0, false, InteractionBlock.NONE),
                List.of(), List.of(), List.of(), List.of());
    }

    MatchResult lastResult() {
        return null;
    }

    GatewayError lastError() {
        return null;
    }
}
