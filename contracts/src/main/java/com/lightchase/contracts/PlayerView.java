package com.lightchase.contracts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable, role-filtered view of a classic match. */
public final class PlayerView {
    public final String matchId;
    public final long tick;
    public final long serverTimeMs;
    public final long ackInputSeq;
    public final Role role;
    public final int remainingTicks;
    public final int marks;
    public final double markProgress;
    public final int deliveredCount;
    public final boolean exitsOpen;
    public final ActorPose self;
    public final VisibleOpponent opponent;
    public final List<OriginStatus> originStatus;
    public final ThiefPrivate thief;
    public final InteractionView interaction;

    public PlayerView(String matchId, long tick, long serverTimeMs, long ackInputSeq, Role role,
                      int remainingTicks, int marks, int deliveredCount, boolean exitsOpen,
                      ActorPose self, VisibleOpponent opponent, List<OriginStatus> originStatus, ThiefPrivate thief) {
        this(matchId, tick, serverTimeMs, ackInputSeq, role, remainingTicks, marks, deliveredCount,
                exitsOpen, self, opponent, originStatus, thief, 0.0);
    }

    public PlayerView(String matchId, long tick, long serverTimeMs, long ackInputSeq, Role role,
                      int remainingTicks, int marks, int deliveredCount, boolean exitsOpen,
                      ActorPose self, VisibleOpponent opponent, List<OriginStatus> originStatus,
                      ThiefPrivate thief, double markProgress) {
        this(matchId, tick, serverTimeMs, ackInputSeq, role, remainingTicks, marks, deliveredCount,
                exitsOpen, self, opponent, originStatus, thief, markProgress,
                thief != null && thief.interaction != null ? thief.interaction
                        : new InteractionView(null, null, 0, false, InteractionBlock.NO_TARGET));
    }

    private PlayerView(String matchId, long tick, long serverTimeMs, long ackInputSeq, Role role,
                       int remainingTicks, int marks, int deliveredCount, boolean exitsOpen,
                       ActorPose self, VisibleOpponent opponent, List<OriginStatus> originStatus,
                       ThiefPrivate thief, double markProgress, InteractionView interaction) {
        if (!Double.isFinite(markProgress) || markProgress < 0.0 || markProgress > 1.0) {
            throw new IllegalArgumentException("markProgress must be in [0, 1]");
        }
        this.matchId = matchId;
        this.tick = tick;
        this.serverTimeMs = serverTimeMs;
        this.ackInputSeq = ackInputSeq;
        this.role = role;
        this.remainingTicks = remainingTicks;
        this.marks = marks;
        this.markProgress = markProgress;
        this.deliveredCount = deliveredCount;
        this.exitsOpen = exitsOpen;
        this.self = self;
        this.opponent = opponent;
        this.originStatus = Collections.unmodifiableList(new ArrayList<>(originStatus));
        this.thief = thief;
        this.interaction = interaction;
    }

    public PlayerView withTiming(long serverTimeMs, long ackInputSeq, int remainingTicks) {
        return new PlayerView(matchId, tick, serverTimeMs, ackInputSeq, role, remainingTicks, marks,
                deliveredCount, exitsOpen, self, opponent, originStatus, thief, markProgress, interaction);
    }
}
