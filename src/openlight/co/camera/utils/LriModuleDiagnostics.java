package openlight.co.camera.utils;

import com.squareup.wire.ProtoReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import okio.Buffer;

/** Reads frame descriptors from an LRI without copying the sensor payloads. */
public final class LriModuleDiagnostics {
    private static final int HEADER_BYTES = 32;
    private static final int MAX_METADATA_BYTES = 1024 * 1024;
    private static final int FORMAT_PACKED_10_BIT = 7;

    private LriModuleDiagnostics() {}

    public static String describe(ByteBuffer image) throws IOException {
        ByteBuffer data = image.slice().order(ByteOrder.LITTLE_ENDIAN);
        StringBuilder result = new StringBuilder();
        for (int block = 0; block < data.limit();) {
            if (data.limit() - block < HEADER_BYTES || data.getInt(block) != 0x524c454c) {
                throw new IOException("Missing LRI block header at " + block);
            }
            long bytes = data.getLong(block + 4);
            long offset = data.getLong(block + 12);
            int length = data.getInt(block + 20);
            if (bytes < HEADER_BYTES || bytes > data.limit() - block
                    || offset < HEADER_BYTES || offset > bytes || length < 0
                    || length > MAX_METADATA_BYTES || length > bytes - offset) {
                throw new IOException("Invalid LRI block bounds at " + block);
            }
            if (data.get(block + 24) == 0) {
                byte[] metadata = new byte[length];
                ByteBuffer header = data.duplicate();
                header.position(block + (int) offset);
                header.get(metadata);
                readHeader(new ProtoReader(new Buffer().write(metadata)), data, block, offset, result);
            }
            block += (int) bytes;
        }
        return result.toString();
    }

    /** Reference index from LightHeader field 5, or -1 when the header has none. */
    public static int referenceModuleIndex(ByteBuffer image) throws IOException {
        ByteBuffer data = image.slice().order(ByteOrder.LITTLE_ENDIAN);
        for (int block = 0; block < data.limit();) {
            if (data.limit() - block < HEADER_BYTES || data.getInt(block) != 0x524c454c) {
                throw new IOException("Missing LRI block header at " + block);
            }
            long bytes = data.getLong(block + 4);
            long offset = data.getLong(block + 12);
            int length = data.getInt(block + 20);
            if (bytes < HEADER_BYTES || bytes > data.limit() - block
                    || offset < HEADER_BYTES || offset > bytes || length < 0
                    || length > MAX_METADATA_BYTES || length > bytes - offset) {
                throw new IOException("Invalid LRI block bounds at " + block);
            }
            if (data.get(block + 24) == 0) {
                byte[] metadata = new byte[length];
                ByteBuffer header = data.duplicate();
                header.position(block + (int) offset);
                header.get(metadata);
                int index = referenceInHeader(metadata);
                if (index >= 0) return index;
            }
            block += (int) bytes;
        }
        return -1;
    }

    /** True for reference class 2, module ids 10 through 15. */
    public static boolean isReferenceClassC(int referenceModuleIndex) {
        return referenceModuleIndex >= 10 && referenceModuleIndex <= 15;
    }

    /**
     * Packed plane of the reference module (LightHeader field 5). Field 13 is
     * the Bayer shift when the message is present. Fields 11 and 12 are skipped.
     */
    public static ReferencePlane referencePlane(ByteBuffer image) throws IOException {
        ByteBuffer data = image.slice().order(ByteOrder.LITTLE_ENDIAN);
        for (int block = 0; block < data.limit();) {
            if (data.limit() - block < HEADER_BYTES || data.getInt(block) != 0x524c454c) {
                throw new IOException("Missing LRI block header at " + block);
            }
            long bytes = data.getLong(block + 4);
            long offset = data.getLong(block + 12);
            int length = data.getInt(block + 20);
            if (bytes < HEADER_BYTES || bytes > data.limit() - block
                    || offset < HEADER_BYTES || offset > bytes || length < 0
                    || length > MAX_METADATA_BYTES || length > bytes - offset) {
                throw new IOException("Invalid LRI block bounds at " + block);
            }
            if (data.get(block + 24) == 0) {
                byte[] metadata = new byte[length];
                ByteBuffer header = data.duplicate();
                header.position(block + (int) offset);
                header.get(metadata);
                ReferencePlane plane = planeInHeader(metadata, data, block, offset);
                if (plane != null) return plane;
            }
            block += (int) bytes;
        }
        throw new IOException("LRI has no reference plane");
    }

