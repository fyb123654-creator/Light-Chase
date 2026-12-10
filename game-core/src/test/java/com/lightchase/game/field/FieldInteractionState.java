package com.lightchase.game.field;

import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.Protection;
import com.lightchase.contracts.field.ExitSite;
import com.lightchase.contracts.field.FieldBlock;
import com.lightchase.contracts.field.FieldGround;
import com.lightchase.contracts.field.FieldInteraction;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.FieldTarget;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.MaterialOrigin;
import com.lightchase.contracts.field.MaterialSite;
import com.lightchase.contracts.field.OpaqueBand;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Thief task state for one field match: material lifecycle, nearest legal target selection and
 * the hold-to-complete interaction machine. It never reads the clock and never decides the match
 * result; the engine owns tick order, protection windows and outcome priority.
 */
final class FieldInteractionState {

    private enum MaterialStatus {
        GROUND, CARRIED, DELIVERED
    }

    private static final class Material {
        private final String id;
        private final PointM deliveryPoint;
        private MaterialStatus status = MaterialStatus.GROUND;
        private PointM groundPosition;
        private boolean everPicked;

        private Material(String id, PointM deliveryPoint, PointM groundPosition) {
            this.id = id;
            this.deliveryPoint = deliveryPoint;
            this.groundPosition = groundPosition;
        }
    }

    private record TargetView(FieldTarget target, PointM point) {
    }

    private final FieldRules rules;
    private final List<OpaqueBand> bands;
    private final List<Material> materials = new ArrayList<>();
    private final List<ExitSite> exits = new ArrayList<>();

    private String carriedId;
    private FieldTarget active;
    private FieldTarget candidate;
    private int progressTicks;
    private boolean requiresRelease;
    private boolean held;
    private long highestDropId;
    private boolean escapeCompleted;
    private FieldBlock blockedReason = FieldBlock.NO_TARGET;

    FieldInteractionState(FieldMap map, FieldRules rules) {
        this.rules = rules;
        this.bands = map.geometry().wallBands();
        for (MaterialSite site : map.map().materials()) {
            materials.add(new Material(site.id(), FieldPlanar.meters(site.delivery()),
                    FieldPlanar.meters(site.pickup())));
        }
        materials.sort(Comparator.comparing(material -> material.id));
        exits.addAll(map.map().exits());
        exits.sort(Comparator.comparing(ExitSite::id));
    }

    boolean held() {
        return held;
    }

    void setHeld(boolean held) {
        this.held = held;
    }

    /** Release edge: cancels an unfinished hold and unlocks the next press immediately. */
    void onRelease() {
        clearActive();
        requiresRelease = false;
    }

    /**
     * Applies one accepted drop pulse. The pulse id is consumed even when the thief has no valid
     * position or nothing to drop, so a later recovery cannot replay it.
     *
     * @return true when a material actually moved to the ground this step
     */
    boolean applyDrop(long dropId, PoseStatus poseStatus, PointM position, boolean heldNow) {
        if (dropId <= highestDropId) {
            return false;
        }
        highestDropId = dropId;
        if (poseStatus != PoseStatus.VALID || position == null || carriedId == null) {
            return false;
        }
        Material material = byId(carriedId);
        if (material == null || material.status != MaterialStatus.CARRIED) {
            return false;
        }
        material.status = MaterialStatus.GROUND;
        material.groundPosition = position;
        carriedId = null;
        clearActive();
        if (heldNow) {
            requiresRelease = true;
        }
        return true;
    }

    /**
     * Advances the interaction machine for one tick.
     *
     * @param interrupted a mark, a legal drop or another event of this step blocked holding
     * @param pressedThisStep a fresh press edge arrived and the button is still held
     */
    void advance(PoseStatus poseStatus, PointM position, Protection protection, boolean interrupted,
                 boolean finalHeld, boolean pressedThisStep) {
        held = finalHeld;
        boolean cancelled = false;
        if (active != null) {
            if (activeStillValid(poseStatus, position, protection, interrupted)) {
                progressTicks++;
                if (progressTicks >= rules.interactionTicks()) {
                    completeActive();
                    cancelled = true;
                }
            } else {
                clearActive();
                cancelled = true;
            }
        } else if (pressedThisStep && finalHeld && !interrupted && !requiresRelease) {
            FieldTarget target = selectCandidate(poseStatus, position, protection);
            if (target != null) {
                active = target;
                progressTicks = 1;
                if (progressTicks >= rules.interactionTicks()) {
                    completeActive();
                    cancelled = true;
                }
            }
        }
        if (held && active == null && (cancelled || pressedThisStep)) {
            requiresRelease = true;
        }
        candidate = active != null ? active : selectCandidate(poseStatus, position, protection);
        blockedReason = blockedReason(poseStatus, protection);
    }

    /** Called once when the match ends; the terminal view must not expose a stale target. */
    void endMatch() {
        clearActive();
        candidate = null;
        requiresRelease = false;
        blockedReason = FieldBlock.MATCH_ENDED;
    }

    boolean consumeEscapeCompleted() {
        boolean value = escapeCompleted;
        escapeCompleted = false;
        return value;
    }

    int deliveredCount() {
        int count = 0;
        for (Material material : materials) {
            if (material.status == MaterialStatus.DELIVERED) {
                count++;
            }
        }
        return count;
    }

    boolean exitsOpen() {
        return deliveredCount() == materials.size();
    }

