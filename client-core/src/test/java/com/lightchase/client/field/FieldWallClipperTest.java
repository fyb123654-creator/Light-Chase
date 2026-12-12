package com.lightchase.client.field;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.field.PointMm;

import org.junit.Test;

import java.util.List;

/** Walls stop at the floor edge; that is the boundary's whole job. */
public class FieldWallClipperTest {

    private static final List<PointMm> RING = List.of(
            new PointMm(0, 0), new PointMm(10000, 0),
            new PointMm(10000, 8000), new PointMm(0, 8000));

    @Test
    public void aWallInsideTheRingIsUntouched() {
        PointMm[] kept = FieldWallClipper.clip(new PointMm(1000, 1000),
                new PointMm(4000, 1000), RING);

        assertNotNull(kept);
        assertTrue(kept[0].xMm() <= 1000 && kept[1].xMm() >= 4000);
    }

    @Test
    public void aWallFromInsideToOutsideIsCutAtTheEdge() {
        PointMm[] kept = FieldWallClipper.clip(new PointMm(5000, 1000),
                new PointMm(13000, 1000), RING);

        assertNotNull(kept);
        assertTrue("the far end stops at the floor edge", kept[1].xMm() <= 10000);
        assertTrue(kept[1].xMm() > 9500);
    }

    @Test
    public void aWallEntirelyOutsideDisappears() {
        PointMm[] kept = FieldWallClipper.clip(new PointMm(12000, 1000),
                new PointMm(15000, 1000), RING);

        assertNull(kept);
    }

    @Test
    public void aWallCrossingTheFloorKeepsOnlyItsInsidePart() {
        PointMm[] kept = FieldWallClipper.clip(new PointMm(-2000, 4000),
                new PointMm(12000, 4000), RING);

        assertNotNull(kept);
        assertTrue(kept[0].xMm() >= 0);
        assertTrue(kept[1].xMm() <= 10000);
    }

    @Test
    public void insideTestKnowsTheMiddleFromTheOutside() {
        assertTrue(FieldWallClipper.inside(5000, 4000, RING));
        assertFalse(FieldWallClipper.inside(12000, 4000, RING));
    }
}