    public static final class ReferencePlane {
        public final int id;
        public final int width;
        public final int height;
        public final int stride;
        public final byte[] packed;
        /** False when field 13 is absent. */
        public final boolean bayerKnown;
        public final int bayerX;
        public final int bayerY;

        ReferencePlane(int id, int width, int height, int stride, byte[] packed,
                       boolean bayerKnown, int bayerX, int bayerY) {
            this.id = id;
            this.width = width;
            this.height = height;
            this.stride = stride;
            this.packed = packed;
            this.bayerKnown = bayerKnown;
            this.bayerX = bayerX;
            this.bayerY = bayerY;
        }
    }

    private static ReferencePlane planeInHeader(byte[] metadata, ByteBuffer data, int block,
                                               long payloadEnd) throws IOException {
        ProtoReader reader = new ProtoReader(new Buffer().write(metadata));
        long token = reader.beginMessage();
        int reference = -1;
        boolean sawReference = false;
        List<ModuleBits> modules = new ArrayList<>();
        for (int field; (field = reader.nextTag()) != -1;) {
            if (field == 5) {
                reference = reader.readVarint32();
                sawReference = true;
            } else if (field == 12) {
                modules.add(readModuleBits(reader));
            } else {
                reader.skip();
            }
        }
        reader.endMessage(token);
        if (!sawReference) return null;
        ModuleBits match = null;
        for (int i = 0; i < modules.size(); i++) {
            ModuleBits module = modules.get(i);
            if (module.id == reference) match = module;
        }
        if (match == null || match.surface == null) {
            throw new IOException("Reference module " + reference + " has no surface");
        }
        Surface surface = match.surface;
        if (surface.format != FORMAT_PACKED_10_BIT) {
            throw new IOException("Reference module " + reference + " is not packed 10-bit");
        }
        long planeBytes = (long) surface.stride * surface.height;
        if (surface.offset < HEADER_BYTES || surface.offset > payloadEnd || surface.width <= 0
                || surface.height <= 0 || surface.stride <= 0
                || planeBytes > payloadEnd - surface.offset || planeBytes > Integer.MAX_VALUE) {
            throw new IOException("Invalid RAW10 payload for reference " + reference);
        }
        int start = block + (int) surface.offset;
        byte[] packed = new byte[(int) planeBytes];
        ByteBuffer payload = data.duplicate();
        payload.position(start);
        payload.get(packed);
        return new ReferencePlane(match.id, surface.width, surface.height, surface.stride, packed,
                match.bayerKnown, match.bayerX, match.bayerY);
    }

    private static ModuleBits readModuleBits(ProtoReader reader) throws IOException {
        ModuleBits module = new ModuleBits();
        long token = reader.beginMessage();
        for (int field; (field = reader.nextTag()) != -1;) {
            if (field == 2) module.id = reader.readVarint32();
            else if (field == 9) module.surface = readSurface(reader);
            else if (field == 13) readBayer(reader, module);
            else reader.skip();
        }
        reader.endMessage(token);
        return module;
    }

    /** Point2I field 13. Does not look at fields 11 or 12. */
    private static void readBayer(ProtoReader reader, ModuleBits module) throws IOException {
        boolean sawX = false;
        boolean sawY = false;
        int x = 0;
        int y = 0;
        long token = reader.beginMessage();
        for (int axis; (axis = reader.nextTag()) != -1;) {
            if (axis == 1) {
                x = reader.readVarint32();
                sawX = true;
            } else if (axis == 2) {
                y = reader.readVarint32();
                sawY = true;
            } else {
                reader.skip();
            }
        }
        reader.endMessage(token);
        module.bayerKnown = sawX && sawY;
        module.bayerX = x;
        module.bayerY = y;
    }

