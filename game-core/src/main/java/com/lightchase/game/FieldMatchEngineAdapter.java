package com.lightchase.game;

import com.lightchase.contracts.InteractionTarget;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.MapPoint;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldGround;
import com.lightchase.contracts.field.FieldIntent;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldMatchEngine;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldStepInput;
import com.lightchase.contracts.field.FieldStepResult;
import com.lightchase.contracts.field.FieldTarget;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.MaterialOrigin;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The production FIELD {@link FieldMatchEngine}: it drives the shared {@link MatchState} through
 * {@link FieldMatchDriver} and projects the result back into main's existing
 * {@code FieldPlayerView}/{@code FieldSnapshot} wire shape.
 *
 * <p>Gameplay (marking, protection windows, materials, interaction progress, outcomes) is owned
 * by the shared match state. This adapter adds only the field-wire presentation the shared
 * classic state does not model:
 *
 * <ul>
 *   <li>the latest authoritative {@link FieldLivePose} of each role, so {@code self.position} is
 *       shown exactly when the legacy projector showed it: {@code VALID}, {@code OUT_OF_BOUNDS}
 *       and {@code IN_WALL} carry the tracker position, the unavailable statuses carry none;</li>
 *   <li>the legacy protection window formula over the last mark tick, so a terminal capture view
 *       still reports the freshly applied invisibility window the legacy engine reported;</li>
 *   <li>the legacy interaction projection: the candidate stays visible while a release is
 *       required, a failed press demands a release, an unavailable pose reports
 *       {@code POSE_UNAVAILABLE} and an ended match reports {@code MATCH_ENDED};</li>
 *   <li>the delivery target id mapping back from the bridge's {@code "D-"+id} delivery point to
 *       the material id the field wire has always used;</li>
 *   <li>the {@link FieldStepResult} change flags, compared between adjacent accepted ticks.</li>
 * </ul>
 *
 * <p>The adapter never changes the {@link FieldMatchDriver} step order or the shared rules; it
 * only performs one gameplay-compatible correction the legacy step contract requires (the
 * failed-press release latch). Everything else is pure projection.
 *
 * <p>Known residual difference against the deleted-in-a-later-phase legacy engine: the shared
 * core keeps its documented {@code 1e-6 m} epsilon on beam range/angle, interaction range and
 * nearest-target ties, while the legacy field engine compared those exactly. Only inputs on a
 * half-micrometre boundary can observe it; the parity suite in game-core pins every shipped
 * fixture as identical.
 */
public final class FieldMatchEngineAdapter implements FieldMatchEngine {

    /** Bridge delivery-point id prefix: {@code FieldLayout#deliveryId} maps {@code M1 -> D-M1}. */
    private static final String DELIVERY_ID_PREFIX = "D-";
    private static final double TWO_PI = Math.PI * 2.0;

    private final FieldMap map;
    private final FieldRules rules;
    private final long fieldRevision;
    private final MatchInit init;
    private final FieldMatchDriver driver;
    /** Read-only shared state; the driver is the only mutator. */
    private final MatchState state;

    /** Last accepted authoritative pose of each role, used only for view projection. */
    private FieldLivePose policePose;
    private FieldLivePose thiefPose;
    /** Last accepted tick; the shared state's tick, but kept here for the terminal early return. */
    private long tick;
    /** Tick of the last applied mark, the legacy field protection window origin. */
    private long lastMarkTick = -1L;
    /** Whether the previous accepted tick showed the police blip to the thief. */
    private boolean policeBlipVisible;
    /** Last "interact held" value folded from the thief intent stream, the edge latch. */
    private boolean held;

    public FieldMatchEngineAdapter(FieldMap map, FieldRules rules, long fieldRevision,
                                   MatchInit init, FieldLivePose police, FieldLivePose thief) {
        this.map = Objects.requireNonNull(map, "map");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.fieldRevision = fieldRevision;
        this.init = Objects.requireNonNull(init, "matchInit");
        this.policePose = Objects.requireNonNull(police, "police");
        this.thiefPose = Objects.requireNonNull(thief, "thief");
        this.driver = new FieldMatchDriver(map, rules, init);
        this.state = driver.state();
        this.policeBlipVisible = observationVisible(police, thief);
    }

