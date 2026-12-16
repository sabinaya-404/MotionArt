package com.starboii.motionart;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Pre-decode inspection of GIF bytes: logical screen size and frame count,
 * gathered by walking block structure without decoding any pixels. Lets
 * callers reject over-limit GIFs before a decoder allocates for them.
 */
final class GifHeader {

    record Info(int width, int height, int frames) {
    }

    /** Decode limits shared by the companion (pre-transfer) and the hook. */
    static final int MAX_DIMENSION = 2048;
    static final int MAX_FRAMES = 600;

    private GifHeader() {
    }

    /**
     * Companion-side gate: anything other than a GIF passes untouched;
     * a GIF must be parseable and within the limits before it may be
     * cached or handed to SystemUI.
     */
    static void validateForTransport(String format, byte[] data) throws IOException {
        if (!PayloadEnvelope.FORMAT_GIF.equals(format)) return;
        Info info = parse(data);
        requireWithinLimits(info, MAX_DIMENSION, MAX_FRAMES);
    }

    static Info parse(byte[] data) throws IOException {
        if (data == null || data.length < 13) {
            throw new IOException("gif too short");
        }
        String magic = new String(data, 0, 6, StandardCharsets.US_ASCII);
        if (!magic.equals("GIF87a") && !magic.equals("GIF89a")) {
            throw new IOException("not a GIF: bad magic");
        }
        int width = u16le(data, 6);
        int height = u16le(data, 8);
        if (width <= 0 || height <= 0) {
            throw new IOException("gif has no logical screen size");
        }
        int packed = data[10] & 0xFF;
        int pos = 13;
        if ((packed & 0x80) != 0) {
            pos += 3 * (1 << ((packed & 0x07) + 1));
        }
        int frames = 0;
        while (true) {
            if (pos >= data.length) throw new IOException("truncated gif: no trailer");
            int marker = data[pos++] & 0xFF;
            if (marker == 0x3B) break; // trailer
            if (marker == 0x21) { // extension: label byte + sub-blocks
                if (pos >= data.length) throw new IOException("truncated extension");
                pos++; // label
                pos = skipSubBlocks(data, pos);
            } else if (marker == 0x2C) { // image descriptor
                if (pos + 9 > data.length) throw new IOException("truncated image descriptor");
                int imagePacked = data[pos + 8] & 0xFF;
                pos += 9;
                if ((imagePacked & 0x80) != 0) {
                    pos += 3 * (1 << ((imagePacked & 0x07) + 1));
                }
                if (pos >= data.length) throw new IOException("truncated image data");
                pos++; // LZW minimum code size
                pos = skipSubBlocks(data, pos);
                frames++;
            } else {
                throw new IOException("unknown gif block: 0x" + Integer.toHexString(marker));
            }
        }
        return new Info(width, height, frames);
    }

    static void requireWithinLimits(Info info, int maxDimension, int maxFrames) {
        if (info.width() > maxDimension || info.height() > maxDimension
                || info.frames() > maxFrames) {
            throw new IllegalArgumentException("gif out of bounds: "
                    + info.width() + "x" + info.height() + ", frames=" + info.frames());
        }
    }

    private static int skipSubBlocks(byte[] data, int pos) throws IOException {
        while (true) {
            if (pos >= data.length) throw new IOException("truncated sub-blocks");
            int size = data[pos++] & 0xFF;
            if (size == 0) return pos;
            pos += size;
            if (pos > data.length) throw new IOException("sub-block overruns data");
        }
    }

    private static int u16le(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }
}
