package openlight.co.camera.utils;

import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ResultReceiver;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import openlight.co.lib.exif.ExifInformation;
import openlight.co.lib.exif.ExifInterface;

/**
 * Publishes the C-only gallery JPEG from the reference RAW. writeImage stays
 * uncalled: profile 1 on this device was slower than 8 s, so RENDERER_PROBE_OK
 * stays false and this process does not sleep on it.
 */
public final class COnlyJpegService extends Service {
    private static final String TAG = "COnlyJpeg";
    private static final int JPEG_QUALITY = 90;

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
        if (COnlyJpegCoordinator.RENDERER_PROBE_OK) {
            if (profile != COnlyJpegCoordinator.PROFILE_MOBILE) {
                Log.i(TAG, "render code=probe-off profile=" + profile + " tag=" + tag);
                return;
            }
            Log.w(TAG, "render code=probe-off reason=no-caller tag=" + tag);
            return;
        }
        Log.i(TAG, "fallback reason=p95 tag=" + tag);
        ResultReceiver receiver = intent.getParcelableExtra(COnlyJpegCoordinator.EXTRA_RECEIVER);
        try {
            publish(intent, tag, lri, jpeg, receiver);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "publish code=fail tag=" + tag + " reason=" + e.getClass().getSimpleName()
                    + " " + e.getMessage());
        }
    }

    private static void publish(Intent intent, int tag, String lri, String jpeg,
                                ResultReceiver receiver) throws IOException {
        File lriFile = new File(lri);
        long lriLength = lriFile.length();
        LriModuleDiagnostics.ReferencePlane plane = readPlane(lriFile);
        if (lriFile.length() != lriLength) {
            throw new IOException("lri changed");
        }
        int count = plane.width * plane.height;
        short[] samples = Tenbit.unpack(plane.packed, count);
        Log.i(TAG, "develop tag=" + tag + " " + plane.calibration.reason
                + " gain=" + plane.calibration.imageGain);
        ReferenceRaw.Picture picture = ReferenceRaw.thumbnail(
                plane.id, plane.width, plane.height, samples,
                plane.bayerKnown, plane.bayerX, plane.bayerY,
                ReferenceRaw.REFERENCE_COLOR_OK, plane.calibration);
        File dest = new File(jpeg);
        File tmp = new File(jpeg + ".new");
        boolean replaced = dest.exists();
        try {
            writeJpeg(picture, tmp);
            writeExif(intent, tmp, picture.source);
            if (replaced && !dest.delete()) {
                tmp.delete();
                Log.w(TAG, "publish code=fail tag=" + tag + " reason=exists");
                return;
            }
            if (!tmp.renameTo(dest)) {
                tmp.delete();
                Log.w(TAG, "publish code=fail tag=" + tag + " reason=rename");
                return;
            }
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
        Log.i(TAG, "publish source=" + picture.source + " path=" + dest.getPath()
                + (replaced ? " replace=true" : ""));
        if (receiver == null) return;
        Bundle data = new Bundle();
        data.putString(COnlyJpegCoordinator.EXTRA_PATH, dest.getPath());
        receiver.send(0, data);
    }

    private static LriModuleDiagnostics.ReferencePlane readPlane(File lri) throws IOException {
        try (FileInputStream in = new FileInputStream(lri)) {
            FileChannel channel = in.getChannel();
            long size = channel.size();
            if (size <= 0 || size > Integer.MAX_VALUE) {
                throw new IOException("lri size " + size);
            }
            MappedByteBuffer mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0, size);
            return LriModuleDiagnostics.referencePlane(mapped);
        }
    }

    private static void writeJpeg(ReferenceRaw.Picture picture, File tmp) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(
                picture.width, picture.height, Bitmap.Config.ARGB_8888);
        try {
            bitmap.setPixels(picture.argb, 0, picture.width, 0, 0, picture.width, picture.height);
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw new IOException("jpeg compress failed");
                }
            }
        } finally {
            bitmap.recycle();
        }
    }

    private static void writeExif(Intent intent, File tmp, String source) throws IOException {
        ExifInterface exif = new ExifInterface(tmp.getAbsolutePath());
        String ev = intent.getStringExtra(COnlyJpegCoordinator.EXTRA_EV);
        if (ev != null) {
            exif.setAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ev);
        }
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                Integer.toString(intent.getIntExtra(COnlyJpegCoordinator.EXTRA_FOCAL, 0)));
        if (intent.getBooleanExtra(COnlyJpegCoordinator.EXTRA_HAS_GPS, false)) {
            double lat = intent.getDoubleExtra(COnlyJpegCoordinator.EXTRA_LAT, 0);
            double lon = intent.getDoubleExtra(COnlyJpegCoordinator.EXTRA_LON, 0);
            exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, ExifInformation.toExifSexagesimal(lat));
            exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, lat < 0 ? "S" : "N");
            exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, ExifInformation.toExifSexagesimal(lon));
            exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, lon < 0 ? "W" : "E");
        }
        exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, source);
        exif.saveAttributes();
    }
}
