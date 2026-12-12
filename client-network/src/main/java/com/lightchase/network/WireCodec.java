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
import com.lightchase.contracts.Protocol;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomMember;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomSnapshot;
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
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.contracts.field.RoleStart;
import com.lightchase.contracts.field.Wall;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Version 5 JSON envelope and message schemas for CLASSIC and FIELD. */
public final class WireCodec {
    public static final int MAX_BYTES = 64 * 1024;
    public static final long MAX_SAFE_INTEGER = 9007199254740991L;

    public static final class Message {
        public final int v;
        public final String type, requestId, matchId;
        public final long seq;
        public final JsonObject body;
        private Message(int v, String type, long seq, String requestId, String matchId, JsonObject body) {
            this.v=v; this.type=type; this.seq=seq; this.requestId=requestId; this.matchId=matchId; this.body=body;
        }
    }
    /** Parses the envelope before checking its version or body schema. */
    public Message decodeFrame(String text) {
        JsonObject o = WireJson.parse(text);
        exactFields(o, "v","type","seq","requestId","matchId","body");
        long seq = integer(o, "seq");
        long version = integer(o, "v");
        if(version<1 || version>Integer.MAX_VALUE || seq<1 || seq>MAX_SAFE_INTEGER) throw new IllegalArgumentException("BAD_MESSAGE");
        if(!o.get("body").isJsonObject()) throw new IllegalArgumentException("BAD_MESSAGE");
        String request = nullableString(o,"requestId");
        if(request != null && (request.isEmpty() || request.length() > 64)) throw new IllegalArgumentException("BAD_MESSAGE");
        return new Message((int)version, string(o,"type"), seq, request, nullableString(o,"matchId"),o.getAsJsonObject("body"));
    }


