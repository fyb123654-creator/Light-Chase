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
    public final int deliveredCount;
    public final boolean exitsOpen;
    public final ActorPose self;
    public final VisibleOpponent opponent;
    public final java.util.List<OriginStatus> originStatus;
    public final ThiefPrivate thief;
    // New A-facing fields stay transient until B migrates the wire schema in its own stage.
    public final transient java.util.List<ItemInstance> inventory;
    public final transient java.util.List<EffectView> effects;
    public final transient InteractionView interaction;
    public final transient java.util.List<GroundItem> groundItems;
    public final transient java.util.List<GroundCard> groundCards;
    public final transient java.util.List<PortalState> portals;
    public final transient java.util.List<TransitView> transits;

    /** Legacy constructor used by the base game and old tests. */
    public PlayerView(String matchId, long tick, long serverTimeMs, long ackInputSeq, Role role,
                      int remainingTicks, int marks, int deliveredCount, boolean exitsOpen,
                      ActorPose self, VisibleOpponent opponent,
                      java.util.List<OriginStatus> originStatus, ThiefPrivate thief) {
        this(matchId, tick, serverTimeMs, ackInputSeq, role, remainingTicks, marks,
                deliveredCount, exitsOpen, self, opponent, originStatus, thief,
                emptyInventory(), java.util.Collections.emptyList(),
                thief == null ? null : thief.interaction,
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
        this.matchId = matchId;
        this.tick = tick;
        this.serverTimeMs = serverTimeMs;
        this.ackInputSeq = ackInputSeq;
        this.role = role;
        this.remainingTicks = remainingTicks;
        this.marks = marks;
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
