package com.lightchase.server;

import static org.junit.Assert.*;

import com.google.gson.JsonObject;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldMatchEngineFactory;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldPoseBody;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.MaterialOrigin;
import com.lightchase.contracts.field.ModeProtocol;
import com.lightchase.contracts.field.ModeRoomPlayer;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.data.DataFiles;
import com.lightchase.network.FieldMapCanonicalizer;
import com.lightchase.network.ModeWireCodec;
import com.lightchase.network.WireCodec;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class ModeRoomServerTest {
    private static final String DEMO_HASH =
            "390d54b45cd2e7de0c081494210b8b90a6649a26d90d0919a734edb28fdf5f1b";

    private DataFiles classicData;
    private FieldRules fieldRules;
    private FieldMapDraft sampleDraft;
    private AtomicLong clock;
    private LobbyServer server;

    private static final class RawModeClient {
        final ModeWireCodec codec = new ModeWireCodec();
        final BlockingQueue<WireCodec.Message> inbound = new LinkedBlockingQueue<>();
        final WebSocketClient ws;
        long seq;
        long reqSeq;

        RawModeClient(int port) throws Exception {
            ws = new WebSocketClient(URI.create("ws://127.0.0.1:" + port + "/game")) {
                @Override public void onOpen(ServerHandshake handshakedata) {}
                @Override public void onMessage(String text) {
                    inbound.add(codec.decodeServer(text));
                }
                @Override public void onClose(int code, String reason, boolean remote) {}
                @Override public void onError(Exception ex) {}
            };
            assertTrue(ws.connectBlocking(3, TimeUnit.SECONDS));
        }

        void sendRaw(String raw) {
            ws.send(raw);
        }

        String sendControl(String type, String matchId, Object body) {
            String reqId = "req-" + (++reqSeq);
            ws.send(codec.encodeClient(type, ++seq, reqId, matchId, body));
            return reqId;
        }

        void sendStream(String type, String matchId, Object body) {
            ws.send(codec.encodeClient(type, ++seq, null, matchId, body));
        }

        WireCodec.Message awaitType(String expectedType) throws Exception {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (System.nanoTime() < until) {
                WireCodec.Message m = inbound.poll(100, TimeUnit.MILLISECONDS);
                if (m != null && expectedType.equals(m.type)) {
                    return m;
                }
            }
            fail("Timed out waiting for " + expectedType);
            return null;
        }

        void close() {
            ws.close();
        }
    }

    @Before
    public void setUp() throws Exception {
        classicData = DataFiles.bundled();
        fieldRules = FieldTestFixtures.bundledSampleRules();
        sampleDraft = FieldTestFixtures.bundledSampleDraft();
        clock = new AtomicLong(10_000L);

        FieldMatchEngineFactory dummyFactory = (map, rules, rev, init, p, t) -> new FieldMatchEngine() {
            @Override public FieldStepResult step(FieldStepInput input) {
                return new FieldStepResult(input.tick(), false, false, null);
            }
            @Override public FieldPlayerView viewFor(String playerId) {
                boolean police = playerId.equals(init.policePlayerId);
                return new FieldPlayerView(
                        init.matchId, 0, rev, map.mapHash(),
                        police ? Role.POLICE : Role.THIEF,
                        rules.durationTicks(), 0, 0, false,
                        new FieldSelf(playerId, new PointM(0, 4), PoseStatus.VALID,
                                police ? 0.0 : null, police ? AimStatus.VALID : AimStatus.NOT_APPLICABLE),
                        null, police ? new FieldBeam(0, rules.beamMarkTicks()) : null,
                        List.of(new MaterialOrigin("M1", false), new MaterialOrigin("M2", false), new MaterialOrigin("M3", false)),
                        null);
            }
            @Override public com.lightchase.contracts.MatchResult abort() { return null; }
        };

        server = new LobbyServer(
                new InetSocketAddress("127.0.0.1", 0),
                classicData,
                fieldRules,
                new FieldTestFixtures.FakeFieldGeometryService(),
                dummyFactory,
                clock::get,
                false,
                new com.lightchase.game.V1EngineFactory());
        server.start();
        server.awaitStart();
    }

    @After
    public void tearDown() throws Exception {
        if (server != null) {
            server.shutdown();
        }
    }

    private ModeRoomState helloAndJoin(RawModeClient client, String roomId) throws Exception {
        client.sendControl("HELLO", null, Map.of(
                "clientBuild", "test",
                "mapHash", classicData.mapHash,
                "configHash", classicData.configHash));
        assertEquals("WELCOME", client.awaitType("WELCOME").type);
        client.sendControl("JOIN_ROOM", null, Map.of("roomId", roomId));
        assertEquals("ACK", client.awaitType("ACK").type);
        return client.codec.body(client.awaitType("ROOM_STATE"), ModeRoomState.class);
    }

    @Test
    public void rejectsLegacyVersionInDualModeServer() throws Exception {
        RawModeClient client = new RawModeClient(server.getPort());
        try {
            client.sendRaw("{\"v\":1,\"type\":\"HELLO\",\"seq\":1,\"requestId\":\"r1\",\"matchId\":null,"
                    + "\"body\":{\"clientBuild\":\"old\",\"mapHash\":\"" + classicData.mapHash
                    + "\",\"configHash\":\"" + classicData.configHash + "\"}}");
            WireCodec.Message err = client.awaitType("ERROR");
            assertEquals("VERSION_MISMATCH", err.body.get("code").getAsString());
            assertTrue(err.body.get("fatal").getAsBoolean());
        } finally {
            client.close();
        }
    }

    @Test
    public void enforcesHostAuthorityAtomicMapSubmissionAndCountdownCancellation() throws Exception {
        RawModeClient host = new RawModeClient(server.getPort());
        RawModeClient guest = new RawModeClient(server.getPort());
        try {
            ModeRoomState hostJoined = helloAndJoin(host, "F1");
            assertEquals(GameMode.CLASSIC, hostJoined.mode());
            assertEquals(hostJoined.players().get(0).playerId(), hostJoined.hostPlayerId());

            ModeRoomState guestJoined = helloAndJoin(guest, "F1");
            assertEquals(hostJoined.hostPlayerId(), guestJoined.hostPlayerId());
            host.awaitType("ROOM_STATE"); // drain broadcast for guest join

            // Guest cannot switch mode.
            guest.sendControl("SET_MODE", null, Map.of("mode", "FIELD"));
            WireCodec.Message notHost = guest.awaitType("ERROR");
            assertEquals("NOT_ROOM_HOST", notHost.body.get("code").getAsString());

            // Host switches to FIELD.
            host.sendControl("SET_MODE", null, Map.of("mode", "FIELD"));
            assertEquals("ACK", host.awaitType("ACK").type);
            ModeRoomState fieldLobby = host.codec.body(host.awaitType("ROOM_STATE"), ModeRoomState.class);
            assertEquals(GameMode.FIELD, fieldLobby.mode());
            assertEquals(1L, fieldLobby.modeRevision());
            assertEquals(1L, fieldLobby.fieldRevision());
            assertNull(fieldLobby.fieldMap());
            guest.awaitType("ROOM_STATE");

            // Host submits invalid map -> INVALID_FIELD_MAP with path, revision/map preserved.
            FieldMapDraft invalidDraft = new FieldMapDraft(
                    1, "REJECT_ME", sampleDraft.boundary(), sampleDraft.walls(),
                    sampleDraft.starts(), sampleDraft.materials(), sampleDraft.exits());
            host.sendControl("SUBMIT_FIELD_MAP", null,
                    new ModeWireCodec.SubmitFieldMapBody(fieldLobby.fieldRevision(), invalidDraft));
            WireCodec.Message invalidMapErr = host.awaitType("ERROR");
            assertEquals("INVALID_FIELD_MAP", invalidMapErr.body.get("code").getAsString());
            assertTrue(invalidMapErr.body.get("message").getAsString().contains("walls[0].doors[1]"));

            // Stale baseFieldRevision rejected.
            host.sendControl("SUBMIT_FIELD_MAP", null,
                    new ModeWireCodec.SubmitFieldMapBody(0L, sampleDraft));
            assertEquals("STALE_FIELD_MAP", host.awaitType("ERROR").body.get("code").getAsString());

            // Guest cannot submit map even if valid.
            guest.sendControl("SUBMIT_FIELD_MAP", null,
                    new ModeWireCodec.SubmitFieldMapBody(fieldLobby.fieldRevision(), sampleDraft));
            assertEquals("NOT_ROOM_HOST", guest.awaitType("ERROR").body.get("code").getAsString());

            // Host submits valid map -> both get canonical map + SHA-256 hash.
            String mapReq = host.sendControl("SUBMIT_FIELD_MAP", null,
                    new ModeWireCodec.SubmitFieldMapBody(fieldLobby.fieldRevision(), sampleDraft));
            assertEquals("ACK", host.awaitType("ACK").type);
            ModeRoomState withMap = host.codec.body(host.awaitType("ROOM_STATE"), ModeRoomState.class);
            assertEquals(2L, withMap.fieldRevision());
            assertNotNull(withMap.fieldMap());
            assertEquals(DEMO_HASH, withMap.fieldMap().mapHash());
            assertEquals(2, withMap.fieldMap().geometry().wallBands().size());
            guest.awaitType("ROOM_STATE");

            // Duplicate requestId for SUBMIT_FIELD_MAP replays ACK without advancing fieldRevision.
            host.ws.send(host.codec.encodeClient("SUBMIT_FIELD_MAP", ++host.seq, mapReq, null,
                    new ModeWireCodec.SubmitFieldMapBody(fieldLobby.fieldRevision(), sampleDraft)));
            assertEquals("ACK", host.awaitType("ACK").type);
            assertEquals(0, host.inbound.size());

            // Select roles.
            host.sendControl("SELECT_ROLE", null, Map.of("role", "POLICE"));
            assertEquals("ACK", host.awaitType("ACK").type);
            host.awaitType("ROOM_STATE");
            guest.awaitType("ROOM_STATE");

            guest.sendControl("SELECT_ROLE", null, Map.of("role", "THIEF"));
            assertEquals("ACK", guest.awaitType("ACK").type);
            host.awaitType("ROOM_STATE");
            ModeRoomState rolesAssigned = guest.codec.body(guest.awaitType("ROOM_STATE"), ModeRoomState.class);
            for (ModeRoomPlayer p : rolesAssigned.players()) {
                assertNotNull(p.fieldReady());
                assertEquals(PoseStatus.NO_POSE, p.fieldReady().poseStatus());
            }

            // Cannot ready without valid pose in start zone.
            host.sendControl("SET_READY", null, Map.of("ready", true));
            assertEquals("START_NOT_READY", host.awaitType("ERROR").body.get("code").getAsString());

            // Send valid poses inside start zones: police (-6, 4), thief (6, 4).
            host.sendStream("FIELD_POSE", null,
                    new FieldPoseBody(withMap.modeRevision(), withMap.fieldRevision(), 1L, true,
                            new PointM(-6.0, 4.0), 10, 0.0, 10));
            host.awaitType("ROOM_STATE");
            guest.awaitType("ROOM_STATE");

            guest.sendStream("FIELD_POSE", null,
                    new FieldPoseBody(withMap.modeRevision(), withMap.fieldRevision(), 1L, true,
                            new PointM(6.0, 4.0), 10, null, null));
            host.awaitType("ROOM_STATE");
            guest.awaitType("ROOM_STATE");

            // Both ready -> COUNTDOWN.
            host.sendControl("SET_READY", null, Map.of("ready", true));
            assertEquals("ACK", host.awaitType("ACK").type);
            host.awaitType("ROOM_STATE");
            guest.awaitType("ROOM_STATE");

            guest.sendControl("SET_READY", null, Map.of("ready", true));
            assertEquals("ACK", guest.awaitType("ACK").type);
            ModeRoomState countdown = host.codec.body(host.awaitType("ROOM_STATE"), ModeRoomState.class);
            assertEquals(RoomPhase.COUNTDOWN, countdown.phase());
            guest.awaitType("ROOM_STATE");

            // Advance clock 500ms without fresh pose -> poses become STALE -> countdown cancels back to LOBBY, map kept!
            clock.addAndGet(500L);
            server.checkTimeouts().get(3, TimeUnit.SECONDS);

            ModeRoomState cancelled = host.codec.body(host.awaitType("ROOM_STATE"), ModeRoomState.class);
            assertEquals(RoomPhase.LOBBY, cancelled.phase());
            assertNotNull(cancelled.fieldMap());
            assertEquals(2L, cancelled.fieldRevision());
            for (ModeRoomPlayer p : cancelled.players()) {
                assertFalse(p.ready());
                assertEquals(PoseStatus.STALE, p.fieldReady().poseStatus());
            }
            guest.awaitType("ROOM_STATE");

            // Host leaves LOBBY -> host transfers to guest, fieldMap cleared, fieldRevision++.
            host.close();
            clock.addAndGet(20L);
            server.checkTimeouts().get(3, TimeUnit.SECONDS);

            ModeRoomState afterHostLeft = guest.codec.body(guest.awaitType("ROOM_STATE"), ModeRoomState.class);
            assertEquals(1, afterHostLeft.players().size());
            assertEquals(afterHostLeft.players().get(0).playerId(), afterHostLeft.hostPlayerId());
            assertNull(afterHostLeft.fieldMap());
            assertEquals(3L, afterHostLeft.fieldRevision());
        } finally {
            host.close();
            guest.close();
        }
    }
}
