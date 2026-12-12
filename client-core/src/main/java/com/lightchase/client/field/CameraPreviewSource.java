package com.lightchase.client.field;

/**
 * A pose source that can also hand over the current camera image for an aiming thumbnail.
 *
 * <p>The field page deliberately shows a map, not the camera, so a player who covers the lens or
 * points it at a blank wall has no way to notice. The Android source implements this small side
 * channel; the page draws it in a corner and every other source simply does not implement it.
 */
public interface CameraPreviewSource {

    /** True once a camera frame and its texture coordinates are ready to draw. */
    boolean cameraPreviewReady();

    /** The external OES texture the AR framework filled, or 0 when there is none. */
    int cameraPreviewTexture();

    /**
     * Eight floats: the texture coordinates of the four corners of the full camera image, in the
     * order bottom-left, bottom-right, top-right, top-left.
     */
    float[] cameraPreviewUv();
}
