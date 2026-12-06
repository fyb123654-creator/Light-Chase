package com.lightchase.client.field;

import com.lightchase.contracts.field.PointMm;

import java.util.List;

/**
 * Converts between the three spaces the field mode uses: millimetres (what is saved), metres (what
 * the rules and the engine use) and screen units (what is drawn).
 *
 * <p>Screen space here is UI space with y pointing up, so a positive map y stays a larger screen y
 * and a map drawn in negative coordinates is not mirrored. The scale is uniform on both axes: a
 * metre must look like a metre in both directions, otherwise a diagonal corridor would be drawn at
 * the wrong angle.
 */
public final class FieldCoordinates {

    /** Maps a rectangle of metres onto a centred screen area with a uniform scale. */
    public record Fit(double minX, double minY, double maxX, double maxY, double scale,
               float screenWidth, float screenHeight, float padding) {

        double widthM() {
            return Math.max(1e-9, maxX - minX);
        }

        double heightM() {
            return Math.max(1e-9, maxY - minY);
        }

        double centreXM() {
            return (minX + maxX) / 2.0;
        }

        double centreYM() {
            return (minY + maxY) / 2.0;
        }
    }

    private FieldCoordinates() {
    }

    /** Fits the saved points, with {@code padding} screen units kept clear on every side. */
    public static Fit fit(List<PointMm> points, float screenWidth, float screenHeight, float padding) {
        if (points == null || points.isEmpty()) {
            return new Fit(-1, -1, 1, 1, Math.min(screenWidth, screenHeight) / 4.0,
                    screenWidth, screenHeight, padding);
        }
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (PointMm p : points) {
            double x = toMetres(p.xMm());
            double y = toMetres(p.yMm());
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }
        double usableW = Math.max(1.0, screenWidth - 2.0 * padding);
        double usableH = Math.max(1.0, screenHeight - 2.0 * padding);
        double scale = Math.min(usableW / Math.max(1e-9, maxX - minX),
                usableH / Math.max(1e-9, maxY - minY));
        return new Fit(minX, minY, maxX, maxY, scale, screenWidth, screenHeight, padding);
    }

    public static float screenX(Fit fit, double xMetres) {
        return (float) (fit.screenWidth / 2.0
                + (xMetres - fit.centreXM()) * fit.scale);
    }

    public static float screenY(Fit fit, double yMetres) {
        return (float) (fit.screenHeight / 2.0
                + (yMetres - fit.centreYM()) * fit.scale);
    }

    public static double worldX(Fit fit, float screenX) {
        return fit.centreXM() + (screenX - fit.screenWidth / 2.0) / fit.scale;
    }

    public static double worldY(Fit fit, float screenY) {
        return fit.centreYM() + (screenY - fit.screenHeight / 2.0) / fit.scale;
    }

    /** Millimetres to metres; the single conversion the whole client uses. */
    public static double toMetres(int millimetres) {
        return millimetres / 1000.0;
    }

    /** Metres to whole millimetres, rounded half away from zero so -0.5 mm is not lost. */
    public static int toMillimetres(double metres) {
        double mm = metres * 1000.0;
        return (int) Math.round(mm);
    }

    public static PointMm quantize(double xMetres, double yMetres) {
        return new PointMm(toMillimetres(xMetres), toMillimetres(yMetres));
    }

    /**
     * Snaps a point to the editor grid.
     *
     * @param stepMm the snap step in millimetres; 0 disables snapping
     */
    public static PointMm snap(PointMm point, int stepMm) {
        if (stepMm <= 0) {
            return point;
        }
        return new PointMm(Math.round((float) point.xMm() / stepMm) * stepMm,
                Math.round((float) point.yMm() / stepMm) * stepMm);
    }

    /** Straight-line distance in metres. */
    public static double distance(double ax, double ay, double bx, double by) {
        return Math.hypot(ax - bx, ay - by);
    }

    /** Signed area of a closed polygon in square metres; negative when the winding is clockwise. */
    public static double signedArea(List<PointMm> ring) {
        double sum = 0;
        for (int i = 0; i < ring.size(); i++) {
            PointMm a = ring.get(i);
            PointMm b = ring.get((i + 1) % ring.size());
            sum += toMetres(a.xMm()) * toMetres(b.yMm()) - toMetres(b.xMm()) * toMetres(a.yMm());
        }
        return sum / 2.0;
    }
}
