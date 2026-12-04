package com.lightchase.server;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldGeometryService;
import com.lightchase.contracts.field.FieldIntent;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldPoseBody;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSnapshot;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.PoseStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Per-match 30Hz clock, pose lease evaluator, and FIFO intent/departure inbox for FIELD mode.
 * Owned exclusively by the lobby logic thread.
 */
final class FieldMatchRuntime {
    private static final int MAX_CATCH_UP = 5;

    private final FieldMatchEngine engine;
    private final FieldMap map;
    private final FieldRules rules;
    private final FieldGeometryService geometry;
    private final String matchId;
    private final int tickRate;

    private final Map<String, PlayerState> players = new LinkedHashMap<>();
    private final List<FieldIntent> intents = new ArrayList<>();
    private final Map<String, Departure> departures = new LinkedHashMap<>();

    private long lastTimeMs;
    private long credit;
    private long tick;
    private MatchResult result;

    private static final class PlayerState {
        final Role role;
        final FieldPoseTracker poseTracker;
        long receivedIntentSeq;
        long ackIntentSeq;
        long highestDropId;
        long lastIntentAt;
        boolean intentLeased;
        boolean departed;

        PlayerState(Role role, FieldPoseTracker poseTracker) {
            this.role = role;
            this.poseTracker = poseTracker;
        }
    }

