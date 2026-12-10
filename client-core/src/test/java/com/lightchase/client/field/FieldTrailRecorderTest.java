package com.lightchase.client.field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lightchase.contracts.field.PointMm;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** A walked trail becomes a wall the rules would accept. */
public class FieldTrailRecorderTest {

    /** Walks an axis-aligned rectangle, one point every {@code stepMm}. */
    private static List<PointMm> walk(double widthMm, double heightMm, double stepMm) {
        List<PointMm> points = new ArrayList<>();
        for (double x = 0; x <= widthMm; x += stepMm) points.add(new PointMm((int) x, 0));
        for (double y = stepMm; y <= heightMm; y += stepMm) points.add(new PointMm((int) widthMm, (int) y));
        for (double x = widthMm - stepMm; x >= 0; x -= stepMm) points.add(new PointMm((int) x, (int) heightMm));
        for (double y = heightMm - stepMm; y >= stepMm; y -= stepMm) points.add(new PointMm(0, (int) y));
        return points;
    }

    @Test
    public void aWalkedRectangleBecomesFourCorners() {
        FieldTrailRecorder recorder = new FieldTrailRecorder(100);
        for (PointMm p : walk(12000, 10000, 200)) {
            recorder.add(p);
        }

        List<PointMm> ring = recorder.boundary(300, 1);

        assertTrue("a rectangle must not turn into a polygon of a thousand points", ring.size() <= 8);
        assertTrue("and it must still be a polygon", ring.size() >= 3);
    }

    @Test
    public void manualCornerTapsKeepTheAreaOfTheDrawnFloor() {
        List<PointMm> corners = List.of(new PointMm(0, 0), new PointMm(12000, 0),
                new PointMm(12000, 10000), new PointMm(0, 10000));
        FieldTrailRecorder recorder = new FieldTrailRecorder(100);
        corners.forEach(recorder::add);
        recorder.add(corners.get(0));

        assertEquals(corners, recorder.boundary(300, 0));
        assertEquals(120.0, FieldCoordinates.signedArea(recorder.boundary(300, 0)), 0.0);
    }

    @Test
    public void standingStillDoesNotAddPoints() {
        FieldTrailRecorder recorder = new FieldTrailRecorder(100);

        assertTrue(recorder.add(new PointMm(0, 0)));
        assertFalse(recorder.add(new PointMm(10, 0)));
        assertFalse(recorder.add(new PointMm(20, 5)));
        assertTrue(recorder.add(new PointMm(200, 0)));

        assertEquals(2, recorder.size());
    }

    @Test
    public void comingHomeIsRecognised() {
        FieldTrailRecorder recorder = new FieldTrailRecorder(100);
        for (PointMm p : walk(12000, 10000, 500)) {
            recorder.add(p);
        }
        recorder.add(new PointMm(100, 100));

        assertTrue(recorder.backAtStart(1000));
    }

    @Test
    public void aWalkThatStoppedShortStillClosesTheRing() {
        FieldTrailRecorder recorder = new FieldTrailRecorder(100);
        List<PointMm> points = walk(12000, 10000, 400);
        // stop early: the player turned around before reaching the start again
        for (PointMm p : points.subList(0, points.size() - 3)) {
            recorder.add(p);
        }

        List<PointMm> ring = recorder.boundary(400, 1);

        assertEquals("the closing point must not be duplicated",
                ring.size(), ring.stream().distinct().toList().size());
    }

    @Test
    public void tooFewPointsProduceNoBoundaryInsteadOfASliver() {
        FieldTrailRecorder recorder = new FieldTrailRecorder(100);
        recorder.add(new PointMm(0, 0));
        recorder.add(new PointMm(3000, 0));

        assertTrue(recorder.boundary(200, 1).isEmpty());
    }

    @Test
    public void simplificationKeepsEveryCornerOfAMeasuredRoom() {
        List<PointMm> room = List.of(new PointMm(0, 0), new PointMm(6000, 0),
                new PointMm(6000, 4000), new PointMm(2000, 4000),
                new PointMm(2000, 8000), new PointMm(0, 8000));

        List<PointMm> simplified = FieldTrailRecorder.douglasPeucker(room, 300);

        assertEquals("an L shape has six corners and all of them matter", room, simplified);
    }

    @Test
    public void smoothingMovesTheMiddleAndNotTheEnds() {
        List<PointMm> points = List.of(new PointMm(0, 0), new PointMm(1000, 900),
                new PointMm(2000, 0));

        List<PointMm> smoothed = FieldTrailRecorder.smooth(points, 1);

        assertEquals(points.get(0), smoothed.get(0));
        assertEquals(points.get(2), smoothed.get(2));
        assertEquals("the spike is pulled towards its neighbours", 450, smoothed.get(1).yMm());
    }

    @Test
    public void aNoisyWalkIsPulledBackTowardsTheWall() {
        FieldTrailRecorder noisy = new FieldTrailRecorder(100);
        for (int x = 0; x <= 8000; x += 200) {
            int jitter = (x / 200) % 2 == 0 ? 0 : 220;
            noisy.add(new PointMm(x, jitter));
        }
        for (int x = 8000; x >= 0; x -= 200) {
            noisy.add(new PointMm(x, 5000));
        }

        List<PointMm> ring = noisy.boundary(500, 2);

        assertTrue("noise must not survive as corners", ring.size() <= 10);
    }
}
