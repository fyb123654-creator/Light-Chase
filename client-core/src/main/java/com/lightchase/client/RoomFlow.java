package com.lightchase.client;

import com.lightchase.contracts.ClientGateway;
import com.lightchase.contracts.GameMode;
import com.lightchase.contracts.RoomInfo;

import java.util.Locale;

/**
 * The V3 room-entry state: which mode a host creates, whether the next CONNECT joins or creates,
 * and the authoritative mode/host the server announced through {@code GatewayListener.onRoomInfo}.
 *
 * <p>Mode belongs to the room, not to the client: after {@code ROOM_INFO} arrives its mode wins
 * over the local selection, so a joining player sees exactly the host's room even though they never
 * picked a mode themselves. That single rule is what decides whether the match page is the classic
 * grid/joystick or the real-world field view.
 *
 * <p>The class is deliberately free of libGDX and of the network: it only decides what to send and
 * what to believe, which is what makes the create/join/info/routing rules unit-testable.
 */
final class RoomFlow {

    /** What the next CONNECT press does on the server. */
    enum Entry { JOIN, CREATE }

    /** Which in-match presentation a room's mode needs. */
    enum MatchPresentation { CLASSIC_GRID, FIELD }

    /** The offline fixture's room code; joining it is the pre-V3 default. */
    static final String DEFAULT_JOIN_ROOM = "DEMO";

    /** Server rule: {@code [A-Z0-9]{1,8}}. Six digits is what CREATE_ROOM generates. */
    static final int MAX_ROOM_ID_LENGTH = 8;

    private GameMode selectedMode = GameMode.CLASSIC;
    private Entry entry = Entry.JOIN;
    private String joinRoomId = DEFAULT_JOIN_ROOM;
    private RoomInfo roomInfo;
    private boolean createSent;

    // ------------------------------------------------------------------ mode choice

    GameMode selectedMode() {
        return selectedMode;
    }

    void selectMode(GameMode mode) {
        if (mode != null) selectedMode = mode;
    }

    void toggleMode() {
        selectedMode = selectedMode == GameMode.REAL_WORLD ? GameMode.CLASSIC : GameMode.REAL_WORLD;
    }

    /** What the connect page's mode control says. */
    String gameModeLabel() {
        return "GAME MODE  " + selectedMode.name();
    }

    // ------------------------------------------------------------------ entry choice

    /** The player pressed CONNECT: join the typed room code. */
    void armJoin(String typedRoomId) {
        entry = Entry.JOIN;
        joinRoomId = typedRoomId == null ? "" : typedRoomId;
        createSent = false;
    }

    /** The player pressed CREATE ROOM: the server will generate the room number. */
    void armCreate() {
        entry = Entry.CREATE;
        createSent = false;
    }

    boolean creating() {
        return entry == Entry.CREATE;
    }

    String joinRoomIdText() {
        return joinRoomId;
    }

    /**
     * The typed room code in the form the server accepts, or {@code null} when it is not a legal
     * JOIN_ROOM id. Trimming and upper-casing here is the same normalisation the gateway applies.
     */
    String joinRoomIdOrNull() {
        String id = joinRoomId == null ? "" : joinRoomId.trim().toUpperCase(Locale.ROOT);
        if (id.isEmpty() || id.length() > MAX_ROOM_ID_LENGTH) return null;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (!(c >= 'A' && c <= 'Z') && !(c >= '0' && c <= '9')) return null;
        }
        return id;
    }

    /**
     * Called immediately after {@code gateway.connect(...)}. The gateway stages a create request
     * until WELCOME and then sends CREATE_ROOM instead of the automatic JOIN_ROOM, so the mode is
     * chosen before the server ever picks a room. Sends at most once per armed request.
     */
    boolean requestCreateAfterConnect(ClientGateway gateway) {
        if (gateway == null || entry != Entry.CREATE || createSent) return false;
        createSent = true;
        gateway.createRoom(selectedMode);
        return true;
    }

    // ------------------------------------------------------------------ server truth

    /** Stores the descriptor announced for the current room; {@code null} clears it. */
    void onRoomInfo(RoomInfo info) {
        roomInfo = info;
    }

    RoomInfo roomInfo() {
        return roomInfo;
    }

    /** The mode that governs the current room: the server's word once it has spoken. */
    GameMode roomMode() {
        if (roomInfo != null && roomInfo.mode != null) return roomInfo.mode;
        return selectedMode;
    }

    /** The server-generated room number, or {@code null} before ROOM_INFO. */
    String roomId() {
        return roomInfo == null ? null : roomInfo.roomId;
    }

    String hostPlayerId() {
        return roomInfo == null ? null : roomInfo.hostPlayerId;
    }

    boolean isHost(String selfPlayerId) {
        return roomInfo != null && selfPlayerId != null && selfPlayerId.equals(roomInfo.hostPlayerId);
    }

    // ------------------------------------------------------------------ routing

    /**
     * The one mode-to-page rule. A missing mode is a classic room: the classic wire predates
     * modes, so old CLASSIC rooms (and the offline fixture) must keep the classic presentation.
     */
    static MatchPresentation presentationOf(GameMode mode) {
        return mode == GameMode.REAL_WORLD ? MatchPresentation.FIELD : MatchPresentation.CLASSIC_GRID;
    }

    MatchPresentation presentation() {
        return presentationOf(roomMode());
    }

    /** True when the running match must use the field view instead of the classic grid. */
    boolean fieldMatch() {
        return presentation() == MatchPresentation.FIELD;
    }

    /** The lobby's top-right line: authoritative mode plus whether this player is the host. */
    String lobbyModeLabel(String selfPlayerId) {
        String label = "MODE  " + roomMode().name();
        if (roomInfo == null) return label;
        return label + (isHost(selfPlayerId) ? "  \u00b7  HOST YOU" : "  \u00b7  HOST OPPONENT");
    }

    // ------------------------------------------------------------------ lifecycle

    /** A new session starts with no authoritative room. The chosen mode and typed code stay. */
    void clearSession() {
        entry = Entry.JOIN;
        roomInfo = null;
        createSent = false;
    }
}