    @Override
    public FieldStepResult step(FieldStepInput input) {
        Objects.requireNonNull(input, "input");
        if (state.result != null) {
            // The legacy terminal step returns the unchanged tick, the same result and false flags.
            return new FieldStepResult(tick, false, false, state.result);
        }
        long expected = tick + 1;
        if (input.tick() != expected) {
            throw new IllegalArgumentException(
                    "input.tick: expected " + expected + " but got " + input.tick());
        }
        FieldLivePose police = Objects.requireNonNull(input.police(), "police");
        FieldLivePose thief = Objects.requireNonNull(input.thief(), "thief");

        long previousMarks = state.marks;
        IntentEdges edges = intentEdges(input.intents());
        held = edges.held;

        driver.step(input);
        tick = input.tick();
        policePose = police;
        thiefPose = thief;
        if (state.marks > previousMarks) {
            lastMarkTick = tick;
        }
        if (state.result == null && edges.pressEdge && edges.held
                && state.interaction.active == null && !state.interaction.requiresRelease) {
            // The legacy field interaction machine demands a release after a press that found no
            // legal target; the shared classic machine leaves the latch clear in that case.
            state.interaction.requiresRelease = true;
        }

        boolean visible = observationVisible(policePose, thiefPose);
        boolean blipChanged = visible != policeBlipVisible;
        policeBlipVisible = visible;
        return new FieldStepResult(tick, state.marks != previousMarks, blipChanged, state.result);
    }

    @Override
    public FieldPlayerView viewFor(String playerId) {
        Objects.requireNonNull(playerId, "playerId");
        if (init.policePlayerId.equals(playerId)) {
            return policeView();
        }
        if (init.thiefPlayerId.equals(playerId)) {
            return thiefView();
        }
        throw new IllegalArgumentException("Unknown playerId: " + playerId);
    }

    @Override
    public MatchResult abort() {
        return driver.abort();
    }

    private FieldPlayerView policeView() {
        return new FieldPlayerView(
                init.matchId,
                tick,
                fieldRevision,
                map.mapHash(),
                Role.POLICE,
                remainingTicks(),
                state.marks,
                state.delivered.size(),
                state.exitsOpen,
                self(init.policePlayerId, policePose, Role.POLICE),
                null,
                new FieldBeam(beamProgress(), rules.beamMarkTicks()),
                origins(),
                null);
    }

    private FieldPlayerView thiefView() {
        Protection protection = protection();
        PoliceBlip blip = policeBlipVisible ? new PoliceBlip(policePose.position()) : null;
        FieldThief thief = new FieldThief(
                state.carrying == null ? null : state.carrying.id,
                protection,
                protectionRemainingTicks(protection),
                groundMaterials(),
                deliveredMaterialIds(),
                interactionView());
        return new FieldPlayerView(
                init.matchId,
                tick,
                fieldRevision,
                map.mapHash(),
                Role.THIEF,
                remainingTicks(),
                state.marks,
                state.delivered.size(),
                state.exitsOpen,
                self(init.thiefPlayerId, thiefPose, Role.THIEF),
                blip,
                null,
                origins(),
                thief);
    }

    /**
     * Legacy field self projection: the status always comes from the authoritative pose, the
     * position only for the statuses an operator can display, and the aim only for the police
     * whenever the pose carries one (the thief never exposes an aim on the field wire).
     */
    private static FieldSelf self(String playerId, FieldLivePose pose, Role role) {
        PoseStatus status = pose.status();
        PointM position = null;
        if (status == PoseStatus.VALID
                || status == PoseStatus.OUT_OF_BOUNDS
                || status == PoseStatus.IN_WALL) {
            position = pose.position();
        }
        Double aim = null;
        AimStatus aimStatus;
        if (role == Role.THIEF) {
            aimStatus = AimStatus.NOT_APPLICABLE;
        } else if (pose.aimRad() != null) {
            aim = normalizeAngle(pose.aimRad());
            aimStatus = AimStatus.VALID;
        } else {
            aimStatus = AimStatus.NOT_READY;
        }
        return new FieldSelf(playerId, position, status, aim, aimStatus);
    }

