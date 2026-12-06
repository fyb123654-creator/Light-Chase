package com.lightchase.client.field;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.InputFrame;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldIntentFrame;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeGateway;
import com.lightchase.contracts.field.ModeGatewayListener;
import com.lightchase.contracts.field.ModeRoomPlayer;
import com.lightchase.contracts.field.ModeRoomState;

import java.util.ArrayList;
import java.util.List;

/**
 * A scripted room for the field UI: it keeps the room state a server would keep, records what the
 * screen sends, and lets a test inject snapshots.
 *
 * <p>It is not a rules engine and not a validator. It accepts what it is given and only enforces the
 * one thing the client is responsible for: a submitted map must be based on the field revision the
 * client last saw, otherwise the room rejects it the way the server would.
 */
final class FakeModeGateway implements ModeGateway {

    public static final String ROOM_ID = "R-FIELD";
    static final String LOCAL_PLAYER = "p-self";
    static final String HOST_PLAYER = "p-self";

    private final List<FieldPoseFrame> poses = new ArrayList<>();
    private final List<FieldIntentFrame> intents = new ArrayList<>();
    private final List<InputFrame> classicInputs = new ArrayList<>();
    private final List<FieldMapDraft> submittedDrafts = new ArrayList<>();

    private ModeGatewayListener listener;
    private FieldMap seededMap;
    private FieldRules seededRules;
    private Role role = Role.POLICE;
    private boolean ready;
    private GameMode mode = GameMode.CLASSIC;
    private long fieldRevision;
    private long roomRevision;
    private FieldMap publishedMap;

    /** A map the fake may publish when a draft is submitted; without it a submit is rejected. */
    public FakeModeGateway seedMap(FieldMap map, FieldRules rules) {
        this.seededMap = map;
        this.seededRules = rules;
        return this;
    }

    // ---- what the screen sent --------------------------------------------------------------

    List<FieldPoseFrame> poses() {
        return List.copyOf(poses);
    }

    List<FieldIntentFrame> intents() {
        return List.copyOf(intents);
    }

    List<InputFrame> classicInputs() {
        return List.copyOf(classicInputs);
    }

    List<FieldMapDraft> submittedDrafts() {
        return List.copyOf(submittedDrafts);
    }

    FieldPoseFrame lastPose() {
        return poses.isEmpty() ? null : poses.get(poses.size() - 1);
    }

    FieldIntentFrame lastIntent() {
        return intents.isEmpty() ? null : intents.get(intents.size() - 1);
    }

    ModeRoomState room() {
        return room(RoomPhase.LOBBY);
    }

    long fieldRevision() {
        return fieldRevision;
    }

    // ---- ModeGateway -----------------------------------------------------------------------

    @Override
    public void connect(ConnectionOptions options, ModeGatewayListener listener) {
        this.listener = listener;
        listener.onConnection(new ConnectionStatus("CONNECTED", null));
        listener.onSession(new SessionInfo("s-fake", LOCAL_PLAYER));
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void setMode(GameMode mode) {
        this.mode = mode;
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void submitMap(long baseFieldRevision, FieldMapDraft draft) {
        submittedDrafts.add(draft);
        if (seededMap == null) {
            failControl("SUBMIT_MAP", "MAP_NOT_AVAILABLE");
            return;
        }
        if (baseFieldRevision != fieldRevision) {
            // What the server does when the host edits a stale draft.
            failControl("SUBMIT_MAP", "STALE_FIELD_REVISION");
            return;
        }
        fieldRevision++;
        publishedMap = new FieldMap(draft, "hash-" + fieldRevision,
                new FieldGeometry(List.of()));
        listener.onControl(new ControlStatus("c-" + fieldRevision, "SUBMIT_MAP",
                ControlStatus.State.SUCCEEDED, null));
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void selectRole(Role role) {
        this.role = role;
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void setReady(boolean ready) {
        this.ready = ready;
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void submitFieldPose(FieldPoseFrame frame) {
        poses.add(frame);
    }

    @Override
    public void submitFieldIntent(FieldIntentFrame frame) {
        intents.add(frame);
    }

    @Override
    public void submitClassicInput(InputFrame frame) {
        classicInputs.add(frame);
    }

    @Override
    public void returnToLobby() {
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void leaveRoom() {
        emitRoom(RoomPhase.LOBBY);
    }

    @Override
    public void background() {
        // Nothing to release in a double.
    }

    @Override
    public void close() {
        if (listener != null) {
            listener.onConnection(new ConnectionStatus("DISCONNECTED", null));
        }
    }

    // ---- scripted traffic ------------------------------------------------------------------

    /** Pushes a snapshot the way the server would, tagged with the current revision. */
    public void emitFieldView(FieldPlayerView view) {
        if (listener != null) {
            listener.onFieldView(new FieldSnapshot(1000L, 5L, view));
        }
    }

    void emitClassicView(PlayerView view) {
        if (listener != null) {
            listener.onClassicView(view);
        }
    }

    void emitResult(MatchResult result) {
        if (listener != null) {
            listener.onResult(result);
        }
    }

    void emitError(String code) {
        if (listener != null) {
            listener.onError(new GatewayError(code, null, true, null));
        }
    }

    /** Moves the room to RUNNING and publishes the current match id. */
    public void startMatch(String matchId) {
        emitRoom(RoomPhase.RUNNING, matchId);
    }

    private void failControl(String action, String code) {
        if (listener != null) {
            listener.onControl(new ControlStatus("c-fail", action,
                    ControlStatus.State.FAILED, code));
        }
    }

    private void emitRoom(RoomPhase phase) {
        emitRoom(phase, null);
    }

    private void emitRoom(RoomPhase phase, String matchId) {
        if (listener == null) {
            return;
        }
        listener.onRoom(room(phase, matchId));
    }

    private ModeRoomState room(RoomPhase phase) {
        return room(phase, null);
    }

    private ModeRoomState room(RoomPhase phase, String matchId) {
        ModeRoomPlayer me = new ModeRoomPlayer(LOCAL_PLAYER, role, ready, "CONNECTED", false, null);
        return new ModeRoomState(ROOM_ID, ++roomRevision, phase, mode, HOST_PLAYER, 1,
                fieldRevision, "classic", "h1", "h2",
                mode == GameMode.FIELD ? publishedMap : null,
                seededRules, matchId, 0, List.of(me));
    }
}
