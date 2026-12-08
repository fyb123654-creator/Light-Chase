package com.lightchase.network;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldDrawPreview;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldGround;
import com.lightchase.contracts.field.FieldIntentBody;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldPoseBody;
import com.lightchase.contracts.field.FieldReady;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldSetupStage;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.FieldTarget;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.GameMode;
import com.lightchase.contracts.field.MaterialOrigin;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.ModeProtocol;
import com.lightchase.contracts.field.ModeRoomPlayer;
import com.lightchase.contracts.field.ModeRoomState;
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.contracts.field.RoleStart;
import com.lightchase.contracts.field.Wall;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Dual-mode v3 wire codec (CLASSIC + FIELD).
 * Strictly validates envelope, schemas, nullability, numeric types, and role view invariants
 * independently of v1/v2 encoders.
 */
public final class ModeWireCodec {
    private static final Set<String> CLIENT_TYPES = names(
            "HELLO", "JOIN_ROOM", "SELECT_ROLE", "SET_READY", "SET_MODE",
            "SUBMIT_FIELD_MAP", "FIELD_DRAW_PREVIEW", "CONFIRM_FIELD_SETUP", "RESTART_FIELD_DRAW",
            "FIELD_POSE", "FIELD_INTENT", "INPUT",
            "HEARTBEAT", "LEAVE_ROOM", "RETURN_LOBBY", "RESULT_ACK");

    private static final Set<String> SERVER_TYPES = names(
            "WELCOME", "ACK", "ERROR", "ROOM_STATE",
            "FIELD_DRAW_PREVIEW",
            "SNAPSHOT", "FIELD_SNAPSHOT", "GAME_OVER", "PONG");

    private static final Set<String> CONTROL_ACTIONS = names(
            "HELLO", "JOIN_ROOM", "SELECT_ROLE", "SET_READY",
            "SET_MODE", "SUBMIT_FIELD_MAP", "CONFIRM_FIELD_SETUP", "RESTART_FIELD_DRAW",
            "LEAVE_ROOM", "RETURN_LOBBY");

    private static final Set<String> MATCH_ACTIONS = names(
            "FIELD_INTENT", "INPUT", "RETURN_LOBBY", "RESULT_ACK");

    private static final Set<String> NULLABLE_FIELDS = names(
            "ModeRoomState.hostPlayerId",
            "ModeRoomState.fieldMap",
            "ModeRoomState.fieldRules",
            "ModeRoomState.matchId",
            "ModeRoomState.setupDrawerId",
            "ModeRoomPlayer.role",
            "ModeRoomPlayer.fieldReady",
            "FieldSelf.position",
            "FieldSelf.aimRad",
            "FieldPlayerView.policeBlip",
            "FieldPlayerView.beam",
            "FieldPlayerView.thief",
            "FieldThief.carriedMaterialId",
            "FieldInteraction.candidate",
            "FieldInteraction.active",
            "FieldPoseBody.position",
            "FieldPoseBody.positionAgeMs",
            "FieldPoseBody.aimRad",
            "FieldPoseBody.aimAgeMs",
            "FieldIntentBody.dropId",
            "MatchResult.winner",
            "MatchResult.departedPlayerId");

    public record SubmitFieldMapBody(long baseFieldRevision, FieldMapDraft draft) {}

    private final WireCodec framing = new WireCodec();
    private final Gson gson = new GsonBuilder().serializeNulls().create();

    /** Parses and validates framing only, before checking protocol version. */
    public WireCodec.Message decodeFrame(String text) {
        return framing.decode(text);
    }

    public WireCodec.Message decodeClient(String text) {
        WireCodec.Message m = decodeFrame(text);
        validateClient(m);
        return m;
    }

    public WireCodec.Message decodeServer(String text) {
        WireCodec.Message m = decodeFrame(text);
        validateServer(m);
        return m;
    }

