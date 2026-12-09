package com.lightchase.network;

import static org.junit.Assert.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.ConfirmFieldSetup;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldPreviewStage;
import com.lightchase.contracts.field.FieldIntentFrame;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.FieldReady;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.MaterialOrigin;
import com.lightchase.contracts.field.ModeGatewayListener;
import com.lightchase.contracts.field.ModeRoomPlayer;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class ModeWebSocketClientGatewayTest {

    private static final class RecordingListener implements ModeGatewayListener {
        SessionInfo session;
        final List<ControlStatus> controls = new ArrayList<>();
        final List<ConnectionStatus> connections = new ArrayList<>();
        final List<ModeRoomState> rooms = new ArrayList<>();
        final List<PlayerView> classicViews = new ArrayList<>();
        final List<FieldSnapshot> fieldViews = new ArrayList<>();
        final List<MatchResult> results = new ArrayList<>();
        final List<GatewayError> errors = new ArrayList<>();

        @Override public void onSession(SessionInfo session) { this.session = session; }
        @Override public void onControl(ControlStatus status) { controls.add(status); }
        @Override public void onConnection(ConnectionStatus status) { connections.add(status); }
        @Override public void onRoom(ModeRoomState room) { rooms.add(room); }
        @Override public void onClassicView(PlayerView view) { classicViews.add(view); }
        @Override public void onFieldView(FieldSnapshot snapshot) { fieldViews.add(snapshot); }
        @Override public void onResult(MatchResult result) { results.add(result); }
        @Override public void onError(GatewayError error) { errors.add(error); }
    }

    @Test
    public void rejectsInvalidAddressAndGuardsDisconnectedOperations() {
        RecordingListener listener = new RecordingListener();
        ModeWebSocketClientGateway gateway = new ModeWebSocketClientGateway(() -> 1000L, 1000, 3000, 5000, 250, 0);

        gateway.connect(new ConnectionOptions("bad host!", 8080, "R1", "1.0", "mh", "ch"), listener);
        assertEquals(1, listener.errors.size());
        assertEquals("INVALID_ADDRESS", listener.errors.get(0).code);

        // Control actions before open produce NOT_CONNECTED lifecycle without throwing.
        gateway.setMode(GameMode.FIELD);
        gateway.confirmFieldSetup(new ConfirmFieldSetup(FieldPreviewStage.BOUNDARY));
        gateway.restartFieldDraw();
        assertTrue(listener.controls.stream().anyMatch(
                c -> "SET_MODE".equals(c.action) && c.state == ControlStatus.State.FAILED));
        assertTrue(listener.controls.stream().anyMatch(
                c -> "CONFIRM_FIELD_SETUP".equals(c.action) && c.state == ControlStatus.State.FAILED));
        assertTrue(listener.controls.stream().anyMatch(
                c -> "RESTART_FIELD_DRAW".equals(c.action) && c.state == ControlStatus.State.FAILED));
        assertTrue(listener.errors.stream().anyMatch(e -> "NOT_CONNECTED".equals(e.code)));

        // Inert pose/intent/preview submissions before room/match do not throw or allocate sequence numbers.
        gateway.submitFieldDrawPreview(
                new FieldDrawPreview(0L, FieldPreviewStage.BOUNDARY, List.of(new PointM(1, 2))));
        gateway.submitFieldDrawPreview(
                new FieldDrawPreview(0L, FieldPreviewStage.BOUNDARY, List.of(new PointM(Double.NaN, 2))));
        gateway.submitFieldPose(new FieldPoseFrame(true, new PointM(1, 2), 990L, 0.0, 990L));
        gateway.submitFieldIntent(new FieldIntentFrame(true, true));
        assertEquals(0L, gateway.getPoseSeq());
        assertEquals(0L, gateway.getFieldIntentSeq());
        assertEquals(0L, gateway.getFieldDropSeq());
    }

    @Test
    public void validatesFieldRoomHashAndRejectsMismatchedOrLeakedFieldSnapshots() throws IOException {
        FieldRules rules = new com.google.gson.Gson().fromJson(fixture("rules.json"), FieldRules.class);
        FieldMapDraft draft = new com.google.gson.Gson().fromJson(fixture("map-draft.json"), FieldMapDraft.class);
        FieldMapDraft canonical = FieldMapCanonicalizer.canonicalize(draft);
        String realHash = FieldMapCanonicalizer.sha256Hex(canonical);
        FieldMap goodMap = new FieldMap(canonical, realHash, new FieldGeometry(List.of()));

        ConnectionOptions opts = new ConnectionOptions("127.0.0.1", 8080, "R1", "1.0", "mh", "ch");
        ModeRoomStateTracker tracker = new ModeRoomStateTracker();

        ModeRoomState goodRoom = new ModeRoomState(
                "R1", 1, RoomPhase.RUNNING, GameMode.FIELD, "p1", 1, 2,
                "test-room", "mh", "ch", goodMap, rules, "m-1", 0,
                List.of(
                        new ModeRoomPlayer("p1", Role.POLICE, true, "CONNECTED", false, null),
                        new ModeRoomPlayer("p2", Role.THIEF, true, "CONNECTED", false, null)));
        JsonObject goodJson = new com.google.gson.Gson().toJsonTree(goodRoom).getAsJsonObject();
        assertTrue(tracker.accept(goodRoom, goodJson, opts, "p1"));

        // Tampered mapHash rejected by RoomStateTracker.
        FieldMap tamperedMap = new FieldMap(canonical, "0".repeat(64), new FieldGeometry(List.of()));
        ModeRoomState tamperedRoom = new ModeRoomState(
                "R1", 2, RoomPhase.RUNNING, GameMode.FIELD, "p1", 1, 2,
                "test-room", "mh", "ch", tamperedMap, rules, "m-1", 0, goodRoom.players());
        JsonObject tamperedJson = new com.google.gson.Gson().toJsonTree(tamperedRoom).getAsJsonObject();
        assertThrows(IllegalArgumentException.class,
                () -> tracker.accept(tamperedRoom, tamperedJson, opts, "p1"));

        // Police snapshot with leaked thief field rejected by FieldSnapshotValidator.
        FieldThief dummyThief = new FieldThief(
                null, Protection.NORMAL, 0, List.of(), List.of(),
                new FieldInteraction(null, null, 0, 30, false, FieldBlock.NO_TARGET));
        FieldPlayerView leakedView = new FieldPlayerView(
                "m-1", 1, 2, realHash, Role.POLICE, 7199, 0, 0, false,
                new FieldSelf("p1", new PointM(0, 0), PoseStatus.VALID, 0.0, AimStatus.VALID),
                null,
                new FieldBeam(0, 45),
                List.of(new MaterialOrigin("M1", false)),
                dummyThief);
        assertThrows(IllegalArgumentException.class,
                () -> FieldSnapshotValidator.validate(new FieldSnapshot(1000L, 0L, leakedView), "p1", goodRoom));

        // Wrong fieldRevision snapshot rejected.
        FieldPlayerView staleRevView = new FieldPlayerView(
                "m-1", 1, 1, realHash, Role.POLICE, 7199, 0, 0, false,
                new FieldSelf("p1", new PointM(0, 0), PoseStatus.VALID, 0.0, AimStatus.VALID),
                null,
                new FieldBeam(0, 45),
                List.of(new MaterialOrigin("M1", false)),
                null);
        assertThrows(IllegalArgumentException.class,
                () -> FieldSnapshotValidator.validate(new FieldSnapshot(1000L, 0L, staleRevView), "p1", goodRoom));
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = ModeWebSocketClientGatewayTest.class.getResourceAsStream("/field-v1/" + name)) {
            assertNotNull(in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
