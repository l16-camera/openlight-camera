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

    private static int take(short[] s, int w, int h, int x, int y) {
        if (x < 0 || y < 0 || x >= w || y >= h) return -1;
        return s[y * w + x] & 0xffff;
    }
}