    /**
     * The shared {@code InteractionState} drops the candidate while a release is pending and
     * reports the classic {@code InteractionBlock}; the field view has always shown the nearest
     * candidate together with {@code RELEASE_REQUIRED} and distinguishes an unavailable pose.
     */
    private FieldInteraction interactionView() {
        if (state.result != null) {
            // Terminal views must not expose a target that can no longer start.
            return new FieldInteraction(null, null, 0, rules.interactionTicks(), false,
                    FieldBlock.MATCH_ENDED);
        }
        FieldTarget active = toFieldTarget(state.interaction.active);
        FieldTarget candidate = active != null ? active : fieldCandidate();
        int progress = state.interaction.active == null ? 0 : state.interaction.progressTicks;
        boolean requiresRelease = state.interaction.requiresRelease;
        FieldBlock blocked;
        if (thiefPose.status() != PoseStatus.VALID) {
            blocked = FieldBlock.POSE_UNAVAILABLE;
        } else if (protection() == Protection.INVISIBLE) {
            blocked = FieldBlock.INVISIBLE;
        } else if (requiresRelease) {
            blocked = FieldBlock.RELEASE_REQUIRED;
        } else if (candidate == null) {
            blocked = FieldBlock.NO_TARGET;
        } else {
            blocked = FieldBlock.NONE;
        }
        return new FieldInteraction(candidate, active, progress, rules.interactionTicks(),
                requiresRelease, blocked);
    }

    /**
     * Ports the legacy field target selection for the view: nearest legal pickup, delivery or
     * exit, range then line-of-sight, exact-distance ties broken by id. The shared state still
     * owns the active interaction and its progress; this only restores the displayed candidate.
     */
    private FieldTarget fieldCandidate() {
        if (protection() == Protection.INVISIBLE || !tracked(thiefPose)) {
            return null;
        }
        PointM origin = thiefPose.position();
        if (state.carrying != null) {
            MapPoint delivery = state.deliveryPoints.get(state.carrying.deliveryId);
            return delivery == null ? null
                    : best(origin, InteractionType.DELIVER, state.carrying.id,
                    delivery.x, delivery.y, null, Double.POSITIVE_INFINITY);
        }
        FieldTarget best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        List<MaterialState> ground = new ArrayList<>();
        for (MaterialState material : state.materials.values()) {
            if (material.status == MaterialState.Status.GROUND) {
                ground.add(material);
            }
        }
        ground.sort(Comparator.comparing(material -> material.id));
        if (ground.isEmpty() && state.exitsOpen) {
            List<MapPoint> exits = new ArrayList<>(state.exitPoints.values());
            exits.sort(Comparator.comparing(exit -> exit.id));
            for (MapPoint exit : exits) {
                FieldTarget target = best(origin, InteractionType.ESCAPE, exit.id,
                        exit.x, exit.y, best, bestDistance);
                if (target != null) {
                    best = target;
                    bestDistance = distance(origin, exit.x, exit.y);
                }
            }
            return best;
        }
        for (MaterialState material : ground) {
            FieldTarget target = best(origin, InteractionType.PICKUP, material.id,
                    material.x, material.y, best, bestDistance);
            if (target != null) {
                best = target;
                bestDistance = distance(origin, material.x, material.y);
            }
        }
        return best;
    }

    /**
     * Returns the target when it is legal and beats the current best (strictly closer, or the
     * same distance with a lexicographically smaller id), otherwise {@code null}.
     */
    private FieldTarget best(PointM origin, InteractionType type, String targetId,
                             double x, double y, FieldTarget best, double bestDistance) {
        double distance = distance(origin, x, y);
        if (distance > rules.interactionRangeM()) {
            return null;
        }
        if (state.world.segmentBlocked(origin.x(), origin.y(), x, y)) {
            return null;
        }
        if (best == null || distance < bestDistance
                || (distance == bestDistance && targetId.compareTo(best.targetId()) < 0)) {
            return new FieldTarget(type, targetId);
        }
        return null;
    }

