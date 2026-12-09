package com.lightchase.network;

import com.google.gson.*;
import com.lightchase.contracts.ItemInstance;
import com.lightchase.contracts.PlayerView;
import java.lang.reflect.*;
import java.util.*;

/** Strict structural validation before Gson can substitute defaults or ignore typos.
 * Cross-field/gameplay constraints remain the receiving state machine's responsibility. */
final class BodyValidator {
    private static final Set<String> NULLABLE = new HashSet<>(Arrays.asList(
            "RoomState.matchId", "RoomPlayer.role",
            "PlayerView.opponent", "PlayerView.thief",
            "ActorPose.aimRad", "ActorPose.beam",
            "VisibleOpponent.aimRad", "VisibleOpponent.beam",
            "ThiefPrivate.carriedMaterialId", "ThiefPrivate.card",
            "InteractionView.candidate", "InteractionView.active",
            "InteractionTarget.expectedCardId",
            "MatchResult.winner", "MatchResult.departedPlayerId"));

    static void validate(JsonElement e, Type type) {
        if (e == null || e.isJsonNull()) bad();
        if (type instanceof ParameterizedType) {
            ParameterizedType p = (ParameterizedType) type;
            if (p.getRawType() != List.class || !e.isJsonArray()) bad();
            for (JsonElement item : e.getAsJsonArray()) validate(item, p.getActualTypeArguments()[0]);
            return;
        }
        Class<?> c = (Class<?>) type;
        if (c == String.class) {
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) bad();
            return;
        }
        if (c == boolean.class || c == Boolean.class) {
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) bad();
            return;
        }
        if (c.isEnum()) {
            validate(e, String.class);
            boolean found = false;
            for (Object value : c.getEnumConstants()) {
                if (((Enum<?>) value).name().equals(e.getAsString())) found = true;
            }
            if (!found) bad();
            return;
        }
        if (c == int.class || c == Integer.class
                || c == long.class || c == Long.class
                || c == double.class || c == Double.class) {
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) bad();
            try {
                if (c == int.class || c == Integer.class) {
                    e.getAsBigDecimal().intValueExact();
                } else if (c == long.class || c == Long.class) {
                    long n = e.getAsBigDecimal().longValueExact();
                    if (n < 0 || n > 9007199254740991L) bad();
                } else if (!Double.isFinite(e.getAsDouble())) {
                    bad();
                }
            } catch (ArithmeticException | NumberFormatException ex) {
                bad();
            }
            return;
        }
        if (!e.isJsonObject()) bad();
        JsonObject o = e.getAsJsonObject();
        Set<String> names = new HashSet<>();
        for (Field f : c.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || Modifier.isTransient(f.getModifiers())) continue;
            names.add(f.getName());
            JsonElement value = o.get(f.getName());
            if (value == null) bad();
            if (c == PlayerView.class && "inventory".equals(f.getName())) {
                if (!value.isJsonArray()) bad();
                JsonArray arr = value.getAsJsonArray();
                if (arr.size() != 2) bad();
                for (JsonElement el : arr) {
                    if (!el.isJsonNull()) validate(el, ItemInstance.class);
                }
            } else if (value.isJsonNull()) {
                if (!NULLABLE.contains(c.getSimpleName() + "." + f.getName())) bad();
            } else {
                validate(value, f.getGenericType());
            }
        }
        if (!o.keySet().equals(names)) bad();
        if (c.getSimpleName().equals("RoomPlayer")) oneOf(o, "connection", "CONNECTED", "SUSPECT");
        if (c.getSimpleName().equals("PlayerView")) {
            double markProgress = o.get("markProgress").getAsDouble();
            if (markProgress < 0.0 || markProgress > 1.0) bad();
            boolean police = o.get("role").getAsString().equals("POLICE");
            if (police != o.get("thief").isJsonNull()) bad();
            JsonObject self = o.getAsJsonObject("self");
            if (police == self.get("aimRad").isJsonNull()) bad();
            if (police == self.get("beam").isJsonNull()) bad();
            if (!o.get("opponent").isJsonNull()) {
                JsonObject opp = o.getAsJsonObject("opponent");
                if (police != opp.get("aimRad").isJsonNull()) bad();
                if (police != opp.get("beam").isJsonNull()) bad();
            }
        }
        if (c.getSimpleName().equals("InteractionTarget")) {
            boolean unlock = "UNLOCK_PORTAL".equals(o.get("type").getAsString());
            if (!unlock && !o.get("expectedCardId").isJsonNull()) bad();
        }
    }

    private static void oneOf(JsonObject o, String key, String... values) {
        if (!Arrays.asList(values).contains(o.get(key).getAsString())) bad();
    }

    private static void bad() { throw new IllegalArgumentException("BAD_MESSAGE"); }
}
