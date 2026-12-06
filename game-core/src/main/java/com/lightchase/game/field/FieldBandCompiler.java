package com.lightchase.game.field;

import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.FieldGeometry;
import com.lightchase.contracts.field.FieldMapDraft;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.Wall;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Turns validated walls into the canonical opaque bands shared by the server, the rules engine
 * and both clients. Doors are removed from the solid intervals; there is no round-cap or polygon
 * union, so a band that crosses another opening still blocks as the editor preview shows.
 */
final class FieldBandCompiler {

    private FieldBandCompiler() {
    }

    static FieldGeometry compile(FieldMapDraft draft, FieldRules rules) {
        double halfWidth = rules.wallThicknessMm() / 2000.0;
        List<Wall> walls = new ArrayList<>(draft.walls());
        walls.sort(Comparator.comparing(Wall::id));
        List<OpaqueBand> bands = new ArrayList<>();
        for (Wall wall : walls) {
            bands.addAll(compileWall(wall, halfWidth));
        }
        return new FieldGeometry(bands);
    }

    private static List<OpaqueBand> compileWall(Wall wall, double halfWidth) {
        double ax = wall.a().xMm() / 1000.0;
        double ay = wall.a().yMm() / 1000.0;
        double bx = wall.b().xMm() / 1000.0;
        double by = wall.b().yMm() / 1000.0;
        double dx = bx - ax;
        double dy = by - ay;
        double length = Math.hypot(dx, dy);
        double ux = dx / length;
        double uy = dy / length;
        List<DoorGap> doors = new ArrayList<>(wall.doors());
        doors.sort(Comparator.comparingInt(DoorGap::startMm));
        List<OpaqueBand> bands = new ArrayList<>();
        double cursor = 0.0;
        for (DoorGap door : doors) {
            double start = door.startMm() / 1000.0;
            double end = door.endMm() / 1000.0;
            if (start > cursor) {
                bands.add(band(wall.id(), ax, ay, ux, uy, cursor, start, halfWidth));
            }
            cursor = end;
        }
        if (cursor < length) {
            bands.add(band(wall.id(), ax, ay, ux, uy, cursor, length, halfWidth));
        }
        return bands;
    }

    private static OpaqueBand band(String wallId, double ax, double ay, double ux, double uy,
                                   double from, double to, double halfWidth) {
        return new OpaqueBand(wallId,
                new PointM(ax + ux * from, ay + uy * from),
                new PointM(ax + ux * to, ay + uy * to),
                halfWidth);
    }
}
