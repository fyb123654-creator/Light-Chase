package com.lightchase.client.field;

import com.lightchase.contracts.field.PointMm;

/**
 * The drawing surface: a pan and a zoom over the floor plan.
 *
 * <p>Everything the player sees and everything they touch goes through this. Keeping it in one
 * place is what stops the classic bug where a line is drawn at one place and hit-tested at another:
 * there is a single world-to-screen mapping and both drawing and touches use it.
 *
 * <p>Millimetres in, screen units out. The scale is screen units per millimetre.
 */
public final class FieldCanvas {

    private static final double MIN_SCALE = 0.001;      // 1 UI unit per metre
    private static final double MAX_SCALE = 2.0;        // 2 px per millimetre: very close

    private double centreXmm;
    private double centreYmm;
    private double scale = 0.05;                        // 20 mm per screen unit, a sane default
    private float viewW;
    private float viewH;

    /** Tells the canvas the size of the area it is drawing into. */
    public void resize(float width, float height) {
        this.viewW = Math.max(1f, width);
        this.viewH = Math.max(1f, height);
    }

    public float viewWidth() {
        return viewW;
    }

    public float viewHeight() {
        return viewH;
    }

    public double scale() {
        return scale;
    }

    public PointMm centre() {
        return new PointMm((int) Math.round(centreXmm), (int) Math.round(centreYmm));
    }

    public void centreOn(PointMm point) {
        centreXmm = point.xMm();
        centreYmm = point.yMm();
    }

    /** Drags the plan with the finger: the point under the finger stays under it. */
    public void pan(float dxScreen, float dyScreen) {
        centreXmm -= dxScreen / scale;
        centreYmm += dyScreen / scale;                  // screen y grows downwards
    }

    /** Zooms about a screen point, so the thing under the fingers stays put. */
    public void zoomAt(float screenX, float screenY, double factor) {
        double beforeX = xOf(screenX);
        double beforeY = yOf(screenY);
        scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale * factor));
        double afterX = xOf(screenX);
        double afterY = yOf(screenY);
        centreXmm += beforeX - afterX;
        centreYmm += beforeY - afterY;
    }

    /** Screen x for a floor position, in millimetres. */
    public float screenX(double mmX) {
        return (float) (viewW / 2.0 + (mmX - centreXmm) * scale);
    }

    /** Screen y for a floor position; the screen grows downwards, the floor does not. */
    public float screenY(double mmY) {
        return (float) (viewH / 2.0 - (mmY - centreYmm) * scale);
    }

    /** Floor x for a screen point. */
    public double xOf(float screenX) {
        return centreXmm + (screenX - viewW / 2.0) / scale;
    }

    /** Floor y for a screen point. */
    public double yOf(float screenY) {
        return centreYmm - (screenY - viewH / 2.0) / scale;
    }

    /** Puts the view exactly where an animation wants it, without any easing of its own. */
    public void setView(double newScale, double centreXmm, double centreYmm) {
        this.scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, newScale));
        this.centreXmm = centreXmm;
        this.centreYmm = centreYmm;
    }

    /** Fits a ring into the view with a margin, so a drawn floor becomes visible in one call. */
    public void fit(java.util.List<PointMm> ring, float margin) {
        if (ring == null || ring.size() < 2) {
            return;
        }
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (PointMm p : ring) {
            minX = Math.min(minX, p.xMm());
            maxX = Math.max(maxX, p.xMm());
            minY = Math.min(minY, p.yMm());
            maxY = Math.max(maxY, p.yMm());
        }
        double spanX = Math.max(1, (double) maxX - minX);
        double spanY = Math.max(1, (double) maxY - minY);
        double usableW = Math.max(1f, viewW - 2 * margin);
        double usableH = Math.max(1f, viewH - 2 * margin);
        scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, Math.min(usableW / spanX, usableH / spanY)));
        centreXmm = ((double) minX + maxX) / 2.0;
        centreYmm = ((double) minY + maxY) / 2.0;
    }
}
