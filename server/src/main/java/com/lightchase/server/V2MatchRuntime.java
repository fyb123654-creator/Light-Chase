package com.lightchase.server;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.v2.ActionResult;
import com.lightchase.contracts.v2.MatchEngine;
import com.lightchase.contracts.v2.PlayerAction;
import com.lightchase.contracts.v2.PlayerActionResult;
import com.lightchase.contracts.v2.PlayerCommand;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.StepInput;
import com.lightchase.contracts.v2.StepResult;

import java.util.*;
import java.util.function.BiConsumer;

/**
 * Server-side per-match runtime driving a v2.MatchEngine.
 * Handles clock scheduling, input lease, aimRad, dropId, action deduplication, and per-role view projection.
 */
final class V2MatchRuntime {
    private static final long INPUT_LEASE_MS = 250;
    private static final int MAX_CATCH_UP = 5;

    private final MatchEngine engine;
    private final String matchId;
    private final int tickRate;
    private final String policePlayerId;
    private final String thiefPlayerId;
    private final Map<String, InputState> players = new LinkedHashMap<>();
    private final List<PlayerCommand> commands = new ArrayList<>();
    private final List<PlayerAction> actions = new ArrayList<>();
    private final Map<String, Departure> departures = new LinkedHashMap<>();
    private long lastTimeMs;
    private long credit;
    private long tick;
    private MatchResult result;

