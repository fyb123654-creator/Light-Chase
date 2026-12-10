package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.field.PointMm;

import org.junit.Test;

import java.util.List;

/** The canvas is the only place a screen point becomes a floor point. */
public class FieldCanvasTest {

    private static FieldCanvas canvas() {
        FieldCanvas c = new FieldCanvas();
        c.resize(1000f, 500f);
        return c;
    }

    @Test
    public void theCentreOfTheViewIsTheCentreOfThePlan() {
        FieldCanvas c = canvas();
        c.centreOn(new PointMm(5000, 5000));

        assertEquals(500f, c.screenX(5000), 1e-3);
        assertEquals(250f, c.screenY(5000), 1e-3);
    }

    @Test
    public void aScreenPointMapsBackToTheFloorPointUnderIt() {
        FieldCanvas c = canvas();
        c.centreOn(new PointMm(3000, 4000));

        double mmX = c.xOf(700f);
        double mmY = c.yOf(120f);

        assertEquals(700f, c.screenX(mmX), 1e-2);
        assertEquals(120f, c.screenY(mmY), 1e-2);
    }

    @Test
    public void draggingRightMovesThePlanRight() {
        FieldCanvas c = canvas();
        c.centreOn(new PointMm(0, 0));
        float before = c.screenX(0);

        c.pan(100f, 0f);

        assertTrue("the same floor point should now sit further right", c.screenX(0) > before);
    }

    @Test
    public void zoomingKeepsThePointUnderTheFingers() {
        FieldCanvas c = canvas();
        c.centreOn(new PointMm(1000, 1000));
        double beforeX = c.xOf(300f);
        double beforeY = c.yOf(400f);

        c.zoomAt(300f, 400f, 2.0);

        assertEquals(beforeX, c.xOf(300f), 1e-2);
        assertEquals(beforeY, c.yOf(400f), 1e-2);
    }

    @Test
    public void zoomIsClampedToSomethingUsable() {
        FieldCanvas c = canvas();
        for (int i = 0; i < 100; i++) {
            c.zoomAt(500f, 250f, 2.0);
        }
        assertTrue(c.scale() <= 2.0 + 1e-9);

        for (int i = 0; i < 200; i++) {
            c.zoomAt(500f, 250f, 0.5);
        }
        assertTrue(c.scale() >= 0.001 - 1e-12);
    }

    @Test
    public void fittingARingCentresItAndKeepsItInsideTheView() {
        FieldCanvas c = canvas();
        List<PointMm> ring = List.of(new PointMm(0, 0), new PointMm(12000, 0),
                new PointMm(12000, 10000), new PointMm(0, 10000));

        c.fit(ring, 20f);

        assertEquals(6000, c.centre().xMm(), 1);
        assertEquals(5000, c.centre().yMm(), 1);
        assertTrue("the whole floor must be inside the view", c.screenX(0) >= 0);
        assertTrue(c.screenX(12000) <= 1000f + 1e-3);
        assertTrue(c.screenY(0) <= 500f + 1e-3);
    }
}
