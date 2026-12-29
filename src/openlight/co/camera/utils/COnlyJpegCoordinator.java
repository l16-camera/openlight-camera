package openlight.co.camera.utils;

import android.content.Intent;
import android.location.Location;
import android.media.MediaScannerConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ResultReceiver;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import openlight.co.camera.CameraApp;
import openlight.co.camera.ImageReaderManager;
import openlight.co.lib.exif.ExifInformation;
import openlight.co.lib.utils.FeatureManager;

/**
 * Records one still until the HAL JPEG decision, the reference class and the
 * renamed LRI are all known, then posts :lrijpeg. The savers only write this
 * state. Nothing here waits. While {@link #RENDERER_PROBE_OK} is false the
 * helper publishes the reference RAW instead of calling writeImage.
 */
public final class COnlyJpegCoordinator {
    public static final boolean RENDERER_PROBE_OK = false;
    public static final int PROFILE_MOBILE = 1;
    /** UI-side budget for a future writeImage, including library load. */
    public static final long RENDER_TIMEOUT_MS = 12_000L;

    static final String EXTRA_TAG = "tag";
    static final String EXTRA_LRI = "lri";
    static final String EXTRA_JPEG = "jpeg";
    static final String EXTRA_PROFILE = "profile";
    static final String EXTRA_EV = "ev";
    static final String EXTRA_FOCAL = "focal";
    static final String EXTRA_HAS_GPS = "hasGps";
    static final String EXTRA_LAT = "lat";
    static final String EXTRA_LON = "lon";
    static final String EXTRA_RECEIVER = "receiver";
    static final String EXTRA_PATH = "path";

    private static final String TAG = "COnlyJpeg";
    private static final String FLAG = "preview.telephoto.native";
    private static final Object LOCK = new Object();
    private static final Object HANDLER_LOCK = new Object();
    private static final Map<Integer, Shot> SHOTS = new HashMap<>();
    private static Handler sHandler;
    private static int sGeneration;

    private COnlyJpegCoordinator() {}

    /** Called from onCaptureStarted, before either saver runs. */
    public static void noteStarted(int tag, File jpeg, File lri, ExifInformation exif) {
        if (jpeg == null || lri == null) return;
        Location location = currentLocation();
        final int generation;
        synchronized (LOCK) {
            Shot shot = new Shot();
            shot.tag = tag;
            shot.generation = generation = ++sGeneration;
            shot.jpeg = jpeg;
            shot.lri = lri;
            if (exif != null) {
                shot.ev = exif.getExifEv();
                shot.focal = exif.getFocalLength();
            }
            if (location != null) {
                shot.hasGps = true;
                shot.latitude = location.getLatitude();
                shot.longitude = location.getLongitude();
            }
            SHOTS.put(tag, shot);
        }
        handler().postDelayed(() -> expire(tag, generation), RENDER_TIMEOUT_MS);
    }

    /** Drops a shot that never collected both halves. Does not publish. */
    static void expire(int tag, int generation) {
        synchronized (LOCK) {
            Shot shot = SHOTS.get(tag);
            if (shot == null || shot.generation != generation) return;
            SHOTS.remove(tag);
            String jpeg = !shot.halKnown ? "missing" : (shot.halAccepted ? "accepted" : "refused");
            String lri = shot.lriReady ? "ready" : "missing";
            Log.w(TAG, "expire tag=" + tag + " jpeg=" + jpeg + " lri=" + lri);
        }
    }

    /** Reference index from the RAW buffer. Does not start the helper. */
    public static void noteReference(int tag, int referenceModuleIndex) {
        synchronized (LOCK) {
            Shot shot = SHOTS.get(tag);
            if (shot == null) return;
            shot.reference = referenceModuleIndex;
            shot.referenceKnown = true;
        }
    }

    /**
     * True when this still is already known to be class C and the helper will
     * publish the reference RAW. The HAL file is then the same refusal as the
     * unfilled green JPEG. A/B, an unknown reference, encryption and a missing
     * flag stay on the HAL file: nothing would replace it.
     */
    public static boolean refuseClassC(File jpeg) {
        synchronized (LOCK) {
            Shot shot = find(jpeg, true);
            if (shot == null || !publishesReference(shot)) return false;
            Log.i(TAG, "hal-jpeg tag=" + shot.tag + " accept=false reason=class-c");
            return true;
        }
    }

    /** HAL JPEG saver, after the pixel check and before save or close. */
    public static void noteHalJpeg(File jpeg, boolean accepted) {
        Job job = null;
        synchronized (LOCK) {
            Shot shot = find(jpeg, true);
            if (shot == null) {
                Log.i(TAG, "hal-jpeg unmatched path=" + path(jpeg));
                return;
            }
            shot.halKnown = true;
            shot.halAccepted = accepted;
            Log.i(TAG, "hal-jpeg tag=" + shot.tag + " accept=" + (accepted ? "true" : "false"));
            job = claim(shot);
        }
        if (job != null) post(job);
    }

    /** RAW saver, after the LRI rename has succeeded. */
    public static void noteLriRenamed(File lri) {
        Job job = null;
        synchronized (LOCK) {
            Shot shot = find(lri, false);
            if (shot == null) return;
            shot.lriReady = true;
            job = claim(shot);
        }
        if (job != null) post(job);
    }

    public static void drop(int tag) {
        synchronized (LOCK) {
            SHOTS.remove(tag);
        }
    }

