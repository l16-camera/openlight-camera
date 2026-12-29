package openlight.co.camera.utils;

import java.io.IOException;

/**
 * Packed 10-bit layout from lri-rs {@code tenbit}: groups of five bytes taken
 * from the end of {@code ceil(count * 10 / 8)}, four pixels per group, the
 * low pixel in the low bits, written with shifts 30/20/10/0.
 */
public final class Tenbit {
    private static final int MASK = 1023;

    private Tenbit() {}

    /** Values are 0..1023. Bytes past the required length are ignored. */
    public static short[] unpack(byte[] packed, int count) throws IOException {
        if (packed == null || count < 0) {
            throw new IOException("bad tenbit args");
        }
        long required = ((long) count * 10L + 7L) / 8L;
        if (required > packed.length) {
            throw new IOException("packed " + packed.length + " shorter than " + required);
        }
        short[] out = new short[count];
        int requiredLen = (int) required;
        int full = requiredLen / 5;
        for (int idx = 0; idx < full; idx++) {
            writePixels(out, idx * 4, packed, requiredLen - (idx + 1) * 5);
        }
        int remain = requiredLen % 5;
        int countRemain = count % 4;
        if (remain != 0 && countRemain != 0) {
            long bits = 0;
            for (int i = 0; i < remain; i++) {
                bits |= (packed[i] & 0xffL) << (8 * i);
            }
            int dest = count - countRemain;
            for (int i = 0; i < countRemain; i++) {
                out[dest + i] = (short) ((bits >> (10 * i)) & MASK);
            }
        }
        return out;
    }

    private static void writePixels(short[] out, int offset, byte[] packed, int start) {
        long bits = (packed[start] & 0xffL)
                | ((packed[start + 1] & 0xffL) << 8)
                | ((packed[start + 2] & 0xffL) << 16)
                | ((packed[start + 3] & 0xffL) << 24)
                | ((packed[start + 4] & 0xffL) << 32);
        out[offset] = (short) ((bits >> 30) & MASK);
        out[offset + 1] = (short) ((bits >> 20) & MASK);
        out[offset + 2] = (short) ((bits >> 10) & MASK);
        out[offset + 3] = (short) (bits & MASK);
    }
}
