package com.lightchase.game.field;

import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.MapPoint;
import com.lightchase.contracts.MaterialPoint;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.SpawnPose;
import com.lightchase.game.field.FieldMatchWorld.Point;
import com.lightchase.game.field.FieldMatchWorld.Segment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Metric field data converted to the classic {@link MapDefinition} used by the shared
 * match state. Geometry stays in {@link FieldMatchWorld}; the map only carries spawns,
 * task points and exits.
 *
 * <p>Ported from the v3 prototype and adapted to main's field data: exits keep their
 * validated field ids (instead of being renumbered {@code E1..En}), and the delivery
 * convention is {@code "D-" + materialId} so it cannot collide with a field id
 * ({@code [A-Z][A-Z0-9_]{0,15}} does not allow {@code '-'}).
 */
public final class FieldLayout {
    public record Material(String id, Point pickup, Point delivery) {
    }

    public record Exit(String id, Point point) {
    }

    private final String id;
    private final List<Point> boundary;
    private final List<Segment> walls;
    private final double wallThickness;
    private final Point policeStart;
    private final Point thiefStart;
    private final List<Material> materials;
    private final List<Exit> exits;
    private final double widthM;
    private final double heightM;

    public FieldLayout(
            String id,
            List<Point> boundary,
            List<Segment> walls,
            double wallThickness,
            Point policeStart,
            Point thiefStart,
            List<Material> materials,
            List<Exit> exits,
            double widthM,
            double heightM) {
        this.id = id;
        this.boundary = List.copyOf(boundary);
        this.walls = List.copyOf(walls);
        this.wallThickness = wallThickness;
        this.policeStart = policeStart;
        this.thiefStart = thiefStart;
        this.materials = List.copyOf(materials);
        this.exits = List.copyOf(exits);
        this.widthM = widthM;
        this.heightM = heightM;
    }

    public FieldMatchWorld world() {
        return new FieldMatchWorld(boundary, walls, wallThickness);
    }

    /**
     * Classic task/spawn view of the field layout. The integer width/height are the
     * metre bounding box rounded up; they satisfy the shared {@code MapDefinition}
     * guards only, because beams, sight and standing all come from {@link #world()}.
     */
    public MapDefinition map() {
        List<MaterialPoint> materialPoints = new ArrayList<>();
        List<MapPoint> deliveries = new ArrayList<>();
        for (Material material : materials) {
            materialPoints.add(new MaterialPoint(
                    material.id(), material.pickup().x(), material.pickup().y(),
                    deliveryId(material.id())));
            deliveries.add(new MapPoint(
                    deliveryId(material.id()), material.delivery().x(), material.delivery().y()));
        }
        List<MapPoint> exitPoints = new ArrayList<>();
        for (Exit exit : exits) {
            exitPoints.add(new MapPoint(exit.id(), exit.point().x(), exit.point().y()));
        }
        Map<Role, SpawnPose> spawns = new LinkedHashMap<>();
        spawns.put(Role.POLICE, new SpawnPose(policeStart.x(), policeStart.y(), 0));
        spawns.put(Role.THIEF, new SpawnPose(thiefStart.x(), thiefStart.y(), 0));
        return new MapDefinition(id, 1,
                Math.max(1, (int) Math.ceil(widthM)), Math.max(1, (int) Math.ceil(heightM)),
                List.of(), spawns, materialPoints, deliveries, exitPoints);
    }

    private static String deliveryId(String materialId) {
        return "D-" + materialId;
    }
}
