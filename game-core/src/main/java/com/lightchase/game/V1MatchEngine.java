package com.lightchase.game;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.MatchEngine;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.RuleConfig;
import com.lightchase.contracts.StepInput;
import com.lightchase.contracts.StepResult;

import java.util.Collections;
import java.util.List;

/** The one authoritative classic engine: movement, aim, items, portals and outcomes. */
final class V1MatchEngine implements MatchEngine {
    private final MatchState state;
    private final ViewProjector views;

    V1MatchEngine(MapDefinition map, RuleConfig rules, MatchInit init) {
        this.state = new MatchState(map, rules, init);
        this.views = new ViewProjector(rules, init, state);
    }

    @Override
    public StepResult step(StepInput input) {
        if (state.result != null) {
            return new StepResult(state.tick, false, true, state.result,
                    Collections.emptyList(), Collections.emptyList());
        }
        if (input == null) {
            throw new IllegalArgumentException("StepInput must not be null");
        }
        if (input.tick != state.tick + 1) {
            throw new IllegalArgumentException("Non-consecutive tick: expected "
                    + (state.tick + 1) + ", got " + input.tick);
        }

        // Validate and merge the whole batch before touching state.
        InputMerger.Plan plan = InputMerger.merge(input, state.actors);
        List<Departure> departures = InputMerger.mergeDepartures(input.departures, state.actors);
        state.validateActions(input.actions);

        String before = state.visibilitySignature();
        state.tick = input.tick;
        state.beginStep();
        state.processActions(input.actions, plan);
        state.move(plan);
        state.updateLight();
        if (!state.captured) {
            state.applyDrop(plan);
            state.updateInteractions(plan);
        }
        state.resolveOutcome(departures);

        boolean ended = state.result != null;
        String after = state.visibilitySignature();
        boolean changed = state.tick == 1 || ended || !before.equals(after);
        List<com.lightchase.contracts.PlayerActionResult> actionResults =
                state.takeActionResults();
        List<com.lightchase.contracts.PublicEvent> events = state.takeEvents();
        return new StepResult(state.tick, changed, ended, state.result, actionResults, events);
    }

    @Override
    public PlayerView viewFor(String playerId) {
        return views.project(playerId);
    }

    /** Package-private test seam; production callers use MatchEngine only. */
    MatchState state() {
        return state;
    }

    @Override
    public MatchResult result() {
        return state.result;
    }

    @Override
    public MatchResult abort() {
        return state.abort();
    }
}
