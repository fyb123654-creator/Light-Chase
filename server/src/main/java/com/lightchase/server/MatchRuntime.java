package com.lightchase.server;

import com.lightchase.contracts.*;
import java.util.*;
import java.util.function.Consumer;

/** B's per-match clock and transport inbox. Owned exclusively by the lobby logic thread. */
final class MatchRuntime {
    private static final long INPUT_LEASE_MS = 250;
    private static final int MAX_CATCH_UP = 5;
    static final int ACTION_CACHE_LIMIT = 128;

    private final MatchEngine engine;
    private final String matchId;
    private final int tickRate;
    private final Map<String, InputState> players = new LinkedHashMap<>();
    private final List<PlayerCommand> commands = new ArrayList<>();
    private final List<PlayerAction> actions = new ArrayList<>();
    private final Map<String, Departure> departures = new LinkedHashMap<>();
    private long lastTimeMs, credit, tick;
    private MatchResult result;

    static final class UseItemOutcome {
        final String errorCode;
        final ActionResult cachedResult;
        final boolean queued;

        private UseItemOutcome(String errorCode, ActionResult cachedResult, boolean queued) {
            this.errorCode = errorCode;
            this.cachedResult = cachedResult;
            this.queued = queued;
        }

        static UseItemOutcome error(String code) { return new UseItemOutcome(code, null, false); }
        static UseItemOutcome replay(ActionResult cached) { return new UseItemOutcome(null, cached, false); }
        static UseItemOutcome coalesced() { return new UseItemOutcome(null, null, false); }
        static UseItemOutcome queued() { return new UseItemOutcome(null, null, true); }
    }

    private static final class InputState {
        final Role role;
        long receivedSeq, consumedSeq, dropId, lastInputAt;
        long highestActionId;
        boolean leased, departed;
        final Map<Long, PlayerAction> inFlightActions = new LinkedHashMap<>();
        final Map<Long, ActionResult> completedActions = new LinkedHashMap<Long, ActionResult>(
                ACTION_CACHE_LIMIT, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, ActionResult> eldest) {
                return size() > ACTION_CACHE_LIMIT;
            }
        };

