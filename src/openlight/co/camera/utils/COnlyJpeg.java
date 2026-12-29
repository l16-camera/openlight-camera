package openlight.co.camera.utils;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.media.Image;
import android.util.Log;
import java.nio.ByteBuffer;

/**
 * Refuses the gallery JPEG that HAL encoded from a YUV buffer DirectRenderer
 * never filled. The device BitmapRegionDecoder of L16_00484.jpg returned
 * 0xff008700 on 2026-12-29, which is RGB (0, 135, 0) under the alpha mask.
 * A decoder failure publishes the file: a broken decoder must not drop a
 * normal still.
 */
public final class COnlyJpeg {
    private static final String TAG = "COnlyJpeg";
    private static final int JPEG = 0x100;
    private static final int RGB_MASK = 0x00FFFFFF;
    private static final int UNFILLED_RGB = 0x008700;
    private static final int WINDOW = 8;

    private COnlyJpeg() {}

    /** True when the JPEG should be saved. Does not move the plane position. */
    public static boolean accept(Image image) {
        if (image == null) return true;
        try {
            if (image.getFormat() != JPEG) return true;
            ByteBuffer plane = image.getPlanes()[0].getBuffer().duplicate();
            if (plane.remaining() == 0 && plane.capacity() > 0) {
                plane.clear();
            }
            byte[] jpeg = new byte[plane.remaining()];
            plane.get(jpeg);
            return !isUnfilled(jpeg);
        } catch (RuntimeException e) {
            Log.w(TAG, "decoder-null", e);
            return true;
        }
    }

    private static boolean isUnfilled(byte[] jpeg) {
        BitmapRegionDecoder decoder = null;
        try {
            decoder = BitmapRegionDecoder.newInstance(jpeg, 0, jpeg.length, false);
            if (decoder == null) {
                Log.w(TAG, "decoder-null");
                return false;
            }
            int width = decoder.getWidth();
            int height = decoder.getHeight();
            if (width <= 0 || height <= 0) return false;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            if (!samplesMatch(decoder, options, width, height)) return false;
            Bitmap frame = decoder.decodeRegion(new Rect(0, 0, width, height), options);
            if (frame == null) {
                Log.w(TAG, "decoder-null");
                return false;
            }
            try {
                int[] row = new int[width];
                for (int y = 0; y < height; y++) {
                    frame.getPixels(row, 0, width, 0, y, width, 1);
                    for (int pixel : row) {
                        if ((pixel & RGB_MASK) != UNFILLED_RGB) return false;
                    }
                }
            } finally {
                frame.recycle();
            }
            Log.w(TAG, "Jpeg refused: unfilled YUV BT.601 zero " + width + "x" + height
                    + " head=" + hexHead(jpeg));
            return true;
        } catch (Exception e) {
            Log.w(TAG, "decoder-null", e);
            return false;
        } finally {
            if (decoder != null) decoder.recycle();
        }
    }

    private static boolean samplesMatch(BitmapRegionDecoder decoder, BitmapFactory.Options options,
                                        int width, int height) {
        int windowX = Math.min(WINDOW, width);
        int windowY = Math.min(WINDOW, height);
        int[][] origins = new int[][] {
                {0, 0},
                {Math.max(0, width - windowX), 0},
                {0, Math.max(0, height - windowY)},
                {Math.max(0, width - windowX), Math.max(0, height - windowY)},
                {Math.max(0, width / 2 - windowX / 2), Math.max(0, height / 2 - windowY / 2)}
        };
        int[] pixels = new int[windowX * windowY];
        for (int[] origin : origins) {
            Bitmap sample = decoder.decodeRegion(
                    new Rect(origin[0], origin[1], origin[0] + windowX, origin[1] + windowY),
                    options);
            if (sample == null) return false;
            try {
                sample.getPixels(pixels, 0, windowX, 0, 0, windowX, windowY);
            } finally {
                sample.recycle();
            }
            for (int pixel : pixels) {
                if ((pixel & RGB_MASK) != UNFILLED_RGB) return false;
            }
        }
        return true;
    }

    private static String hexHead(byte[] jpeg) {
        int n = Math.min(16, jpeg.length);
        StringBuilder out = new StringBuilder(n * 2);
        for (int i = 0; i < n; i++) {
            int b = jpeg[i] & 0xff;
            if (b < 0x10) out.append('0');
            out.append(Integer.toHexString(b));
        }
        return out.toString();
    }
}
