package com.lightchase.game;

import com.lightchase.contracts.ActorPose;
import com.lightchase.contracts.BeamView;
import com.lightchase.contracts.CardInstance;
import com.lightchase.contracts.EffectType;
import com.lightchase.contracts.EffectView;
import com.lightchase.contracts.GroundCard;
import com.lightchase.contracts.GroundItem;
import com.lightchase.contracts.GroundMaterial;
import com.lightchase.contracts.InteractionTarget;
import com.lightchase.contracts.InteractionType;
import com.lightchase.contracts.InteractionView;
import com.lightchase.contracts.ItemInstance;
import com.lightchase.contracts.MatchInit;
import com.lightchase.contracts.Motion;
import com.lightchase.contracts.OriginStatus;
import com.lightchase.contracts.PlayerView;
import com.lightchase.contracts.PortalState;
import com.lightchase.contracts.Position;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RuleConfig;
import com.lightchase.contracts.ThiefPrivate;
import com.lightchase.contracts.TransitView;
import com.lightchase.contracts.VisibleOpponent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Projects immutable role-filtered views from the one match state. */
final class ViewProjector {
    private final RuleConfig rules;
    private final MatchInit init;
    private final MatchState state;

    ViewProjector(RuleConfig rules, MatchInit init, MatchState state) {
        this.rules = rules;
        this.init = init;
        this.state = state;
    }

    PlayerView project(String playerId) {
        ActorState actor = state.actors.get(playerId);
        if (actor == null) throw new IllegalArgumentException("Unknown player: " + playerId);

        List<OriginStatus> origins = new ArrayList<>();
        List<GroundMaterial> groundMaterials = new ArrayList<>();
        for (MaterialState material : state.materialsSorted()) {
            origins.add(new OriginStatus(material.id, material.everPicked));
            if (material.status == MaterialState.Status.GROUND) {
                groundMaterials.add(new GroundMaterial(material.id, material.x, material.y));
            }
        }
        List<String> deliveredIds = new ArrayList<>();
        for (MaterialState material : state.delivered) deliveredIds.add(material.id);
        Collections.sort(deliveredIds);

        VisibleOpponent opponent;
        if (actor.role == Role.POLICE) {
            opponent = state.policeSeesThief && !state.isInTransit(state.thief)
                    ? new VisibleOpponent(state.thief.playerId, Role.THIEF,
                            state.thief.x, state.thief.y, state.thief.headingRad,
                            null, null, state.carrying != null)
                    : null;
        } else {
            opponent = state.thiefSeesPolice
                    ? new VisibleOpponent(state.police.playerId, Role.POLICE,
                            state.police.x, state.police.y, state.police.headingRad,
                            state.police.aimRad, beam(), false)
                    : null;
        }

        InteractionView interaction = new InteractionView(
                actor.interaction.candidate, actor.interaction.active,
                actor.interaction.progressTicks,
                requiredTicks(actor.interaction.active != null
                        ? actor.interaction.active : actor.interaction.candidate),
                actor.interaction.requiresRelease, actor.interaction.blockedReason);

        ThiefPrivate thief = null;
        if (actor.role == Role.THIEF) {
            CardInstance card = actor.card == null ? null
                    : new CardInstance(actor.card.cardId, actor.card.portalId);
            thief = new ThiefPrivate(
                    state.carrying == null ? null : state.carrying.id,
                    state.protection(), state.protectionRemainingTicks(),
                    state.invisibleUntilTick, state.immuneUntilTick,
                    groundMaterials, deliveredIds, card, interaction);
        }

        List<ItemInstance> inventory = Arrays.asList(actor.inventory[0], actor.inventory[1]);
        List<EffectView> effects = effects(actor);
        Position selfPosition = state.selfPosition(actor);
        ActorPose self = new ActorPose(actor.playerId, selfPosition.x, selfPosition.y,
                actor.headingRad,
                actor.role == Role.POLICE ? actor.aimRad : null,
                actor.role == Role.POLICE ? beam() : null,
                state.isInTransit(actor) ? Motion.TRANSIT : Motion.GROUND);

        int remaining = (int) Math.max(0L, (long) rules.durationTicks - state.tick);
        return new PlayerView(init.matchId, state.tick, 0L, actor.lastInputSeq, actor.role,
                remaining, state.marks, state.delivered.size(), state.exitsOpen,
                self, opponent, origins, thief, inventory, effects, interaction,
                state.groundItemsSorted(), state.groundCardsSorted(),
                state.portalStates(), state.transitViews(), state.beamProgress / (double) rules.markTicks);
    }

    private List<EffectView> effects(ActorState actor) {
        List<EffectView> effects = new ArrayList<>();
        if (actor.speedActive(state.tick)) {
            effects.add(new EffectView(EffectType.SPEED_BOOST, actor.speedUntilTick));
        }
        if (actor.lightActive(state.tick)) {
            effects.add(new EffectView(EffectType.LIGHT_BOOST, actor.lightUntilTick));
        }
        if (actor.role == Role.THIEF && state.shieldEffectUntilTick > state.tick
                && state.tick < state.invisibleUntilTick) {
            effects.add(new EffectView(EffectType.SHIELD, state.invisibleUntilTick));
        }
        effects.sort(Comparator.comparing(effect -> effect.type));
        return effects;
    }

    private BeamView beam() {
        return new BeamView(state.effectiveRange(), RuleMath.halfBeamAngle(rules));
    }

    private int requiredTicks(InteractionTarget target) {
        if (target == null) return 0;
        switch (target.type) {
            case PICKUP:
            case DELIVER:
            case ESCAPE:
                return rules.interactTicks;
            case PICKUP_ITEM:
                return rules.itemPickupTicks;
            case PICKUP_CARD:
                return rules.cardPickupTicks;
            case UNLOCK_PORTAL:
                return rules.portalUnlockTicks;
            case ENTER_PORTAL:
                return rules.portalEnterTicks;
            default:
                return 0;
        }
    }
}