        InputState(Role role) { this.role = role; }
    }

    MatchRuntime(MatchEngine engine, MatchInit init, int tickRate, long now) {
        this.engine = Objects.requireNonNull(engine);
        this.matchId = init.matchId;
        this.tickRate = tickRate;
        lastTimeMs = now;
        players.put(init.policePlayerId, new InputState(Role.POLICE));
        players.put(init.thiefPlayerId, new InputState(Role.THIEF));
    }

    String input(String playerId, long inputSeq, double x, double y, boolean held, Long drop, long now) {
        return input(playerId, inputSeq, x, y, null, held, drop, now);
    }

    /** Returns a protocol error code; rejected input changes neither inbox nor input lease. */
    String input(String playerId, long inputSeq, double x, double y, Double aimRad, boolean held, Long drop, long now) {
        InputState player = players.get(playerId);
        if (player == null || player.departed || result != null) return "INVALID_PHASE";
        if (!Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > 1 || Math.abs(y) > 1
                || (aimRad != null && (!Double.isFinite(aimRad) || aimRad < 0.0 || aimRad >= 2.0 * Math.PI))
                || inputSeq < 1 || (drop != null && drop < 1)) return "INVALID_INPUT";
        if (player.role == Role.POLICE && drop != null) return "INVALID_ACTION";
        if (player.role == Role.THIEF && aimRad != null) return "INVALID_INPUT";
        if (inputSeq <= player.receivedSeq) return "STALE_INPUT";
        // A duplicate drop must not discard a new continuous movement/release command.
        Long newDrop = drop != null && drop > player.dropId ? drop : null;
        if (newDrop != null) player.dropId = newDrop;
        player.receivedSeq = inputSeq;
        player.lastInputAt = now;
        player.leased = true;
        commands.add(new PlayerCommand(playerId, inputSeq, x, y, aimRad, held, newDrop));
        return null;
    }

    UseItemOutcome useItem(String playerId, long actionId, int slot, String expectedItemId) {
        InputState player = players.get(playerId);
        if (player == null || player.departed || result != null) return UseItemOutcome.error("INVALID_PHASE");
        if (actionId < 1 || (slot != 0 && slot != 1)
                || expectedItemId == null || expectedItemId.trim().isEmpty() || expectedItemId.length() > 64) {
            return UseItemOutcome.error("INVALID_INPUT");
        }
        ActionResult cached = player.completedActions.get(actionId);
        if (cached != null) {
            if (cached.slot == slot && Objects.equals(cached.expectedItemId, expectedItemId)) {
                return UseItemOutcome.replay(cached);
            }
            return UseItemOutcome.error("ACTION_ID_REUSED");
        }
        PlayerAction inFlight = player.inFlightActions.get(actionId);
        if (inFlight != null) {
            if (inFlight.slot == slot && Objects.equals(inFlight.expectedItemId, expectedItemId)) {
                return UseItemOutcome.coalesced();
            }
            return UseItemOutcome.error("ACTION_ID_REUSED");
        }
        if (actionId <= player.highestActionId) {
            return UseItemOutcome.error("STALE_ACTION");
        }
        player.highestActionId = actionId;
        PlayerAction action = new PlayerAction(playerId, actionId, slot, expectedItemId);
        player.inFlightActions.put(actionId, action);
        actions.add(action);
        return UseItemOutcome.queued();
    }

    void depart(String playerId, DepartureReason reason) {
        InputState player = players.get(playerId);
        if (player == null || player.departed || result != null) return;
        player.departed = true;
        player.leased = false;
        commands.add(new PlayerCommand(playerId, player.receivedSeq, 0, 0, null, false, null));
        departures.put(playerId, new Departure(playerId, reason));
    }

    void pump(long now, Consumer<StepResult> afterStep) {
        if (result != null) return;
        long elapsed = Math.max(0, now - lastTimeMs);
        lastTimeMs = now;
        // Credit is integer milliseconds * Hz. 1000 credits buy exactly one 1/Hz step.
        // Guard before multiplying so a long scheduler pause cannot overflow the accumulator.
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
            // Atomic FIFO batch: callbacks/network events can only add to the next boundary.
            List<PlayerCommand> batch = new ArrayList<>(commands);
            List<PlayerAction> actionBatch = new ArrayList<>(actions);
            List<Departure> leaving = new ArrayList<>(departures.values());
            commands.clear();
            actions.clear();
            departures.clear();
            StepResult step = Objects.requireNonNull(
                    engine.step(new StepInput(tick + 1, batch, actionBatch, leaving)));
            if (step.tick != tick + 1 || step.ended != (step.result != null)) {
                throw new IllegalStateException("INVALID_ENGINE_STEP");
            }
            tick = step.tick;
            credit -= 1000;
            for (PlayerCommand command : batch) {
                InputState player = players.get(command.playerId);
                player.consumedSeq = Math.max(player.consumedSeq, command.inputSeq);
            }
            for (PlayerActionResult par : step.actionResults) {
                InputState player = players.get(par.playerId);
                if (player != null) {
                    player.inFlightActions.remove(par.result.actionId);
                    player.completedActions.put(par.result.actionId, par.result);
                }
            }
            if (step.ended) result = checkedResult(step.result);
            afterStep.accept(step);
        }
    }

    /** Completes any queued/in-flight actions with MATCH_ENDED when the match terminates without consuming them. */
    List<PlayerActionResult> drainUnconsumedEnded() {
        List<PlayerActionResult> out = new ArrayList<>();
        for (Map.Entry<String, InputState> entry : players.entrySet()) {
            String playerId = entry.getKey();
            InputState player = entry.getValue();
            if (player.inFlightActions.isEmpty()) continue;
            for (PlayerAction action : new ArrayList<>(player.inFlightActions.values())) {
                ActionResult endedResult = new ActionResult(
                        matchId, action.actionId, action.slot, action.expectedItemId,
                        false, "MATCH_ENDED", tick);
                player.completedActions.put(action.actionId, endedResult);
                out.add(new PlayerActionResult(playerId, endedResult));
            }
            player.inFlightActions.clear();
        }
        actions.clear();
        return out;
    }

    PlayerView viewFor(String playerId, long now) {
        PlayerView view = engine.viewFor(playerId);
        return new PlayerView(view.matchId, view.tick, now, players.get(playerId).consumedSeq, view.role,
                view.remainingTicks, view.marks, view.deliveredCount, view.exitsOpen,
                view.self, view.opponent, view.originStatus, view.thief,
                view.inventory, view.effects, view.interaction,
                view.groundItems, view.groundCards, view.portals, view.transits);
    }

    MatchResult abort() {
        if (result == null) result = checkedResult(engine.abort());
        return result;
    }

    private MatchResult checkedResult(MatchResult value) {
        if (value == null || !matchId.equals(value.matchId)) throw new IllegalStateException("INVALID_ENGINE_RESULT");
        return value;
    }
}
