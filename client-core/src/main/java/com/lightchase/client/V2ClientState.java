package com.lightchase.client;

import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomPlayer;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.v2.ActionState;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.ItemInstance;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.TransitView;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Pure state of the v2 client page: everything the gateway reports and everything the page derives
 * from it, with no GDX types. Keeping it separate from {@link V2Page} is what lets the stage
 * machine, inventory mirror and transit cue be tested in a plain JVM test.
 */
final class V2ClientState {

    enum Stage { CONNECT, LOBBY, MATCH, RESULT }

    private SessionInfo session;
    private RoomState room;
    private PlayerView view;
    private MatchResult result;
    private String connection = ConnectionStates.DISCONNECTED;
    private String connectionReason = "";
    private String error = "";
    private String notice = "";
    private ControlStatus lastControl;
    private long lastViewTick = -1L;
    private String pendingTransitCue;
    private final Set<String> seenTransits = new HashSet<>();
    private final ItemSlots slots = new ItemSlots();

    void onSession(SessionInfo value) {
        session = value;
        if (value == null) {
            clearMatch();
            room = null;
        }
    }

    void onControl(ControlStatus status) {
        lastControl = status;
    }

    void onConnection(ConnectionStatus status) {
        if (status == null) {
            return;
        }
        connection = status.state == null ? ConnectionStates.DISCONNECTED : status.state;
        connectionReason = status.reason == null ? "" : status.reason;
    }

    void onRoom(RoomState value) {
        String previousMatch = room == null ? null : room.matchId;
        room = value;
        if (value == null) {
            clearMatch();
            return;
        }
        if (!Objects.equals(previousMatch, value.matchId)) {
            clearMatch();
        }
    }

    void onView(PlayerView value) {
        if (value == null) {
            return;
        }
        if (lastViewTick >= 0L && value.tick() < lastViewTick) {
            return;
        }
        lastViewTick = value.tick();
        view = value;
        slots.apply(value.inventory());
        for (TransitView transit : value.transits()) {
            if (seenTransits.add(transit.transitId())) {
                pendingTransitCue = transit.transitId();
            }
        }
    }

    void onResult(MatchResult value) {
        result = value;
    }

    void onAction(ActionStatus status) {
        if (status == null || status.state() == ActionState.PENDING) {
            return;
        }
        slots.resolved(status.slot());
        if (status.state() == ActionState.SUCCEEDED) {
            notice = "ITEM OK";
        } else if (status.code() != null && !status.code().isEmpty()) {
            notice = "ITEM " + status.code().replace('_', ' ');
        } else {
            notice = "ITEM " + status.state();
        }
    }

    void onError(GatewayError value) {
        if (value == null) {
            return;
        }
        error = value.code == null ? "ERROR" : value.code;
        if (value.message != null && !value.message.isEmpty()) {
            error += " - " + value.message;
        }
        slots.clearPending();
        if (!value.recoverable) {
            session = null;
            room = null;
            clearMatch();
        }
    }

    /** Consumes the one-shot police cue produced by the first snapshot that shows a transit. */
    String consumeTransitCue() {
        String value = pendingTransitCue;
        pendingTransitCue = null;
        return value;
    }

    Stage stage() {
        if (result != null) {
            return Stage.RESULT;
        }
        if (room != null && room.phase == RoomPhase.FINISHED) {
            return Stage.RESULT;
        }
        if (room != null && room.phase == RoomPhase.RUNNING) {
            return Stage.MATCH;
        }
        if (session != null && room != null) {
            return Stage.LOBBY;
        }
        return Stage.CONNECT;
    }

    Role role() {
        if (view != null) {
            return view.role();
        }
        RoomPlayer self = selfPlayer();
        return self == null ? null : self.role;
    }

    RoomPlayer selfPlayer() {
        if (room == null || session == null) {
            return null;
        }
        for (RoomPlayer player : room.players) {
            if (session.playerId.equals(player.playerId)) {
                return player;
            }
        }
        return null;
    }

    RoomPlayer opponentPlayer() {
        if (room == null || session == null) {
            return null;
        }
        for (RoomPlayer player : room.players) {
            if (!session.playerId.equals(player.playerId)) {
                return player;
            }
        }
        return null;
    }

    boolean connected() {
        return ConnectionStates.isSessionAlive(connection);
    }

    /**
     * Mirrors a slot press. Returns the expected instance id to send, or null when the slot is
     * empty, already pending or the page is not in a match.
     */
    String itemIdForSlot(int slot) {
        if (stage() != Stage.MATCH) {
            return null;
        }
        return slots.press(slot);
    }

    ItemSlots slots() {
        return slots;
    }

    InputFrame frame(double moveX, double moveY, Double aimRad, boolean interactHeld, boolean dropPressed) {
        double mx = clamp(moveX);
        double my = clamp(moveY);
        Double aim = role() == Role.POLICE ? aimRad : null;
        return new InputFrame(mx, my, aim, interactHeld, dropPressed);
    }

    SessionInfo session() {
        return session;
    }

    RoomState room() {
        return room;
    }

    PlayerView view() {
        return view;
    }

    MatchResult result() {
        return result;
    }

    String connection() {
        return connection;
    }

    String connectionReason() {
        return connectionReason;
    }

    String error() {
        return error;
    }

    String notice() {
        return notice;
    }

    ControlStatus lastControl() {
        return lastControl;
    }

    List<ItemInstance> inventory() {
        return view == null ? List.of() : view.inventory();
    }

    /** Clears the whole session; used when the page is closed or the socket is gone. */
    void reset() {
        session = null;
        room = null;
        clearMatch();
        connection = ConnectionStates.DISCONNECTED;
        connectionReason = "";
        error = "";
        notice = "";
        lastControl = null;
    }

    private void clearMatch() {
        view = null;
        result = null;
        lastViewTick = -1L;
        pendingTransitCue = null;
        seenTransits.clear();
        slots.apply(List.of());
    }

    private static double clamp(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(-1.0, Math.min(1.0, value));
    }
}