    public void validateClient(WireCodec.Message m) {
        if (m.v != ModeProtocol.VERSION) {
            throw new IllegalArgumentException("VERSION_MISMATCH");
        }
        if (!CLIENT_TYPES.contains(m.type)) {
            bad();
        }
        if ("FIELD_POSE".equals(m.type)) {
            if (m.requestId != null) bad();
        } else {
            correlation(m, CONTROL_ACTIONS.contains(m.type), MATCH_ACTIONS.contains(m.type));
        }

        JsonObject b = m.body;
        switch (m.type) {
            case "HELLO" -> {
                WireCodec.exactFields(b, "clientBuild", "mapHash", "configHash");
                strings(b, "clientBuild", "mapHash", "configHash");
            }
            case "JOIN_ROOM" -> {
                WireCodec.exactFields(b, "roomId");
                WireCodec.string(b, "roomId");
            }
            case "SELECT_ROLE" -> {
                WireCodec.exactFields(b, "role");
                oneOf(b, "role", Role.POLICE.name(), Role.THIEF.name());
            }
            case "SET_READY" -> {
                WireCodec.exactFields(b, "ready");
                WireCodec.bool(b, "ready");
            }
            case "SET_MODE" -> {
                WireCodec.exactFields(b, "mode");
                oneOf(b, "mode", GameMode.CLASSIC.name(), GameMode.FIELD.name());
            }
            case "SUBMIT_FIELD_MAP" -> {
                SubmitFieldMapBody body = body(m, SubmitFieldMapBody.class);
                if (body.baseFieldRevision() < 0) bad();
            }
            case "FIELD_DRAW_PREVIEW" -> {
                FieldDrawPreview preview = body(m, FieldDrawPreview.class);
                validateDrawPreview(preview);
            }
            case "CONFIRM_FIELD_SETUP" -> {
                WireCodec.exactFields(b, "stage");
                oneOf(b, "stage", "BOUNDARY", "WALL");
            }
            case "RESTART_FIELD_DRAW" -> WireCodec.exactFields(b);
            case "FIELD_POSE" -> {
                FieldPoseBody pose = body(m, FieldPoseBody.class);
                validatePoseBody(pose);
            }
            case "FIELD_INTENT" -> {
                FieldIntentBody intent = body(m, FieldIntentBody.class);
                if (intent.intentSeq() < 1) bad();
                if (intent.dropId() != null && intent.dropId() < 1) bad();
            }
            case "INPUT" -> {
                WireCodec.exactFields(b, "inputSeq", "moveX", "moveY", "interactHeld", "dropId");
                unsignedLong(b, "inputSeq");
                finiteDouble(b.get("moveX"));
                finiteDouble(b.get("moveY"));
                WireCodec.bool(b, "interactHeld");
                if (!b.get("dropId").isJsonNull()) {
                    unsignedLong(b, "dropId");
                }
            }
            case "HEARTBEAT" -> {
                WireCodec.exactFields(b, "nonce");
                unsignedLong(b, "nonce");
            }
            case "LEAVE_ROOM" -> {
                WireCodec.exactFields(b, "reason");
                oneOf(b, "reason", "QUIT", "BACKGROUND");
            }
            case "RETURN_LOBBY", "RESULT_ACK" -> {
                WireCodec.exactFields(b, "resultId");
                String resultId = WireCodec.string(b, "resultId");
                if (resultId.trim().isEmpty()) bad();
            }
            default -> bad();
        }
    }

