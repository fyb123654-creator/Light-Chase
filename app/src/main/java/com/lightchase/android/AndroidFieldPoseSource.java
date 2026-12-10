package com.lightchase.android;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.SystemClock;
import com.google.ar.core.Anchor;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Camera;
import com.google.ar.core.Config;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.NotTrackingException;
import com.google.ar.core.exceptions.UnavailableException;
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
 * Android ARCore {@link FieldPoseSource} using a start-point floor {@link Anchor}, with
 * automatic fallback to {@link ManualPoseSource} when ARCore or camera permission is unavailable.
 */
public final class AndroidFieldPoseSource implements FieldPoseSource {
    private static final long NO_TRACKING_FALLBACK_NS = 10_000_000_000L;

    private final Activity activity;
    private FieldPoseSampler sampler = new FieldPoseSampler(FieldPoseTransform.identity(), 500);
    private final ManualPoseSource manualFallback = new ManualPoseSource();

    private Session session;
    private Anchor originAnchor;
    private boolean installPrompted;
    private boolean started;
    private boolean alignmentRequested;
    private boolean fallbackActive;
    private boolean cameraTextureAttached;
    private int cameraTextureId;
    private long waitingTrackingSinceNs;
    private long lastFrameTimestampNs = Long.MIN_VALUE;
    private long lastFrameMonoNs;
    private Role role;
    private boolean cameraPermissionAsked;
    /** Map point and heading that the next tracked sample has to become, or null when unset. */
    private double[] pendingCalibration;

    public AndroidFieldPoseSource(Activity activity) {
        this.activity = Objects.requireNonNull(activity, "activity");
    }

    /** Resumes an existing session; ARCore is only initialized when field tracking actually starts. */
    public synchronized void onResume() {
        if (started) {
            ensureArCoreStarted();
        }
    }

    /** Initializes ARCore once a field pass starts, never on a plain classic app launch. */
    private synchronized void ensureArCoreStarted() {
        if (!started) return;
        if (!isArCoreInstalled()) {
            // Without the ARCore service, asking the store would leave the game; manual fallback
            // is the intended path on emulators and on phones that do not ship ARCore.
            fallbackActive = true;
            return;
        }
        if (activity.checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            if (started && !cameraPermissionAsked) {
                cameraPermissionAsked = true;
                activity.runOnUiThread(() -> activity.requestPermissions(
                        new String[]{Manifest.permission.CAMERA}, 1002));
            }
            fallbackActive = true;
            return;
        }
        try {
            ArCoreApk.InstallStatus install = ArCoreApk.getInstance().requestInstall(activity, !installPrompted);
            installPrompted = true;
            if (install == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                return;
            }
            ArCoreApk.Availability availability = ArCoreApk.getInstance().checkAvailability(activity);
            if (availability.isUnsupported()) {
                fallbackActive = true;
                return;
            }
            if (session == null) {
                Session created = new Session(activity);
                Config config = new Config(created);
                config.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL);
                config.setDepthMode(Config.DepthMode.DISABLED);
                config.setCloudAnchorMode(Config.CloudAnchorMode.DISABLED);
                config.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
                created.configure(config);
                session = created;
                cameraTextureAttached = false;
            }
            session.resume();
            fallbackActive = false;
            waitingTrackingSinceNs = System.nanoTime();
        } catch (UnavailableException | CameraNotAvailableException | RuntimeException ex) {
            closeSessionLocked();
            fallbackActive = true;
        }
    }

    /** Pauses ARCore session during activity pause. */
    public synchronized void onPause() {
        lastFrameTimestampNs = Long.MIN_VALUE;
        lastFrameMonoNs = 0L;
        if (session != null) {
            try {
                session.pause();
            } catch (RuntimeException ignored) {}
        }
    }

    /** Releases ARCore anchor and session resources on destroy. */
    public synchronized void onDestroy() {
        closeSessionLocked();
    }

    @Override
    public synchronized void start(String referenceId) {
        started = true;
        waitingTrackingSinceNs = System.nanoTime();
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
        waitingTrackingSinceNs = System.nanoTime();
        manualFallback.requestAlignment();
    }

    /**
     * Puts this phone's AR frame into the map's frame: the next tracked sample becomes
     * {@code mapPoint} facing {@code mapHeadingRad}.
     *
     * <p>This is what lets two phones play on one map: each one is standing on its own start when
     * the map is published, so mapping "here" onto that start gives both of them the map's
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
        alignmentRequested = false;
        pendingCalibration = null;
        lastFrameTimestampNs = Long.MIN_VALUE;
        lastFrameMonoNs = 0L;
        detachOriginAnchorLocked();
        manualFallback.stop();
    }

    @Override
    public synchronized boolean isManualFallback() {
        return fallbackActive;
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
            return new FieldPoseFrame(false, null, null, null, null);
        }
        if (fallbackActive) {
            return manualFallback.latest();
        }
        if (session == null) {
            return new FieldPoseFrame(false, null, null, null, null);
        }
        try {
            attachCameraTextureIfNeededLocked();
            Frame frame = session.update();
            Camera camera = frame.getCamera();
            long monoNs = System.nanoTime();
            long elapsedNs = SystemClock.elapsedRealtimeNanos();
            long sampleMs = resolveSampleMsLocked(frame.getTimestamp(), monoNs, elapsedNs);
            long nowMs = monoNs / 1_000_000L;

            if (camera.getTrackingState() != TrackingState.TRACKING) {
                return checkTimeoutOrNonTrackingLocked(sampleMs, nowMs);
            }
            if (alignmentRequested) {
                try {
                    detachOriginAnchorLocked();
                    originAnchor = session.createAnchor(camera.getPose());
                    alignmentRequested = false;
                } catch (NotTrackingException retryNextFrame) {
                    return checkTimeoutOrNonTrackingLocked(sampleMs, nowMs);
                }
            }
            if (originAnchor == null || originAnchor.getTrackingState() != TrackingState.TRACKING) {
                return checkTimeoutOrNonTrackingLocked(sampleMs, nowMs);
            }
            waitingTrackingSinceNs = System.nanoTime();
            Pose rel = originAnchor.getPose().inverse().compose(camera.getPose());
            float[] fwd = rel.rotateVector(new float[]{0f, 0f, -1f});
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
            Double heading = role == Role.POLICE ? floor.headingRad() : null;
            return sampler.sample(true, floor.x(), floor.y(), sampleMs, heading, sampleMs, nowMs);
        } catch (CameraNotAvailableException | RuntimeException ex) {
            closeSessionLocked();
            fallbackActive = true;
            return manualFallback.latest();
        }
    }

    private FieldPoseFrame checkTimeoutOrNonTrackingLocked(long sampleMs, long nowMs) {
        if (System.nanoTime() - waitingTrackingSinceNs >= NO_TRACKING_FALLBACK_NS) {
            fallbackActive = true;
            return manualFallback.latest();
        }
        return sampler.sample(false, 0.0, 0.0, sampleMs, null, sampleMs, nowMs);
    }

    private void attachCameraTextureIfNeededLocked() {
        if (cameraTextureAttached || session == null) return;
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        cameraTextureId = tex[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId);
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
        lastFrameTimestampNs = Long.MIN_VALUE;
        lastFrameMonoNs = 0L;
        detachOriginAnchorLocked();
        if (session != null) {
            try {
                session.close();
            } catch (RuntimeException ignored) {}
            session = null;
        }
        cameraTextureAttached = false;
        cameraTextureId = 0;
    }
}
