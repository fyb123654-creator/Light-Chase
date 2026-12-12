package com.lightchase.android;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.opengl.EGL14;
import android.opengl.EGLContext;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.SystemClock;
import android.util.Log;
import com.badlogic.gdx.Gdx;
import com.google.ar.core.Anchor;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Camera;
import com.google.ar.core.Config;
import com.google.ar.core.Coordinates2d;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.NotTrackingException;
import com.google.ar.core.exceptions.UnavailableApkTooOldException;
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException;
import com.google.ar.core.exceptions.UnavailableException;
import com.google.ar.core.exceptions.UnavailableSdkTooOldException;
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException;
import com.lightchase.client.field.CameraPreviewSource;
import com.lightchase.client.field.FieldPoseSampler;
import com.lightchase.client.field.FieldPoseSource;
import com.lightchase.client.field.FieldPoseTransform;
import com.lightchase.client.field.FloorPoseMath;
import com.lightchase.client.field.ManualPoseSource;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.PointM;
import java.util.Objects;

/**
 * Android ARCore {@link FieldPoseSource} using a start-point floor {@link Anchor}.
 *
 * <p>ARCore is the only pen once the field mode is real. A short loss of tracking is waited out:
 * the session and its anchor stay alive, the page stops sampling, and the walk resumes when the
 * camera sees the room again. Manual input is only for a device that never had ARCore at all; it
 * is never entered mid-pass, because two coordinate systems cannot share one walked floor.
 */
public final class AndroidFieldPoseSource implements FieldPoseSource, CameraPreviewSource {
    static final int REQUEST_CAMERA = 1002;
    private static final String TAG = "LightChaseAR";
    private static final String SESSION_LOST_HINT = "ARCORE SESSION LOST - DRAW THIS PASS AGAIN";

    private final Activity activity;
    private FieldPoseSampler sampler = new FieldPoseSampler(FieldPoseTransform.identity(), 500);
    private final ManualPoseSource manualFallback = new ManualPoseSource();

    private Session session;
    private Anchor originAnchor;
    private boolean installPrompted;
    private boolean started;
    private boolean activityResumed;
    private boolean sessionResumed;
    private boolean alignmentRequested;
    private String fallbackReason;
    private String trackingHint = "";
    private boolean cameraTextureAttached;
    private EGLContext cameraTextureContext;
    private int cameraTextureId;
    private long lastFrameTimestampNs = Long.MIN_VALUE;
    private long lastFrameMonoNs;
    private Role role;
    private boolean cameraPermissionAsked;
    /** True once this run has produced a real tracked sample; manual fallback never follows it. */
    private boolean everTracked;
    /** True when the AR frame itself is gone, not just its current tracking state. */
    private boolean sessionLost;
    private int displayWidth = -1;
    private int displayHeight = -1;
    private int displayRotation = -1;
    private final float[] cameraUv = new float[8];
    private boolean cameraUvReady;
    /** Map point and heading that the next tracked sample has to become, or null when unset. */
    private double[] pendingCalibration;

    public AndroidFieldPoseSource(Activity activity) {
        this.activity = Objects.requireNonNull(activity, "activity");
    }

    /** Resumes an existing session; ARCore is only initialized when field tracking actually starts. */
    public synchronized void onResume() {
        activityResumed = true;
        ensureArCoreStarted();
    }

    synchronized void onCameraPermissionGranted() {
        ensureArCoreStarted();
    }