    private static int referenceInHeader(byte[] metadata) throws IOException {
        ProtoReader reader = new ProtoReader(new Buffer().write(metadata));
        long token = reader.beginMessage();
        int index = -1;
        for (int field; (field = reader.nextTag()) != -1;) {
            if (field == 5) index = reader.readVarint32();
            else reader.skip();
        }
        reader.endMessage(token);
        return index;
    }

    private static void readHeader(ProtoReader reader, ByteBuffer data, int block, long payloadEnd,
                                   StringBuilder result) throws IOException {
        long token = reader.beginMessage();
        for (int field; (field = reader.nextTag()) != -1;) {
            switch (field) {
                case 4:
                    result.append(" focalMm=").append(reader.readVarint32());
                    break;
                case 5:
                    result.append(" ref=").append(moduleName(reader.readVarint32()));
                    break;
                case 12:
                    readModule(reader, data, block, payloadEnd, result);
                    break;
                default:
                    reader.skip();
            }
        }
        reader.endMessage(token);
    }

    private static void readModule(ProtoReader reader, ByteBuffer data, int block, long payloadEnd,
                                   StringBuilder result) throws IOException {
        int id = -1;
        Surface surface = null;
        long token = reader.beginMessage();
        for (int field; (field = reader.nextTag()) != -1;) {
            if (field == 2) id = reader.readVarint32();
            else if (field == 9) surface = readSurface(reader);
            else reader.skip();
        }
        reader.endMessage(token);
        if (id < 0 || surface == null) return;
        result.append(' ').append(moduleName(id)).append('=')
                .append(surface.width).append('x').append(surface.height)
                .append('@').append(block + surface.offset).append("/fmt").append(surface.format);
        if (surface.format != FORMAT_PACKED_10_BIT) return;
        long bytes = (long) surface.stride * surface.height;
        if (surface.offset < HEADER_BYTES || surface.offset > payloadEnd || surface.width <= 0
                || surface.height <= 0 || surface.stride <= 0 || bytes > payloadEnd - surface.offset) {
            throw new IOException("Invalid RAW10 payload for " + moduleName(id));
        }
        int start = block + (int) surface.offset;
        ByteBuffer payload = data.duplicate();
        payload.position(start);
        payload.limit(start + (int) bytes);
        int fingerprint = 1;
        int step = Math.max(1, payload.remaining() / 256);
        for (int index = start; index < payload.limit(); index += step) {
            fingerprint = 31 * fingerprint + (payload.get(index) & 0xff);
        }
        result.append('/').append(bytes).append("B#").append(Integer.toHexString(fingerprint));
    }

    private static Surface readSurface(ProtoReader reader) throws IOException {
        Surface surface = new Surface();
        long token = reader.beginMessage();
        for (int field; (field = reader.nextTag()) != -1;) {
            switch (field) {
                case 2:
                    long sizeToken = reader.beginMessage();
                    for (int axis; (axis = reader.nextTag()) != -1;) {
                        if (axis == 1) surface.width = reader.readVarint32();
                        else if (axis == 2) surface.height = reader.readVarint32();
                        else reader.skip();
                    }
                    reader.endMessage(sizeToken);
                    break;
                case 3:
                    surface.format = reader.readVarint32();
                    break;
                case 4:
                    surface.stride = reader.readVarint32();
                    break;
                case 5:
                    surface.offset = reader.readVarint64();
                    break;
                default:
                    reader.skip();
            }
        }
        reader.endMessage(token);
        return surface;
    }

    private static String moduleName(int id) {
        if (id >= 0 && id < 5) return "A" + (id + 1);
        if (id >= 5 && id < 10) return "B" + (id - 4);
        if (id >= 10 && id < 16) return "C" + (id - 9);
        return "ID" + id;
    }

    private static final class Surface {
        int width;
        int height;
        int stride;
        int format = -1;
        long offset = -1;
    }

    private static final class ModuleBits {
        int id = -1;
        Surface surface;
        boolean bayerKnown;
        int bayerX;
        int bayerY;
    }
}
