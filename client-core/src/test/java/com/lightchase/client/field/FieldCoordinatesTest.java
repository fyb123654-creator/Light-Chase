package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.field.PointMm;

import org.junit.Test;

import java.util.List;

/** Metres, millimetres and screen units must round-trip without mirroring or stretching. */
public class FieldCoordinatesTest {

    private static final float W = 1280f;
    private static final float H = 720f;
    private static final float PAD = 40f;

    @Test
    public void metresAndMillimetresRoundTrip() {
        for (int mm : new int[] {0, 1, -1, 250, -250, 12345, -12345}) {
            assertEquals(mm, FieldCoordinates.toMillimetres(FieldCoordinates.toMetres(mm)));
        }
    }

    @Test
    public void aScreenPointMapsBackToTheSameMetre() {
        List<PointMm> ring = List.of(
                new PointMm(-3000, -2000), new PointMm(5000, -2000),
                new PointMm(5000, 4000), new PointMm(-3000, 4000));
        FieldCoordinates.Fit fit = FieldCoordinates.fit(ring, W, H, PAD);

        double x = 1.25;
        double y = -0.75;
        double backX = FieldCoordinates.worldX(fit, FieldCoordinates.screenX(fit, x));
        double backY = FieldCoordinates.worldY(fit, FieldCoordinates.screenY(fit, y));

        assertEquals(x, backX, 1e-6);
        assertEquals(y, backY, 1e-6);
    }

    @Test
    public void negativeCoordinatesAreNotMirrored() {
        List<PointMm> ring = List.of(
                new PointMm(-8000, -4000), new PointMm(-2000, -4000),
                new PointMm(-2000, 2000), new PointMm(-8000, 2000));
        FieldCoordinates.Fit fit = FieldCoordinates.fit(ring, W, H, PAD);

        float left = FieldCoordinates.screenX(fit, -8.0);
        float right = FieldCoordinates.screenX(fit, -2.0);
        float bottom = FieldCoordinates.screenY(fit, -4.0);
        float top = FieldCoordinates.screenY(fit, 2.0);

        assertTrue("smaller map x must stay further left", left < right);
        assertTrue("smaller map y must stay lower on screen", bottom < top);
    }

    @Test
    public void theScaleIsTheSameOnBothAxes() {
        // A 10 m x 3 m corridor: without a uniform scale a square would draw as a rectangle.
        List<PointMm> ring = List.of(
                new PointMm(0, 0), new PointMm(10000, 0),
                new PointMm(10000, 3000), new PointMm(0, 3000));
        FieldCoordinates.Fit fit = FieldCoordinates.fit(ring, W, H, PAD);

        float tenMetresX = FieldCoordinates.screenX(fit, 10.0) - FieldCoordinates.screenX(fit, 0.0);
        float tenMetresY = FieldCoordinates.screenY(fit, 10.0) - FieldCoordinates.screenY(fit, 0.0);

        assertEquals(tenMetresX, tenMetresY, 1e-3f);
    }

    @Test
    public void anEmptyMapStillProducesAUsableFit() {
        FieldCoordinates.Fit fit = FieldCoordinates.fit(List.of(), W, H, PAD);

        assertTrue(fit.scale() > 0);
        assertTrue(FieldCoordinates.screenX(fit, 0) > 0);
    }

    @Test
    public void snappingMovesAPointToTheNearestGridStep() {
        PointMm snapped = FieldCoordinates.snap(new PointMm(1049, -1051), 100);

        assertEquals(1000, snapped.xMm());
        assertEquals(-1100, snapped.yMm());
    }

    @Test
    public void snappingCanBeDisabled() {
        PointMm point = new PointMm(1049, -1051);

        assertEquals(point, FieldCoordinates.snap(point, 0));
    }

    @Test
    public void theSignedAreaTellsTheWindingDirection() {
        List<PointMm> ccw = List.of(
                new PointMm(0, 0), new PointMm(2000, 0), new PointMm(2000, 2000), new PointMm(0, 2000));
        List<PointMm> cw = List.of(
                new PointMm(0, 0), new PointMm(0, 2000), new PointMm(2000, 2000), new PointMm(2000, 0));

        assertTrue(FieldCoordinates.signedArea(ccw) > 0);
        assertTrue(FieldCoordinates.signedArea(cw) < 0);
        assertEquals(4.0, Math.abs(FieldCoordinates.signedArea(ccw)), 1e-9);
    }
}