    /** Initializes ARCore once a field pass starts, never on a plain classic app launch. */
    private synchronized void ensureArCoreStarted() {
        if (!started || !activityResumed) return;
        if (!isArCoreInstalled()) {
            // Without the ARCore service, asking the store would leave the game; manual fallback
            // is the intended path on emulators and on phones that do not ship ARCore.
            useManualLocked("AR SERVICE MISSING", null);
            return;
        }
        if (activity.checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            if (!cameraPermissionAsked) {
                cameraPermissionAsked = true;
                activity.runOnUiThread(() -> activity.requestPermissions(
                        new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA));
            }
            useManualLocked("CAMERA PERMISSION REQUIRED", null);
            return;
        }
        if (sessionResumed) return;
        try {
            ArCoreApk.InstallStatus install = ArCoreApk.getInstance().requestInstall(activity, !installPrompted);
            installPrompted = true;
            if (install == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                fallbackReason = null;
                trackingHint = "ARCORE UPDATE REQUIRED";
                return;
            }
            ArCoreApk.Availability availability = ArCoreApk.getInstance().checkAvailability(activity);
            if (availability.isUnsupported()) {
                useManualLocked("DEVICE NOT SUPPORTED", null);
                return;
            }
            if (session == null) {
                Session created = new Session(activity);
                session = created;
                Config config = new Config(created);
                // The floor is walked from the camera pose and one anchor; no plane is ever read,
                // so plane finding is pure CPU and heat that can make the frame rate (and with it
                // tracking) worse. Depth and cloud anchors are unused for the same reason.
                config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED);
                config.setDepthMode(Config.DepthMode.DISABLED);
                config.setCloudAnchorMode(Config.CloudAnchorMode.DISABLED);
                config.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
                created.configure(config);
                cameraTextureAttached = false;
            }
            session.resume();
            sessionResumed = true;
            fallbackReason = null;
            trackingHint = "ARCORE ACQUIRING POSITION";
            cameraUvReady = false;
            // A resume that had to build a new session has no anchor yet; the next tracked frame
            // must create one before the map calibration can run.
            if (originAnchor == null) alignmentRequested = true;
        } catch (UnavailableException | CameraNotAvailableException | RuntimeException ex) {
            closeSessionLocked();
            useManualLocked(initializationFailure(ex), ex);
        }
    }

    /** Pauses ARCore session during activity pause. */
    public synchronized void onPause() {
        activityResumed = false;
        lastFrameTimestampNs = Long.MIN_VALUE;
        lastFrameMonoNs = 0L;
        cameraUvReady = false;
        if (sessionResumed) {
            try {
                session.pause();
            } catch (RuntimeException ignored) {}
            sessionResumed = false;
        }
    }

    /** Releases ARCore anchor and session resources on destroy. */
    public synchronized void onDestroy() {
        closeSessionLocked();
    }

    @Override
    public synchronized void start(String referenceId) {
        started = true;
        // A phone that did not draw the arena has no anchor yet. Its first tracked
        // frame must create one before the map's start-position calibration can run.
        if (originAnchor == null) alignmentRequested = true;
        sessionLost = false;
        cameraUvReady = false;
        fallbackReason = null;
        trackingHint = "ARCORE ACQUIRING POSITION";
        manualFallback.start(referenceId);
        activity.runOnUiThread(this::ensureArCoreStarted);
    }

    @Override
    public synchronized void setRole(Role role) {
        this.role = role;
        manualFallback.setRole(role);
    }

    @Override
    public synchronized void requestAlignment() {
        alignmentRequested = true;
        // A new anchor restarts the session frame, so any previous map calibration is void.
        pendingCalibration = null;
        sampler = new FieldPoseSampler(FieldPoseTransform.identity(), 500);
        manualFallback.requestAlignment();
    }

    /**
     * Puts this phone's AR frame into the map's frame: the next tracked sample becomes
     * {@code mapPoint} facing {@code mapHeadingRad}.
     *
     * <p>This is what lets two phones play on one map: each one stands on its own start before
     * pressing READY, so mapping "here" onto that start gives both of them the map's
     * coordinates without a shared anchor between the devices.
     */
    @Override
    public synchronized void calibrate(PointM mapPoint, double mapHeadingRad) {
        manualFallback.calibrate(mapPoint, mapHeadingRad);
        if (mapPoint == null || !Double.isFinite(mapPoint.x()) || !Double.isFinite(mapPoint.y())
                || !Double.isFinite(mapHeadingRad)) {
            return;
        }
        pendingCalibration = new double[]{mapPoint.x(), mapPoint.y(), mapHeadingRad};
    }

    @Override
    public synchronized void stop() {
        started = false;
        fallbackReason = null;
        trackingHint = "";
        alignmentRequested = false;
        pendingCalibration = null;
        everTracked = false;
        sessionLost = false;
        cameraUvReady = false;
        lastFrameTimestampNs = Long.MIN_VALUE;
        lastFrameMonoNs = 0L;
        detachOriginAnchorLocked();
        manualFallback.stop();
    }

    @Override
    public synchronized boolean isManualFallback() {
        return fallbackReason != null;
    }

    @Override
    public synchronized boolean needsRedraw() {
        return sessionLost;
    }

    @Override
    public synchronized boolean cameraPreviewReady() {
        return cameraTextureAttached && cameraUvReady && cameraTextureId != 0;
    }

    @Override
    public synchronized int cameraPreviewTexture() {
        return cameraTextureId;
    }

    @Override
    public synchronized float[] cameraPreviewUv() {
        return cameraUv.clone();
    }

    @Override
    public synchronized String trackingHint() {
        return fallbackReason == null ? trackingHint : "MANUAL INPUT - " + fallbackReason;
    }

    @Override
    public synchronized void nudgeManual(double dxMetres, double dyMetres) {
        manualFallback.nudgeManual(dxMetres, dyMetres);
    }

    @Override
    public synchronized void turnManual(double deltaRad) {
        manualFallback.turnManual(deltaRad);
    }

    @Override
    public synchronized FieldPoseFrame latest() {
        if (!started) {
            return untracked();
        }
        if (isManualFallback()) {
            return manualFallback.latest();
        }
        if (sessionLost) {
            trackingHint = SESSION_LOST_HINT;
            return untracked();
        }
        if (!sessionResumed) {
            return untracked();
        }
        try {
            attachCameraTextureIfNeededLocked();
            ensureDisplayGeometryLocked();
            Frame frame = session.update();
            updateCameraPreviewLocked(frame);
            Camera camera = frame.getCamera();
            long monoNs = System.nanoTime();
            long elapsedNs = SystemClock.elapsedRealtimeNanos();
            long sampleMs = resolveSampleMsLocked(frame.getTimestamp(), monoNs, elapsedNs);
            long nowMs = monoNs / 1_000_000L;

            if (camera.getTrackingState() != TrackingState.TRACKING) {
                String reason = switch (camera.getTrackingFailureReason()) {
                    case INSUFFICIENT_LIGHT -> "NEEDS MORE LIGHT";
                    case INSUFFICIENT_FEATURES -> "POINT AT A TEXTURED SURFACE";
                    case EXCESSIVE_MOTION -> "MOVE PHONE SLOWLY";
                    case CAMERA_UNAVAILABLE -> "CAMERA UNAVAILABLE";
                    case BAD_STATE -> "TRACKING INTERRUPTED";
                    case NONE -> "ACQUIRING POSITION";
                };
                // A lost tracking state is not a lost session: keep the session and the anchor,
                // and wait. The page stops sampling until the camera sees the room again.
                return waitingForTrackingLocked(reason, sampleMs, nowMs);
            }
            Pose cameraPose = camera.getPose();
            if (alignmentRequested) {
                float[] back = cameraPose.getZAxis();
                if (!FloorPoseMath.hasHorizontalHeading(back[0], back[2])) {
                    return waitingForTrackingLocked("POINT CAMERA FORWARD", sampleMs, nowMs);
                }
                try {
                    detachOriginAnchorLocked();
                    double halfYaw = FloorPoseMath.yawAboutUp(-back[0], -back[2]) / 2.0;
                    Pose levelOrigin = Pose.makeTranslation(cameraPose.tx(), cameraPose.ty(), cameraPose.tz())
                            .compose(Pose.makeRotation(0f, (float) Math.sin(halfYaw), 0f,
                                    (float) Math.cos(halfYaw)));
                    originAnchor = session.createAnchor(levelOrigin);
                    alignmentRequested = false;
                } catch (NotTrackingException retryNextFrame) {
                    return waitingForTrackingLocked("ACQUIRING ANCHOR", sampleMs, nowMs);
                }
            }
            if (originAnchor == null || originAnchor.getTrackingState() != TrackingState.TRACKING) {
                return waitingForTrackingLocked("ACQUIRING ANCHOR", sampleMs, nowMs);
            }
            Pose rel = originAnchor.getPose().inverse().compose(cameraPose);
            float[] fwd = rel.rotateVector(new float[]{0f, 0f, -1f});
            boolean hasHeading = FloorPoseMath.hasHorizontalHeading(fwd[0], fwd[2]);
            if (pendingCalibration != null && !hasHeading) {
                trackingHint = "ARCORE POINT CAMERA FORWARD";
                return sampler.sample(false, 0.0, 0.0, sampleMs, null, sampleMs, nowMs);
            }
            FloorPoseMath.FloorPose floor = FloorPoseMath.project(rel.tx(), rel.tz(), fwd[0], fwd[2]);
            if (pendingCalibration != null) {
                // Applied on the first tracked sample after the request: until then there is no
                // position to map "here" from, and guessing one would shift the whole floor.
                double[] calibration = pendingCalibration;
                pendingCalibration = null;
                sampler = new FieldPoseSampler(FieldPoseTransform.fromCalibration(
                        new com.lightchase.contracts.field.PointM(calibration[0], calibration[1]),
                        calibration[2], floor.x(), floor.y(), floor.headingRad()), 500);
            }
            Double heading = role == Role.POLICE && hasHeading ? floor.headingRad() : null;
            FieldPoseFrame pose = sampler.sample(true, floor.x(), floor.y(), sampleMs, heading, sampleMs, nowMs);
            if (pose.tracking()) everTracked = true;
            trackingHint = pose.tracking() ? "ARCORE TRACKING" : "ARCORE WAITING FOR CAMERA FRAME";
            return pose;
        } catch (CameraNotAvailableException | RuntimeException ex) {
            closeSessionLocked();
            if (everTracked) {
                // The frame itself is gone (camera died, session was rebuilt). Waiting cannot put
                // the trail back into the same coordinates, so the pass has to be drawn again.
                sessionLost = true;
                trackingHint = SESSION_LOST_HINT;
                return untracked();
            }
            useManualLocked(ex instanceof CameraNotAvailableException
                    ? "CAMERA UNAVAILABLE" : "ARCORE FRAME ERROR", ex);
            return manualFallback.latest();
        }
    }

    private static FieldPoseFrame untracked() {
        return new FieldPoseFrame(false, null, null, null, null);
    }

    /** One camera frame without tracking is normal; the session is kept and waits for it. */
    private FieldPoseFrame waitingForTrackingLocked(String reason, long sampleMs, long nowMs) {
        trackingHint = "ARCORE " + reason;
        return sampler.sample(false, 0.0, 0.0, sampleMs, null, sampleMs, nowMs);
    }

    /**
     * Manual input is a start-up path only. Once this run has tracked, losing the camera must not
     * change the pen's coordinate system; the page waits for tracking instead.
     */
    private void useManualLocked(String reason, Exception failure) {
        if (everTracked) {
            trackingHint = "ARCORE " + reason;
            if (session == null) {
                sessionLost = true;
                trackingHint = SESSION_LOST_HINT;
            }
            return;
        }
        if (!reason.equals(fallbackReason)) Log.w(TAG, "Manual fallback: " + reason, failure);
        fallbackReason = reason;
    }

    private static final float[] CAMERA_QUAD = {-1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f};

    @SuppressWarnings("deprecation")
    private void ensureDisplayGeometryLocked() {
        int width = Gdx.graphics.getWidth();
        int height = Gdx.graphics.getHeight();
        int rotation = activity.getWindowManager().getDefaultDisplay().getRotation();
        if (width == displayWidth && height == displayHeight && rotation == displayRotation) {
            return;
        }
        try {
            session.setDisplayGeometry(rotation, width, height);
            displayWidth = width;
            displayHeight = height;
            displayRotation = rotation;
        } catch (RuntimeException ignored) {
            // A geometry ARCore refuses is retried when the surface next changes.
        }
    }

    private void updateCameraPreviewLocked(Frame frame) {
        if (!cameraTextureAttached) {
            cameraUvReady = false;
            return;
        }
        try {
            frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                    CAMERA_QUAD.clone(), Coordinates2d.TEXTURE_NORMALIZED, cameraUv);
            cameraUvReady = true;
        } catch (RuntimeException ex) {
            cameraUvReady = false;
        }
    }

    private static String initializationFailure(Exception failure) {
        if (failure instanceof UnavailableDeviceNotCompatibleException) return "DEVICE NOT SUPPORTED";
        if (failure instanceof UnavailableApkTooOldException) return "UPDATE AR SERVICE";
        if (failure instanceof UnavailableSdkTooOldException) return "UPDATE LIGHT CHASE";
        if (failure instanceof UnavailableUserDeclinedInstallationException) return "AR SERVICE UPDATE DECLINED";
        if (failure instanceof CameraNotAvailableException) return "CAMERA UNAVAILABLE";
        return "ARCORE COULD NOT START";
    }

    private void attachCameraTextureIfNeededLocked() {
        EGLContext context = EGL14.eglGetCurrentContext();
        if (!context.equals(cameraTextureContext)) {
            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            cameraTextureId = tex[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId);
            // External textures have no mip chain; without explicit linear filtering the default
            // mipmap filter can leave the preview black on some drivers.
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                    GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            cameraTextureContext = context;
            cameraTextureAttached = false;
            cameraUvReady = false;
        }
        if (cameraTextureAttached) return;
        session.setCameraTextureName(cameraTextureId);
        cameraTextureAttached = true;
    }

    private void detachOriginAnchorLocked() {
        if (originAnchor != null) {
            try {
                originAnchor.detach();
            } catch (RuntimeException ignored) {}
            originAnchor = null;
        }
    }

    private boolean isArCoreInstalled() {
        try {
            activity.getPackageManager().getPackageInfo("com.google.ar.core", 0);
            return true;
        } catch (PackageManager.NameNotFoundException notInstalled) {
            return false;
        }
    }

    private long resolveSampleMsLocked(long frameTsNs, long monoNs, long elapsedNs) {
        if (frameTsNs != lastFrameTimestampNs) {
            // ARCore camera frames usually come from CLOCK_BOOTTIME (elapsedRealtimeNanos), whereas
            // FieldPoseSampler and the gateway compute ages against System.nanoTime() (CLOCK_MONOTONIC).
            // Project the camera capture age into the System.nanoTime() domain so sleep/timebase skew
            // never causes false 500ms expirations or negative ages.
            long elapsedAgeNs = elapsedNs - frameTsNs;
            long monoAgeNs = monoNs - frameTsNs;
            long ageNs;
            if (elapsedAgeNs >= 0L && elapsedAgeNs < 5_000_000_000L) {
                ageNs = elapsedAgeNs;
            } else if (monoAgeNs >= 0L && monoAgeNs < 5_000_000_000L) {
                ageNs = monoAgeNs;
            } else {
                ageNs = 0L;
            }
            lastFrameTimestampNs = frameTsNs;
            lastFrameMonoNs = monoNs - ageNs;
        }
        return lastFrameMonoNs / 1_000_000L;
    }

    private void closeSessionLocked() {
        sessionResumed = false;
        lastFrameTimestampNs = Long.MIN_VALUE;
        lastFrameMonoNs = 0L;
        cameraUvReady = false;
        detachOriginAnchorLocked();
        if (session != null) {
            try {
                session.close();
            } catch (RuntimeException ignored) {}
            session = null;
        }
        cameraTextureAttached = false;
    }
}
