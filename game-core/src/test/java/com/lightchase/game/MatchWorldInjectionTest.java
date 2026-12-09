package com.lightchase.game;

import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.RuleConfig;
import com.lightchase.game.core.ClassicMatchWorld;
import com.lightchase.game.core.MatchWorld;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Proves the classic match state consumes the injected mode-neutral world instead of
 * reaching into {@code WorldGeometry}/{@code MapDefinition} directly.
 */
public class MatchWorldInjectionTest {
    private static final MapDefinition MAP =
            TestMaps.open(10, 10, 5.5, 5.5, 7.5, 5.5);
    private static final RuleConfig RULES = TestMaps.rules(5400);

    private static MatchState state(MatchWorld world) {
        return new MatchState(MAP, RULES, TestMaps.init(), world);
    }

    /** Delegates everything but counts the calls the match state has to make. */
    private static class RecordingWorld implements MatchWorld {
        private final MatchWorld delegate = new ClassicMatchWorld(MAP);
        int canStandCalls;
        int inBeamCalls;
        int inViewRectCalls;
        boolean forceBeamOff;

        @Override
        public boolean canStand(double x, double y, double radius) {
            canStandCalls++;
            return delegate.canStand(x, y, radius);
        }

        @Override
        public boolean inBeam(double policeX, double policeY, double policeHeadingRad,
                              double thiefX, double thiefY, double range, double halfAngleRad) {
            inBeamCalls++;
            return !forceBeamOff
                    && delegate.inBeam(policeX, policeY, policeHeadingRad,
                    thiefX, thiefY, range, halfAngleRad);
        }

        @Override
        public boolean inViewRect(double thiefX, double thiefY, double policeX, double policeY,
                                  double halfWidth, double halfHeight) {
            inViewRectCalls++;
            return delegate.inViewRect(thiefX, thiefY, policeX, policeY, halfWidth, halfHeight);
        }

        @Override
        public boolean segmentBlocked(double x1, double y1, double x2, double y2) {
            return delegate.segmentBlocked(x1, y1, x2, y2);
        }
    }

    /** Refuses every standing position, so spawn validation has to fail. */
    private static final class NoStandingWorld extends RecordingWorld {
        @Override
        public boolean canStand(double x, double y, double radius) {
            return false;
        }
    }

    @Test
    public void constructsThroughTheInjectedWorld() {
        RecordingWorld world = new RecordingWorld();
        MatchState state = state(world);

        assertTrue("spawn validation must ask the world", world.canStandCalls > 0);
        assertTrue("initial visibility must ask the world", world.inBeamCalls > 0);
        assertTrue("initial visibility must ask the world", world.inViewRectCalls > 0);
        assertTrue("open map keeps the thief in the beam", state.policeSeesThief);
    }

    @Test
    public void rejectsSpawnTheInjectedWorldCannotStand() {
        assertThrows(IllegalArgumentException.class, () -> state(new NoStandingWorld()));
    }

    @Test
    public void injectedWorldDrivesTheBeamJudgement() {
        MatchState classic = state(new ClassicMatchWorld(MAP));
        classic.updateLight();
        assertTrue(classic.policeSeesThief);

        RecordingWorld beamOff = new RecordingWorld();
        beamOff.forceBeamOff = true;
        MatchState blocked = state(beamOff);
        blocked.updateLight();
        assertFalse(blocked.policeSeesThief);
        assertFalse(blocked.markedThisStep);
    }
}
