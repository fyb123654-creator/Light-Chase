package com.lightchase.game.field;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.DepartureReason;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.ResultReason;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldIntent;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Authoritative 30 Hz field match state. Positions arrive pre-classified from the server; this
 * class never moves, clamps or interpolates a player, and is owned by the single lobby thread.
 */
final class FieldMatchState implements FieldMatchEngine {

    final FieldMap map;
    final FieldRules rules;
    final long fieldRevision;
    final String matchId;
    final String policePlayerId;
    final String thiefPlayerId;
    final List<OpaqueBand> bands;
    final FieldInteractionState interaction;

    long tick;
    FieldLivePose policePose;
    FieldLivePose thiefPose;
    int marks;
    int beamProgress;
    boolean policeBlipVisible;
    MatchResult result;

    private long lastMarkTick = -1L;

    FieldMatchState(FieldMap map, FieldRules rules, long fieldRevision, MatchInit init,
                    FieldLivePose police, FieldLivePose thief) {
        this.map = Objects.requireNonNull(map, "map");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.fieldRevision = fieldRevision;
        this.matchId = init.matchId;
        this.policePlayerId = init.policePlayerId;
        this.thiefPlayerId = init.thiefPlayerId;
        this.bands = map.geometry().wallBands();
        this.policePose = Objects.requireNonNull(police, "police");
        this.thiefPose = Objects.requireNonNull(thief, "thief");
        this.interaction = new FieldInteractionState(map, rules);
        this.interaction.advance(thief.status(), thief.position(), Protection.NORMAL,
                false, false, false);
        this.policeBlipVisible = observationVisible();
    }

    @Override
    public FieldStepResult step(FieldStepInput input) {
        Objects.requireNonNull(input, "input");
        if (result != null) {
            return new FieldStepResult(tick, false, false, result);
        }
        long expected = tick + 1;
        if (input.tick() != expected) {
            throw new IllegalArgumentException(
                    "input.tick: expected " + expected + " but got " + input.tick());
        }
        tick = expected;
        policePose = Objects.requireNonNull(input.police(), "police");
        thiefPose = Objects.requireNonNull(input.thief(), "thief");
        Protection protection = protection();

        boolean held = interaction.held();
        boolean pressSeen = false;
        boolean releaseSeen = false;
        List<Long> drops = new ArrayList<>();
        for (FieldIntent intent : input.intents()) {
            if (intent == null || !thiefPlayerId.equals(intent.playerId())) {
                continue;
            }
            if (intent.interactHeld() != held) {
                if (intent.interactHeld()) {
                    pressSeen = true;
                } else {
                    releaseSeen = true;
                }
                held = intent.interactHeld();
            }
            if (intent.dropId() != null) {
                drops.add(intent.dropId());
            }
        }
        if (releaseSeen) {
            interaction.onRelease();
        }
        interaction.setHeld(held);
        boolean interrupted = false;
        for (Long dropId : drops) {
            if (interaction.applyDrop(dropId, thiefPose.status(), thiefPose.position(), held)) {
                interrupted = true;
            }
        }
        boolean marksChanged = false;
        if (beamEligible(protection)) {
            beamProgress++;
            if (beamProgress >= rules.beamMarkTicks()) {
                marks++;
                lastMarkTick = tick;
                beamProgress = 0;
                marksChanged = true;
                interrupted = true;
            }
        } else {
            beamProgress = 0;
        }
        interaction.advance(thiefPose.status(), thiefPose.position(), protection(),
                interrupted, held, pressSeen && held);
        boolean escaped = interaction.consumeEscapeCompleted();
        resolveOutcome(input.departures(), escaped);
        boolean visible = observationVisible();
        boolean blipChanged = visible != policeBlipVisible;
        policeBlipVisible = visible;
        return new FieldStepResult(tick, marksChanged, blipChanged, result);
    }

    @Override
    public FieldPlayerView viewFor(String playerId) {
        Objects.requireNonNull(playerId, "playerId");
        if (policePlayerId.equals(playerId)) {
            return FieldViewProjector.police(this);
        }
        if (thiefPlayerId.equals(playerId)) {
            return FieldViewProjector.thief(this);
        }
        throw new IllegalArgumentException("Unknown playerId: " + playerId);
    }

    @Override
    public MatchResult abort() {
        if (result == null) {
            end(null, ResultReason.SERVER_ABORTED, null);
        }
        return result;
    }