    public void validateServer(WireCodec.Message m) {
        if (m.v != ModeProtocol.VERSION) {
            throw new IllegalArgumentException("VERSION_MISMATCH");
        }
        if (!SERVER_TYPES.contains(m.type)) {
            bad();
        }
        JsonObject b = m.body;
        switch (m.type) {
            case "WELCOME" -> {
                correlation(m, true, false);
                WireCodec.exactFields(b, "sessionId", "playerId", "protocolVersion",
                        "mapHash", "configHash", "heartbeatMs", "disconnectMs");
                strings(b, "sessionId", "playerId", "mapHash", "configHash");
                if (exactInt(b, "protocolVersion") != ModeProtocol.VERSION) bad();
                exactInt(b, "heartbeatMs");
                exactInt(b, "disconnectMs");
            }
            case "ACK" -> {
                WireCodec.exactFields(b, "action");
                String action = WireCodec.string(b, "action");
                if (!CONTROL_ACTIONS.contains(action) || "HELLO".equals(action)) bad();
                correlation(m, true, "RETURN_LOBBY".equals(action));
            }
            case "ERROR" -> {
                WireCodec.exactFields(b, "code", "message", "fatal");
                strings(b, "code", "message");
                WireCodec.bool(b, "fatal");
            }
            case "ROOM_STATE" -> {
                correlation(m, false, false);
                ModeRoomState room = body(m, ModeRoomState.class);
                validateRoomState(room);
            }
            case "FIELD_DRAW_PREVIEW" -> {
                correlation(m, false, false);
                FieldDrawPreview preview = body(m, FieldDrawPreview.class);
                validateDrawPreview(preview);
            }
            case "SNAPSHOT" -> {
                correlation(m, false, true);
                BodyValidator.validate(b, PlayerView.class);
            }
            case "FIELD_SNAPSHOT" -> {
                correlation(m, false, true);
                FieldSnapshot snapshot = body(m, FieldSnapshot.class);
                validateFieldSnapshot(snapshot, m.matchId);
            }
            case "GAME_OVER" -> {
                correlation(m, false, true);
                MatchResult result = body(m, MatchResult.class);
                validateMatchResult(result, m.matchId);
            }
            case "PONG" -> {
                correlation(m, false, false);
                WireCodec.exactFields(b, "nonce", "serverTimeMs");
                unsignedLong(b, "nonce");
                unsignedLong(b, "serverTimeMs");
            }
            default -> bad();
        }
    }

    public <T> T body(WireCodec.Message message, Class<T> type) {
        if (type == PlayerView.class) {
            BodyValidator.validate(message.body, PlayerView.class);
            return gson.fromJson(message.body, type);
        }
        validateValue(message.body, type);
        try {
            return gson.fromJson(message.body, type);
        } catch (RuntimeException ex) {
            bad();
            return null;
        }
    }

    public String encodeClient(String type, long seq, String requestId, String matchId, Object body) {
        return encode(type, seq, requestId, matchId, body, true);
    }

    public String encodeServer(String type, long seq, String requestId, String matchId, Object body) {
        return encode(type, seq, requestId, matchId, body, false);
    }

    private String encode(String type, long seq, String requestId, String matchId, Object body, boolean client) {
        JsonObject o = new JsonObject();
        o.addProperty("v", ModeProtocol.VERSION);
        o.addProperty("type", type);
        o.addProperty("seq", seq);
        o.add("requestId", requestId == null ? JsonNull.INSTANCE : new JsonPrimitive(requestId));
        o.add("matchId", matchId == null ? JsonNull.INSTANCE : new JsonPrimitive(matchId));
        o.add("body", gson.toJsonTree(body));
        String text = gson.toJson(o);
        if (client) {
            decodeClient(text);
        } else {
            decodeServer(text);
        }
        return text;
    }

    private static void validatePoseBody(FieldPoseBody pose) {
        if (pose.modeRevision() < 0 || pose.fieldRevision() < 0 || pose.poseSeq() < 1) bad();
        if (!pose.tracking()) {
            if (pose.position() != null || pose.positionAgeMs() != null
                    || pose.aimRad() != null || pose.aimAgeMs() != null) {
                bad();
            }
        } else {
            if (pose.position() == null || pose.positionAgeMs() == null) bad();
            if ((pose.aimRad() == null) != (pose.aimAgeMs() == null)) bad();
        }
    }

    private static void validateDrawPreview(FieldDrawPreview preview) {
        if (preview.fieldRevision() < 0 || preview.stage() == null || preview.trail().size() > 40) {
            bad();
        }
    }

