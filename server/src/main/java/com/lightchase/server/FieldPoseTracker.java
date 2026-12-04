package com.lightchase.server;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.AimStatus;
import com.lightchase.contracts.field.FieldGeometryService;
import com.lightchase.contracts.field.FieldLivePose;
import com.lightchase.contracts.field.FieldMap;
import com.lightchase.contracts.field.FieldPoseBody;
import com.lightchase.contracts.field.FieldReady;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.PointM;
import com.lightchase.contracts.field.PoseStatus;
import java.util.Objects;

/**
 * Tracks a single player's connection-scoped pose watermark and latest field pose sample.
 * Owned exclusively by the room/lobby logic thread.
 */
final class FieldPoseTracker {
    private long lastPoseSeq;
    private boolean hasSample;
    private boolean tracking;
    private PointM position;
    private int positionAgeMs;
    private Double aimRad;
    private Integer aimAgeMs;
    private long receivedAtMs;

    long lastPoseSeq() {
        return lastPoseSeq;
    }

    /** Clears the stored sample (e.g. on mode/map/role change) while keeping the connection's poseSeq watermark. */
    void clearSample() {
        hasSample = false;
        tracking = false;
        position = null;
        positionAgeMs = 0;
        aimRad = null;
        aimAgeMs = null;
        receivedAtMs = 0L;
    }

    /** Validates pose bounds/role rules. Returns null on success or a protocol error code without mutating state. */
    static String validateBody(FieldPoseBody body, Role role) {
        if (role == Role.THIEF && (body.aimRad() != null || body.aimAgeMs() != null)) {
            return "INVALID_ACTION";
        }
        if (body.tracking()) {
            PointM pos = body.position();
            Integer posAge = body.positionAgeMs();
            if (pos == null || posAge == null
                    || !Double.isFinite(pos.x()) || !Double.isFinite(pos.y())
                    || Math.abs(pos.x()) > 200.0 || Math.abs(pos.y()) > 200.0
                    || posAge < 0 || posAge > 5000) {
                return "INVALID_INPUT";
            }
            if (body.aimRad() != null) {
                double aim = body.aimRad();
                Integer aimAge = body.aimAgeMs();
                if (!Double.isFinite(aim) || aim < 0.0 || aim >= 2.0 * Math.PI
                        || aimAge == null || aimAge < 0 || aimAge > 5000) {
                    return "INVALID_INPUT";
                }
            }
        }
        return null;
    }

    void accept(FieldPoseBody body, long receivedAt) {
        this.lastPoseSeq = body.poseSeq();
        this.hasSample = true;
        this.tracking = body.tracking();
        this.position = body.position();
        this.positionAgeMs = body.positionAgeMs() == null ? 0 : body.positionAgeMs();
        this.aimRad = body.aimRad();
        this.aimAgeMs = body.aimAgeMs();
        this.receivedAtMs = receivedAt;
    }

    FieldLivePose toLivePose(FieldMap map, FieldRules rules, FieldGeometryService geometry, Role role, long now) {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(role, "role");

        if (!hasSample) {
            return new FieldLivePose(PoseStatus.NO_POSE, null, null);
        }
        if (!tracking) {
            return new FieldLivePose(PoseStatus.TRACKING_LOST, null, null);
        }

        long elapsedMs = Math.max(0L, now - receivedAtMs);
        long posAge = (long) positionAgeMs + elapsedMs;

        Double liveAim = null;
        if (role == Role.POLICE && aimRad != null && aimAgeMs != null) {
            long aimAge = (long) aimAgeMs + elapsedMs;
            if (aimAge < rules.poseMaxAgeMs()) {
                liveAim = aimRad;
            }
        }

        if (posAge >= rules.poseMaxAgeMs()) {
            return new FieldLivePose(PoseStatus.STALE, null, liveAim);
        }

        PoseStatus classified = Objects.requireNonNull(geometry.classify(map, position), "PoseStatus");
        if (classified == PoseStatus.NO_POSE
                || classified == PoseStatus.TRACKING_LOST
                || classified == PoseStatus.STALE) {
            return new FieldLivePose(classified, null, liveAim);
        }
        return new FieldLivePose(classified, position, liveAim);
    }

    FieldReady evaluateReady(FieldMap map, FieldRules rules, FieldGeometryService geometry, Role role, long now) {
        if (map == null || role == null) {
            return new FieldReady(PoseStatus.NO_POSE, false, role == Role.THIEF);
        }
        FieldLivePose live = toLivePose(map, rules, geometry, role, now);
        boolean inZone = live.status() == PoseStatus.VALID
                && geometry.isInStartZone(map, rules, role, live.position());
        boolean aimReady = role == Role.THIEF || live.aimRad() != null;
        return new FieldReady(live.status(), inZone, aimReady);
    }

    static AimStatus aimStatus(Role role, FieldLivePose live) {
        if (role == Role.THIEF) {
            return AimStatus.NOT_APPLICABLE;
        }
        return live.aimRad() != null ? AimStatus.VALID : AimStatus.NOT_READY;
    }
}
