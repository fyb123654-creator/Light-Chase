package com.lightchase.network;

import static org.junit.Assert.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Protocol;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldPreviewStage;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSetupStage;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.RoomMember;
import com.lightchase.contracts.RoomSnapshot;
import com.lightchase.contracts.field.PointM;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class ModeWireCodecTest {
    private static final String DEMO_HASH =
            "390d54b45cd2e7de0c081494210b8b90a6649a26d90d0919a734edb28fdf5f1b";

    private final WireCodec codec = new WireCodec();

    @Test
    public void decodesAndRoundTripsAllFieldFixturesAndVerifiesCanonicalHash() throws IOException {
        JsonObject submitJson = JsonParser.parseString(fixture("submit-map.json")).getAsJsonObject();
        WireCodec.Message submitMsg = codec.decodeClient(submitJson.toString());
        assertEquals(Protocol.VERSION, submitMsg.v);
        WireCodec.SubmitFieldMapBody submitBody =
                codec.body(submitMsg, WireCodec.SubmitFieldMapBody.class);
        assertEquals(1L, submitBody.baseFieldRevision());
        assertEquals(DEMO_HASH, FieldMapCanonicalizer.sha256Hex(submitBody.draft()));

        WireCodec.Message roomMsg = codec.decodeServer(fixture("room-running.json"));
        RoomSnapshot room = codec.body(roomMsg, RoomSnapshot.class);
        assertEquals(GameMode.FIELD, room.mode());
        assertEquals(RoomPhase.RUNNING, room.phase());
        assertEquals(DEMO_HASH, room.fieldMap().mapHash());
        assertEquals(FieldMapCanonicalizer.canonicalize(submitBody.draft()), room.fieldMap().map());

        String reencodedRoom = codec.encodeServer("ROOM_STATE", 12, null, null, room);
        assertEquals(room, codec.body(codec.decodeServer(reencodedRoom), RoomSnapshot.class));

        WireCodec.Message policePose = codec.decodeClient(fixture("pose-police.json"));
        WireCodec.Message lostPose = codec.decodeClient(fixture("pose-lost.json"));
        WireCodec.Message heldIntent = codec.decodeClient(fixture("intent-held.json"));
        assertNotNull(policePose);
        assertNotNull(lostPose);
        assertNotNull(heldIntent);

        WireCodec.Message policeSnapMsg = codec.decodeServer(fixture("snapshot-police-wall.json"));
        FieldSnapshot policeSnap = codec.body(policeSnapMsg, FieldSnapshot.class);
        assertEquals(Role.POLICE, policeSnap.view().role());
        assertNull(policeSnap.view().policeBlip());
        assertNull(policeSnap.view().thief());
        assertNotNull(policeSnap.view().beam());
        assertEquals(0, policeSnap.view().beam().progressTicks());

        WireCodec.Message thiefWallMsg = codec.decodeServer(fixture("snapshot-thief-wall.json"));
        FieldSnapshot thiefWall = codec.body(thiefWallMsg, FieldSnapshot.class);
        assertEquals(Role.THIEF, thiefWall.view().role());
        assertNotNull(thiefWall.view().policeBlip());
        assertNull(thiefWall.view().beam());
        assertNotNull(thiefWall.view().thief());

        WireCodec.Message thiefNoBlipMsg = codec.decodeServer(fixture("snapshot-thief-no-blip.json"));
        FieldSnapshot thiefNoBlip = codec.body(thiefNoBlipMsg, FieldSnapshot.class);
        assertNull(thiefNoBlip.view().policeBlip());

        WireCodec.Message gameOverMsg = codec.decodeServer(fixture("game-over-timeout.json"));
        MatchResult result = codec.body(gameOverMsg, MatchResult.class);
        assertEquals(7200, result.elapsedTicks);
        assertEquals(7200L, result.finalTick);
    }

    @Test
    public void canonicalHashRemainsStableAcrossUnorderedSubmissionLists() throws IOException {
        JsonObject draftJson = JsonParser.parseString(fixture("map-draft.json")).getAsJsonObject();
        FieldMapDraft draft = FieldMapCanonicalizer.canonicalize(
                codec.body(
                        codec.decodeClient(fixture("submit-map.json")),
                        WireCodec.SubmitFieldMapBody.class).draft());

        FieldMapDraft reversed = new FieldMapDraft(
                draft.schemaVersion(),
                draft.referenceId(),
                draft.boundary(),
                reversedCopy(draft.walls()),
                List.of(draft.starts().get(1), draft.starts().get(0)),
                reversedCopy(draft.materials()),
                reversedCopy(draft.exits()));

        assertEquals(DEMO_HASH, FieldMapCanonicalizer.sha256Hex(reversed));
        assertNotNull(draftJson);
    }

    @Test
    public void supportsClassicFramesAndRejectsLegacyOrR3IsolationViolations() {
        String welcome = codec.encodeServer(
                "WELCOME",
                1,
                "req-1",
                null,
                java.util.Map.of(
                        "sessionId", "s1",
                        "playerId", "p1",
                        "protocolVersion", Protocol.VERSION,
                        "mapHash", "m1",
                        "configHash", "c1",
                        "heartbeatMs", 1000,
                        "disconnectMs", 5000));
        assertEquals(Protocol.VERSION, codec.decodeServer(welcome).v);

        String setMode = codec.encodeClient("SET_MODE", 1, "req-2", null, java.util.Map.of("mode", "FIELD"));
        assertEquals("SET_MODE", codec.decodeClient(setMode).type);

        String setModeAck = codec.encodeServer("ACK", 2, "req-2", null, java.util.Map.of("action", "SET_MODE"));
        assertEquals("ACK", codec.decodeServer(setModeAck).type);

        String classicInput = codec.encodeClient(
                "INPUT",
                2,
                null,
                "m-1",
                new java.util.LinkedHashMap<String, Object>() {{
                    put("inputSeq", 1L);
                    put("moveX", 1.0);
                    put("moveY", 0.0);
                    put("interactHeld", false);
                    put("dropId", null);
                }});
        assertEquals("INPUT", codec.decodeClient(classicInput).type);

        // Classic ROOM_STATE has null fieldMap/fieldRules/fieldReady.
        RoomSnapshot classicRoom = new RoomSnapshot(
                "R1",
                1,
                RoomPhase.LOBBY,
                GameMode.CLASSIC,
                "p1",
                0,
                0,
                "test-room",
                "mh",
                "ch",
                null,
                null,
                null,
                0,
                List.of(new RoomMember("p1", null, false, "CONNECTED", false, null)));
        String classicRoomJson = codec.encodeServer("ROOM_STATE", 3, null, null, classicRoom);
        assertEquals(GameMode.CLASSIC, codec.body(codec.decodeServer(classicRoomJson), RoomSnapshot.class).mode());

        // Rejects v1 and v2 versions.
        JsonObject v2Frame = JsonParser.parseString(setMode).getAsJsonObject();
        v2Frame.addProperty("v", 2);
        IllegalArgumentException verEx = assertThrows(IllegalArgumentException.class,
                () -> codec.decodeClient(v2Frame.toString()));
        assertEquals("VERSION_MISMATCH", verEx.getMessage());

        // Rejects R3 messages.
        String r3UseItem = "{\"v\":5,\"type\":\"USE_ITEM\",\"seq\":1,\"requestId\":\"a:1\",\"matchId\":\"m1\",\"body\":{\"actionId\":1,\"slot\":0,\"expectedItemId\":\"I1\"}}";
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(r3UseItem));

        // Rejects classic INPUT carrying aimRad.
        String inputWithAim = "{\"v\":5,\"type\":\"INPUT\",\"seq\":2,\"requestId\":null,\"matchId\":\"m1\",\"body\":{\"inputSeq\":1,\"moveX\":0,\"moveY\":0,\"aimRad\":0.5,\"interactHeld\":false,\"dropId\":null}}";
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(inputWithAim));
    }

    @Test
    public void rejectsMalformedNullDeletionsWrongTypesAndRoleLeaks() throws IOException {
        // Explicit null field removed -> BAD_MESSAGE.
        JsonObject lostMissingNull = JsonParser.parseString(fixture("pose-lost.json")).getAsJsonObject();
        lostMissingNull.getAsJsonObject("body").remove("position");
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(lostMissingNull.toString()));

        // Numeric replaced by string -> BAD_MESSAGE.
        JsonObject poseStringNum = JsonParser.parseString(fixture("pose-police.json")).getAsJsonObject();
        poseStringNum.getAsJsonObject("body").addProperty("poseSeq", "18");
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(poseStringNum.toString()));

        // intentSeq=0 forbidden on wire -> BAD_MESSAGE.
        JsonObject zeroIntent = JsonParser.parseString(fixture("intent-held.json")).getAsJsonObject();
        zeroIntent.getAsJsonObject("body").addProperty("intentSeq", 0);
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(zeroIntent.toString()));

        // Police snapshot leaked thief object -> BAD_MESSAGE.
        JsonObject policeSnap = JsonParser.parseString(fixture("snapshot-police-wall.json")).getAsJsonObject();
        JsonObject thiefSnap = JsonParser.parseString(fixture("snapshot-thief-wall.json")).getAsJsonObject();
        JsonElement thiefBody = thiefSnap.getAsJsonObject("body").getAsJsonObject("view").get("thief");
        policeSnap.getAsJsonObject("body").getAsJsonObject("view").add("thief", thiefBody);
        assertThrows(IllegalArgumentException.class, () -> codec.decodeServer(policeSnap.toString()));

        // Police snapshot with non-zero ackIntentSeq -> BAD_MESSAGE.
        JsonObject policeBadAck = JsonParser.parseString(fixture("snapshot-police-wall.json")).getAsJsonObject();
        policeBadAck.getAsJsonObject("body").addProperty("ackIntentSeq", 1);
        assertThrows(IllegalArgumentException.class, () -> codec.decodeServer(policeBadAck.toString()));

        // Duplicate keys rejected.
        String dup = "{\"v\":5,\"v\":5,\"type\":\"HEARTBEAT\",\"seq\":1,\"requestId\":null,\"matchId\":null,\"body\":{\"nonce\":1}}";
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(dup));

        // Rules JSON binds cleanly to FieldRules record.
        JsonObject rulesObj = JsonParser.parseString(fixture("rules.json")).getAsJsonObject();
        assertNotNull(new com.google.gson.Gson().fromJson(rulesObj, FieldRules.class));
    }

    @Test
    public void validatesFieldDrawPreviewAndSetupControlMessages() {
        FieldDrawPreview preview = new FieldDrawPreview(
                3L, FieldPreviewStage.BOUNDARY, List.of(new PointM(0.0, 0.0), new PointM(1.5, 2.0)));
        String clientPreview = codec.encodeClient("FIELD_DRAW_PREVIEW", 4, null, null, preview);
        FieldDrawPreview decodedClientPreview = codec.body(
                codec.decodeClient(clientPreview), FieldDrawPreview.class);
        assertEquals(preview, decodedClientPreview);

        FieldDrawPreview clearPreview = new FieldDrawPreview(3L, FieldPreviewStage.WALL, List.of());
        String serverPreview = codec.encodeServer("FIELD_DRAW_PREVIEW", 5, null, null, clearPreview);
        assertEquals(clearPreview, codec.body(codec.decodeServer(serverPreview), FieldDrawPreview.class));

        // Reject >40 trail points, unknown stage string, or requestId on preview.
        List<PointM> tooLongPts = new ArrayList<>();
        for (int i = 0; i < 41; i++) tooLongPts.add(new PointM(i, 0));
        String tooLongJson = "{\"v\":5,\"type\":\"FIELD_DRAW_PREVIEW\",\"seq\":6,\"requestId\":null,\"matchId\":null,"
                + "\"body\":{\"fieldRevision\":3,\"stage\":\"BOUNDARY\",\"trail\":"
                + new com.google.gson.Gson().toJson(tooLongPts) + "}}";
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(tooLongJson));
        String badStageJson = "{\"v\":5,\"type\":\"FIELD_DRAW_PREVIEW\",\"seq\":7,\"requestId\":null,\"matchId\":null,"
                + "\"body\":{\"fieldRevision\":3,\"stage\":\"OTHER\",\"trail\":[]}}";
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(badStageJson));
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(
                codec.encodeClient("FIELD_DRAW_PREVIEW", 8, "req-1", null, preview)));

        // Confirm and restart setup control messages + ACKs.
        String confirm = codec.encodeClient("CONFIRM_FIELD_SETUP", 9, "r-1", null,
                java.util.Map.of("stage", "WALL"));
        assertEquals("CONFIRM_FIELD_SETUP", codec.decodeClient(confirm).type);
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(
                codec.encodeClient("CONFIRM_FIELD_SETUP", 10, null, null,
                        java.util.Map.of("stage", "WALL"))));
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(
                codec.encodeClient("CONFIRM_FIELD_SETUP", 11, "r-2", null,
                        java.util.Map.of("stage", "INVALID"))));

        String restart = codec.encodeClient("RESTART_FIELD_DRAW", 12, "r-3", null, java.util.Map.of());
        assertEquals("RESTART_FIELD_DRAW", codec.decodeClient(restart).type);
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(
                codec.encodeClient("RESTART_FIELD_DRAW", 13, "r-4", null,
                        java.util.Map.of("extra", 1))));

        String ackConfirm = codec.encodeServer("ACK", 14, "r-1", null,
                java.util.Map.of("action", "CONFIRM_FIELD_SETUP"));
        assertEquals("ACK", codec.decodeServer(ackConfirm).type);
        String ackRestart = codec.encodeServer("ACK", 15, "r-3", null,
                java.util.Map.of("action", "RESTART_FIELD_DRAW"));
        assertEquals("ACK", codec.decodeServer(ackRestart).type);

        // CLASSIC room with non-NONE setupStage or non-null setupDrawerId is rejected.
        RoomSnapshot badClassic = new RoomSnapshot(
                "R1", 1, RoomPhase.LOBBY, GameMode.CLASSIC, "p1", 1, 0,
                "classic", "mh", "ch", null, null, null, 0,
                List.of(new RoomMember("p1", null, false, "CONNECTED", false, null)),
                FieldSetupStage.BOUNDARY_DRAWING, "p1");
        assertThrows(IllegalArgumentException.class, () -> codec.decodeServer(
                codec.encodeServer("ROOM_STATE", 16, null, null, badClassic)));

        // SELECT_ROLE accepts null to cancel role selection, while rejecting invalid role values.
        java.util.Map<String, Object> clearBody = new java.util.LinkedHashMap<>();
        clearBody.put("role", null);
        String clearRole = codec.encodeClient("SELECT_ROLE", 17, "r-clear", null, clearBody);
        assertTrue(codec.decodeClient(clearRole).body.get("role").isJsonNull());
        assertThrows(IllegalArgumentException.class, () -> codec.decodeClient(
                codec.encodeClient("SELECT_ROLE", 18, "r-bad", null,
                        java.util.Map.of("role", "SPECTATOR"))));
    }

    private static <T> List<T> reversedCopy(List<T> list) {
        List<T> copy = new ArrayList<>(list);
        Collections.reverse(copy);
        return copy;
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = WireCodecTest.class.getResourceAsStream("/field-v1/" + name)) {
            assertNotNull("Missing fixture /field-v1/" + name, in);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