    private static void validateRoomState(ModeRoomState room) {
        if (room.roomId().trim().isEmpty() || room.revision() < 0
                || room.modeRevision() < 0 || room.fieldRevision() < 0) {
            bad();
        }
        if (room.classicMapId().trim().isEmpty()
                || room.classicMapHash().trim().isEmpty()
                || room.classicConfigHash().trim().isEmpty()) {
            bad();
        }
        if (room.setupStage() == null) bad();
        if (room.setupDrawerId() != null && room.setupDrawerId().trim().isEmpty()) bad();
        boolean inMatch = room.phase() == RoomPhase.RUNNING || room.phase() == RoomPhase.FINISHED;
        if (inMatch != (room.matchId() != null)) bad();
        if (room.matchId() != null && room.matchId().trim().isEmpty()) bad();
        if (room.countdownRemainingMs() < 0 || (room.phase() != RoomPhase.COUNTDOWN && room.countdownRemainingMs() != 0)) {
            bad();
        }
        if (room.mode() == GameMode.CLASSIC) {
            if (room.fieldMap() != null || room.fieldRules() != null) bad();
            if (room.setupStage() != FieldSetupStage.NONE || room.setupDrawerId() != null) bad();
            for (ModeRoomPlayer p : room.players()) {
                if (p.fieldReady() != null) bad();
            }
        } else {
            if (room.fieldRules() == null) bad();
            if (room.fieldMap() != null) {
                if (room.fieldMap().mapHash().isEmpty()) bad();
            }
            for (ModeRoomPlayer p : room.players()) {
                if (p.role() == null || inMatch) {
                    if (p.fieldReady() != null) bad();
                } else {
                    if (p.fieldReady() == null) bad();
                    if (p.role() == Role.THIEF && !p.fieldReady().aimReady()) bad();
                }
            }
        }
        if (!room.players().isEmpty() && room.hostPlayerId() == null) bad();
        Set<String> ids = new HashSet<>();
        boolean hostFound = room.hostPlayerId() == null;
        for (ModeRoomPlayer p : room.players()) {
            if (p.playerId().trim().isEmpty() || !ids.add(p.playerId())) bad();
            if (!"CONNECTED".equals(p.connection()) && !"SUSPECT".equals(p.connection())) bad();
            if (p.playerId().equals(room.hostPlayerId())) hostFound = true;
        }
        if (!hostFound) bad();
    }

    private static void validateFieldSnapshot(FieldSnapshot snapshot, String envelopeMatchId) {
        if (snapshot.serverTimeMs() < 0 || snapshot.ackIntentSeq() < 0) bad();
        FieldPlayerView view = snapshot.view();
        if (!Objects.equals(envelopeMatchId, view.matchId())
                || view.tick() < 0
                || view.fieldRevision() < 0
                || view.mapHash().isEmpty()
                || view.remainingTicks() < 0
                || view.marks() < 0
                || view.deliveredCount() < 0) {
            bad();
        }
        FieldSelf self = view.self();
        if (self.playerId().trim().isEmpty()) bad();
        boolean hasPosition = self.poseStatus() == PoseStatus.VALID
                || self.poseStatus() == PoseStatus.OUT_OF_BOUNDS
                || self.poseStatus() == PoseStatus.IN_WALL;
        if (hasPosition != (self.position() != null)) bad();

        if (view.role() == Role.POLICE) {
            if (snapshot.ackIntentSeq() != 0) bad();
            if (view.policeBlip() != null || view.thief() != null || view.beam() == null) bad();
            if (self.aimStatus() == AimStatus.NOT_APPLICABLE) bad();
            if ((self.aimStatus() == AimStatus.VALID) != (self.aimRad() != null)) bad();
            if (self.aimRad() != null && (self.aimRad() < 0 || self.aimRad() >= 2 * Math.PI)) bad();
            if (view.beam().progressTicks() < 0 || view.beam().requiredTicks() <= 0) bad();
        } else {
            if (view.beam() != null || view.thief() == null) bad();
            if (self.aimStatus() != AimStatus.NOT_APPLICABLE || self.aimRad() != null) bad();
            FieldThief thief = view.thief();
            if (thief.protectionRemainingTicks() < 0) bad();
            if (thief.protection() == Protection.NORMAL && thief.protectionRemainingTicks() != 0) bad();
            FieldInteraction interaction = thief.interaction();
            if (interaction.progressTicks() < 0
                    || interaction.requiredTicks() < 0
                    || interaction.progressTicks() > interaction.requiredTicks()) {
                bad();
            }
            Set<String> groundIds = new HashSet<>();
            for (FieldGround g : thief.groundMaterials()) {
                if (g.materialId().trim().isEmpty() || !groundIds.add(g.materialId())) bad();
            }
            Set<String> deliveredIds = new HashSet<>();
            for (String id : thief.deliveredMaterialIds()) {
                if (id.trim().isEmpty() || !deliveredIds.add(id)) bad();
            }
        }
        Set<String> originIds = new HashSet<>();
        for (MaterialOrigin origin : view.origins()) {
            if (origin.materialId().trim().isEmpty() || !originIds.add(origin.materialId())) bad();
        }
    }

