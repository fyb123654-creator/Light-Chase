package com.lightchase.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.InputFrame;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.field.ConfirmFieldSetup;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldIntentFrame;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.FieldSetupStage;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.GameGateway;
import com.lightchase.contracts.GameGatewayListener;
import com.lightchase.contracts.RoomMember;
import com.lightchase.contracts.RoomSnapshot;
import com.lightchase.data.DataFiles;
import com.lightchase.data.FieldDataFiles;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/**
 * Verifies that repeated taps on CONNECT never tear down the first connection or permanently lock
 * the UI in ALREADY_CONNECTED, and that failed/closed connections recover cleanly for retries.
 */
public class ConnectFlowTest {

    private static final float DT = 1f / 60f;

    private static final class StubGateway implements GameGateway {
        int connectCalls;
        int closeCalls;
        boolean closed;
        GameGatewayListener listener;
        ConnectionOptions lastOptions;

        @Override public void connect(ConnectionOptions options, GameGatewayListener listener) {
            connectCalls++;
            closed = false;
            lastOptions = options;
            this.listener = listener;
            listener.onConnection(new ConnectionStatus(ConnectionStates.CONNECTING, null));
        }

        void completeJoin(DataFiles data) {
            listener.onConnection(new ConnectionStatus(ConnectionStates.HANDSHAKING, null));
            listener.onSession(new SessionInfo("s-field-1", "p-field-1"));
            listener.onConnection(new ConnectionStatus(ConnectionStates.JOINING, null));
            listener.onConnection(new ConnectionStatus(ConnectionStates.CONNECTED, null));
            listener.onRoom(new RoomSnapshot(
                    lastOptions.roomId, 1L, RoomPhase.LOBBY, lastOptions.gameMode, "p-field-1",
                    1L, 0L, data.map.mapId, data.mapHash, data.configHash, null, null, null, 0,
                    List.of(new RoomMember(
                            "p-field-1", null, false, ConnectionStates.CONNECTED, false, null))));
        }

        @Override public void setMode(GameMode mode) { }
        @Override public void submitMap(long baseFieldRevision, FieldMapDraft draft) { }
        @Override public void submitFieldDrawPreview(FieldDrawPreview preview) { }
        @Override public void confirmFieldSetup(ConfirmFieldSetup confirmation) { }
        @Override public void restartFieldDraw() { }
        @Override public void selectRole(Role role) { }
        @Override public void setReady(boolean ready) { }
        @Override public void submitFieldPose(FieldPoseFrame frame) { }
        @Override public void submitFieldIntent(FieldIntentFrame frame) { }
        @Override public void submitInput(InputFrame frame) { }
        @Override public void returnToLobby() { }
        @Override public void leaveRoom() {
            close();
        }
        @Override public void background() {
            close();
        }
        @Override public void close() {
            closeCalls++;
            if (closed) return;
            closed = true;
            if (listener != null) {
                listener.onSession(null);
                listener.onConnection(new ConnectionStatus(ConnectionStates.CLOSED, "closed"));
            }
        }
    }

    private static void stepFrames(LightChaseApp app, int frames) {
        for (int i = 0; i < frames; i++) {
            app.stepHeadlessForTest(DT);
        }
    }

    @Test
    public void repeatedConnectTapsInClassicLanShowAlreadyConnectedWithoutBreakingFirstSession() {
        DataFiles data = DataFiles.bundled();
        List<StubGateway> created = new ArrayList<>();
        LightChaseApp app = new LightChaseApp(new FakeGateway(), () -> {
            StubGateway gw = new StubGateway();
            created.add(gw);
            return gw;
        }, null);
        app.configureForTest(data, true, false);

        // First tap initiates the press wash and triggers connect() after 0.20 s.
        app.tapConnectForTest();
        stepFrames(app, 14);
        assertEquals(1, created.size());
        StubGateway first = created.get(0);
        assertEquals(1, first.connectCalls);
        assertEquals(ConnectionStates.CONNECTING, app.connectionStateForTest());

        // Rapid extra taps while still connecting report ALREADY_CONNECTED without closing or
        // replacing the first gateway.
        for (int i = 0; i < 4; i++) {
            app.tapConnectForTest();
            stepFrames(app, 3);
            assertTrue(app.errorTextForTest().startsWith("ALREADY_CONNECTED"));
            assertEquals(1, created.size());
            assertFalse(first.closed);
            assertEquals(0, first.closeCalls);
        }

        // First connection completes handshake & join and still transitions cleanly into LOBBY.
        first.completeJoin(data);
        stepFrames(app, 35);
        assertEquals("LOBBY", app.targetPageForTest());
        assertEquals("LOBBY", app.shownPageForTest());
        assertEquals("", app.errorTextForTest());
        assertFalse(first.closed);
    }

