package com.lightchase.game;

import com.lightchase.contracts.Departure;
import com.lightchase.contracts.MapDefinition;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.RuleConfig;
import com.lightchase.contracts.field.FieldIntent;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import com.lightchase.game.core.MatchWorld;
import com.lightchase.game.field.FieldLayout;
import com.lightchase.game.field.FieldMatchBridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Thin field adapter over the classic {@link MatchState}. It injects real-world poses instead
 * of merging movement input, but uses the same marking, task, interaction, protection and
 * outcome core.
 *
 * <p>Ported from the v3 prototype and adapted to main's field wire:
 * <ul>
 *   <li>the primary constructor takes {@link FieldMap}/{@link FieldRules} and builds the
 *       shared inputs through {@link FieldMatchBridge};</li>
 *   <li>{@link #step(FieldStepInput)} drives one tick from {@link FieldLivePose} and
 *       {@link FieldIntent}, deriving the press/release/drop pulses from the intent stream
 *       exactly like the legacy field engine did;</li>
 *   <li>pose {@link PoseStatus} stays authoritative: only {@link PoseStatus#VALID} poses may
 *       acquire a mark, start/continue an interaction or drop a material. A pose with a known
 *       position (e.g. {@code IN_WALL}/{@code OUT_OF_BOUNDS}) still updates the displayed
 *       position, which mirrors the legacy field view that shows where the tracker was.</li>
 *   <li>an unavailable pose leaves the last known position in the shared state, as the v3
 *       prototype did, but cannot progress the beam or the interaction.</li>
 * </ul>
 *
 * <p>This class is transitional: it does not implement {@code FieldMatchEngine} and does not
 * change the wire; Phase 2A only proves the field data can drive the shared state.
 */
public final class FieldMatchDriver {

    /** One authoritative actor pose. {@code valid} means "the tracker supplied a position". */
    public record Pose(double x, double y, double headingRad, boolean valid) {
        public static Pose valid(double x, double y, double headingRad) {
            return new Pose(x, y, headingRad, true);
        }

        public static Pose invalid() {
            return new Pose(0, 0, 0, false);
        }
    }

    private final RuleConfig rules;
    private final MatchInit init;
    private final MatchState state;
    private final ViewProjector views;
    /** Last "interact held" value seen on the thief intent stream, used to derive edges. */
    private boolean held;

    /** Builds the shared inputs from the field data through the bridge. */
    public FieldMatchDriver(FieldMap map, FieldRules fieldRules, MatchInit init) {
        this(FieldMatchBridge.compile(map, fieldRules), init);
    }

    /** Uses a match setup already produced by {@link FieldMatchBridge}. */
    public FieldMatchDriver(FieldMatchBridge.FieldMatchSetup setup, MatchInit init) {
        this(Objects.requireNonNull(setup, "setup").layout(), setup.rules(),
                setup.map(), setup.world(), init);
    }

    /** Low-level constructor matching the v3 prototype: layout, shared rules and match init. */
    public FieldMatchDriver(FieldLayout layout, RuleConfig rules, MatchInit init) {
        this(layout, rules, mapOf(layout), worldOf(layout), init);
    }

    private FieldMatchDriver(FieldLayout layout, RuleConfig rules, MapDefinition map,
                             MatchWorld world, MatchInit init) {
        Objects.requireNonNull(layout, "layout");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.init = Objects.requireNonNull(init, "matchInit");
        this.state = new MatchState(map, rules, init, world);
        this.views = new ViewProjector(rules, init, state);
    }

    /**
     * Steps one tick from the field wire input. Pose status is authoritative, and the thief's
     * {@link FieldIntent} list is folded into the press/release/drop pulses the shared
     * interaction machine consumes.
     */
    public PlayerView step(FieldStepInput input) {
        Objects.requireNonNull(input, "input");
        Pose police = poseOf(input.police());
        Pose thief = poseOf(input.thief());
        boolean policeTracked = isTracked(input.police());
        boolean thiefTracked = isTracked(input.thief());
        boolean policeAim = policeTracked && input.police().aimRad() != null
                && Double.isFinite(input.police().aimRad());
        IntentEvents events = intentEvents(input.intents());
        held = events.held;
        return advance(input.tick(), police, thief, policeTracked, policeAim, thiefTracked,
                events.held, events.pressEdge, events.releaseEdge, events.dropId,
                acceptedDepartures(input.departures()));
    }

    /**
     * Low-level v3-compatible step: the caller already resolved the interaction edges. Do not
     * mix it with {@link #step(FieldStepInput)} in one match, because only the wire path keeps
     * the held latch.
     */
    public PlayerView step(
            long tick,
            Pose police,
            Pose thief,
            boolean finalHeld,
            boolean pressEdge,
            boolean releaseEdge,
            Long dropId,
            List<Departure> departures) {
        boolean policeValid = police != null && police.valid();
        boolean thiefValid = thief != null && thief.valid();
        return advance(tick,
                police == null ? Pose.invalid() : police,
                thief == null ? Pose.invalid() : thief,
                policeValid, policeValid, thiefValid,
                finalHeld, pressEdge, releaseEdge, dropId,
                acceptedDepartures(departures));
    }

    public PlayerView viewFor(String playerId) {
        return views.project(playerId);
    }

    public MatchResult result() {
        return state.result;
    }

    /**
     * Read-only access to the shared match state for the field wire adapter
     * ({@link FieldMatchEngineAdapter}). The driver stays the only class that mutates a running
     * match; the adapter only projects the state into the legacy {@code FieldPlayerView} shape
     * and applies the documented field-view compatibility adjustments.
     */
    MatchState state() {
        return state;
    }

    public MatchResult abort() {
        return state.abort();
    }

    private PlayerView advance(
            long tick,
            Pose police,
            Pose thief,
            boolean policeTracked,
            boolean policeAim,
            boolean thiefTracked,
            boolean finalHeld,
            boolean pressEdge,
            boolean releaseEdge,
            Long dropId,
            List<Departure> departures) {
        if (state.result != null) {
            return views.project(init.policePlayerId);
        }
        if (tick != state.tick + 1) {
            throw new IllegalArgumentException(
                    "Non-consecutive tick: expected " + (state.tick + 1) + ", got " + tick);
        }
        state.tick = tick;
        if (police.valid()) {
            state.police.x = police.x();
            state.police.y = police.y();
            if (policeAim) {
                state.police.headingRad = police.headingRad();
            }
        }
        if (thief.valid()) {
            state.thief.x = thief.x();
            state.thief.y = thief.y();
            state.thief.headingRad = thief.headingRad();
        }
        state.refreshProtection(tick);

        if (beamEligible(policeTracked, policeAim, thiefTracked)) {
            state.updateLight();
        } else {
            // Same "not visible" branch as updateLight(), but the legacy field rule that an
            // unavailable/stale/aim-less pose can never acquire a mark is enforced here.
            state.markedThisStep = false;
            state.thiefSeesPolice = policeTracked && thiefTracked && state.world.inViewRect(
                    state.thief.x, state.thief.y, state.police.x, state.police.y,
                    RuleMath.viewHalfWidth(rules), RuleMath.viewHalfHeight(rules));
            state.policeSeesThief = false;
            // The legacy field engine clears the partial mark progress on any ineligible beam
            // tick (stale/invalid pose, no aim, blocked, protected); classic MatchState keeps
            // its -1 decay. An interrupted field beam restarts from zero.
            state.beamProgress = 0;
        }

        if (!state.captured) {
            if (thiefTracked) {
                List<Long> dropIds = List.of();
                if (dropId != null) {
                    if (state.carrying == null) {
                        // Legacy field rule: an empty-handed drop pulse is consumed so it can
                        // never be replayed, but it does not interrupt the current hold.
                        if (dropId > state.thief.lastDropId) {
                            state.thief.lastDropId = dropId;
                        }
                    } else {
                        dropIds = List.of(dropId);
                    }
                }
                InputMerger.PlayerStep thiefStep = new InputMerger.PlayerStep(
                        0, 0, false, finalHeld, pressEdge, releaseEdge, dropIds);
                boolean dropPulse = state.applyDrop(thiefStep);
                state.updateInteraction(thiefStep, state.markedThisStep, dropPulse);
            } else {
                // Legacy field engine: an unavailable pose consumes the drop pulse (so it can
                // never be replayed later) but moves nothing and clears the candidate.
                if (dropId != null && dropId > state.thief.lastDropId) {
                    state.thief.lastDropId = dropId;
                }
                state.interaction.clearActive();
                state.interaction.candidate = null;
                state.interaction.blockedReason = "NO_TARGET";
                if (releaseEdge) {
                    state.interaction.requiresRelease = false;
                } else if (finalHeld) {
                    state.interaction.requiresRelease = true;
                }
            }
        }
        state.resolveOutcome(departures);
        return views.project(init.policePlayerId);
    }

    private boolean beamEligible(boolean policeTracked, boolean policeAim, boolean thiefTracked) {
        if (!policeTracked || !policeAim || !thiefTracked) {
            return false;
        }
        if (state.protectionTracker.protection() != Protection.NORMAL) {
            return false;
        }
        return state.world.inBeam(
                state.police.x, state.police.y, state.police.headingRad,
                state.thief.x, state.thief.y,
                rules.beamRange, RuleMath.halfBeamAngle(rules));
    }

    private static final class IntentEvents {
        private final boolean held;
        private final boolean pressEdge;
        private final boolean releaseEdge;
        private final Long dropId;

        private IntentEvents(boolean held, boolean pressEdge, boolean releaseEdge, Long dropId) {
            this.held = held;
            this.pressEdge = pressEdge;
            this.releaseEdge = releaseEdge;
            this.dropId = dropId;
        }
    }

    /**
     * Folds the thief intents of one tick into edge pulses, mirroring the legacy field engine:
     * the last intent decides the held value, the transitions are the edges, and the highest
     * new drop id is consumed. {@code intentSeq} is not needed because ordering is already the
     * wire list order; only the thief's intents are applied.
     */
    private IntentEvents intentEvents(List<FieldIntent> intents) {
        boolean currentHeld = held;
        boolean pressEdge = false;
        boolean releaseEdge = false;
        Long dropId = null;
        if (intents != null) {
            for (FieldIntent intent : intents) {
                if (intent == null || !init.thiefPlayerId.equals(intent.playerId())) {
                    continue;
                }
                if (intent.interactHeld() != currentHeld) {
                    if (intent.interactHeld()) {
                        pressEdge = true;
                    } else {
                        releaseEdge = true;
                    }
                    currentHeld = intent.interactHeld();
                }
                if (intent.dropId() != null && (dropId == null || intent.dropId() > dropId)) {
                    dropId = intent.dropId();
                }
            }
        }
        return new IntentEvents(currentHeld, pressEdge, releaseEdge, dropId);
    }

    /**
     * Legacy field outcome filtering: only the two known players may leave, the first departure
     * per player wins, and a lone departure without a reason is ignored (it cannot end a match).
     */
    private List<Departure> acceptedDepartures(List<Departure> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<Departure> accepted = new ArrayList<>(2);
        boolean policeLeft = false;
        boolean thiefLeft = false;
        for (Departure departure : raw) {
            if (departure == null) {
                continue;
            }
            if (init.policePlayerId.equals(departure.playerId) && !policeLeft) {
                policeLeft = true;
                accepted.add(departure);
            } else if (init.thiefPlayerId.equals(departure.playerId) && !thiefLeft) {
                thiefLeft = true;
                accepted.add(departure);
            }
        }
        if (accepted.size() == 1 && accepted.get(0).reason == null) {
            return List.of();
        }
        return accepted;
    }

    private static Pose poseOf(FieldLivePose livePose) {
        if (livePose == null || livePose.position() == null) {
            return Pose.invalid();
        }
        PointM position = livePose.position();
        if (!Double.isFinite(position.x()) || !Double.isFinite(position.y())) {
            return Pose.invalid();
        }
        double heading = livePose.aimRad() == null || !Double.isFinite(livePose.aimRad())
                ? 0.0
                : livePose.aimRad();
        return Pose.valid(position.x(), position.y(), heading);
    }

    private static boolean isTracked(FieldLivePose livePose) {
        return livePose != null
                && livePose.status() == PoseStatus.VALID
                && livePose.position() != null
                && Double.isFinite(livePose.position().x())
                && Double.isFinite(livePose.position().y());
    }

    private static MapDefinition mapOf(FieldLayout layout) {
        return Objects.requireNonNull(layout, "layout").map();
    }

    private static MatchWorld worldOf(FieldLayout layout) {
        return Objects.requireNonNull(layout, "layout").world();
    }
}