    /** Bridge {@code "D-"+id} delivery ids are exposed to the field wire as the material id. */
    private static FieldTarget toFieldTarget(InteractionTarget target) {
        if (target == null) {
            return null;
        }
        String targetId = target.targetId;
        if (target.type == InteractionType.DELIVER && targetId != null
                && targetId.startsWith(DELIVERY_ID_PREFIX)) {
            targetId = targetId.substring(DELIVERY_ID_PREFIX.length());
        }
        return new FieldTarget(target.type, targetId);
    }

    private List<MaterialOrigin> origins() {
        List<MaterialState> materials = new ArrayList<>(state.materials.values());
        materials.sort(Comparator.comparing(material -> material.id));
        List<MaterialOrigin> origins = new ArrayList<>(materials.size());
        for (MaterialState material : materials) {
            origins.add(new MaterialOrigin(material.id, material.everPicked));
        }
        return origins;
    }

    private List<FieldGround> groundMaterials() {
        List<MaterialState> materials = new ArrayList<>(state.materials.values());
        materials.sort(Comparator.comparing(material -> material.id));
        List<FieldGround> ground = new ArrayList<>();
        for (MaterialState material : materials) {
            if (material.status == MaterialState.Status.GROUND) {
                ground.add(new FieldGround(material.id, new PointM(material.x, material.y)));
            }
        }
        return ground;
    }

    private List<String> deliveredMaterialIds() {
        List<String> delivered = new ArrayList<>(state.delivered.size());
        for (MaterialState material : state.delivered) {
            delivered.add(material.id);
        }
        delivered.sort(Comparator.naturalOrder());
        return delivered;
    }

    private int remainingTicks() {
        return (int) Math.max(0L, (long) rules.durationTicks() - tick);
    }

    /** The legacy field engine zeroes the beam bar whenever the match ends. */
    private int beamProgress() {
        return state.result == null ? state.beamProgress : 0;
    }

    /**
     * The legacy protection window: invisible for {@code invisibleTicks} from the mark tick,
     * then immune for {@code immuneTicks}, then normal. It matches the shared tracker while the
     * match runs and keeps the freshly applied window in a terminal capture view, which the
     * shared state resets as part of its capture handling.
     */
    private Protection protection() {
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

    private int protectionRemainingTicks(Protection protection) {
        if (protection == Protection.NORMAL || lastMarkTick < 0L) {
            return 0;
        }
        long elapsed = tick - lastMarkTick;
        if (protection == Protection.INVISIBLE) {
            return (int) Math.max(0L, rules.invisibleTicks() - elapsed);
        }
        long immuneEnd = (long) rules.invisibleTicks() + rules.immuneTicks();
        return (int) Math.max(0L, immuneEnd - elapsed);
    }

    /** Legacy observation: both poses valid and the range-only distance within the radius. */
    private boolean observationVisible(FieldLivePose police, FieldLivePose thief) {
        if (police == null || thief == null) {
            return false;
        }
        if (police.status() != PoseStatus.VALID || thief.status() != PoseStatus.VALID) {
            return false;
        }
        if (police.position() == null || thief.position() == null) {
            return false;
        }
        return distance(police.position(), thief.position().x(), thief.position().y())
                <= rules.observationRangeM();
    }

    private static boolean tracked(FieldLivePose pose) {
        return pose != null && pose.status() == PoseStatus.VALID && pose.position() != null;
    }

    private static double distance(PointM origin, double x, double y) {
        return Math.hypot(x - origin.x(), y - origin.y());
    }

    private static double normalizeAngle(double radians) {
        double value = radians % TWO_PI;
        if (value < 0.0) {
            value += TWO_PI;
        }
        if (value >= TWO_PI) {
            value -= TWO_PI;
        }
        return value;
    }

    /** One tick of interaction edges folded from the thief intent stream. */
    private record IntentEdges(boolean held, boolean pressEdge) {
    }

    private IntentEdges intentEdges(List<FieldIntent> intents) {
        boolean currentHeld = held;
        boolean pressEdge = false;
        for (FieldIntent intent : intents) {
            if (intent == null || !init.thiefPlayerId.equals(intent.playerId())) {
                continue;
            }
            if (intent.interactHeld() != currentHeld) {
                if (intent.interactHeld()) {
                    pressEdge = true;
                }
                currentHeld = intent.interactHeld();
            }
        }
        return new IntentEdges(currentHeld, pressEdge);
    }
}