    private static final class InputState {
        final Role role;
        long receivedSeq;
        long consumedSeq;
        long dropId;
        long lastInputAt;
        boolean leased;
        boolean departed;
        long highestActionId;
        final LinkedHashMap<Long, ActionResult> actionCache = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, ActionResult> eldest) {
                return size() > 128;
            }
        };

        InputState(Role role) {
            this.role = role;
        }
    }

    V2MatchRuntime(MatchEngine engine, MatchInit init, int tickRate, long now) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.matchId = init.matchId;
        this.tickRate = tickRate;
        this.policePlayerId = init.policePlayerId;
        this.thiefPlayerId = init.thiefPlayerId;
        this.lastTimeMs = now;
        players.put(init.policePlayerId, new InputState(Role.POLICE));
        players.put(init.thiefPlayerId, new InputState(Role.THIEF));
    }

    String input(String playerId, long inputSeq, double x, double y, Double aimRad, boolean held, Long drop, long now) {
        InputState player = players.get(playerId);
        if (player == null || player.departed || result != null) return "INVALID_PHASE";
        if (!Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > 1 || Math.abs(y) > 1
                || inputSeq < 1 || (drop != null && drop < 1)) {
            return "INVALID_INPUT";
        }
        if (player.role == Role.POLICE) {
            if (drop != null) return "INVALID_ACTION";
            if (aimRad != null && (!Double.isFinite(aimRad) || aimRad < 0 || aimRad >= Math.PI * 2)) {
                return "INVALID_INPUT";
            }
        } else {
            if (aimRad != null) return "INVALID_INPUT";
        }
        if (inputSeq <= player.receivedSeq) return "STALE_INPUT";

        Long newDrop = (drop != null && drop > player.dropId) ? drop : null;
        if (newDrop != null) player.dropId = newDrop;
        player.receivedSeq = inputSeq;
        player.lastInputAt = now;
        player.leased = true;
        commands.add(new PlayerCommand(playerId, inputSeq, x, y, aimRad, held, newDrop));
        return null;
    }

    Object action(String playerId, long actionId, int slot, String expectedItemId) {
        InputState player = players.get(playerId);
        if (player == null || player.departed || result != null) return "INVALID_PHASE";
        if (actionId < 1 || slot < 0 || slot > 1 || expectedItemId == null || expectedItemId.trim().isEmpty() || expectedItemId.length() > 64) {
            return "INVALID_INPUT";
        }

        ActionResult cached = player.actionCache.get(actionId);
        if (cached != null) {
            if (cached.slot() == slot && cached.expectedItemId().equals(expectedItemId)) {
                return cached;
            }
            return "ACTION_ID_REUSED";
        }

        for (PlayerAction queued : actions) {
            if (queued.playerId().equals(playerId) && queued.actionId() == actionId) {
                if (queued.slot() == slot && queued.expectedItemId().equals(expectedItemId)) {
                    return "PENDING_MERGED";
                }
                return "ACTION_ID_REUSED";
            }
        }

        if (actionId <= player.highestActionId) {
            return "STALE_ACTION";
        }

        player.highestActionId = Math.max(player.highestActionId, actionId);
        actions.add(new PlayerAction(playerId, actionId, slot, expectedItemId));
        return null;
    }

    void depart(String playerId, DepartureReason reason) {
        InputState player = players.get(playerId);
        if (player == null || player.departed || result != null) return;
        player.departed = true;
        player.leased = false;
        commands.add(new PlayerCommand(playerId, Math.max(1, player.receivedSeq), 0, 0, null, false, null));
        departures.put(playerId, new Departure(playerId, reason));
    }

    void pump(long now, BiConsumer<StepResult, Map<String, PlayerView>> afterStep) {
        if (result != null) return;
        long elapsed = Math.max(0, now - lastTimeMs);
        lastTimeMs = now;
        if (elapsed > 1000 || credit + elapsed * tickRate > 1000L * tickRate) {
            throw new IllegalStateException("SCHEDULER_LAG");
        }
        credit += elapsed * tickRate;

        for (int count = 0; count < MAX_CATCH_UP && credit >= 1000 && result == null; count++) {
            for (Map.Entry<String, InputState> entry : players.entrySet()) {
                InputState player = entry.getValue();
                if (player.leased && now - player.lastInputAt >= INPUT_LEASE_MS) {
                    commands.add(new PlayerCommand(entry.getKey(), player.receivedSeq, 0, 0, null, false, null));
                    player.leased = false;
                }
            }

            List<PlayerCommand> batchCommands = new ArrayList<>(commands);
            List<PlayerAction> batchActions = new ArrayList<>(actions);
            List<Departure> batchDepartures = new ArrayList<>(departures.values());
            commands.clear();
            actions.clear();
            departures.clear();

            StepResult step = Objects.requireNonNull(engine.step(new StepInput(tick + 1, batchCommands, batchActions, batchDepartures)));
            if (step.tick() != tick + 1 || step.ended() != (step.result() != null)) {
                throw new IllegalStateException("INVALID_ENGINE_STEP");
            }
            tick = step.tick();
            credit -= 1000;

            for (PlayerCommand command : batchCommands) {
                InputState player = players.get(command.playerId());
                if (player != null) {
                    player.consumedSeq = Math.max(player.consumedSeq, command.inputSeq());
                }
            }

            for (PlayerActionResult ar : step.actionResults()) {
                InputState player = players.get(ar.playerId());
                if (player != null) {
                    player.actionCache.put(ar.result().actionId(), ar.result());
                }
            }

            if (step.ended()) {
                result = checkedResult(step.result());
            }

            Map<String, PlayerView> views = new HashMap<>();
            views.put(policePlayerId, viewFor(policePlayerId, now));
            views.put(thiefPlayerId, viewFor(thiefPlayerId, now));

            afterStep.accept(step, views);
        }
    }

    PlayerView viewFor(String playerId, long now) {
        PlayerView v = engine.viewFor(playerId);
        InputState p = players.get(playerId);
        long ackSeq = p != null ? p.consumedSeq : v.ackInputSeq();
        return new PlayerView(
                v.matchId(), v.tick(), now, ackSeq, v.role(),
                v.remainingTicks(), v.marks(), v.deliveredCount(), v.exitsOpen(),
                v.self(), v.opponent(), v.originStatus(), v.thief(),
                v.inventory(), v.effects(), v.interaction(),
                v.groundItems(), v.groundCards(), v.portals(), v.transits()
        );
    }

    MatchResult abort() {
        if (result == null) result = checkedResult(engine.abort());
        return result;
    }

    String getMatchId() {
        return matchId;
    }

    MatchResult getResult() {
        return result;
    }

    long getTick() {
        return tick;
    }

    private MatchResult checkedResult(MatchResult value) {
        if (value == null || !matchId.equals(value.matchId)) {
            throw new IllegalStateException("INVALID_ENGINE_RESULT");
        }
        return value;
    }
}
