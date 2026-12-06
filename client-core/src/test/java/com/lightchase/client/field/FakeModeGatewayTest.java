package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldIntentFrame;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.ModeGatewayListener;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.field.PointM;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** The scripted room: it must publish a map once, keep revisions straight, and record intents. */
public class FakeModeGatewayTest {

    private static final class Recorder implements ModeGatewayListener {
        ModeRoomState lastRoom;
        ControlStatus lastControl;
        final List<String> order = new ArrayList<>();

        @Override public void onSession(com.lightchase.contracts.SessionInfo session) {
            order.add("session");
        }
        @Override public void onControl(ControlStatus status) {
            lastControl = status;
            order.add("control:" + status.action);
        }
        @Override public void onConnection(com.lightchase.contracts.ConnectionStatus status) {
            order.add("connection:" + status.state);
        }
        @Override public void onRoom(ModeRoomState room) {
            lastRoom = room;
            order.add("room:" + room.phase());
        }
        @Override public void onClassicView(com.lightchase.contracts.PlayerView view) {
            order.add("classic-view");
        }
        @Override public void onFieldView(com.lightchase.contracts.field.FieldSnapshot snapshot) {
            order.add("field-view");
        }
        @Override public void onResult(com.lightchase.contracts.MatchResult result) {
            order.add("result");
        }
        @Override public void onError(com.lightchase.contracts.GatewayError error) {
            order.add("error:" + error.code);
        }
    }

    private static ConnectionOptions options() {
        return new ConnectionOptions("127.0.0.1", 8080, "R-FIELD", "test", "h", "h");
    }

    private static FieldMap map() {
        FieldEditorState editor = new FieldEditorState();
        editor.addRectangleBoundary(new com.lightchase.contracts.field.PointMm(0, 0),
                new com.lightchase.contracts.field.PointMm(12000, 10000));
        return new FieldMap(editor.draft(), "hash-0", new FieldGeometry(List.of()));
    }

    @Test
    public void connectingPublishesASessionAndAClassicRoom() {
        FakeModeGateway gateway = new FakeModeGateway();
        Recorder recorder = new Recorder();

        gateway.connect(options(), recorder);

        assertEquals(List.of("connection:CONNECTED", "session", "room:LOBBY"), recorder.order);
        assertEquals(GameMode.CLASSIC, recorder.lastRoom.mode());
        assertNull("classic rooms carry no field map", recorder.lastRoom.fieldMap());
    }

    @Test
    public void switchingToFieldPublishesAFieldRoomWithoutAMapUntilTheHostSubmitsOne() {
        FakeModeGateway gateway = new FakeModeGateway().seedMap(map(), TestRules.basic());
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);

        gateway.setMode(GameMode.FIELD);

        assertEquals(GameMode.FIELD, recorder.lastRoom.mode());
        assertNull("no map yet, so nobody may ready", recorder.lastRoom.fieldMap());
    }

    @Test
    public void submittingAMapPublishesItAndBumpsTheRevision() {
        FakeModeGateway gateway = new FakeModeGateway().seedMap(map(), TestRules.basic());
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.setMode(GameMode.FIELD);

        gateway.submitMap(0, map().map());

        assertEquals(1, gateway.fieldRevision());
        assertEquals(ControlStatus.State.SUCCEEDED, recorder.lastControl.state);
        assertNotNull(recorder.lastRoom.fieldMap());
    }

    @Test
    public void aMapSubmittedAgainstAStaleRevisionIsRejected() {
        FakeModeGateway gateway = new FakeModeGateway().seedMap(map(), TestRules.basic());
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.setMode(GameMode.FIELD);
        gateway.submitMap(0, map().map());

        gateway.submitMap(0, map().map());          // still thinks the revision is 0

        assertEquals(ControlStatus.State.FAILED, recorder.lastControl.state);
        assertEquals("STALE_FIELD_REVISION", recorder.lastControl.errorCode);
        assertEquals("the first map stays published", 1, gateway.fieldRevision());
    }

    @Test
    public void posesAndIntentsAreRecordedInOrder() {
        FakeModeGateway gateway = new FakeModeGateway();
        gateway.connect(options(), new Recorder());

        gateway.submitFieldPose(new FieldPoseFrame(true, new PointM(1.0, 2.0), 10L, null, null));
        gateway.submitFieldPose(new FieldPoseFrame(false, null, null, null, null));
        gateway.submitFieldIntent(new FieldIntentFrame(true, false));

        assertEquals(2, gateway.poses().size());
        assertEquals(new PointM(1.0, 2.0), gateway.poses().get(0).position());
        assertFalse(gateway.poses().get(1).tracking());
        assertTrue(gateway.lastIntent().interactHeld());
    }

    @Test
    public void aMissingPoseSendsNoPositionRatherThanTheLastOne() {
        FakeModeGateway gateway = new FakeModeGateway();
        gateway.connect(options(), new Recorder());

        gateway.submitFieldPose(new FieldPoseFrame(false, null, null, null, null));

        assertNull("a lost pose must not reuse the previous position", gateway.lastPose().position());
    }

    @Test
    public void aSnapshotEmittedByTheFakeIsAcceptedByTheClientState() {
        FakeModeGateway gateway = new FakeModeGateway().seedMap(map(), TestRules.basic());
        Recorder recorder = new Recorder();
        gateway.connect(options(), recorder);
        gateway.setMode(GameMode.FIELD);
        gateway.submitMap(0, map().map());
        gateway.startMatch("m-1");

        FieldClientState state = new FieldClientState();
        state.applyRoom(recorder.lastRoom);

        assertTrue(state.isField());
        assertTrue(state.hasMap());
    }
}
