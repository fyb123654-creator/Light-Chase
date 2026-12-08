package com.lightchase.contracts;

/** Current effective beam range and half-angle. */
public final class BeamView {
    public final double range;
    public final double halfAngleRad;

    public BeamView(double range, double halfAngleRad) {
        if (!Double.isFinite(range) || range < 0.0) {
            throw new IllegalArgumentException("Beam range must be finite and non-negative");
        }
        if (!Double.isFinite(halfAngleRad) || halfAngleRad < 0.0) {
            throw new IllegalArgumentException("Beam half-angle must be finite and non-negative");
        }
        this.range = range;
        this.halfAngleRad = halfAngleRad;
    }
}