    FieldMatchRuntime(
            FieldMatchEngine engine,
            FieldMap map,
            FieldRules rules,
            FieldGeometryService geometry,
            MatchInit init,
            FieldPoseTracker policeTracker,
            FieldPoseTracker thiefTracker,
            long now) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.map = Objects.requireNonNull(map, "map");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.geometry = Objects.requireNonNull(geometry, "geometry");
        this.matchId = Objects.requireNonNull(init.matchId, "matchId");
        this.tickRate = rules.tickRate();
        this.lastTimeMs = now;
        players.put(init.policePlayerId, new PlayerState(Role.POLICE, Objects.requireNonNull(policeTracker)));
        players.put(init.thiefPlayerId, new PlayerState(Role.THIEF, Objects.requireNonNull(thiefTracker)));
    }

    /** Records an already mode/revision-verified pose frame. Returns null or INVALID_INPUT/INVALID_ACTION/STALE_POSE/INVALID_PHASE. */
    String pose(String playerId, FieldPoseBody body, long now) {
        PlayerState player = players.get(playerId);
        if (player == null || player.departed || result != null) {
            return "INVALID_PHASE";
        }
        String semanticError = FieldPoseTracker.validateBody(body, player.role);
        if (semanticError != null) {
            return semanticError;
        }
        if (body.poseSeq() <= player.poseTracker.lastPoseSeq()) {
            return "STALE_POSE";
        }
        player.poseTracker.accept(body, now);
        return null;
    }

    /** Queues a thief FIELD_INTENT. Returns null or INVALID_ACTION/INVALID_INPUT/STALE_INPUT/INVALID_PHASE. */
    String intent(String playerId, long intentSeq, boolean interactHeld, Long dropId, long now) {
        PlayerState player = players.get(playerId);
        if (player == null || player.departed || result != null) {
            return "INVALID_PHASE";
        }
        if (player.role != Role.THIEF) {
            return "INVALID_ACTION";
        }
        if (intentSeq < 1 || (dropId != null && dropId < 1)) {
            return "INVALID_INPUT";
        }
        if (intentSeq <= player.receivedIntentSeq) {
            return "STALE_INPUT";
        }
        Long acceptedDrop = (dropId != null && dropId > player.highestDropId) ? dropId : null;
        if (acceptedDrop != null) {
            player.highestDropId = acceptedDrop;
        }
        player.receivedIntentSeq = intentSeq;
        player.lastIntentAt = now;
        player.intentLeased = interactHeld;
        intents.add(new FieldIntent(playerId, intentSeq, interactHeld, acceptedDrop));
        return null;
    }

    void depart(String playerId, DepartureReason reason) {
        PlayerState player = players.get(playerId);
        if (player == null || player.departed || result != null) {
            return;
        }
        player.departed = true;
        player.intentLeased = false;
        departures.put(playerId, new Departure(playerId, reason));
    }

    void pump(long now, Consumer<FieldStepResult> afterStep) {
        if (result != null) {
            return;
        }
        long elapsed = Math.max(0L, now - lastTimeMs);
        lastTimeMs = now;
        if (elapsed > 1000L || credit + elapsed * tickRate > 1000L * tickRate) {
            throw new IllegalStateException("SCHEDULER_LAG");
        }
        credit += elapsed * tickRate;
        int planned = (int) Math.min(MAX_CATCH_UP, credit / 1000L);
        for (int stepIdx = 0; stepIdx < planned && result == null; stepIdx++) {
            boolean lastOfBurst = (stepIdx == planned - 1);
            FieldLivePose policePose;
            FieldLivePose thiefPose;
            List<FieldIntent> batchIntents;
            List<Departure> batchDepartures;

            if (!lastOfBurst) {
                // Per 02 §4: earlier catch-up ticks must not reuse late poses or prematurely consume buffered intents.
                FieldLivePose stale = new FieldLivePose(PoseStatus.STALE, null, null);
                policePose = stale;
                thiefPose = stale;
                batchIntents = List.of();
                batchDepartures = List.of();
            } else {
                PlayerState police = findByRole(Role.POLICE);
                PlayerState thief = findByRole(Role.THIEF);
                if (thief != null && thief.intentLeased && !thief.departed
                        && now - thief.lastIntentAt >= rules.intentLeaseMs()) {
                    intents.add(new FieldIntent(playerIdOf(Role.THIEF), 0L, false, null));
                    thief.intentLeased = false;
                }
                policePose = police.poseTracker.toLivePose(map, rules, geometry, Role.POLICE, now);
                thiefPose = thief.poseTracker.toLivePose(map, rules, geometry, Role.THIEF, now);
                batchIntents = new ArrayList<>(intents);
                batchDepartures = new ArrayList<>(departures.values());
                intents.clear();
                departures.clear();
            }

            FieldStepResult step = Objects.requireNonNull(
                    engine.step(new FieldStepInput(tick + 1, policePose, thiefPose, batchIntents, batchDepartures)),
                    "stepResult");
            if (step.tick() != tick + 1) {
                throw new IllegalStateException("INVALID_ENGINE_STEP");
            }
            tick = step.tick();
            credit -= 1000L;

            for (FieldIntent intent : batchIntents) {
                if (intent.intentSeq() > 0) {
                    PlayerState ps = players.get(intent.playerId());
                    if (ps != null && ps.role == Role.THIEF) {
                        ps.ackIntentSeq = Math.max(ps.ackIntentSeq, intent.intentSeq());
                    }
                }
            }

            if (step.result() != null) {
                result = checkedResult(step.result());
            }
            afterStep.accept(step);
        }
    }

    FieldSnapshot snapshotFor(String playerId, long now) {
        PlayerState player = players.get(playerId);
        if (player == null) {
            throw new IllegalArgumentException("Unknown playerId: " + playerId);
        }
        FieldPlayerView view = Objects.requireNonNull(engine.viewFor(playerId), "view");
        long ack = player.role == Role.THIEF ? player.ackIntentSeq : 0L;
        return new FieldSnapshot(now, ack, view);
    }

    MatchResult abort() {
        if (result == null) {
            result = checkedResult(engine.abort());
        }
        return result;
    }

    private PlayerState findByRole(Role role) {
        for (PlayerState ps : players.values()) {
            if (ps.role == role) {
                return ps;
            }
        }
        throw new IllegalStateException("Missing player for role " + role);
    }

    private String playerIdOf(Role role) {
        for (Map.Entry<String, PlayerState> entry : players.entrySet()) {
            if (entry.getValue().role == role) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("Missing playerId for role " + role);
    }

    private MatchResult checkedResult(MatchResult value) {
        if (value == null || !matchId.equals(value.matchId)) {
            throw new IllegalStateException("INVALID_ENGINE_RESULT");
        }
        return value;
    }
}