    private static void validateMatchResult(MatchResult r, String envelopeMatchId) {
        if (!Objects.equals(envelopeMatchId, r.matchId)
                || r.resultId.trim().isEmpty()
                || r.elapsedTicks < 0
                || r.finalTick < 0
                || r.marks < 0
                || r.deliveredCount < 0) {
            bad();
        }
    }

    private static void validateValue(JsonElement e, Type type) {
        if (e == null || e.isJsonNull()) bad();
        if (type instanceof ParameterizedType p) {
            if (p.getRawType() != java.util.List.class || !e.isJsonArray()) bad();
            Type itemType = p.getActualTypeArguments()[0];
            for (JsonElement item : e.getAsJsonArray()) {
                validateValue(item, itemType);
            }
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
        if (c == int.class || c == Integer.class) {
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) bad();
            try {
                e.getAsBigDecimal().intValueExact();
            } catch (ArithmeticException | NumberFormatException ex) {
                bad();
            }
            return;
        }
        if (c == long.class || c == Long.class) {
            if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) bad();
            try {
                long n = e.getAsBigDecimal().longValueExact();
                if (n < 0 || n > WireCodec.MAX_SAFE_INTEGER) bad();
            } catch (ArithmeticException | NumberFormatException ex) {
                bad();
            }
            return;
        }
        if (c == double.class || c == Double.class) {
            finiteDouble(e);
            return;
        }
        if (c.isEnum()) {
            validateValue(e, String.class);
            String s = e.getAsString();
            for (Object constant : c.getEnumConstants()) {
                if (((Enum<?>) constant).name().equals(s)) return;
            }
            bad();
            return;
        }
        if (!e.isJsonObject()) bad();
        JsonObject o = e.getAsJsonObject();
        if (c.isRecord()) {
            RecordComponent[] components = c.getRecordComponents();
            Set<String> expected = new HashSet<>();
            for (RecordComponent rc : components) {
                expected.add(rc.getName());
                JsonElement val = o.get(rc.getName());
                if (val == null) bad();
                if (val.isJsonNull()) {
                    if (!NULLABLE_FIELDS.contains(c.getSimpleName() + "." + rc.getName())) bad();
                } else {
                    validateValue(val, rc.getGenericType());
                }
            }
            if (!o.keySet().equals(expected)) bad();
            return;
        }
        // Fallback for non-record contract classes such as MatchResult.
        Set<String> expected = new HashSet<>();
        for (java.lang.reflect.Field f : c.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            expected.add(f.getName());
            JsonElement val = o.get(f.getName());
            if (val == null) bad();
            if (val.isJsonNull()) {
                if (!NULLABLE_FIELDS.contains(c.getSimpleName() + "." + f.getName())) bad();
            } else {
                validateValue(val, f.getGenericType());
            }
        }
        if (!o.keySet().equals(expected)) bad();
    }

    private static void correlation(WireCodec.Message m, boolean request, boolean match) {
        if ((m.requestId != null) != request || (m.matchId != null) != match) bad();
    }

    private static void strings(JsonObject b, String... keys) {
        for (String key : keys) WireCodec.string(b, key);
    }

    private static int exactInt(JsonObject b, String key) {
        long v = WireCodec.integer(b, key);
        if (v < Integer.MIN_VALUE || v > Integer.MAX_VALUE) bad();
        return (int) v;
    }

    private static long unsignedLong(JsonObject b, String key) {
        long v = WireCodec.integer(b, key);
        if (v < 0 || v > WireCodec.MAX_SAFE_INTEGER) bad();
        return v;
    }

    private static void finiteDouble(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) bad();
        try {
            double v = e.getAsDouble();
            if (!Double.isFinite(v)) bad();
        } catch (NumberFormatException ex) {
            bad();
        }
    }

    private static void oneOf(JsonObject b, String key, String... values) {
        String actual = WireCodec.string(b, key);
        for (String allowed : values) {
            if (allowed.equals(actual)) return;
        }
        bad();
    }

    private static void bad() {
        throw new IllegalArgumentException("BAD_MESSAGE");
    }

    private static Set<String> names(String... values) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(values)));
    }
}
