package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.RoleStart;
import com.lightchase.contracts.field.Wall;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Assembles what the drawer has walked into the map the room needs.
 *
 * <p>The two passes only produce the floor and the walls. A playable map also needs the two starts,
 * the three pickup/delivery pairs and the two exits, and those are placed here rather than walked:
 * they are part of the authority's layout, not of the room's shape. Generation is seeded from the
 * floor itself so the same walk always assembles the same map, which is what makes a rejection
 * explainable and a retry identical.
 */
public final class FieldMapBuilder {

    private FieldMapBuilder() {
    }

    /**
     * @param boundary the walked floor
     * @param walls    the walked walls
     * @param rules    the round's limits; they decide the clearances and the pair band
     * @return a draft ready for {@code SUBMIT_FIELD_MAP}, or null when this floor cannot hold one
     */
    public static FieldMapDraft build(List<PointMm> boundary, List<Wall> walls, FieldRules rules) {
        if (boundary == null || boundary.size() < 3 || rules == null) {
            return null;
        }
        List<Wall> keptWalls = walls == null ? List.of() : List.copyOf(walls);
        int clearance = clearanceMm(rules);
        Map<Role, PointMm> starts = FieldStartSites.suggest(boundary, keptWalls, clearance);
        if (starts.size() < 2) {
            return null;
        }

        List<List<PointMm>> wallSegments = new ArrayList<>(keptWalls.size());
        for (Wall wall : keptWalls) {
            wallSegments.add(List.of(wall.a(), wall.b()));
        }
        long seed = boundary.size() * 1000L + keptWalls.size();
        double span = FieldMaterialSpawner.span(boundary);
        int minPair = (int) Math.round(span * 0.30);
        int maxPair = (int) Math.round(span * 0.70);
        List<FieldMaterialSpawner.Site> sites = FieldMaterialSpawner.generate(
                boundary, wallSegments, 3, clearance, minPair, maxPair, seed);
        if (sites.size() < 3) {
            return null;
        }
        List<MaterialSite> materials = new ArrayList<>(sites.size());
        for (int i = 0; i < sites.size(); i++) {
            materials.add(new MaterialSite("M" + (i + 1), sites.get(i).pickup, sites.get(i).delivery));
        }
        List<PointMm> exits = FieldMaterialSpawner.exits(
                boundary, wallSegments, 2, clearance, (int) Math.round(span * 0.45), seed + 1);
        if (exits.size() < 2) {
            return null;
        }
        List<ExitSite> exitSites = new ArrayList<>(exits.size());
        for (int i = 0; i < exits.size(); i++) {
            exitSites.add(new ExitSite("E" + (i + 1), exits.get(i)));
        }
        List<RoleStart> roleStarts = new ArrayList<>(2);
        roleStarts.add(new RoleStart(Role.POLICE, starts.get(Role.POLICE)));
        roleStarts.add(new RoleStart(Role.THIEF, starts.get(Role.THIEF)));
        return new FieldMapDraft(FieldEditorState.SCHEMA_VERSION, FieldEditorState.DEFAULT_REFERENCE_ID,
                List.copyOf(boundary), keptWalls, roleStarts, materials, exitSites);
    }

    /**
     * The distance every placed point keeps from the boundary and from a wall centre line.
     *
     * <p>The server rejects a point that lands inside a wall band, so this has to be wider than the
     * band itself. Half the band plus a comfortable margin is enough for a player to stand on.
     */
    public static int clearanceMm(FieldRules rules) {
        int band = rules == null ? 300 : Math.max(0, rules.wallThicknessMm());
        return Math.max(600, band + 400);
    }
}
