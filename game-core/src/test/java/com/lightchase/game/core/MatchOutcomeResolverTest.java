package com.lightchase.game.core;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class MatchOutcomeResolverTest {

    private static final String POLICE = "p";
    private static final String THIEF = "t";

    @Test
    public void timeoutWinsOverEverythingElse() {
        MatchOutcomeResolver.Outcome outcome = MatchOutcomeResolver.resolve(
                100L, 100, true, true,
                List.of(new Departure(POLICE, DepartureReason.QUIT)), POLICE);

        assertEquals(Role.POLICE, outcome.winner());
        assertEquals(ResultReason.TIMEOUT, outcome.reason());
        assertNull(outcome.departedPlayerId());
    }

    @Test
    public void captureWinsOverEscape() {
        MatchOutcomeResolver.Outcome outcome = MatchOutcomeResolver.resolve(
                10L, 100, true, true, List.of(), POLICE);

        assertEquals(Role.POLICE, outcome.winner());
        assertEquals(ResultReason.CAPTURED, outcome.reason());
    }

    @Test
    public void escapeGivesTheThiefTheWin() {
        MatchOutcomeResolver.Outcome outcome = MatchOutcomeResolver.resolve(
                10L, 100, false, true, null, POLICE);

        assertEquals(Role.THIEF, outcome.winner());
        assertEquals(ResultReason.ESCAPED, outcome.reason());
    }

    @Test
    public void noTerminalConditionReturnsNull() {
        assertNull(MatchOutcomeResolver.resolve(10L, 100, false, false, List.of(), POLICE));
        assertNull(MatchOutcomeResolver.resolve(10L, 100, false, false, null, POLICE));
    }

    @Test
    public void singleDepartureGivesTheOtherPlayerTheWin() {
        MatchOutcomeResolver.Outcome policeLeft = MatchOutcomeResolver.resolve(
                10L, 100, false, false,
                List.of(new Departure(POLICE, DepartureReason.QUIT)), POLICE);
        assertEquals(Role.THIEF, policeLeft.winner());
        assertEquals(ResultReason.QUIT, policeLeft.reason());
        assertEquals(POLICE, policeLeft.departedPlayerId());

        MatchOutcomeResolver.Outcome thiefLeft = MatchOutcomeResolver.resolve(
                10L, 100, false, false,
                List.of(new Departure(THIEF, DepartureReason.DISCONNECT)), POLICE);
        assertEquals(Role.POLICE, thiefLeft.winner());
        assertEquals(ResultReason.DISCONNECT, thiefLeft.reason());
        assertEquals(THIEF, thiefLeft.departedPlayerId());
    }

    @Test
    public void twoDeparturesAreBothLeft() {
        MatchOutcomeResolver.Outcome outcome = MatchOutcomeResolver.resolve(
                10L, 100, false, false,
                List.of(new Departure(POLICE, DepartureReason.BACKGROUND),
                        new Departure(THIEF, DepartureReason.QUIT)), POLICE);

        assertNull(outcome.winner());
        assertEquals(ResultReason.BOTH_LEFT, outcome.reason());
        assertNull(outcome.departedPlayerId());
    }

    @Test
    public void backgroundDepartureKeepsItsReason() {
        MatchOutcomeResolver.Outcome outcome = MatchOutcomeResolver.resolve(
                10L, 100, false, false,
                List.of(new Departure(POLICE, DepartureReason.BACKGROUND)), POLICE);

        assertEquals(Role.THIEF, outcome.winner());
        assertEquals(ResultReason.BACKGROUND, outcome.reason());
    }
}
