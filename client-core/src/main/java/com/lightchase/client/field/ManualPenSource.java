package com.lightchase.client.field;

import com.lightchase.contracts.field.PointMm;

/**
 * The sandbox pen: it moves when the joystick pushes it, and it never goes anywhere on its own.
 *
 * <p>It exists so the drawing screens can be finished without a phone. The real source wraps the
 * camera and reports the same two things.
 */
public final class ManualPenSource implements FieldPenSource {

    private PointMm position = new PointMm(2000, 2000);
    private boolean tracking = true;

    @Override
    public PointMm position() {
        return tracking ? position : null;
    }

    @Override
    public boolean tracking() {
        return tracking;
    }

    public void moveTo(PointMm point) {
        if (point != null) {
            position = point;
        }
    }

    /** Moves the pen by a millimetre offset, used by the stick. */
    public void nudge(double dxMm, double dyMm) {
        position = new PointMm((int) Math.round(position.xMm() + dxMm),
                (int) Math.round(position.yMm() + dyMm));
    }

    public void tracking(boolean tracking) {
        this.tracking = tracking;
    }
}