    @Test
    public void repeatedConnectTapsInFieldLanStillEnterLobbyAndAllowReconnectAfterLeaving() {
        DataFiles data = DataFiles.bundled();
        List<StubGateway> created = new ArrayList<>();
        LightChaseApp app = new LightChaseApp(new FakeGateway(), () -> {
            StubGateway gw = new StubGateway();
            created.add(gw);
            return gw;
        }, null);
        app.configureForTest(data, true, true);

        app.tapConnectForTest();
        stepFrames(app, 14);
        assertEquals(1, created.size());
        StubGateway first = created.get(0);
        assertEquals(ConnectionStates.CONNECTING, app.connectionStateForTest());

        // Repeated taps report ALREADY_CONNECTED while leaving the first connection intact.
        app.tapConnectForTest();
        stepFrames(app, 2);
        app.tapConnectForTest();
        assertTrue(app.errorTextForTest().startsWith("ALREADY_CONNECTED"));
        assertEquals(1, created.size());
        assertFalse(first.closed);

        // First connection succeeds and enters LOBBY even after repeated CONNECT taps.
        first.completeJoin(data);
        stepFrames(app, 130);
        assertEquals("LOBBY", app.shownPageForTest());
        assertEquals(ConnectionStates.CONNECTED, app.connectionStateForTest());
        assertEquals("", app.errorTextForTest());

        // Leaving the room returns to CONNECT and resets connectionState so a retry works.
        app.tapLeaveForTest();
        stepFrames(app, 140);
        assertTrue(first.closed);
        assertEquals("CONNECT", app.shownPageForTest());
        assertEquals(ConnectionStates.CLOSED, app.connectionStateForTest());

        // Reconnecting creates a new field gateway and enters LOBBY again.
        app.tapConnectForTest();
        stepFrames(app, 14);
        assertEquals(2, created.size());
        StubGateway second = created.get(1);
        second.completeJoin(data);
        stepFrames(app, 130);
        assertEquals("LOBBY", app.shownPageForTest());
    }

    @Test
    public void switchingModeOrGameWhileConnectingAllowsImmediateReconnect() {
        DataFiles data = DataFiles.bundled();
        List<StubGateway> classicCreated = new ArrayList<>();
        LightChaseApp app = new LightChaseApp(
                new FakeGateway(),
                () -> {
                    StubGateway gw = new StubGateway();
                    classicCreated.add(gw);
                    return gw;
                },
                null);
        app.configureForTest(data, true, false);

        app.tapConnectForTest();
        stepFrames(app, 14);
        assertEquals(1, classicCreated.size());
        assertEquals(ConnectionStates.CONNECTING, app.connectionStateForTest());

        // Switch from V1 CLASSIC to V3 FIELD while connecting; old socket closes and state resets.
        app.tapGameForTest();
        assertTrue(classicCreated.get(0).closed);
        assertEquals(ConnectionStates.DISCONNECTED, app.connectionStateForTest());

        app.tapConnectForTest();
        stepFrames(app, 14);
        assertEquals(2, classicCreated.size());
        assertEquals(GameMode.CLASSIC, classicCreated.get(0).lastOptions.gameMode);
        assertEquals(GameMode.FIELD, classicCreated.get(1).lastOptions.gameMode);
        classicCreated.get(1).completeJoin(data);
        stepFrames(app, 110);
        assertEquals("LOBBY", app.shownPageForTest());
    }

