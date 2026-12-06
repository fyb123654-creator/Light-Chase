package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.Wall;

import org.junit.Test;

import java.util.List;

/** Which handle a finger grabbed, in screen space with a finger-sized tolerance. */
public class FieldHandlesTest {

    private static final float W = 1280f;
    private static final float H = 720f;
    private static final float RADIUS = 48f;

    private static List<PointMm> room() {
        return List.of(new PointMm(0, 0), new PointMm(12000, 0),
                new PointMm(12000, 10000), new PointMm(0, 10000));
    }

    private static FieldCoordinates.Fit fit() {
        return FieldCoordinates.fit(room(), W, H, 40f);
    }

    private static float sx(FieldCoordinates.Fit fit, int mm) {
        return FieldCoordinates.screenX(fit, FieldCoordinates.toMetres(mm));
    }

    private static float sy(FieldCoordinates.Fit fit, int mm) {
        return FieldCoordinates.screenY(fit, FieldCoordinates.toMetres(mm));
    }

    @Test
    public void aCornerIsFoundUnderTheFinger() {
        FieldCoordinates.Fit fit = fit();

        FieldHandles.Hit hit = FieldHandles.at(room(), List.of(), fit,
                sx(fit, 0) + 4f, sy(fit, 0) - 3f, RADIUS);

        assertTrue(hit.found());
        assertEquals(FieldHandles.Kind.CORNER, hit.kind);
        assertEquals(0, hit.cornerIndex);
    }

    @Test
    public void aWallEndIsFoundWhenNoCornerIsCloser() {
        FieldCoordinates.Fit fit = fit();
        Wall wall = new Wall("W1", new PointMm(6000, 0), new PointMm(6000, 4000), List.of());

        FieldHandles.Hit hit = FieldHandles.at(room(), List.of(wall), fit,
                sx(fit, 6000), sy(fit, 4000), RADIUS);

        assertTrue(hit.found());
        assertEquals(FieldHandles.Kind.WALL_B, hit.kind);
        assertEquals("W1", hit.wallId);
    }

    @Test
    public void aCornerWinsWhenAWallStartsOnIt() {
        FieldCoordinates.Fit fit = fit();
        // This wall begins exactly on corner 0.
        Wall wall = new Wall("W1", new PointMm(0, 0), new PointMm(4000, 0), List.of());

        FieldHandles.Hit hit = FieldHandles.at(room(), List.of(wall), fit,
                sx(fit, 0), sy(fit, 0), RADIUS);

        assertEquals(FieldHandles.Kind.CORNER, hit.kind);
        assertEquals(0, hit.cornerIndex);
    }

    @Test
    public void nothingIsGrabbedBeyondTheFingerRadius() {
        FieldCoordinates.Fit fit = fit();

        FieldHandles.Hit hit = FieldHandles.at(room(), List.of(), fit, W / 2f, H / 2f, RADIUS);

        assertFalse(hit.found());
        assertEquals(FieldHandles.Kind.NONE, hit.kind);
    }

    @Test
    public void theNearestOfTwoCloseCornersWins() {
        FieldCoordinates.Fit fit = fit();
        List<PointMm> close = List.of(new PointMm(0, 0), new PointMm(400, 0));

        FieldHandles.Hit hit = FieldHandles.at(close, List.of(), fit,
                sx(fit, 400) - 2f, sy(fit, 0), RADIUS);

        assertEquals(1, hit.cornerIndex);
    }

    @Test
    public void aWallEndThatCollidesWithItsOtherEndStillGivesOneAnswer() {
        FieldCoordinates.Fit fit = fit();
        Wall wall = new Wall("W1", new PointMm(6000, 2000), new PointMm(6000, 2000), List.of());

        FieldHandles.Hit hit = FieldHandles.at(List.of(), List.of(wall), fit,
                sx(fit, 6000), sy(fit, 2000), RADIUS);

        assertTrue(hit.found());
    }
}
