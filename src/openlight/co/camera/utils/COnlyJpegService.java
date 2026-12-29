package openlight.co.camera.utils;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

/**
 * Same-UID helper for a future C-only JPEG. PR 3 only receives the request.
 * writeImage stays uncalled until RENDERER_PROBE_OK is set from a measured p95.
 */
public final class COnlyJpegService extends Service {
    private static final String TAG = "COnlyJpeg";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            handle(intent);
        } finally {
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private static void handle(Intent intent) {
        if (intent == null) {
            Log.i(TAG, "render code=probe-off reason=null-intent");
            return;
        }
        int tag = intent.getIntExtra(COnlyJpegCoordinator.EXTRA_TAG, -1);
        int profile = intent.getIntExtra(COnlyJpegCoordinator.EXTRA_PROFILE, 0);
        String lri = intent.getStringExtra(COnlyJpegCoordinator.EXTRA_LRI);
        String jpeg = intent.getStringExtra(COnlyJpegCoordinator.EXTRA_JPEG);
        if (!COnlyJpegCoordinator.inCameraDir(lri) || !COnlyJpegCoordinator.inCameraDir(jpeg)
                || lri.equals(jpeg)) {
            Log.w(TAG, "render code=probe-off reason=path tag=" + tag);
            return;
        }
        if (!COnlyJpegCoordinator.RENDERER_PROBE_OK || profile != COnlyJpegCoordinator.PROFILE_MOBILE) {
            Log.i(TAG, "render code=probe-off profile=" + profile + " tag=" + tag
                    + " ev=" + intent.getStringExtra(COnlyJpegCoordinator.EXTRA_EV)
                    + " focal=" + intent.getIntExtra(COnlyJpegCoordinator.EXTRA_FOCAL, 0)
                    + " gps=" + (intent.getBooleanExtra(COnlyJpegCoordinator.EXTRA_HAS_GPS, false)
                    ? "yes" : "no")
                    + " lri=" + lri + " jpeg=" + jpeg);
            return;
        }
        Log.w(TAG, "render code=probe-off reason=no-caller tag=" + tag);
    }
}
