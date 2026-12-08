package com.lightchase.contracts;

/** Immutable rule configuration. Extension values are 0 for legacy v1 rules. */
public final class RuleConfig {
    public final double speed;
    public final double viewHeight;
    public final double viewAspect;
    public final double beamRange;
    public final double beamAngleDeg;
    public final int markTicks;
    public final int invisibleTicks;
    public final int immuneTicks;
    public final double interactRange;
    public final int interactTicks;
    public final int maxMarks;
    public final int durationTicks;
    public final int tickRate;
    public final int countdownTicks;
    public final double radius;
    public final double speedBoostMultiplier;
    public final double lightBoostMultiplier;
    public final int speedBoostTicks;
    public final int lightBoostTicks;
    public final int shieldTicks;
    public final int transitTicks;
    public final int itemPickupTicks;
    public final int cardPickupTicks;
    public final int portalUnlockTicks;
    public final int portalEnterTicks;

    /** Legacy constructor used by v1 rules and existing tests. */
    public RuleConfig(double speed, double viewHeight, double viewAspect, double beamRange,
                      double beamAngleDeg, int markTicks, int invisibleTicks, int immuneTicks,
                      double interactRange, int interactTicks, int maxMarks, int durationTicks,
                      int tickRate, int countdownTicks, double radius) {
        this(speed, viewHeight, viewAspect, beamRange, beamAngleDeg, markTicks,
                invisibleTicks, immuneTicks, interactRange, interactTicks, maxMarks,
                durationTicks, tickRate, countdownTicks, radius,
                0.0, 0.0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    public RuleConfig(double speed, double viewHeight, double viewAspect, double beamRange,
                      double beamAngleDeg, int markTicks, int invisibleTicks, int immuneTicks,
                      double interactRange, int interactTicks, int maxMarks, int durationTicks,
                      int tickRate, int countdownTicks, double radius,
                      double speedBoostMultiplier, double lightBoostMultiplier,
                      int speedBoostTicks, int lightBoostTicks, int shieldTicks,
                      int transitTicks, int itemPickupTicks, int cardPickupTicks,
                      int portalUnlockTicks, int portalEnterTicks) {
        this.speed = speed;
        this.viewHeight = viewHeight;
        this.viewAspect = viewAspect;
        this.beamRange = beamRange;
        this.beamAngleDeg = beamAngleDeg;
        this.markTicks = markTicks;
        this.invisibleTicks = invisibleTicks;
        this.immuneTicks = immuneTicks;
        this.interactRange = interactRange;
        this.interactTicks = interactTicks;
        this.maxMarks = maxMarks;
        this.durationTicks = durationTicks;
        this.tickRate = tickRate;
        this.countdownTicks = countdownTicks;
        this.radius = radius;
        this.speedBoostMultiplier = speedBoostMultiplier;
        this.lightBoostMultiplier = lightBoostMultiplier;
        this.speedBoostTicks = speedBoostTicks;
        this.lightBoostTicks = lightBoostTicks;
        this.shieldTicks = shieldTicks;
        this.transitTicks = transitTicks;
        this.itemPickupTicks = itemPickupTicks;
        this.cardPickupTicks = cardPickupTicks;
        this.portalUnlockTicks = portalUnlockTicks;
        this.portalEnterTicks = portalEnterTicks;
    }
}