    @Test
    public void recoverableJoinOrAddressErrorWhileConnectingDoesNotLockOutFutureConnects() {
        DataFiles data = DataFiles.bundled();
        List<StubGateway> classicCreated = new ArrayList<>();
        LightChaseApp classicApp = new LightChaseApp(new FakeGateway(), () -> {
            StubGateway gw = new StubGateway();
            classicCreated.add(gw);
            return gw;
        }, null);
        classicApp.configureForTest(data, true, false);

        classicApp.tapConnectForTest();
        stepFrames(classicApp, 14);
        assertEquals(1, classicCreated.size());
        StubGateway firstClassic = classicCreated.get(0);
        firstClassic.listener.onConnection(new ConnectionStatus(ConnectionStates.JOINING, null));
        // Server rejects join with a non-fatal (recoverable=true) ROOM_BUSY / ROOM_FULL error.
        firstClassic.listener.onError(new GatewayError("ROOM_BUSY", "Room is not in the lobby", true, "r-2"));
        stepFrames(classicApp, 2);

        assertTrue(classicApp.errorTextForTest().startsWith("ROOM_BUSY"));
        assertTrue(firstClassic.closed);

        // Subsequent tap must be able to reconnect instead of getting stuck in ALREADY_CONNECTED.
        classicApp.tapConnectForTest();
        stepFrames(classicApp, 14);
        assertEquals(2, classicCreated.size());
        classicCreated.get(1).completeJoin(data);
        stepFrames(classicApp, 35);
        assertEquals("LOBBY", classicApp.shownPageForTest());

        // Same recovery check for Field V2 transport on CONNECTION_LOST.
        List<StubGateway> fieldCreated = new ArrayList<>();
        LightChaseApp fieldApp = new LightChaseApp(new FakeGateway(), () -> {
            StubGateway gw = new StubGateway();
            fieldCreated.add(gw);
            return gw;
        }, null);
        fieldApp.configureForTest(data, true, true);

        fieldApp.tapConnectForTest();
        stepFrames(fieldApp, 14);
        assertEquals(1, fieldCreated.size());
        fieldCreated.get(0).listener.onError(new GatewayError("CONNECTION_LOST", "ConnectException", true, null));
        stepFrames(fieldApp, 2);
        assertTrue(fieldApp.errorTextForTest().startsWith("CONNECTION_LOST"));
        assertTrue(fieldCreated.get(0).closed);

        fieldApp.tapConnectForTest();
        stepFrames(fieldApp, 14);
        assertEquals(2, fieldCreated.size());
        fieldCreated.get(1).completeJoin(data);
        stepFrames(fieldApp, 35);
        assertEquals("LOBBY", fieldApp.shownPageForTest());
    }

    @Test
    public void fieldRoomMovesFromDrawingThroughLobbyAndResultOnTheSameGateway() {
        DataFiles data = DataFiles.bundled();
        StubGateway gateway = new StubGateway();
        LightChaseApp app = new LightChaseApp(new FakeGateway(), () -> gateway, null);
        app.configureForTest(data, true, false);
        app.tapConnectForTest();
        stepFrames(app, 20);
        gateway.completeJoin(data);

        gateway.listener.onRoom(fieldRoom(data, 2, RoomPhase.LOBBY, FieldSetupStage.BOUNDARY_DRAWING, null));
        stepFrames(app, 100);
        assertEquals("FIELD", app.shownPageForTest());

        FieldMap floor = new FieldMap(new FieldMapDraft(1, "test", List.of(), List.of(),
                List.of(), List.of(), List.of()), "test-hash", new FieldGeometry(List.of()));
        gateway.listener.onRoom(fieldRoom(data, 3, RoomPhase.LOBBY, FieldSetupStage.READY, floor));
        stepFrames(app, 100);
        assertEquals("LOBBY", app.shownPageForTest());

        gateway.listener.onRoom(fieldRoom(data, 4, RoomPhase.RUNNING, FieldSetupStage.READY, floor));
        stepFrames(app, 100);
        assertEquals("FIELD", app.shownPageForTest());

        gateway.listener.onRoom(fieldRoom(data, 5, RoomPhase.FINISHED, FieldSetupStage.READY, floor));
        stepFrames(app, 100);
        assertEquals("RESULT", app.shownPageForTest());

        gateway.listener.onRoom(fieldRoom(data, 6, RoomPhase.LOBBY, FieldSetupStage.NONE, null));
        stepFrames(app, 100);
        assertEquals("LOBBY", app.shownPageForTest());
        assertEquals(1, gateway.connectCalls);
    }

    private static RoomSnapshot fieldRoom(DataFiles data, long revision, RoomPhase phase,
                                          FieldSetupStage setup, FieldMap floor) {
        return new RoomSnapshot("DEMO", revision, phase, GameMode.FIELD, "p-field-1", 1, revision,
                data.map.mapId, data.mapHash, data.configHash, floor, FieldDataFiles.bundledRules(),
                phase == RoomPhase.LOBBY ? null : "field-round", 0,
                List.of(new RoomMember("p-field-1", Role.POLICE, false, ConnectionStates.CONNECTED, false, null)),
                setup, setup == FieldSetupStage.NONE ? null : "p-field-1");
    }

    @Test
    public void repeatedConnectTapsInOfflineModeShowAlreadyConnectedAndStillEnterLobby() {
        DataFiles data = DataFiles.bundled();
        FakeGateway fake = new FakeGateway();
        fake.configure(data);
        LightChaseApp app = new LightChaseApp(fake);
        app.configureForTest(data, false, false);

        app.tapConnectForTest();
        stepFrames(app, 14);
        assertEquals("LOBBY", app.targetPageForTest());

        // Extra tap while PressWash is still falling shows ALREADY_CONNECTED without stalling entry.
        app.tapConnectForTest();
        assertTrue(app.errorTextForTest().startsWith("ALREADY_CONNECTED"));

        stepFrames(app, 35);
        assertEquals("LOBBY", app.shownPageForTest());
        assertEquals("", app.errorTextForTest());
    }
}
