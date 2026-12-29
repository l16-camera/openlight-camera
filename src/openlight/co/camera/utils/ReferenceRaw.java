package openlight.co.camera.utils;

/**
 * One reference plane to a gallery JPEG. The sample array is rotated 180
 * degrees exactly once ({@code reverse}, the same order as {@code export_dng}
 * before it reads the CFA). Field 13 is a shift of BGGR. On an even width and
 * height that rotation swaps the shift to {@code (1-x, 1-y)}; demosaic uses
 * the swapped shift. Ids 1 and 15 stay gray. A missing or unknown phase stays
 * gray. Color stays off until a C5 frame is seen standing like the C5 preview.
 */
public final class ReferenceRaw {
    /**
     * L16_00484 reference C5, field 13 (1,1). Host u16 matched rust tenbit
     * before rotation (sum 857782650). After one rotate_180 the frame stands
     * with the existing gray C5 preview (luma correlation 0.85, rotated 0.17)
     * and the warm lamp stays warm beside the profile-1 JPEG.
     */
    public static final boolean REFERENCE_COLOR_OK = true;
    public static final String SOURCE_COLOR = "reference-raw";
    public static final String SOURCE_GRAY = "reference-raw-gray";
    /** Gallery file is one sample per this many sensor pixels on each axis. */
    public static final int THUMB_STEP = 4;
    private static final float[] XYZ_TO_RGB = {
            3.1338561f, -1.6168667f, -0.4906146f,
            -0.9787684f, 1.9161415f, 0.0334540f,
            0.0719453f, -0.2289914f, 1.4052427f
    };

    private ReferenceRaw() {}

    public static final class Picture {
        public final int width;
        public final int height;
        public final int[] argb;
        public final String source;

        Picture(int width, int height, int[] argb, String source) {
            this.width = width;
            this.height = height;
            this.argb = argb;
            this.source = source;
        }
    }

    /**
     * @param samples unpacked 10-bit pixels in tenbit order, before rotation.
     *                This method reverses that array.
     * @param allowColor product gate. The host check passes true only to look.
     */
    public static Picture picture(int id, int width, int height, short[] samples,
                                  boolean bayerKnown, int bayerX, int bayerY,
                                  boolean allowColor) {
        if (samples == null || width <= 0 || height <= 0
                || samples.length != width * height) {
            throw new IllegalArgumentException("bad reference plane");
        }
        reverse(samples);
        boolean color = allowColor && id != 1 && id != 15 && bayerKnown
                && (width & 1) == 0 && (height & 1) == 0
                && (bayerX == 0 || bayerX == 1) && (bayerY == 0 || bayerY == 1);
        int[] argb = new int[samples.length];
        if (color) {
            demosaic(samples, width, height, 1 - bayerX, 1 - bayerY, argb);
            return new Picture(width, height, argb, SOURCE_COLOR);
        }
        gray(samples, argb);
        return new Picture(width, height, argb, SOURCE_GRAY);
    }

    /**
     * Downsampled gallery picture. Samples stay in tenbit order. The output
     * is rotated 180 degrees by reading {@code (width-1-x, height-1-y)}, the
     * same orientation as one {@code reverse} before demosaic. Color uses the
     * unrotated field-13 phase, this frame's black/white, its AWB gains and
     * the module forward matrix (D65, else F7) the way {@code light}
     * {@code decode_rgb} does, then the sRGB encoding from {@code gamma_table}.
     * {@code image_gain} is not applied.
     */
    public static Picture thumbnail(int id, int width, int height, short[] samples,
                                    boolean bayerKnown, int bayerX, int bayerY,
                                    boolean allowColor,
                                    LriModuleDiagnostics.Calibration calibration) {
        if (samples == null || width <= 0 || height <= 0
                || samples.length != width * height) {
            throw new IllegalArgumentException("bad reference plane");
        }
        int outWidth = width / THUMB_STEP;
        int outHeight = height / THUMB_STEP;
        if (outWidth < 2 || outHeight < 2) {
            throw new IllegalArgumentException("plane too small");
        }
        boolean color = allowColor && calibration != null && calibration.complete()
                && id != 1 && id != 15 && bayerKnown
                && (width & 1) == 0 && (height & 1) == 0
                && (bayerX == 0 || bayerX == 1) && (bayerY == 0 || bayerY == 1);
        int[] argb = new int[outWidth * outHeight];
        if (color) {
            develop(samples, width, height, outWidth, outHeight, bayerX, bayerY,
                    calibration, argb);
            return new Picture(outWidth, outHeight, argb, SOURCE_COLOR);
        }
        grayThumb(samples, width, height, outWidth, outHeight, calibration, argb);
        return new Picture(outWidth, outHeight, argb, SOURCE_GRAY);
    }

    static void reverse(short[] data) {
        for (int i = 0, j = data.length - 1; i < j; i++, j--) {
            short tmp = data[i];
            data[i] = data[j];
            data[j] = tmp;
        }
    }

