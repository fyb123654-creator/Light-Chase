package com.lightchase.client;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class V2WorldLayerTest {

    @Test
    public void fitKeepsTheMapAspectAndCentresIt() {
        V2WorldLayer.Fit fit = V2WorldLayer.fit(24, 18, 0f, 0f, 1600f, 720f);
        assertEquals(40f, fit.scale(), 1e-4);
        assertEquals(320f, fit.x0(), 1e-4);
        assertEquals(0f, fit.baseY(), 1e-4);
        assertEquals(320f, fit.x(0), 1e-4);
        assertEquals(1280f, fit.x(24), 1e-4);
        assertEquals(0f, fit.y(0), 1e-4);
        assertEquals(720f, fit.y(18), 1e-4);
    }

    @Test
    public void fitUsesTheTighterAxisAndTopOffset() {
        V2WorldLayer.Fit fit = V2WorldLayer.fit(24, 18, 0f, 100f, 1600f, 360f);
        assertEquals(20f, fit.scale(), 1e-4);
        assertEquals(560f, fit.x0(), 1e-4);
        // 360 px tall band starting 100 px from the top leaves 360 bottom-up units below it.
        assertEquals(260f, fit.baseY(), 1e-4);
        assertEquals(620f, fit.y(18), 1e-4);
    }

    @Test
    public void fitSurvivesADegenerateRectangle() {
        V2WorldLayer.Fit fit = V2WorldLayer.fit(0, 0, 10f, 20f, 0f, 0f);
        assertEquals(0f, fit.scale(), 1e-6);
        assertEquals(1, fit.mapHeight());
    }
}
