package com.lightchase.data;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.RuleConfig;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Loads and validates the v1 or the classic extension resources. */
public final class DataFiles {
    public final MapDefinition map;
    public final RuleConfig rules;
    public final String mapHash, configHash;

    private DataFiles(byte[] mapBytes, byte[] configBytes) {
        JsonObject mapJson = StrictJson.parseObject(mapBytes, "map");
        JsonObject rulesJson = StrictJson.parseObject(configBytes, "rules");
        GameDataValidator.validateShape(mapJson, rulesJson);
        Gson gson = new Gson();
        MapDefinition parsedMap;
        RuleConfig parsedRules;
        try {
            parsedMap = gson.fromJson(mapJson, MapDefinition.class);
            parsedRules = gson.fromJson(rulesJson, RuleConfig.class);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("map/rules: could not read structure: " + e.getMessage(), e);
        }
        map = parsedMap;
        rules = parsedRules;
        GameDataValidator.validate(map, rules);
        mapHash = hash(mapBytes);
        configHash = hash(configBytes);
    }

    private DataFiles(MapDefinition map, RuleConfig rules, String mapHash, String configHash) {
        this.map = map;
        this.rules = rules;
        this.mapHash = mapHash;
        this.configHash = configHash;
    }

    public static DataFiles read(byte[] mapBytes, byte[] configBytes) {
        return new DataFiles(mapBytes, configBytes);
    }

    /** Loads the fixed classic extension map/rules without changing the v1 default entry. */
    public static DataFiles readExtended(byte[] mapBytes, byte[] configBytes) {
        JsonObject mapJson = StrictJson.parseObject(mapBytes, "map");
        JsonObject rulesJson = StrictJson.parseObject(configBytes, "rules");
        GameDataValidator.validateExtendedShape(mapJson, rulesJson);
        Gson gson = new Gson();
        MapDefinition parsedMap;
        RuleConfig parsedRules;
        try {
            parsedMap = gson.fromJson(mapJson, MapDefinition.class);
            parsedRules = gson.fromJson(rulesJson, RuleConfig.class);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("map/rules: could not read structure: " + e.getMessage(), e);
        }
        GameDataValidator.validateExtended(parsedMap, parsedRules);
        return new DataFiles(parsedMap, parsedRules, hash(mapBytes), hash(configBytes));
    }

    public static DataFiles bundled() {
        return read(resource("/maps/test-room.json"), resource("/rules/v1.json"));
    }

    /** Fixed 24x18 extension map and rules, used by A/B/C integration tests. */
    public static DataFiles bundledExtension() {
        return readExtended(resource("/maps/extension-v2.json"), resource("/rules/extension-v2.json"));
    }

    /** Formal 24x18 map. Switch server/client together during the A6/B/C handoff. */
    public static DataFiles bundledFormal() {
        return read(resource("/maps/v1.json"), resource("/rules/v1.json"));
    }

    private static byte[] resource(String path) {
        try (InputStream in = DataFiles.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource: " + path);
            }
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

    public static String hash(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder out = new StringBuilder();
            for (byte b : digest) {
                out.append(String.format("%02x", b & 255));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