    Protection protection() {
        if (lastMarkTick < 0L) {
            return Protection.NORMAL;
        }
        long elapsed = tick - lastMarkTick;
        if (elapsed < rules.invisibleTicks()) {
            return Protection.INVISIBLE;
        }
        if (elapsed < (long) rules.invisibleTicks() + rules.immuneTicks()) {
            return Protection.IMMUNE;
        }
        return Protection.NORMAL;
    }

    int protectionRemainingTicks() {
        if (lastMarkTick < 0L) {
            return 0;
        }
        long elapsed = tick - lastMarkTick;
        if (elapsed < rules.invisibleTicks()) {
            return (int) (rules.invisibleTicks() - elapsed);
        }
        long immuneEnd = (long) rules.invisibleTicks() + rules.immuneTicks();
        if (elapsed < immuneEnd) {
            return (int) (immuneEnd - elapsed);
        }
        return 0;
    }

    int remainingTicks() {
        return (int) Math.max(0L, rules.durationTicks() - tick);
    }

    private boolean beamEligible(Protection protection) {
        if (policePose.status() != PoseStatus.VALID || policePose.position() == null) {
            return false;
        }
        if (thiefPose.status() != PoseStatus.VALID || thiefPose.position() == null) {
            return false;
        }
        if (policePose.aimRad() == null) {
            return false;
        }
        if (protection != Protection.NORMAL) {
            return false;
        }
        PointM police = policePose.position();
        PointM thief = thiefPose.position();
        double distance = FieldPlanar.distance(police, thief);
        if (distance > rules.beamRangeM()) {
            return false;
        }
        if (distance > 0.0) {
            double targetRad = Math.atan2(thief.y() - police.y(), thief.x() - police.x());
            if (FieldPlanar.angleDelta(policePose.aimRad(), targetRad) > rules.beamHalfAngleRad()) {
                return false;
            }
        }
        return !FieldPlanar.segmentBlocked(bands, police, thief);
    }

    private boolean observationVisible() {
        if (policePose.status() != PoseStatus.VALID || thiefPose.status() != PoseStatus.VALID) {
            return false;
        }
        if (policePose.position() == null || thiefPose.position() == null) {
            return false;
        }
        return FieldPlanar.distance(policePose.position(), thiefPose.position())
                <= rules.observationRangeM();
    }

    private void resolveOutcome(List<Departure> departures, boolean escaped) {
        if (result != null) {
            return;
        }
        if (tick >= rules.durationTicks()) {
            end(Role.POLICE, ResultReason.TIMEOUT, null);
            return;
        }
        if (marks >= rules.maxMarks()) {
            end(Role.POLICE, ResultReason.CAPTURED, null);
            return;
        }
        if (escaped) {
            end(Role.THIEF, ResultReason.ESCAPED, null);
            return;
        }
        if (departures == null || departures.isEmpty()) {
            return;
        }
        List<Departure> accepted = new ArrayList<>(2);
        boolean policeLeft = false;
        boolean thiefLeft = false;
        for (Departure departure : departures) {
            if (departure == null) {
                continue;
            }
            String playerId = departure.playerId;
            if (policePlayerId.equals(playerId) && !policeLeft) {
                policeLeft = true;
                accepted.add(departure);
            } else if (thiefPlayerId.equals(playerId) && !thiefLeft) {
                thiefLeft = true;
                accepted.add(departure);
            }
        }
        if (accepted.size() >= 2) {
            end(null, ResultReason.BOTH_LEFT, null);
            return;
        }
        if (accepted.size() == 1) {
            Departure departure = accepted.get(0);
            ResultReason reason = reasonOf(departure.reason);
            if (reason == null) {
                return;
            }
            Role winner = policePlayerId.equals(departure.playerId) ? Role.THIEF : Role.POLICE;
            end(winner, reason, departure.playerId);
        }
    }

    private void end(Role winner, ResultReason reason, String departedPlayerId) {
        if (result != null) {
            return;
        }
        interaction.endMatch();
        beamProgress = 0;
        result = new MatchResult(matchId + ":result", matchId, winner, reason, departedPlayerId,
                (int) tick, marks, interaction.deliveredCount(), tick);
    }

    private static ResultReason reasonOf(DepartureReason reason) {
        if (reason == null) {
            return null;
        }
        switch (reason) {
            case QUIT:
                return ResultReason.QUIT;
            case BACKGROUND:
                return ResultReason.BACKGROUND;
            case DISCONNECT:
                return ResultReason.DISCONNECT;
            default:
                return null;
        }
    }
}
