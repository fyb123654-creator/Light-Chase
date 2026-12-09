package com.lightchase.contracts;

/** Immutable role-filtered snapshot. */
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
    public final java.util.List<OriginStatus> originStatus;
    public final ThiefPrivate thief;
    public final java.util.List<ItemInstance> inventory;
    public final java.util.List<EffectView> effects;
    public final InteractionView interaction;
    public final java.util.List<GroundItem> groundItems;
    public final java.util.List<GroundCard> groundCards;
    public final java.util.List<PortalState> portals;
    public final java.util.List<TransitView> transits;

    /** Legacy constructor used by the base game and old tests. */
    public PlayerView(String matchId, long tick, long serverTimeMs, long ackInputSeq, Role role,
                      int remainingTicks, int marks, int deliveredCount, boolean exitsOpen,
                      ActorPose self, VisibleOpponent opponent,
                      java.util.List<OriginStatus> originStatus, ThiefPrivate thief) {
        this(matchId, tick, serverTimeMs, ackInputSeq, role, remainingTicks, marks,
                deliveredCount, exitsOpen, self, opponent, originStatus, thief,
                emptyInventory(), java.util.Collections.emptyList(),
                thief != null && thief.interaction != null
                        ? thief.interaction
                        : new InteractionView(null, null, 0, 0, false, InteractionBlock.NO_TARGET),
                java.util.Collections.emptyList(), java.util.Collections.emptyList(),
                java.util.Collections.emptyList(), java.util.Collections.emptyList());
    }

    public PlayerView(String matchId, long tick, long serverTimeMs, long ackInputSeq, Role role,
                      int remainingTicks, int marks, int deliveredCount, boolean exitsOpen,
                      ActorPose self, VisibleOpponent opponent,
                      java.util.List<OriginStatus> originStatus, ThiefPrivate thief,
                      java.util.List<ItemInstance> inventory,
                      java.util.List<EffectView> effects,
                      InteractionView interaction,
                      java.util.List<GroundItem> groundItems,
                      java.util.List<GroundCard> groundCards,
                      java.util.List<PortalState> portals,
                      java.util.List<TransitView> transits) {
        this(matchId, tick, serverTimeMs, ackInputSeq, role, remainingTicks, marks, deliveredCount,
                exitsOpen, self, opponent, originStatus, thief, inventory, effects, interaction,
                groundItems, groundCards, portals, transits, 0.0);
    }

    public PlayerView(String matchId, long tick, long serverTimeMs, long ackInputSeq, Role role,
                      int remainingTicks, int marks, int deliveredCount, boolean exitsOpen,
                      ActorPose self, VisibleOpponent opponent,
                      java.util.List<OriginStatus> originStatus, ThiefPrivate thief,
                      java.util.List<ItemInstance> inventory,
                      java.util.List<EffectView> effects,
                      InteractionView interaction,
                      java.util.List<GroundItem> groundItems,
                      java.util.List<GroundCard> groundCards,
                      java.util.List<PortalState> portals,
                      java.util.List<TransitView> transits, double markProgress) {
        if (matchId == null || matchId.trim().isEmpty()) {
            throw new IllegalArgumentException("matchId must not be blank");
        }
        if (role == null) {
            throw new IllegalArgumentException("role must not be null");
        }
        if (self == null) {
            throw new IllegalArgumentException("self must not be null");
        }
        if (inventory == null || inventory.size() != 2) {
            throw new IllegalArgumentException("inventory must have exactly two slots");
        }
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
        this.originStatus = copy(originStatus);
        this.thief = thief;
        this.inventory = copy(inventory);
        this.effects = copy(effects);
        this.interaction = interaction;
        this.groundItems = copy(groundItems);
        this.groundCards = copy(groundCards);
        this.portals = copy(portals);
        this.transits = copy(transits);
    }

    public PlayerView withTiming(long serverTimeMs, long ackInputSeq, int remainingTicks) {
        return new PlayerView(matchId, tick, serverTimeMs, ackInputSeq, role, remainingTicks, marks,
                deliveredCount, exitsOpen, self, opponent, originStatus, thief, inventory, effects,
                interaction, groundItems, groundCards, portals, transits, markProgress);
    }

    private static <T> java.util.List<T> copy(java.util.List<T> values) {
        if (values == null) {
            throw new IllegalArgumentException("view lists must not be null");
        }
        return java.util.Collections.unmodifiableList(new java.util.ArrayList<>(values));
    }

    private static java.util.List<ItemInstance> emptyInventory() {
        return java.util.Arrays.asList(null, null);
    }
}
