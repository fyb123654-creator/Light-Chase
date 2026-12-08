package com.lightchase.contracts;

/** Immutable map definition. Extension lists are empty for legacy v1 maps. */
public final class MapDefinition {
    public final String mapId;
    public final int mapVersion;
    public final int width;
    public final int height;
    public final java.util.List<WallCell> walls;
    public final java.util.Map<Role, SpawnPose> spawns;
    public final java.util.List<MaterialPoint> materials;
    public final java.util.List<MapPoint> deliveries;
    public final java.util.List<MapPoint> exits;
    public final java.util.List<ItemSpawn> itemSpawns;
    public final java.util.List<CardSpawn> cardSpawns;
    public final java.util.List<PortalDefinition> portals;

    /** Legacy constructor used by v1 maps and existing tests. */
    public MapDefinition(String mapId, int mapVersion, int width, int height,
                         java.util.List<WallCell> walls,
                         java.util.Map<Role, SpawnPose> spawns,
                         java.util.List<MaterialPoint> materials,
                         java.util.List<MapPoint> deliveries,
                         java.util.List<MapPoint> exits) {
        this(mapId, mapVersion, width, height, walls, spawns, materials, deliveries, exits,
                java.util.Collections.emptyList(), java.util.Collections.emptyList(),
                java.util.Collections.emptyList());
    }

    public MapDefinition(String mapId, int mapVersion, int width, int height,
                         java.util.List<WallCell> walls,
                         java.util.Map<Role, SpawnPose> spawns,
                         java.util.List<MaterialPoint> materials,
                         java.util.List<MapPoint> deliveries,
                         java.util.List<MapPoint> exits,
                         java.util.List<ItemSpawn> itemSpawns,
                         java.util.List<CardSpawn> cardSpawns,
                         java.util.List<PortalDefinition> portals) {
        this.mapId = mapId;
        this.mapVersion = mapVersion;
        this.width = width;
        this.height = height;
        this.walls = copy(walls);
        this.spawns = java.util.Collections.unmodifiableMap(
                new java.util.HashMap<>(spawns == null ? java.util.Collections.emptyMap() : spawns));
        this.materials = copy(materials);
        this.deliveries = copy(deliveries);
        this.exits = copy(exits);
        this.itemSpawns = copy(itemSpawns);
        this.cardSpawns = copy(cardSpawns);
        this.portals = copy(portals);
    }

    private static <T> java.util.List<T> copy(java.util.List<T> values) {
        return java.util.Collections.unmodifiableList(new java.util.ArrayList<>(
                values == null ? java.util.Collections.emptyList() : values));
    }
}
