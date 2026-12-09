package com.lightchase.game;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.RuleConfig;
import com.lightchase.game.field.FieldLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Thin field adapter over the classic MatchState. It injects real-world poses
 * instead of merging movement input, but uses the same marking, task,
 * interaction, protection and outcome core.
 */
public final class FieldMatchDriver {
    public record Pose(double x, double y, double headingRad, boolean valid) {
        public static Pose valid(double x, double y, double headingRad) {
            return new Pose(x, y, headingRad, true);
        }

        public static Pose invalid() {
            return new Pose(0, 0, 0, false);
        }
    }

    private final MatchState state;
    private final ViewProjector views;

    public FieldMatchDriver(FieldLayout layout, RuleConfig rules, MatchInit init) {
        this.state = new MatchState(layout.map(), rules, init, layout.world());
        this.views = new ViewProjector(rules, init, state);
    }

    public PlayerView step(
            long tick,
            Pose police,
            Pose thief,
            boolean held,
            boolean pressEdge,
            boolean releaseEdge,
            Long dropId,
            List<Departure> departures) {
        if (state.result != null) {
            return views.project(state.init.policePlayerId);
        }
        if (tick != state.tick + 1) {
            throw new IllegalArgumentException(
                    "Non-consecutive tick: expected " + (state.tick + 1) + ", got " + tick);
        }
        state.tick = tick;
        if (police != null && police.valid()) {
            state.police.x = police.x();
            state.police.y = police.y();
            state.police.headingRad = police.headingRad();
        }
        if (thief != null && thief.valid()) {
            state.thief.x = thief.x();
            state.thief.y = thief.y();
            state.thief.headingRad = thief.headingRad();
        }
        state.refreshProtection(tick);
        state.updateLight();
        if (!state.captured) {
            List<Long> drops = new ArrayList<>();
            if (dropId != null) {
                drops.add(dropId);
            }
            InputMerger.PlayerStep thiefStep = new InputMerger.PlayerStep(
                    0, 0, false, held, pressEdge, releaseEdge, drops);
            boolean dropPulse = state.applyDrop(thiefStep);
            state.updateInteraction(thiefStep, state.markedThisStep, dropPulse);
        }
        state.resolveOutcome(departures);
        return views.project(state.init.policePlayerId);
    }

    public PlayerView viewFor(String playerId) {
        return views.project(playerId);
    }

    public MatchResult result() {
        return state.result;
    }

    public MatchResult abort() {
        return state.abort();
    }
}
