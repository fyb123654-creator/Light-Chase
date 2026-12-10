package com.lightchase.client.field;

import com.lightchase.contracts.field.PointMm;

/**
 * Where the pen is while a boundary or a wall is being drawn.
 *
 * <p>The page never asks who is moving it. In the sandbox a joystick moves it; on a phone the
 * solution walks it from the camera. Swapping one for the other is the whole of that difference.
 */
public interface FieldPenSource {

    /** The pen's current position, or null when nothing is being tracked. */
    PointMm position();

    /** False when the source has lost whatever it was following; the page must draw nothing. */
    boolean tracking();
}
