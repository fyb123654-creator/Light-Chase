package com.lightchase.game;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.SpawnPose;

/** Mutable per-player state owned by the match thread. */
final class ActorState {
    final String playerId;
    final Role role;
    double x;
    double y;
    double headingRad;
    /** Police only; null for the thief. Always in [0, 2*pi). */
    Double aimRad;
    /** Last applied movement input, kept so "no command" means "continue". */
    double moveX;
    double moveY;
    boolean held;
    long lastDropId;
    long lastInputSeq;

    ActorState(String playerId, Role role, SpawnPose spawn) {
        this.playerId = playerId;
        this.role = role;
        this.x = spawn.x;
        this.y = spawn.y;
        this.headingRad = RuleMath.normalizeAngle(spawn.headingRad);
        this.aimRad = role == Role.POLICE ? this.headingRad : null;
    }
}
