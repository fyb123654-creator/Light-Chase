package com.lightchase.client.field;

import com.lightchase.contracts.field.DoorGap;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Splits a wall into the pieces that are actually solid.
 *
 * <p>A {@link DoorGap} is a distance range along the wall's own axis, measured from its first
 * endpoint in millimetres. Drawing the wall as one band would put a solid line across every
 * doorway, which is both wrong to look at and wrong to reason about, so the band is cut here and
 * the renderer only ever draws the pieces.
 */
public final class WallSegments {

    /** One solid piece of a wall, in the same millimetre space as the draft. */
    public static final class Piece {
        public final PointMm a;
        public final PointMm b;

        public Piece(PointMm a, PointMm b) {
            this.a = a;
            this.b = b;
        }
    }

    private WallSegments() {
    }

    /** The solid parts of a wall, in order from its first endpoint. */
    public static List<Piece> solid(Wall wall) {
        List<Piece> pieces = new ArrayList<>();
        double length = lengthMm(wall);
        if (length <= 0) {
            return pieces;
        }
        List<DoorGap> doors = new ArrayList<>(wall.doors());
        doors.sort(Comparator.comparingInt(DoorGap::startMm));

        double cursor = 0;
        for (DoorGap door : doors) {
            double start = clamp(door.startMm(), 0, length);
            double end = clamp(door.endMm(), 0, length);
            if (end <= start) {
                continue;
            }
            if (start > cursor) {
                pieces.add(new Piece(at(wall, cursor), at(wall, start)));
            }
            cursor = Math.max(cursor, end);
        }
        if (cursor < length) {
            pieces.add(new Piece(at(wall, cursor), at(wall, length)));
        }
        return pieces;
    }

    /** True when the millimetre point lies inside a door opening of this wall. */
    public static boolean inDoorway(Wall wall, int mmAlongWall) {
        for (DoorGap door : wall.doors()) {
            if (mmAlongWall >= door.startMm() && mmAlongWall <= door.endMm()) {
                return true;
            }
        }
        return false;
    }

    private static double lengthMm(Wall wall) {
        return Math.hypot(wall.b().xMm() - wall.a().xMm(), wall.b().yMm() - wall.a().yMm());
    }

    /** The point at a distance along the wall, interpolated in millimetres. */
    private static PointMm at(Wall wall, double mm) {
        double length = lengthMm(wall);
        if (length <= 0) {
            return wall.a();
        }
        double t = mm / length;
        return new PointMm(
                (int) Math.round(wall.a().xMm() + (wall.b().xMm() - wall.a().xMm()) * t),
                (int) Math.round(wall.a().yMm() + (wall.b().yMm() - wall.a().yMm()) * t));
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