    static boolean inCameraDir(String path) {
        if (path == null || path.isEmpty()) return false;
        try {
            String canonical = new File(path).getCanonicalPath();
            return canonical.contains("/DCIM/Camera/");
        } catch (IOException e) {
            return false;
        }
    }

    /** Class C with the flag on and encryption off. The HAL JPEG is not kept. */
    private static boolean publishesReference(Shot shot) {
        if (!shot.referenceKnown || !LriModuleDiagnostics.isReferenceClassC(shot.reference)) {
            return false;
        }
        if (!FeatureManager.get().getBoolean(FLAG)) return false;
        CipherManager cipher = CipherManager.get();
        return cipher == null || !cipher.isEncrypting(0x100);
    }

    private static Job claim(Shot shot) {
        if (!shot.halKnown || !shot.lriReady || shot.posted) return null;
        if (!publishesReference(shot)) {
            SHOTS.remove(shot.tag);
            String why;
            if (!shot.referenceKnown) {
                why = shot.halAccepted ? "accepted" : "unref";
            } else if (!LriModuleDiagnostics.isReferenceClassC(shot.reference)) {
                why = shot.halAccepted ? "accepted" : "class";
            } else {
                CipherManager cipher = CipherManager.get();
                boolean encrypted = cipher != null && cipher.isEncrypting(0x100);
                why = encrypted ? "encrypted" : "flag";
            }
            Log.i(TAG, "queue tag=" + shot.tag + " ref=" + shot.reference + " drop=" + why);
            return null;
        }
        if (shot.halAccepted) {
            shot.halAccepted = false;
            Log.i(TAG, "hal-jpeg tag=" + shot.tag + " accept=false reason=class-c");
        }
        shot.posted = true;
        SHOTS.remove(shot.tag);
        Log.i(TAG, "queue tag=" + shot.tag + " ref=" + shot.reference
                + " flag=true lri=" + shot.lri.getPath() + " posted=true");
        return shot.job();
    }

    private static void post(Job job) {
        handler().post(() -> start(job));
    }

    private static void start(Job job) {
        CameraApp app = CameraApp.get();
        if (app == null) {
            Log.w(TAG, "queue tag=" + job.tag + " no-app");
            return;
        }
        Intent intent = new Intent(app, COnlyJpegService.class);
        intent.putExtra(EXTRA_TAG, job.tag);
        intent.putExtra(EXTRA_LRI, job.lri);
        intent.putExtra(EXTRA_JPEG, job.jpeg);
        intent.putExtra(EXTRA_PROFILE, PROFILE_MOBILE);
        intent.putExtra(EXTRA_EV, job.ev);
        intent.putExtra(EXTRA_FOCAL, job.focal);
        intent.putExtra(EXTRA_HAS_GPS, job.hasGps);
        intent.putExtra(EXTRA_LAT, job.latitude);
        intent.putExtra(EXTRA_LON, job.longitude);
        intent.putExtra(EXTRA_RECEIVER, new SavedReceiver(handler()));
        app.startService(intent);
    }

    /** Runs in the UI process. The helper only calls {@link ResultReceiver#send}. */
    public static final class SavedReceiver extends ResultReceiver {
        public SavedReceiver(Handler handler) {
            super(handler);
        }

        @Override
        protected void onReceiveResult(int resultCode, Bundle resultData) {
            if (resultCode != 0 || resultData == null) return;
            String path = resultData.getString(EXTRA_PATH);
            if (!inCameraDir(path)) return;
            CameraApp app = CameraApp.get();
            if (app == null) return;
            MediaScannerConnection.scanFile(app, new String[] { path },
                    new String[] { "image/jpeg" },
                    (scanned, uri) -> ImageReaderManager.get().notifyImageSaved(0x100, scanned, 1));
        }
    }

    private static Handler handler() {
        synchronized (HANDLER_LOCK) {
            if (sHandler == null) {
                HandlerThread thread = new HandlerThread("COnlyJpegCoordinator");
                thread.start();
                sHandler = new Handler(thread.getLooper());
            }
            return sHandler;
        }
    }

    private static Shot find(File file, boolean jpeg) {
        if (file == null) return null;
        String path = file.getPath();
        for (Shot shot : SHOTS.values()) {
            File candidate = jpeg ? shot.jpeg : shot.lri;
            if (candidate != null && path.equals(candidate.getPath())) return shot;
        }
        return null;
    }

    private static Location currentLocation() {
        try {
            LocationManager manager = LocationManager.get();
            if (manager == null) return null;
            return manager.getLocation();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String path(File file) {
        return file == null ? "" : file.getPath();
    }

    private static final class Shot {
        int tag;
        int generation;
        File jpeg;
        File lri;
        String ev;
        int focal;
        boolean hasGps;
        double latitude;
        double longitude;
        int reference = -1;
        boolean referenceKnown;
        boolean halKnown;
        boolean halAccepted;
        boolean lriReady;
        boolean posted;

        Job job() {
            Job job = new Job();
            job.tag = tag;
            job.lri = lri.getPath();
            job.jpeg = jpeg.getPath();
            job.ev = ev;
            job.focal = focal;
            job.hasGps = hasGps;
            job.latitude = latitude;
            job.longitude = longitude;
            return job;
        }
    }

    private static final class Job {
        int tag;
        String lri;
        String jpeg;
        String ev;
        int focal;
        boolean hasGps;
        double latitude;
        double longitude;
    }
}