    private static void gray(short[] samples, int[] argb) {
        for (int i = 0; i < samples.length; i++) {
            int v = (samples[i] & 0xffff) >> 2;
            argb[i] = 0xff000000 | (v << 16) | (v << 8) | v;
        }
    }

    /** {@code shiftX/Y} is the BGGR phase of the already-rotated plane. */
    private static void demosaic(short[] samples, int width, int height,
                                 int shiftX, int shiftY, int[] argb) {
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                int bx = (x + shiftX) & 1;
                int by = (y + shiftY) & 1;
                int p = samples[row + x] & 0xffff;
                int r;
                int g;
                int b;
                if (bx == 1 && by == 1) {
                    r = p;
                    g = cross(samples, width, height, x, y, p);
                    b = diag(samples, width, height, x, y, p);
                } else if (bx == 0 && by == 0) {
                    b = p;
                    g = cross(samples, width, height, x, y, p);
                    r = diag(samples, width, height, x, y, p);
                } else if (by == 1) {
                    g = p;
                    r = horizontal(samples, width, height, x, y, p);
                    b = vertical(samples, width, height, x, y, p);
                } else {
                    g = p;
                    b = horizontal(samples, width, height, x, y, p);
                    r = vertical(samples, width, height, x, y, p);
                }
                argb[row + x] = 0xff000000 | ((r >> 2) << 16) | ((g >> 2) << 8) | (b >> 2);
            }
        }
    }

    private static int cross(short[] s, int w, int h, int x, int y, int fallback) {
        return mean4(s, w, h, x, y, fallback, -1, 0, 1, 0, 0, -1, 0, 1);
    }

    private static int diag(short[] s, int w, int h, int x, int y, int fallback) {
        return mean4(s, w, h, x, y, fallback, -1, -1, 1, -1, -1, 1, 1, 1);
    }

    private static int horizontal(short[] s, int w, int h, int x, int y, int fallback) {
        return mean2(s, w, h, x, y, fallback, -1, 0, 1, 0);
    }

    private static int vertical(short[] s, int w, int h, int x, int y, int fallback) {
        return mean2(s, w, h, x, y, fallback, 0, -1, 0, 1);
    }

    private static int mean2(short[] s, int w, int h, int x, int y, int fallback,
                             int dx0, int dy0, int dx1, int dy1) {
        int n = 0;
        int sum = 0;
        int a = take(s, w, h, x + dx0, y + dy0);
        int b = take(s, w, h, x + dx1, y + dy1);
        if (a >= 0) {
            sum += a;
            n++;
        }
        if (b >= 0) {
            sum += b;
            n++;
        }
        return n == 0 ? fallback : sum / n;
    }

    private static int mean4(short[] s, int w, int h, int x, int y, int fallback,
                             int dx0, int dy0, int dx1, int dy1,
                             int dx2, int dy2, int dx3, int dy3) {
        int n = 0;
        int sum = 0;
        int a = take(s, w, h, x + dx0, y + dy0);
        int b = take(s, w, h, x + dx1, y + dy1);
        int c = take(s, w, h, x + dx2, y + dy2);
        int d = take(s, w, h, x + dx3, y + dy3);
        if (a >= 0) {
            sum += a;
            n++;
        }
        if (b >= 0) {
            sum += b;
            n++;
        }
        if (c >= 0) {
            sum += c;
            n++;
        }
        if (d >= 0) {
            sum += d;
            n++;
        }
        return n == 0 ? fallback : sum / n;
    }

    private static void develop(short[] samples, int width, int height,
                                int outWidth, int outHeight, int bayerX, int bayerY,
                                LriModuleDiagnostics.Calibration calibration, int[] argb) {
        int black = Math.round(calibration.black);
        int white = Math.round(calibration.white);
        float scale = 65535f / Math.max(white - black, 1);
        float[] transform = cameraToSrgb(calibration);
        int[] phase = cfa(bayerX, bayerY);
        int[] sums = new int[3];
        int[] counts = new int[3];
        for (int oy = 0; oy < outHeight; oy++) {
            int row = oy * outWidth;
            int y = height - 1 - oy * THUMB_STEP;
            for (int ox = 0; ox < outWidth; ox++) {
                int x = width - 1 - ox * THUMB_STEP;
                sums[0] = sums[1] = sums[2] = 0;
                counts[0] = counts[1] = counts[2] = 0;
                int y0 = Math.max(0, y - 1);
                int y1 = Math.min(height - 1, y + 1);
                int x0 = Math.max(0, x - 1);
                int x1 = Math.min(width - 1, x + 1);
                for (int ny = y0; ny <= y1; ny++) {
                    int src = ny * width;
                    for (int nx = x0; nx <= x1; nx++) {
                        int channel = phase[((ny & 1) << 1) + (nx & 1)];
                        sums[channel] += samples[src + nx] & 0xffff;
                        counts[channel]++;
                    }
                }
                int here = phase[((y & 1) << 1) + (x & 1)];
                sums[here] = samples[y * width + x] & 0xffff;
                counts[here] = 1;
                float r = channel(sums, counts, 0, black, scale);
                float g = channel(sums, counts, 1, black, scale);
                float b = channel(sums, counts, 2, black, scale);
                int red = srgbU8(transform[0] * r + transform[1] * g + transform[2] * b);
                int green = srgbU8(transform[3] * r + transform[4] * g + transform[5] * b);
                int blue = srgbU8(transform[6] * r + transform[7] * g + transform[8] * b);
                argb[row + ox] = 0xff000000 | (red << 16) | (green << 8) | blue;
            }
        }
    }

    private static void grayThumb(short[] samples, int width, int height,
                                  int outWidth, int outHeight,
                                  LriModuleDiagnostics.Calibration calibration, int[] argb) {
        boolean levels = calibration != null && calibration.hasLevels
                && calibration.white > calibration.black;
        int black = levels ? Math.round(calibration.black) : 0;
        int white = levels ? Math.round(calibration.white) : 1;
        float scale = 65535f / Math.max(white - black, 1);
        for (int oy = 0; oy < outHeight; oy++) {
            int y = height - 1 - oy * THUMB_STEP;
            int src = y * width;
            int row = oy * outWidth;
            for (int ox = 0; ox < outWidth; ox++) {
                int x = width - 1 - ox * THUMB_STEP;
                int v = samples[src + x] & 0xffff;
                int enc = levels
                        ? srgbU8(Math.max(0f, v - black) * scale)
                        : Math.min(255, v >> 2);
                argb[row + ox] = 0xff000000 | (enc << 16) | (enc << 8) | enc;
            }
        }
    }

    /** 0 red, 1 green, 2 blue, indexed by {@code (y & 1) * 2 + (x & 1)}. */
    private static int[] cfa(int bayerX, int bayerY) {
        if (bayerX == 0 && bayerY == 0) return new int[] {2, 1, 1, 0};
        if (bayerX == 1 && bayerY == 0) return new int[] {1, 2, 0, 1};
        if (bayerX == 0 && bayerY == 1) return new int[] {1, 0, 2, 1};
        return new int[] {0, 1, 1, 2};
    }

    private static float channel(int[] sums, int[] counts, int index, int black, float scale) {
        return Math.max(0f, sums[index] / (float) counts[index] - black) * scale;
    }

    /**
     * {@code diag(1 / (M * 1)) * M * diag(gains)} with
     * {@code M = XYZ_TO_RGB * forward}. Same order as {@code decode_rgb}.
     */
    private static float[] cameraToSrgb(LriModuleDiagnostics.Calibration calibration) {
        float green = (calibration.awbGr + calibration.awbGb) * 0.5f;
        float[] gains = {
                positive(calibration.awbR), positive(green), positive(calibration.awbB)
        };
        float[] mapped = mul(XYZ_TO_RGB, calibration.forward);
        float[] neutral = apply(mapped, new float[] {1f, 1f, 1f});
        float[] recip = new float[3];
        for (int i = 0; i < 3; i++) {
            recip[i] = neutral[i] > 0.05f && !Float.isInfinite(neutral[i])
                    ? 1f / neutral[i] : 1f;
        }
        return mul(mul(diag(recip), mapped), diag(gains));
    }

    private static float positive(float value) {
        return value > 0f && !Float.isInfinite(value) ? value : 1f;
    }

    private static float[] diag(float[] value) {
        return new float[] {value[0], 0f, 0f, 0f, value[1], 0f, 0f, 0f, value[2]};
    }

    private static float[] mul(float[] left, float[] right) {
        float[] out = new float[9];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                out[row * 3 + col] = left[row * 3] * right[col]
                        + left[row * 3 + 1] * right[3 + col]
                        + left[row * 3 + 2] * right[6 + col];
            }
        }
        return out;
    }

    private static float[] apply(float[] matrix, float[] value) {
        return new float[] {
                matrix[0] * value[0] + matrix[1] * value[1] + matrix[2] * value[2],
                matrix[3] * value[0] + matrix[4] * value[1] + matrix[5] * value[2],
                matrix[6] * value[0] + matrix[7] * value[1] + matrix[8] * value[2]
        };
    }

    /** sRGB through the 16-bit table used by {@code gamma_table}, then the high byte. */
    private static int srgbU8(float code) {
        float clamped = code < 0f ? 0f : (code > 65535f ? 65535f : code);
        int bits = Math.round(clamped);
        float linear = bits / 65535f;
        float encoded = linear <= 0.0031308f
                ? 12.92f * linear
                : 1.055f * (float) Math.pow(linear, 1.0 / 2.4) - 0.055f;
        int wide = Math.round(encoded * 65535f);
        if (wide < 0) return 0;
        if (wide > 65535) return 255;
        return wide >>> 8;
    }

    private static int take(short[] s, int w, int h, int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h) return -1;
        return s[y * w + x] & 0xffff;
    }
}
