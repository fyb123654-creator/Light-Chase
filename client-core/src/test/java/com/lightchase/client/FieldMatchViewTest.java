package com.lightchase.client;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The field page's metric projection: metres are the world unit, so the drawn size of the floor
 * grid and the placeholder actors must follow the real-world scale instead of the screen size.
 * These are the pure maths behind {@link FieldMatchView}, checkable without a GL context.
 */
public class FieldMatchViewTest {

    @Test
    public void oneMetreIsAPixelCountDerivedFromTheViewport() {
        float scale = FieldMatchView.pixelsPerMetre(1280f, 720f);
        assertEquals("12 m across the shorter (720 px) axis", 60f, scale, 1e-6f);
        assertEquals("the whole span fills the shorter axis",
                720f, scale * (float) FieldMatchView.VIEW_SPAN_METRES, 1e-3f);
    }

    @Test
    public void theMetricScaleAdaptsToTheScreenAndNotTheOtherWayRound() {
        float phone = FieldMatchView.pixelsPerMetre(1280f, 720f);
        float tablet = FieldMatchView.pixelsPerMetre(2560f, 1440f);
        float small = FieldMatchView.pixelsPerMetre(800f, 600f);
        assertEquals("doubling both axes doubles the pixels per metre", phone * 2f, tablet, 1e-6f);
        assertEquals(600f / 12f, small, 1e-6f);
    }

    @Test
    public void placeholderActorsAreSizedInMetres() {
        float scale = FieldMatchView.pixelsPerMetre(1280f, 720f);
        assertEquals("a 0.8 m actor on a 60 px/m screen is 48 px",
                48f, FieldMatchView.boxSizePixels(scale), 1e-6f);
        assertEquals("the actor's real size does not depend on the screen",
                (float) FieldMatchView.ACTOR_SIZE_METRES,
                FieldMatchView.boxSizePixels(scale) / scale, 1e-6f);
        assertEquals("the 1 m scale bar follows the same scale",
                scale, FieldMatchView.SCALE_BAR_METRES * scale, 1e-6f);
    }

    @Test
    public void theCameraSitsInTheMiddleAndMetresMapLinearly() {
        float scale = FieldMatchView.pixelsPerMetre(1280f, 720f);
        assertEquals("the camera centre is the screen centre (x)",
                640f, FieldMatchView.screenX(5.0, 5.0, scale, 1280f), 1e-6f);
        assertEquals("the camera centre is the screen centre (y)",
                360f, FieldMatchView.screenY(5.0, 5.0, scale, 720f), 1e-6f);
        assertEquals("one metre right of the camera is one scale-step right",
                640f + scale, FieldMatchView.screenX(6.0, 5.0, scale, 1280f), 1e-6f);
        assertEquals("one metre below the camera is scale-step down (y-up)",
                360f - scale, FieldMatchView.screenY(4.0, 5.0, scale, 720f), 1e-6f);
        assertTrue("world positions left of the camera stay left of centre",
                FieldMatchView.screenX(4.0, 5.0, scale, 1280f) < 640f);
    }
}
