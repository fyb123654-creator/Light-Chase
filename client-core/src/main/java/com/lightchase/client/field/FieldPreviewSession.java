package com.lightchase.client.field;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeGatewayListener;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.PlayerView;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs one publish cycle without a server: the draft goes through the gateway the real client will
 * use, the gateway raises the room, and the room lands in {@link FieldClientState}.
 *
 * <p>The point is the seam, not the shortcut. When B's gateway is injected, the page keeps calling
 * {@link #publish} and everything downstream - the room, the revision check, the frame acceptance -
 * is already the production path.
 */
public final class FieldPreviewSession implements ModeGatewayListener {

    private final FakeModeGateway gateway = new FakeModeGateway();
    private final FieldClientState client = new FieldClientState();
    private final List<String> controlLog = new ArrayList<>();

    /** Publishes a draft and leaves the session ready for a first snapshot. */
    public boolean publish(FieldMapDraft draft, FieldRules rules) {
        if (!FieldMapChecks.problems(draft, rules).isEmpty()) {
            // A floor the rules would refuse is never published: the server would reject it, and a
            // preview that shows it working would teach the host the wrong thing.
            return false;
        }
        FieldMap map = new FieldMap(draft, "preview", new FieldGeometry(List.of()));
        gateway.seedMap(map, rules);
        gateway.connect(new ConnectionOptions("preview", 0, FakeModeGateway.ROOM_ID,
                "preview", "hash", "hash"), this);
        gateway.setMode(GameMode.FIELD);
        gateway.submitMap(0, draft);
        if (client.map() == null) {
            return false;
        }
        gateway.startMatch("m-preview");
        return client.isField() && client.hasMap();
    }

    /** Sends one snapshot the way the server would, stamped with the current revision. */
    public boolean pushView(com.lightchase.contracts.field.FieldPlayerView view) {
        gateway.emitFieldView(view);
        return client.view() != null;
    }

    public FieldClientState client() {
        return client;
    }

    /** The control callbacks seen so far, in order, for the page to show or assert on. */
    public List<String> controlLog() {
        return List.copyOf(controlLog);
    }

    // ---- ModeGatewayListener ---------------------------------------------------------------

    @Override
    public void onSession(SessionInfo session) {
        // The preview has one local player; nothing to reconcile.
    }

    @Override
    public void onControl(ControlStatus status) {
        controlLog.add(status.action + ":" + status.state);
    }

    @Override
    public void onConnection(ConnectionStatus status) {
        // A preview connection is always up; a drop would be a bug in the double.
    }

    @Override
    public void onRoom(ModeRoomState room) {
        client.applyRoom(room);
    }

    @Override
    public void onClassicView(PlayerView view) {
        // Classic frames are not part of a field preview.
    }

    @Override
    public void onFieldView(com.lightchase.contracts.field.FieldSnapshot snapshot) {
        client.applySnapshot(snapshot);
    }

    @Override
    public void onResult(MatchResult result) {
        // The preview never finishes a match.
    }

    @Override
    public void onError(GatewayError error) {
        controlLog.add("error:" + error.code);
    }

    /** Convenience for tests: the role the preview plays. */
    public Role role() {
        return Role.THIEF;
    }
}
