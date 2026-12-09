package com.lightchase.client;

import com.lightchase.contracts.*;
import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;

public class ViewInterpolatorTest {

    private static PlayerView view(String matchId, long tick, double x, double y,
                                   Double opponentX, Double opponentY) {
        return view(matchId, tick, x, y, opponentX, opponentY, false);
    }

    private static PlayerView view(String matchId, long tick, double x, double y,
                                   Double opponentX, Double opponentY, boolean opponentCarrying) {
        return view(matchId, tick, x, y, opponentX, opponentY, opponentCarrying, null);
    }

    private static PlayerView view(String matchId, long tick, double x, double y,
                                   Double opponentX, Double opponentY, boolean opponentCarrying,
                                   Double policeAim) {
        BeamView beam = policeAim == null ? null : new BeamView(4, Math.PI / 6);
        VisibleOpponent opponent = opponentX == null ? null
                : new VisibleOpponent("p2", Role.POLICE, opponentX, opponentY, 0,
                        policeAim, beam, opponentCarrying);
        return new PlayerView(matchId, tick, 0, 0, Role.THIEF, 5400, 0, 0, false,
                new ActorPose("p1", x, y, 0), opponent,
                Collections.singletonList(new OriginStatus("M1", false)),
                new ThiefPrivate(null, Protection.NORMAL, 0, Collections.emptyList(),
                        Collections.emptyList(), new InteractionView(null, null, 0, false, "NO_TARGET")));
    }

    private static PlayerView viewFacing(String matchId, long tick, double headingRad) {
        return new PlayerView(matchId, tick, 0, 0, Role.POLICE, 5400, 0, 0, false,
                new ActorPose("p1", 10, 5, headingRad), null,
                Collections.singletonList(new OriginStatus("M1", false)),
                new ThiefPrivate(null, Protection.NORMAL, 0, Collections.emptyList(),
                        Collections.emptyList(), new InteractionView(null, null, 0, false, "NO_TARGET")));
    }

    @Test public void headingIsInterpolatedAlongTheShortArc() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(viewFacing("m1", 1, Math.toRadians(170)), 1000);
        i.accept(viewFacing("m1", 2, Math.toRadians(-170)), 1100);

        i.sample(1100);
        assertEquals("still on the previous heading at arrival", 170,
                Math.toDegrees(i.selfHeading()), 1e-6);

        i.sample(1150);
        assertEquals("crosses 180 the short way, not 340 the long way", 180,
                Math.abs(Math.toDegrees(i.selfHeading())), 1e-6);

        i.sample(1200);
        // 170 + 20 lands on 190, which is the same direction as -170.
        double deg = Math.toDegrees(i.selfHeading());
        while (deg > 180) deg -= 360;
        assertEquals(-170, deg, 1e-6);
    }

    @Test public void carryingFollowsTheNewestSnapshotAndIsNotInterpolated() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(view("m1", 1, 10, 5, 20.0, 9.0, false), 1000);
        i.sample(1000);
        assertFalse(i.opponentCarrying());

        i.accept(view("m1", 2, 10, 5, 20.0, 9.0, true), 1100);
        i.sample(1150);
        assertTrue("a boolean cannot be half way", i.opponentCarrying());

        i.accept(view("m1", 3, 10, 5, 20.0, 9.0, false), 1200);
        i.sample(1220);
        assertFalse("dropping the material is immediate", i.opponentCarrying());

        i.accept(view("m1", 4, 10, 5, null, null, true), 1300);
        i.sample(1300);
        assertFalse("a hidden opponent carries nothing the police may draw", i.opponentCarrying());
    }

    @Test public void policeAimUsesTheShortArcAndRestartsWhenTheOpponentReappears() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(view("m1", 1, 10, 5, 12.0, 5.0, false, Math.toRadians(350)), 1000);
        i.accept(view("m1", 2, 10, 5, 12.0, 5.0, false, Math.toRadians(20)), 1100);
        i.sample(1150);
        assertEquals(Math.toRadians(5), i.policeAim() % (2 * Math.PI), 1e-9);

        i.accept(view("m1", 3, 10, 5, null, null), 1200);
        i.sample(1200);
        assertFalse(i.opponentVisible());

        i.accept(view("m1", 4, 10, 5, 13.0, 5.0, false, Math.PI), 1300);
        i.sample(1300);
        assertTrue(i.opponentVisible());
        assertEquals(Math.PI, i.policeAim(), 1e-9);
    }

    @Test public void firstSnapshotIsUsedAsIs() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(view("m1", 1, 10, 5, null, null), 1000);
        i.sample(1000);
        assertEquals(10, i.selfX(), 1e-9);
        assertEquals(5, i.selfY(), 1e-9);
    }

    @Test public void secondSnapshotIsReachedAfterTheWindow() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(view("m1", 1, 10, 5, null, null), 1000);
        i.accept(view("m1", 2, 12, 7, null, null), 1100);
        i.sample(1100);
        assertEquals("at arrival the previous position is still the anchor", 10, i.selfX(), 1e-9);
        i.sample(1150);
        assertEquals(11, i.selfX(), 1e-9);
        assertEquals(6, i.selfY(), 1e-9);
        i.sample(1200);
        assertEquals(12, i.selfX(), 1e-9);
        i.sample(5000);
        assertEquals("never overshoots the newest snapshot", 12, i.selfX(), 1e-9);
    }

    @Test public void hiddenOpponentIsNotInterpolated() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(view("m1", 1, 10, 5, 20.0, 9.0), 1000);
        i.accept(view("m1", 2, 10, 5, null, null), 1100);
        i.sample(1100);
        assertFalse("a vanished opponent must disappear on the very first frame", i.opponentVisible());
    }

    @Test public void appearingOpponentStartsAtItsOwnPosition() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(view("m1", 1, 10, 5, null, null), 1000);
        i.accept(view("m1", 2, 10, 5, 20.0, 9.0), 1100);
        i.sample(1100);
        assertTrue(i.opponentVisible());
        assertEquals("no interpolation from a position it never occupied", 20, i.opponentX(), 1e-9);
    }

    @Test public void newMatchResetsTheHistory() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(view("m1", 90, 10, 5, 20.0, 9.0), 1000);
        i.accept(view("m2", 1, 3, 3, null, null), 1100);
        i.sample(1100);
        assertEquals("a new match must not be interpolated from the old one", 3, i.selfX(), 1e-9);
        assertFalse(i.opponentVisible());
    }

    @Test public void clearStopsSampling() {
        ViewInterpolator i = new ViewInterpolator(100);
        i.accept(view("m1", 1, 10, 5, 20.0, 9.0), 1000);
        i.clear();
        i.sample(1000);
        assertFalse(i.hasCurrent());
        assertFalse(i.opponentVisible());
    }
}
