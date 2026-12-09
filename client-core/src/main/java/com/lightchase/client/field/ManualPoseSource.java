package com.lightchase.client.field;

import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.PointM;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Pure-JVM manual fallback {@link FieldPoseSource} fed through {@link FieldPosePipeline}.
 * Used when ARCore is unavailable, lacks camera permission, or cannot acquire floor tracking.
 */
public final class ManualPoseSource implements FieldPoseSource {
    private final FieldPoseSampler sampler = new FieldPoseSampler(FieldPoseTransform.identity(), 500);
    private final LongSupplier clockMs;

    private boolean active;
    private Role role;
    private double xMetres;
    private double yMetres;
    private double headingRad = Math.PI / 2.0;
    private long sampleAtMs;

    public ManualPoseSource() {
        this(() -> System.nanoTime() / 1_000_000L);
    }

    public ManualPoseSource(LongSupplier clockMs) {
        this.clockMs = Objects.requireNonNull(clockMs, "clockMs");
    }

    @Override
    public synchronized void start(String referenceId) {
        active = true;
        sampleAtMs = clockMs.getAsLong();
    }

    @Override
    public synchronized void setRole(Role role) {
        this.role = role;
    }

    @Override
    public synchronized void requestAlignment() {
        xMetres = 0.0;
        yMetres = 0.0;
        headingRad = Math.PI / 2.0;
        if (active) {
            sampleAtMs = clockMs.getAsLong();
        }
    }

    /** Manual control has no sensor frame to rotate, so calibrating is just moving the player. */
    @Override
    public synchronized void calibrate(PointM mapPoint, double mapHeadingRad) {
        if (mapPoint == null || !Double.isFinite(mapPoint.x()) || !Double.isFinite(mapPoint.y())) {
            return;
        }
        xMetres = mapPoint.x();
        yMetres = mapPoint.y();
        if (Double.isFinite(mapHeadingRad)) {
            headingRad = FloorPoseMath.wrap0To2Pi(mapHeadingRad);
        }
        if (active) {
            sampleAtMs = clockMs.getAsLong();
        }
    }

    @Override
    public synchronized void stop() {
        active = false;
    }

    @Override
    public boolean isManualFallback() {
        return true;
    }

    @Override
    public synchronized void nudgeManual(double dxMetres, double dyMetres) {
        if (!Double.isFinite(dxMetres) || !Double.isFinite(dyMetres)) return;
        xMetres += dxMetres;
        yMetres += dyMetres;
        if (dxMetres != 0.0 || dyMetres != 0.0) {
            headingRad = FloorPoseMath.wrap0To2Pi(Math.atan2(dyMetres, dxMetres));
        }
        sampleAtMs = clockMs.getAsLong();
    }

    @Override
    public synchronized void turnManual(double deltaRad) {
        if (!Double.isFinite(deltaRad)) return;
        headingRad = FloorPoseMath.wrap0To2Pi(headingRad + deltaRad);
        sampleAtMs = clockMs.getAsLong();
    }

    @Override
    public synchronized FieldPoseFrame latest() {
        long now = clockMs.getAsLong();
        if (!active) {
            return new FieldPoseFrame(false, null, null, null, null);
        }
        sampleAtMs = now;
        Double heading = role == Role.POLICE ? headingRad : null;
        return sampler.sample(true, xMetres, yMetres, sampleAtMs, heading, sampleAtMs, now);
    }
}