    public static void exactFields(JsonObject o,String... names) {
        Set<String> expected=new HashSet<>(Arrays.asList(names));
        if(!o.keySet().equals(expected)) throw new IllegalArgumentException("BAD_MESSAGE");
    }
    public static String string(JsonObject o,String key) {
        JsonElement e=o.get(key);
        if(e==null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("BAD_MESSAGE");
        return e.getAsString();
    }
    public static String nullableString(JsonObject o,String key) {
        JsonElement e=o.get(key);
        if(e==null) throw new IllegalArgumentException("BAD_MESSAGE");
        return e.isJsonNull()?null:string(o,key);
    }
    public static long integer(JsonObject o,String key) {
        JsonElement e=o.get(key);
        if(e==null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("BAD_MESSAGE");
        try { return e.getAsBigDecimal().longValueExact(); }
        catch(ArithmeticException | NumberFormatException ex) { throw new IllegalArgumentException("BAD_MESSAGE", ex); }
    }
    public static boolean bool(JsonObject o,String key) {
        JsonElement e=o.get(key);
        if(e==null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) throw new IllegalArgumentException("BAD_MESSAGE");
        return e.getAsBoolean();
    }

    private static final Set<String> CLIENT_TYPES = names(
            "HELLO", "CREATE_ROOM", "JOIN_ROOM", "SELECT_ROLE", "SET_READY", "START_MATCH", "SET_MODE",
            "SUBMIT_FIELD_MAP", "FIELD_DRAW_PREVIEW", "CONFIRM_FIELD_SETUP", "RESTART_FIELD_DRAW",
            "FIELD_POSE", "FIELD_INTENT", "INPUT",
            "HEARTBEAT", "LEAVE_ROOM", "RETURN_LOBBY", "RESULT_ACK");

    private static final Set<String> SERVER_TYPES = names(
            "WELCOME", "ACK", "ERROR", "ROOM_STATE",
            "FIELD_DRAW_PREVIEW",
            "SNAPSHOT", "FIELD_SNAPSHOT", "GAME_OVER", "PONG");

    private static final Set<String> CONTROL_ACTIONS = names(
            "HELLO", "CREATE_ROOM", "JOIN_ROOM", "SELECT_ROLE", "SET_READY", "START_MATCH",
            "SET_MODE", "SUBMIT_FIELD_MAP", "CONFIRM_FIELD_SETUP", "RESTART_FIELD_DRAW",
            "LEAVE_ROOM", "RETURN_LOBBY");

    private static final Set<String> MATCH_ACTIONS = names(
            "FIELD_INTENT", "INPUT", "RETURN_LOBBY", "RESULT_ACK");

    private static final Set<String> NULLABLE_FIELDS = names(
            "PlayerView.opponent",
            "PlayerView.thief",
            "ThiefPrivate.carriedMaterialId",
            "InteractionView.candidate",
            "InteractionView.active",
            "RoomSnapshot.hostPlayerId",
            "RoomSnapshot.fieldMap",
            "RoomSnapshot.fieldRules",
            "RoomSnapshot.matchId",
            "RoomSnapshot.setupDrawerId",
            "RoomSnapshot.boundaryDrawerId",
            "RoomMember.role",
            "RoomMember.fieldReady",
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

    private final Gson gson = new GsonBuilder().serializeNulls().create();

    public Message decodeClient(String text) {
        Message m = decodeFrame(text);
        validateClient(m);
        return m;
    }

    public Message decodeServer(String text) {
        Message m = decodeFrame(text);
        validateServer(m);
        return m;
    }

    public void validateClient(Message m) {
        if (m.v != Protocol.VERSION) {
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
                exactFields(b, "clientBuild", "mapHash", "configHash");
                strings(b, "clientBuild", "mapHash", "configHash");
            }
            case "JOIN_ROOM" -> {
                boolean hasCreate = b.has("create");
                if (b.has("gameMode")) {
                    if (hasCreate) {
                        exactFields(b, "roomId", "gameMode", "create");
                    } else {
                        exactFields(b, "roomId", "gameMode");
                    }
                    oneOf(b, "gameMode", GameMode.CLASSIC.name(), GameMode.FIELD.name());
                } else {
                    if (hasCreate) exactFields(b, "roomId", "create");
                    else exactFields(b, "roomId");
                }
                string(b, "roomId");
                if (hasCreate) bool(b, "create");
            }
            case "CREATE_ROOM" -> {
                exactFields(b, "gameMode");
                oneOf(b, "gameMode", GameMode.CLASSIC.name(), GameMode.FIELD.name());
            }
            case "START_MATCH" -> exactFields(b);
            case "SELECT_ROLE" -> {
                exactFields(b, "role");
                String role = nullableString(b, "role");
                if (role != null && !Role.POLICE.name().equals(role) && !Role.THIEF.name().equals(role)) {
                    bad();
                }
            }
            case "SET_READY" -> {
                exactFields(b, "ready");
                bool(b, "ready");
            }
            case "SET_MODE" -> {
                if (b.has("sharedFieldSetup")) {
                    exactFields(b, "mode", "sharedFieldSetup");
                    oneOf(b, "mode", GameMode.FIELD.name());
                    if (!bool(b, "sharedFieldSetup")) bad();
                } else {
                    exactFields(b, "mode");
                    oneOf(b, "mode", GameMode.CLASSIC.name(), GameMode.FIELD.name());
                }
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
                if (b.has("stage")) {
                    exactFields(b, "stage");
                    oneOf(b, "stage", "BOUNDARY", "WALL");
                } else {
                    exactFields(b, "fieldRevision", "confirmed");
                    unsignedLong(b, "fieldRevision");
                    bool(b, "confirmed");
                }
            }
            case "RESTART_FIELD_DRAW" -> {
                if (b.has("targetStage")) {
                    exactFields(b, "fieldRevision", "targetStage");
                    unsignedLong(b, "fieldRevision");
                    oneOf(b, "targetStage", "BOUNDARY", "WALL");
                } else if (b.has("baseFieldRevision")) {
                    exactFields(b, "baseFieldRevision");
                    unsignedLong(b, "baseFieldRevision");
                } else {
                    exactFields(b);
                }
            }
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
                exactFields(b, "inputSeq", "moveX", "moveY", "interactHeld", "dropId");
                unsignedLong(b, "inputSeq");
                finiteDouble(b.get("moveX"));
                finiteDouble(b.get("moveY"));
                bool(b, "interactHeld");
                if (!b.get("dropId").isJsonNull()) {
                    unsignedLong(b, "dropId");
                }
            }
            case "HEARTBEAT" -> {
                exactFields(b, "nonce");
                unsignedLong(b, "nonce");
            }
            case "LEAVE_ROOM" -> {
                exactFields(b, "reason");
                oneOf(b, "reason", "QUIT", "BACKGROUND");
            }
            case "RETURN_LOBBY", "RESULT_ACK" -> {
                exactFields(b, "resultId");
                String resultId = string(b, "resultId");
                if (resultId.trim().isEmpty()) bad();
            }
            default -> bad();
        }
    }

    public void validateServer(Message m) {
        if (m.v != Protocol.VERSION) {
            throw new IllegalArgumentException("VERSION_MISMATCH");
        }
        if (!SERVER_TYPES.contains(m.type)) {
            bad();
        }
        JsonObject b = m.body;
        switch (m.type) {
            case "WELCOME" -> {
                correlation(m, true, false);
                exactFields(b, "sessionId", "playerId", "protocolVersion",
                        "mapHash", "configHash", "heartbeatMs", "disconnectMs");
                strings(b, "sessionId", "playerId", "mapHash", "configHash");
                if (exactInt(b, "protocolVersion") != Protocol.VERSION) bad();
                exactInt(b, "heartbeatMs");
                exactInt(b, "disconnectMs");
            }
            case "ACK" -> {
                exactFields(b, "action");
                String action = string(b, "action");
                if (!CONTROL_ACTIONS.contains(action) || "HELLO".equals(action)) bad();
                correlation(m, true, "RETURN_LOBBY".equals(action));
            }
            case "ERROR" -> {
                exactFields(b, "code", "message", "fatal");
                strings(b, "code", "message");
                bool(b, "fatal");
            }
            case "ROOM_STATE" -> {
                correlation(m, false, false);
                RoomSnapshot room = body(m, RoomSnapshot.class);
                validateRoomState(room);
            }
            case "FIELD_DRAW_PREVIEW" -> {
                correlation(m, false, false);
                FieldDrawPreview preview = body(m, FieldDrawPreview.class);
                validateDrawPreview(preview);
            }
            case "SNAPSHOT" -> {
                correlation(m, false, true);
                validateValue(b, PlayerView.class);
                double progress = b.get("markProgress").getAsDouble();
                boolean police = Role.POLICE.name().equals(string(b, "role"));
                if (progress < 0.0 || progress > 1.0 || police != b.get("thief").isJsonNull()) bad();
            }
            case "FIELD_SNAPSHOT" -> {
                correlation(m, false, true);
                FieldSnapshot snapshot = body(m, FieldSnapshot.class);
                validateFieldSnapshot(snapshot, m.matchId);
            }
            case "GAME_OVER" -> {
                correlation(m, false, true);
                MatchResult result = body(m, MatchResult.class);
                validateMatchResult(result);
            }
            case "PONG" -> {
                correlation(m, false, false);
                exactFields(b, "nonce", "serverTimeMs");
                unsignedLong(b, "nonce");
                unsignedLong(b, "serverTimeMs");
            }
            default -> bad();
        }
    }

    public <T> T body(Message message, Class<T> type) {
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
        String text = encode(type, seq, requestId, matchId, body);
        if (client) {
            decodeClient(text);
        } else {
            decodeServer(text);
        }
        return text;
    }

    /** Serializes an envelope. Use the directional methods to validate outbound schemas. */
    public String encode(String type, long seq, String requestId, String matchId, Object body) {
        JsonObject o = new JsonObject();
        o.addProperty("v", Protocol.VERSION);
        o.addProperty("type", type);
        o.addProperty("seq", seq);
        o.add("requestId", requestId == null ? JsonNull.INSTANCE : new JsonPrimitive(requestId));
        o.add("matchId", matchId == null ? JsonNull.INSTANCE : new JsonPrimitive(matchId));
        JsonElement encodedBody = gson.toJsonTree(body);
        if (body instanceof RoomSnapshot room && !room.sharedFieldSetup()) {
            // Keep the v5 shape for Classic and staged FIELD clients.
            encodedBody.getAsJsonObject().remove("boundaryDrawerId");
            encodedBody.getAsJsonObject().remove("confirmedCount");
        }
        o.add("body", encodedBody);
        return gson.toJson(o);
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

    private static void validateRoomState(RoomSnapshot room) {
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
            for (RoomMember p : room.players()) {
                if (p.fieldReady() != null) bad();
            }
        } else {
            if (room.fieldRules() == null) bad();
            if (room.fieldMap() != null) {
                if (room.fieldMap().mapHash().isEmpty()) bad();
            }
            for (RoomMember p : room.players()) {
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
        for (RoomMember p : room.players()) {
            if (p.playerId().trim().isEmpty() || !ids.add(p.playerId())) bad();
            if (!"CONNECTED".equals(p.connection()) && !"SUSPECT".equals(p.connection())) bad();
            if (p.playerId().equals(room.hostPlayerId())) hostFound = true;
        }
        if (!hostFound) bad();
        if (room.sharedFieldSetup()) {
            int count = room.confirmedCount();
            String drawer = room.boundaryDrawerId();
            if (room.mode() != GameMode.FIELD
                    || room.setupStage() != FieldSetupStage.NONE || room.setupDrawerId() != null
                    || count < 0 || count > ids.size()
                    || (drawer != null && (ids.size() != 2 || !ids.contains(drawer)))
                    || (room.fieldMap() != null && drawer == null && !inMatch)
                    || (count > 0 && room.fieldMap() == null)
                    || (room.phase() == RoomPhase.COUNTDOWN && count != 2)) bad();
        }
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

    private static void validateMatchResult(MatchResult r) {
        if (r.matchId.trim().isEmpty()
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
                if (n < 0 || n > MAX_SAFE_INTEGER) bad();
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
        // Android desugars Java records, so Class.isRecord() is false in the APK even though the
        // JVM tests see records. Read the declared fields so both runtimes validate the same shape.
        Set<String> expected = new HashSet<>();
        boolean stagedRoom = c == RoomSnapshot.class
                && !o.has("confirmedCount") && !o.has("boundaryDrawerId");
        for (Field f : c.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || Modifier.isTransient(f.getModifiers()) || f.isSynthetic()) {
                continue;
            }
            if (stagedRoom && ("confirmedCount".equals(f.getName()) || "boundaryDrawerId".equals(f.getName()))) {
                continue;
            }
            expected.add(f.getName());
            JsonElement val = o.get(f.getName());
            if (val == null) bad();
            if (val.isJsonNull()) {
                if (!NULLABLE_FIELDS.contains(c.getSimpleName() + "." + f.getName())) bad();
            } else {
                validateValue(val, f.getGenericType());
            }
        }
        if (!o.keySet().equals(expected)) {
            throw new IllegalArgumentException("BAD_MESSAGE extra " + c.getSimpleName() + " "
                    + o.keySet() + " expected " + expected);
        }
    }

    private static void correlation(Message m, boolean request, boolean match) {
        if ((m.requestId != null) != request || (m.matchId != null) != match) bad();
    }

    private static void strings(JsonObject b, String... keys) {
        for (String key : keys) string(b, key);
    }

    private static int exactInt(JsonObject b, String key) {
        long v = integer(b, key);
        if (v < Integer.MIN_VALUE || v > Integer.MAX_VALUE) bad();
        return (int) v;
    }

    private static long unsignedLong(JsonObject b, String key) {
        long v = integer(b, key);
        if (v < 0 || v > MAX_SAFE_INTEGER) bad();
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
        String actual = string(b, key);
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
