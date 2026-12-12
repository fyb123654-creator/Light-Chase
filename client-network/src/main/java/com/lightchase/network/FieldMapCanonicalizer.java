package com.lightchase.network;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.RoleStart;
import com.lightchase.contracts.field.Wall;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** Canonicalizes FieldMapDraft and computes its deterministic SHA-256 fingerprint per 01 §3.1. */
public final class FieldMapCanonicalizer {
    private static final Gson COMPACT_GSON = new GsonBuilder().create();

    private FieldMapCanonicalizer() {}

    public static FieldMapDraft canonicalize(FieldMapDraft draft) {
        Objects.requireNonNull(draft, "draft");
        List<PointMm> boundary = draft.boundary().stream()
                .map(FieldMapCanonicalizer::copyPoint)
                .collect(Collectors.toList());
        List<Wall> walls = draft.walls().stream()
                .sorted(Comparator.comparing(Wall::id))
                .map(wall -> new Wall(
                        wall.id(),
                        copyPoint(wall.a()),
                        copyPoint(wall.b()),
                        wall.doors().stream()
                                .sorted(Comparator.comparingInt(DoorGap::startMm))
                                .map(door -> new DoorGap(door.id(), door.startMm(), door.endMm()))
                                .collect(Collectors.toList())))
                .collect(Collectors.toList());

        RoleStart policeStart = findStart(draft.starts(), Role.POLICE);
        RoleStart thiefStart = findStart(draft.starts(), Role.THIEF);
        List<RoleStart> starts = List.of(
                new RoleStart(Role.POLICE, copyPoint(policeStart.point())),
                new RoleStart(Role.THIEF, copyPoint(thiefStart.point())));

        List<MaterialSite> materials = draft.materials().stream()
                .sorted(Comparator.comparing(MaterialSite::id))
                .map(m -> new MaterialSite(m.id(), copyPoint(m.pickup()), copyPoint(m.delivery())))
                .collect(Collectors.toList());

        List<ExitSite> exits = draft.exits().stream()
                .sorted(Comparator.comparing(ExitSite::id))
                .map(e -> new ExitSite(e.id(), copyPoint(e.point())))
                .collect(Collectors.toList());

        return new FieldMapDraft(
                draft.schemaVersion(),
                draft.referenceId(),
                boundary,
                walls,
                starts,
                materials,
                exits);
    }

    public static String canonicalJson(FieldMapDraft draft) {
        FieldMapDraft canonical = canonicalize(draft);
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", canonical.schemaVersion());
        root.addProperty("referenceId", canonical.referenceId());

        JsonArray boundary = new JsonArray();
        for (PointMm pt : canonical.boundary()) {
            boundary.add(pointJson(pt));
        }
        root.add("boundary", boundary);

        JsonArray walls = new JsonArray();
        for (Wall wall : canonical.walls()) {
            JsonObject w = new JsonObject();
            w.addProperty("id", wall.id());
            w.add("a", pointJson(wall.a()));
            w.add("b", pointJson(wall.b()));
            JsonArray doors = new JsonArray();
            for (DoorGap door : wall.doors()) {
                JsonObject d = new JsonObject();
                d.addProperty("id", door.id());
                d.addProperty("startMm", door.startMm());
                d.addProperty("endMm", door.endMm());
                doors.add(d);
            }
            w.add("doors", doors);
            walls.add(w);
        }
        root.add("walls", walls);

        JsonArray starts = new JsonArray();
        for (RoleStart start : canonical.starts()) {
            JsonObject s = new JsonObject();
            s.addProperty("role", start.role().name());
            s.add("point", pointJson(start.point()));
            starts.add(s);
        }
        root.add("starts", starts);

        JsonArray materials = new JsonArray();
        for (MaterialSite mat : canonical.materials()) {
            JsonObject m = new JsonObject();
            m.addProperty("id", mat.id());
            m.add("pickup", pointJson(mat.pickup()));
            m.add("delivery", pointJson(mat.delivery()));
            materials.add(m);
        }
        root.add("materials", materials);

        JsonArray exits = new JsonArray();
        for (ExitSite exit : canonical.exits()) {
            JsonObject e = new JsonObject();
            e.addProperty("id", exit.id());
            e.add("point", pointJson(exit.point()));
            exits.add(e);
        }
        root.add("exits", exits);

        return COMPACT_GSON.toJson(root);
    }

    public static String sha256Hex(FieldMapDraft draft) {
        byte[] utf8 = canonicalJson(draft).getBytes(StandardCharsets.UTF_8);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(utf8);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >>> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static PointMm copyPoint(PointMm pt) {
        return new PointMm(pt.xMm(), pt.yMm());
    }

    private static RoleStart findStart(List<RoleStart> starts, Role role) {
        for (RoleStart start : starts) {
            if (start.role() == role) {
                return start;
            }
        }
        throw new IllegalArgumentException("Missing RoleStart for " + role);
    }

    private static JsonObject pointJson(PointMm pt) {
        JsonObject o = new JsonObject();
        o.addProperty("xMm", pt.xMm());
        o.addProperty("yMm", pt.yMm());
        return o;
    }
}
