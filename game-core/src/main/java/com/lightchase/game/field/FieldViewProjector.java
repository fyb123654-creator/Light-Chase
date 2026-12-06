package com.lightchase.game.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.FieldBeam;
import com.lightchase.contracts.field.FieldPlayerView;
import com.lightchase.contracts.field.FieldSelf;
import com.lightchase.contracts.field.FieldThief;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.PoliceBlip;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;

/**
 * Role-scoped projections of one field match. The police view never carries an opponent
 * position or interaction; the thief view never carries a beam or aim, and the shared fields
 * obey the same wire invariants B's strict codec enforces.
 */
final class FieldViewProjector {

    private FieldViewProjector() {
    }

    static FieldPlayerView police(FieldMatchState state) {
        return new FieldPlayerView(
                state.matchId,
                state.tick,
                state.fieldRevision,
                state.map.mapHash(),
                Role.POLICE,
                state.remainingTicks(),
                state.marks,
                state.interaction.deliveredCount(),
                state.interaction.exitsOpen(),
                self(state.policePlayerId, state.policePose, Role.POLICE),
                null,
                new FieldBeam(state.beamProgress, state.rules.beamMarkTicks()),
                state.interaction.origins(),
                null);
    }

    static FieldPlayerView thief(FieldMatchState state) {
        PoliceBlip blip = state.policeBlipVisible ? new PoliceBlip(state.policePose.position()) : null;
        FieldThief thief = state.interaction.thiefView(state.protection(), state.protectionRemainingTicks());
        return new FieldPlayerView(
                state.matchId,
                state.tick,
                state.fieldRevision,
                state.map.mapHash(),
                Role.THIEF,
                state.remainingTicks(),
                state.marks,
                state.interaction.deliveredCount(),
                state.interaction.exitsOpen(),
                self(state.thiefPlayerId, state.thiefPose, Role.THIEF),
                blip,
                null,
                state.interaction.origins(),
                thief);
    }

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
            aim = FieldPlanar.normalizeAngle(pose.aimRad());
            aimStatus = AimStatus.VALID;
        } else {
            aimStatus = AimStatus.NOT_READY;
        }
        return new FieldSelf(playerId, position, status, aim, aimStatus);
    }
}
