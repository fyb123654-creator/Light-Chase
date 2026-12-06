package com.lightchase.game.field;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.lightchase.contracts.Departure;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldIntent;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.contracts.field.RoleStart;
import com.lightchase.contracts.field.Wall;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Shared field fixtures and builders for A-side tests. */
final class FieldTestFixtures {

    static final String MATCH_ID = "field-test-01";
    static final String POLICE_ID = "p-police";
    static final String THIEF_ID = "p-thief";
    static final String MAP_HASH = "390d54b45cd2e7de0c081494210b8b90a6649a26d90d0919a734edb28fdf5f1b";

    private static final Gson GSON = new Gson();

    private FieldTestFixtures() {
    }

    static String resource(String name) {
        try (InputStream in = FieldTestFixtures.class.getResourceAsStream("/field-v1/" + name)) {
            if (in == null) {
                throw new IllegalStateException("Missing test fixture /field-v1/" + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static FieldMapDraft sampleDraft() {
        return GSON.fromJson(resource("map-draft.json"), FieldMapDraft.class);
    }

    static FieldRules sampleRules() {
        return GSON.fromJson(resource("rules.json"), FieldRules.class);
    }

    static FieldMap compile(FieldMapDraft draft, FieldRules rules) {
        FieldGeometry geometry = new DefaultFieldGeometryService().validateAndCompile(draft, rules);
        return new FieldMap(draft, MAP_HASH, geometry);
    }

    static FieldMap sampleMap() {
        return compile(sampleDraft(), sampleRules());
    }

    static List<OpaqueBand> fixtureBands() {
        JsonObject frame = JsonParser.parseString(resource("room-running.json")).getAsJsonObject();
        JsonObject fieldMap = frame.getAsJsonObject("body").getAsJsonObject("fieldMap");
        Type type = new TypeToken<List<OpaqueBand>>() {
        }.getType();
        return GSON.fromJson(fieldMap.getAsJsonObject("geometry").getAsJsonArray("wallBands"), type);
    }

    static GeometryCases geometryCases() {
        return GSON.fromJson(resource("geometry-cases.json"), GeometryCases.class);
    }

    static MatchInit init() {
        return new MatchInit(MATCH_ID, POLICE_ID, THIEF_ID);
    }

    static FieldMatchEngine engine(FieldMap map, FieldRules rules, FieldLivePose police, FieldLivePose thief) {
        return new DefaultFieldMatchEngineFactory().create(map, rules, 2L, init(), police, thief);
    }

    static FieldLivePose pose(double x, double y) {
        return new FieldLivePose(PoseStatus.VALID, new PointM(x, y), null);
    }

    static FieldLivePose aimPose(double x, double y, double aimRad) {
        return new FieldLivePose(PoseStatus.VALID, new PointM(x, y), aimRad);
    }

    static FieldLivePose stale() {
        return new FieldLivePose(PoseStatus.STALE, null, null);
    }

    static FieldLivePose noPose() {
        return new FieldLivePose(PoseStatus.NO_POSE, null, null);
    }

    static FieldLivePose lost() {
        return new FieldLivePose(PoseStatus.TRACKING_LOST, null, null);
    }

    static FieldLivePose outOfBounds(double x, double y) {
        return new FieldLivePose(PoseStatus.OUT_OF_BOUNDS, new PointM(x, y), null);
    }

    static FieldLivePose inWall(double x, double y) {
        return new FieldLivePose(PoseStatus.IN_WALL, new PointM(x, y), null);
    }

    static FieldIntent held() {
        return new FieldIntent(THIEF_ID, 1L, true, null);
    }

    static FieldIntent released() {
        return new FieldIntent(THIEF_ID, 1L, false, null);
    }

    static FieldIntent drop(long dropId) {
        return new FieldIntent(THIEF_ID, 1L, true, dropId);
    }

    static FieldStepInput step(long tick, FieldLivePose police, FieldLivePose thief, FieldIntent... intents) {
        return new FieldStepInput(tick, police, thief, List.of(intents), List.of());
    }

    static FieldStepInput step(long tick, FieldLivePose police, FieldLivePose thief,
                               List<Departure> departures, FieldIntent... intents) {
        return new FieldStepInput(tick, police, thief, List.of(intents), departures);
    }

    static FieldRules rulesWith(int durationTicks, int minAreaM2, int maxAreaM2, int maxSpanMm, int wallThicknessMm) {
        FieldRules base = sampleRules();
        return new FieldRules(base.tickRate(), durationTicks, base.countdownMs(), base.beamRangeM(),
                base.beamHalfAngleRad(), base.beamMarkTicks(), base.maxMarks(), base.invisibleTicks(),
                base.immuneTicks(), base.observationRangeM(), base.interactionRangeM(),
                base.interactionTicks(), base.spawnRangeM(), base.poseMaxAgeMs(), base.intentLeaseMs(),
                wallThicknessMm, minAreaM2, maxAreaM2, maxSpanMm, base.maxVertices(), base.maxWalls(),
                base.maxDoors(), base.minSegmentMm(), base.minDoorWidthMm());
    }

    static FieldRules rulesWithDuration(int durationTicks) {
        return rulesWith(durationTicks, 100, 1200, 50000, 300);
    }

    static FieldRules rulesWithArea(int minAreaM2, int maxAreaM2) {
        return rulesWith(7200, minAreaM2, maxAreaM2, 50000, 300);
    }

    static FieldRules rulesWithSpan(int maxSpanMm) {
        return rulesWith(7200, 100, 1200, maxSpanMm, 300);
    }

    static FieldRules rulesWithThickness(int wallThicknessMm) {
        return rulesWith(7200, 100, 1200, 50000, wallThicknessMm);
    }

    static FieldRules rulesWithBeam(int beamMarkTicks) {
        FieldRules base = sampleRules();
        return new FieldRules(base.tickRate(), base.durationTicks(), base.countdownMs(), base.beamRangeM(),
                base.beamHalfAngleRad(), beamMarkTicks, base.maxMarks(), base.invisibleTicks(),
                base.immuneTicks(), base.observationRangeM(), base.interactionRangeM(),
                base.interactionTicks(), base.spawnRangeM(), base.poseMaxAgeMs(), base.intentLeaseMs(),
                base.wallThicknessMm(), base.minAreaM2(), base.maxAreaM2(), base.maxSpanMm(),
                base.maxVertices(), base.maxWalls(), base.maxDoors(), base.minSegmentMm(),
                base.minDoorWidthMm());
    }

    static FieldMapDraft draft(List<PointMm> boundary, List<Wall> walls, List<RoleStart> starts,
                               List<MaterialSite> materials, List<ExitSite> exits) {
        return new FieldMapDraft(1, FieldMapValidator.REFERENCE_ID, boundary, walls, starts, materials, exits);
    }

    static FieldMapDraft withBoundary(FieldMapDraft draft, List<PointMm> boundary) {
        return new FieldMapDraft(draft.schemaVersion(), draft.referenceId(), boundary, draft.walls(),
                draft.starts(), draft.materials(), draft.exits());
    }

    static FieldMapDraft withWalls(FieldMapDraft draft, List<Wall> walls) {
        return new FieldMapDraft(draft.schemaVersion(), draft.referenceId(), draft.boundary(), walls,
                draft.starts(), draft.materials(), draft.exits());
    }

    static FieldMapDraft withStarts(FieldMapDraft draft, List<RoleStart> starts) {
        return new FieldMapDraft(draft.schemaVersion(), draft.referenceId(), draft.boundary(), draft.walls(),
                starts, draft.materials(), draft.exits());
    }

    static FieldMapDraft withMaterials(FieldMapDraft draft, List<MaterialSite> materials) {
        return new FieldMapDraft(draft.schemaVersion(), draft.referenceId(), draft.boundary(), draft.walls(),
                draft.starts(), materials, draft.exits());
    }

    static FieldMapDraft withExits(FieldMapDraft draft, List<ExitSite> exits) {
        return new FieldMapDraft(draft.schemaVersion(), draft.referenceId(), draft.boundary(), draft.walls(),
                draft.starts(), draft.materials(), exits);
    }

    static PointMm mm(int xMm, int yMm) {
        return new PointMm(xMm, yMm);
    }

    static List<PointMm> rect(int minX, int minY, int maxX, int maxY) {
        return List.of(mm(minX, minY), mm(maxX, minY), mm(maxX, maxY), mm(minX, maxY));
    }

    static Wall wall(String id, int ax, int ay, int bx, int by, DoorGap... doors) {
        return new Wall(id, mm(ax, ay), mm(bx, by), List.of(doors));
    }

    static DoorGap door(String id, int startMm, int endMm) {
        return new DoorGap(id, startMm, endMm);
    }

    static RoleStart start(Role role, int x, int y) {
        return new RoleStart(role, mm(x, y));
    }

    static MaterialSite material(String id, int pickupX, int pickupY, int deliveryX, int deliveryY) {
        return new MaterialSite(id, mm(pickupX, pickupY), mm(deliveryX, deliveryY));
    }

    static ExitSite exit(String id, int x, int y) {
        return new ExitSite(id, mm(x, y));
    }

    static List<MaterialSite> sampleMaterials() {
        return new ArrayList<>(sampleDraft().materials());
    }

    static final class GeometryCases {
        List<PointCase> points;
        List<BeamCase> beamCases;
        List<InteractionCase> interactionCases;
    }

    static final class PointCase {
        String label;
        PointM point;
        String status;
    }

    static final class BeamCase {
        String label;
        PointM police;
        PointM thief;
        double aimRad;
        boolean blocked;
        boolean eligibleToMark;
        boolean policeBlip;
    }

    static final class InteractionCase {
        String label;
        PointM thief;
        PointM target;
        boolean eligible;
    }
}
