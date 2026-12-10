package com.lightchase.network;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lightchase.contracts.RoomSnapshot;
import com.lightchase.contracts.field.GameMode;
import org.junit.Test;
import static org.junit.Assert.*;

public class RoomSnapshotSchemaTest {
    private final WireCodec codec = new WireCodec();

    @Test public void sharedFixtureAcceptsExplicitNullableFields() throws Exception {
        assertEquals(GameMode.CLASSIC, decode(sample()).mode());
    }

    @Test public void missingOrUnknownFieldsFail() throws Exception {
        JsonObject missing = sample();
        missing.remove("matchId");
        assertThrows(IllegalArgumentException.class, () -> decode(missing));
        JsonObject extra = sample();
        extra.addProperty("playerID", "p1");
        assertThrows(IllegalArgumentException.class, () -> decode(extra));
    }

    @Test public void invalidEnumNullAndCoercedNumbersFail() throws Exception {
        JsonObject body = sample();
        body.addProperty("phase", "PLAYING");
        assertThrows(IllegalArgumentException.class, () -> decode(body));
        body.add("phase", JsonNull.INSTANCE);
        assertThrows(IllegalArgumentException.class, () -> decode(body));
        body.addProperty("phase", "LOBBY");
        body.addProperty("revision", "1");
        assertThrows(IllegalArgumentException.class, () -> decode(body));
    }

    @Test public void nestedTyposFail() throws Exception {
        JsonObject body = sample();
        body.getAsJsonArray("players").get(0).getAsJsonObject().addProperty("readey", true);
        assertThrows(IllegalArgumentException.class, () -> decode(body));
    }

    private static JsonObject sample() throws Exception {
        return JsonParser.parseString(ProtocolContractTest.fixture("/room-lobby.json")).getAsJsonObject();
    }

    private RoomSnapshot decode(JsonObject body) {
        String frame = codec.encode("ROOM_STATE", 1, null, null, body);
        return codec.body(codec.decodeServer(frame), RoomSnapshot.class);
    }
}