    List<MaterialOrigin> origins() {
        List<MaterialOrigin> origins = new ArrayList<>(materials.size());
        for (Material material : materials) {
            origins.add(new MaterialOrigin(material.id, material.everPicked));
        }
        return origins;
    }

    FieldInteraction interactionView() {
        return new FieldInteraction(candidate, active, active == null ? 0 : progressTicks,
                rules.interactionTicks(), requiresRelease, blockedReason);
    }

    FieldThief thiefView(Protection protection, int protectionRemainingTicks) {
        List<FieldGround> ground = new ArrayList<>();
        List<String> delivered = new ArrayList<>();
        for (Material material : materials) {
            if (material.status == MaterialStatus.GROUND) {
                ground.add(new FieldGround(material.id, material.groundPosition));
            } else if (material.status == MaterialStatus.DELIVERED) {
                delivered.add(material.id);
            }
        }
        return new FieldThief(carriedId, protection, protectionRemainingTicks, ground, delivered,
                interactionView());
    }

    private boolean activeStillValid(PoseStatus poseStatus, PointM position, Protection protection,
                                     boolean interrupted) {
        if (interrupted || !held || poseStatus != PoseStatus.VALID || position == null) {
            return false;
        }
        if (protection == Protection.INVISIBLE) {
            return false;
        }
        PointM target = targetPoint(active);
        if (target == null) {
            return false;
        }
        return FieldPlanar.distance(position, target) <= rules.interactionRangeM()
                && !FieldPlanar.segmentBlocked(bands, position, target);
    }

    private FieldTarget selectCandidate(PoseStatus poseStatus, PointM position, Protection protection) {
        if (poseStatus != PoseStatus.VALID || position == null || protection == Protection.INVISIBLE) {
            return null;
        }
        List<TargetView> options = new ArrayList<>();
        if (carriedId != null) {
            Material material = byId(carriedId);
            if (material != null && material.status == MaterialStatus.CARRIED) {
                options.add(new TargetView(new FieldTarget(InteractionType.DELIVER, material.id),
                        material.deliveryPoint));
            }
        } else {
            for (Material material : materials) {
                if (material.status == MaterialStatus.GROUND) {
                    options.add(new TargetView(new FieldTarget(InteractionType.PICKUP, material.id),
                            material.groundPosition));
                }
            }
            if (options.isEmpty() && exitsOpen()) {
                for (ExitSite exit : exits) {
                    options.add(new TargetView(new FieldTarget(InteractionType.ESCAPE, exit.id()),
                            FieldPlanar.meters(exit.point())));
                }
            }
        }
        FieldTarget best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (TargetView option : options) {
            double distance = FieldPlanar.distance(position, option.point());
            if (distance > rules.interactionRangeM()) {
                continue;
            }
            if (FieldPlanar.segmentBlocked(bands, position, option.point())) {
                continue;
            }
            String bestId = best == null ? null : best.targetId();
            if (best == null || distance < bestDistance
                    || (distance == bestDistance && option.target().targetId().compareTo(bestId) < 0)) {
                best = option.target();
                bestDistance = distance;
            }
        }
        return best;
    }

    private PointM targetPoint(FieldTarget target) {
        if (target == null) {
            return null;
        }
        switch (target.type()) {
            case PICKUP:
                Material ground = byId(target.targetId());
                return ground != null && ground.status == MaterialStatus.GROUND ? ground.groundPosition : null;
            case DELIVER:
                Material carrying = byId(target.targetId());
                if (carrying == null || carrying.status != MaterialStatus.CARRIED
                        || !carrying.id.equals(carriedId)) {
                    return null;
                }
                return carrying.deliveryPoint;
            case ESCAPE:
                if (!exitsOpen()) {
                    return null;
                }
                for (ExitSite exit : exits) {
                    if (exit.id().equals(target.targetId())) {
                        return FieldPlanar.meters(exit.point());
                    }
                }
                return null;
            default:
                return null;
        }
    }

    private void completeActive() {
        switch (active.type()) {
            case PICKUP: {
                Material material = byId(active.targetId());
                if (material != null && material.status == MaterialStatus.GROUND) {
                    material.status = MaterialStatus.CARRIED;
                    material.everPicked = true;
                    carriedId = material.id;
                }
                break;
            }
            case DELIVER: {
                Material material = byId(active.targetId());
                if (material != null && material.status == MaterialStatus.CARRIED
                        && material.id.equals(carriedId)) {
                    material.status = MaterialStatus.DELIVERED;
                    carriedId = null;
                }
                break;
            }
            case ESCAPE:
                escapeCompleted = true;
                break;
            default:
                break;
        }
        clearActive();
    }

    private void clearActive() {
        active = null;
        progressTicks = 0;
    }

    private FieldBlock blockedReason(PoseStatus poseStatus, Protection protection) {
        if (poseStatus != PoseStatus.VALID) {
            return FieldBlock.POSE_UNAVAILABLE;
        }
        if (protection == Protection.INVISIBLE) {
            return FieldBlock.INVISIBLE;
        }
        if (requiresRelease) {
            return FieldBlock.RELEASE_REQUIRED;
        }
        return candidate == null ? FieldBlock.NO_TARGET : FieldBlock.NONE;
    }

    private Material byId(String id) {
        for (Material material : materials) {
            if (material.id.equals(id)) {
                return material;
            }
        }
        return null;
    }
}
