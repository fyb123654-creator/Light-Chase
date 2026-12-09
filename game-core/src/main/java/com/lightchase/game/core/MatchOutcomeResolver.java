package com.lightchase.game.core;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;

import java.util.List;

/**
 * Centers the match-ending priority in one place. The caller still owns the
 * mutable match state and decides when to reset interactions.
 */
public final class MatchOutcomeResolver {
    private MatchOutcomeResolver() {
    }

    public record Outcome(Role winner, ResultReason reason, String departedPlayerId) {
    }

    public static Outcome resolve(
            long tick,
            int durationTicks,
            boolean captured,
            boolean escaped,
            List<Departure> departures,
            String policePlayerId) {
        if (tick >= durationTicks) {
            return new Outcome(Role.POLICE, ResultReason.TIMEOUT, null);
        }
        if (captured) {
            return new Outcome(Role.POLICE, ResultReason.CAPTURED, null);
        }
        if (escaped) {
            return new Outcome(Role.THIEF, ResultReason.ESCAPED, null);
        }
        if (departures == null || departures.isEmpty()) {
            return null;
        }
        if (departures.size() >= 2) {
            return new Outcome(null, ResultReason.BOTH_LEFT, null);
        }
        Departure departure = departures.get(0);
        Role winner = departure.playerId.equals(policePlayerId) ? Role.THIEF : Role.POLICE;
        return new Outcome(winner, reasonOf(departure.reason), departure.playerId);
    }

    private static ResultReason reasonOf(DepartureReason reason) {
        switch (reason) {
            case QUIT:
                return ResultReason.QUIT;
            case BACKGROUND:
                return ResultReason.BACKGROUND;
            case DISCONNECT:
                return ResultReason.DISCONNECT;
            default:
                throw new IllegalArgumentException("Unknown departure reason: " + reason);
        }
    }
}
