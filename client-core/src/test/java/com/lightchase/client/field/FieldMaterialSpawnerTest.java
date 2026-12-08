package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.field.PointMm;

import org.junit.Test;

import java.util.List;

/** Task points land inside the room, away from the walls, and never on top of each other. */
public class FieldMaterialSpawnerTest {

    private static final List<PointMm> ROOM = List.of(
            new PointMm(0, 0), new PointMm(12000, 0),
            new PointMm(12000, 10000), new PointMm(0, 10000));

    private static final List<List<PointMm>> WALL = List.of(
            List.of(new PointMm(6000, 0), new PointMm(6000, 4000)));

    @Test
    public void everySpawnedPointIsInsideTheRoom() {
        for (FieldMaterialSpawner.Site site : FieldMaterialSpawner.generate(ROOM, WALL, 3, 600, 7L)) {
            assertTrue("pickup outside the room", FieldMaterialSpawner.inside(ROOM, site.pickup));
            assertTrue("delivery outside the room", FieldMaterialSpawner.inside(ROOM, site.delivery));
        }
    }

    @Test
    public void noPointSitsOnTopOfAWall() {
        for (FieldMaterialSpawner.Site site : FieldMaterialSpawner.generate(ROOM, WALL, 3, 600, 11L)) {
            assertTrue(FieldMaterialSpawner.clearance(ROOM, site.pickup) >= 600);
            assertTrue(FieldMaterialSpawner.clearance(ROOM, site.delivery) >= 600);
        }
    }

    @Test
    public void theSameSeedProducesTheSameFloor() {
        List<FieldMaterialSpawner.Site> a = FieldMaterialSpawner.generate(ROOM, WALL, 3, 600, 42L);
        List<FieldMaterialSpawner.Site> b = FieldMaterialSpawner.generate(ROOM, WALL, 3, 600, 42L);

        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.get(i).pickup.xMm(), b.get(i).pickup.xMm());
            assertEquals(a.get(i).delivery.yMm(), b.get(i).delivery.yMm());
        }
    }

    @Test
    public void aDifferentSeedMovesThePoints() {
        List<FieldMaterialSpawner.Site> a = FieldMaterialSpawner.generate(ROOM, WALL, 3, 600, 1L);
        List<FieldMaterialSpawner.Site> b = FieldMaterialSpawner.generate(ROOM, WALL, 3, 600, 2L);

        boolean differs = a.isEmpty() || b.isEmpty()
                || a.get(0).pickup.xMm() != b.get(0).pickup.xMm()
                || a.get(0).pickup.yMm() != b.get(0).pickup.yMm();
        assertTrue("two seeds should not draw the same floor", differs);
    }

    @Test
    public void anOpenRingProducesNothing() {
        assertTrue(FieldMaterialSpawner.generate(List.of(new PointMm(0, 0), new PointMm(1000, 0)),
                List.of(), 3, 500, 5L).isEmpty());
    }

    @Test
    public void aRoomTooSmallForTheClearanceProducesNothingRatherThanPointsOnTheEdge() {
        assertTrue(FieldMaterialSpawner.generate(ROOM, List.of(), 3, 6000, 5L).isEmpty());
    }

    @Test
    public void theInsideTestAgreesWithTheSimpleCases() {
        assertTrue(FieldMaterialSpawner.inside(ROOM, new PointMm(6000, 5000)));
        assertFalse(FieldMaterialSpawner.inside(ROOM, new PointMm(12001, 5000)));
        assertFalse(FieldMaterialSpawner.inside(ROOM, new PointMm(6000, -1)));
    }

    @Test
    public void distanceToAnEdgeIsMeasuredPerpendicular() {
        double d = FieldMaterialSpawner.distanceToSegmentMm(new PointMm(0, 3000),
                new PointMm(0, 0), new PointMm(0, 10000));
        assertEquals(0, d, 1e-6);

        double sideways = FieldMaterialSpawner.distanceToSegmentMm(new PointMm(250, 5000),
                new PointMm(0, 0), new PointMm(0, 10000));
        assertEquals(250, sideways, 1e-6);
    }

    @Test
    public void everyPairIsInsideTheDistanceBand() {
        double span = FieldMaterialSpawner.span(ROOM);
        int min = (int) (span * 0.35);
        int max = (int) (span * 0.75);

        for (FieldMaterialSpawner.Site site
                : FieldMaterialSpawner.generate(ROOM, WALL, 3, 800, min, max, 9L)) {
            double apart = Math.hypot(site.delivery.xMm() - site.pickup.xMm(),
                    site.delivery.yMm() - site.pickup.yMm());
            assertTrue("a pair too close makes the round a formality", apart >= min);
            assertTrue("a pair too far is a different game", apart <= max);
        }
    }

    @Test
    public void anImpossibleBandProducesNoPairsInsteadOfBadOnes() {
        assertTrue(FieldMaterialSpawner.generate(ROOM, WALL, 3, 800, 15000, 20000, 9L).isEmpty());
    }

    @Test
    public void aWideRoomAllowsALongerWalkThanANarrowOne() {
        assertTrue(FieldMaterialSpawner.span(ROOM) > FieldMaterialSpawner.span(
                List.of(new PointMm(0, 0), new PointMm(2000, 0),
                        new PointMm(2000, 2000), new PointMm(0, 2000))));
    }

    @Test
    public void bothExitsSitInsideTheRoomAndFarApart() {
        java.util.List<PointMm> exits =
                FieldMaterialSpawner.exits(ROOM, WALL, 2, 800, 5000, 3L);

        assertEquals(2, exits.size());
        for (PointMm exit : exits) {
            assertTrue(FieldMaterialSpawner.inside(ROOM, exit));
            assertTrue(FieldMaterialSpawner.clearance(ROOM, exit) >= 800);
        }
        double apart = Math.hypot(exits.get(0).xMm() - exits.get(1).xMm(),
                exits.get(0).yMm() - exits.get(1).yMm());
        assertTrue("two exits in the same corner is one exit", apart >= 5000);
    }

    @Test
    public void exitsAreReproducibleFromTheirSeed() {
        java.util.List<PointMm> a = FieldMaterialSpawner.exits(ROOM, WALL, 2, 800, 5000, 77L);
        java.util.List<PointMm> b = FieldMaterialSpawner.exits(ROOM, WALL, 2, 800, 5000, 77L);

        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.get(i).xMm(), b.get(i).xMm());
            assertEquals(a.get(i).yMm(), b.get(i).yMm());
        }
    }
}
