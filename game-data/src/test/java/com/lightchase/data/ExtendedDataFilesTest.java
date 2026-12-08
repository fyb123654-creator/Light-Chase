package com.lightchase.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

/** A-facing extension loader; v1 defaults remain untouched. */
public class ExtendedDataFilesTest {
    private static byte[] resource(String path) {
        try (InputStream in = ExtendedDataFilesTest.class.getResourceAsStream(path)) {
            assertNotNull("missing resource " + path, in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) != -1; ) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonObject map() {
        return JsonParser.parseString(new String(resource("/maps/extension-v2.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static JsonObject rules() {
        return JsonParser.parseString(new String(resource("/rules/extension-v2.json"),
                StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static DataFiles read(JsonObject map, JsonObject rules) {
        return DataFiles.readExtended(map.toString().getBytes(StandardCharsets.UTF_8),
                rules.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void reject(JsonObject map, JsonObject rules) {
        assertThrows(IllegalArgumentException.class, () -> read(map, rules));
    }

    @Test
    public void bundledExtensionLoadsFixedMapAndRules() {
        DataFiles data = DataFiles.bundledExtension();
        assertEquals(2, data.map.mapVersion);
        assertEquals(2, data.map.portals.size());
        assertEquals(2, data.map.cardSpawns.size());
        assertEquals(5, data.map.itemSpawns.size());
        assertEquals(1.5, data.rules.speedBoostMultiplier, 0.0);
        assertEquals(90, data.rules.shieldTicks);
        assertEquals(DataFiles.hash(resource("/maps/extension-v2.json")), data.mapHash);
        assertEquals(0, DataFiles.bundled().map.mapVersion - 1);
    }

    @Test
    public void missingExtensionFieldRejected() {
        JsonObject map = map();
        map.remove("portals");
        reject(map, rules());
    }

    @Test
    public void unknownExtensionFieldRejected() {
        JsonObject map = map();
        map.addProperty("extra", 1);
        reject(map, rules());
    }

    @Test
    public void wrongRoleForLightRejected() {
        JsonObject map = map();
        JsonArray items = map.getAsJsonArray("itemSpawns");
        items.get(0).getAsJsonObject().addProperty("ownerRole", "THIEF");
        reject(map, rules());
    }

    @Test
    public void duplicatePortalEndpointRejected() {
        JsonObject map = map();
        JsonArray portals = map.getAsJsonArray("portals");
        portals.get(1).getAsJsonObject().add("entry",
                portals.get(0).getAsJsonObject().get("exit").deepCopy());
        reject(map, rules());
    }

    @Test
    public void nonPositiveTransitRejected() {
        JsonObject rules = rules();
        rules.addProperty("transitTicks", 0);
        reject(map(), rules);
    }

    @Test
    public void v1MapStillRejectedByExtendedLoader() {
        reject(JsonParser.parseString(new String(resource("/maps/test-room.json"),
                        StandardCharsets.UTF_8)).getAsJsonObject(),
                JsonParser.parseString(new String(resource("/rules/v1.json"),
                        StandardCharsets.UTF_8)).getAsJsonObject());
    }
}
