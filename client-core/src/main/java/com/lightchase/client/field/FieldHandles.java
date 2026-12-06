package com.lightchase.client.field;

import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;

import java.util.List;

/**
 * Which draggable handle a finger landed on: a boundary corner or one end of a wall.
 *
 * <p>The editor's handles are small in metres but large on screen, so the test is done in screen
 * space with a finger-sized radius. Corners win ties against wall ends: when a wall starts on a
 * corner, the corner is the one the host meant to grab.
 */
public final class FieldHandles {

    public enum Kind { NONE, CORNER, WALL_A, WALL_B }

    /** The handle under the finger, with enough identity to move it later. */
    public static final class Hit {
        public final Kind kind;
        public final int cornerIndex;
        public final String wallId;

        private Hit(Kind kind, int cornerIndex, String wallId) {
            this.kind = kind;
            this.cornerIndex = cornerIndex;
            this.wallId = wallId;
        }

        public boolean found() {
            return kind != Kind.NONE;
        }

        @Override
        public String toString() {
            return kind + (kind == Kind.CORNER ? "#" + cornerIndex : " " + wallId);
        }
    }

    private static final Hit MISS = new Hit(Kind.NONE, -1, null);

    private FieldHandles() {
    }

    /**
     * Finds the nearest handle within {@code radiusPx} of the screen point.
     *
     * @param radiusPx finger tolerance in screen units, not metres
     */
    public static Hit at(List<PointMm> ring, List<Wall> walls, FieldCoordinates.Fit fit,
                         float screenX, float screenY, float radiusPx) {
        Hit best = MISS;
        double bestDistance = radiusPx;
        double limit = radiusPx;

        for (int i = 0; i < ring.size(); i++) {
            double d = distanceTo(fit, ring.get(i), screenX, screenY);
            if (d <= bestDistance) {
                bestDistance = d;
                best = new Hit(Kind.CORNER, i, null);
            }
        }
        // A corner already won at equal distance, so this only replaces a strictly worse hit.
        for (Wall wall : walls) {
            double da = distanceTo(fit, wall.a(), screenX, screenY);
            if (da < bestDistance - 1e-6) {
                bestDistance = da;
                best = new Hit(Kind.WALL_A, -1, wall.id());
            }
            double db = distanceTo(fit, wall.b(), screenX, screenY);
            if (db < bestDistance - 1e-6) {
                bestDistance = db;
                best = new Hit(Kind.WALL_B, -1, wall.id());
            }
        }
        return bestDistance <= limit ? best : MISS;
    }

    private static double distanceTo(FieldCoordinates.Fit fit, PointMm point,
                                     float screenX, float screenY) {
        float x = FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(point.xMm()));
        float y = FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(point.yMm()));
        return Math.hypot(screenX - x, screenY - y);
    }
}
