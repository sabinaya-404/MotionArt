package com.starboii.motionart;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal GIF89a encoder for indexed frames: one global colour table,
 * NETSCAPE looping, per-frame delay, LZW with code-size growth.
 * Pure Java so the whole bake pipeline is host-testable.
 */
final class GifEncoder {

    private GifEncoder() {
    }

    /**
     * @param rgbPalette   up to 256 colours as 0xRRGGBB, padded to a power of two
     * @param indexedFrames frames of palette indices, each width*height
     * @param delayCs      per-frame delay in hundredths of a second
     */
    static byte[] encode(int width, int height, int[] rgbPalette,
                         List<byte[]> indexedFrames, int delayCs) throws IOException {
        if (width <= 0 || height <= 0 || indexedFrames.isEmpty()) {
            throw new IOException("invalid gif dimensions or frames");
        }
        int tableSize = 2;
        while (tableSize < rgbPalette.length) tableSize <<= 1;
        if (tableSize > 256) throw new IOException("palette too large");
        int colorBits = Integer.numberOfTrailingZeros(tableSize);
        int expected = width * height;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        writeShort(out, width);
        writeShort(out, height);
        out.write(0x80 | ((colorBits - 1) << 4) | (colorBits - 1));
        out.write(0);
        out.write(0);
        for (int i = 0; i < tableSize; i++) {
            int rgb = i < rgbPalette.length ? rgbPalette[i] : 0;
            out.write((rgb >> 16) & 0xFF);
            out.write((rgb >> 8) & 0xFF);
            out.write(rgb & 0xFF);
        }
        // NETSCAPE2.0 looping extension
        out.write(0x21);
        out.write(0xFF);
        out.write(0x0B);
        out.write("NETSCAPE2.0".getBytes(StandardCharsets.US_ASCII));
        out.write(0x03);
        out.write(0x01);
        writeShort(out, 0);
        out.write(0);

        for (byte[] frame : indexedFrames) {
            if (frame.length != expected) throw new IOException("frame size mismatch");
            // Graphic control extension
            out.write(0x21);
            out.write(0xF9);
            out.write(0x04);
            out.write(0x00);
            writeShort(out, delayCs);
            out.write(0);
            out.write(0);
            // Image descriptor
            out.write(0x2C);
            writeShort(out, 0);
            writeShort(out, 0);
            writeShort(out, width);
            writeShort(out, height);
            out.write(0);
            // LZW data
            int minCodeSize = Math.max(2, colorBits);
            out.write(minCodeSize);
            writeSubBlocks(out, lzw(frame, minCodeSize));
        }
        out.write(0x3B);
        return out.toByteArray();
    }

    private static byte[] lzw(byte[] pixels, int minCodeSize) {
        int clearCode = 1 << minCodeSize;
        int endCode = clearCode + 1;
        int codeSize = minCodeSize + 1;
        int nextCode = endCode + 1;
        Map<Long, Integer> table = new HashMap<>();

        BitWriter writer = new BitWriter();
        writer.write(clearCode, codeSize);
        int prefix = pixels[0] & 0xFF;
        for (int i = 1; i < pixels.length; i++) {
            int px = pixels[i] & 0xFF;
            long key = ((long) prefix << 8) | px;
            Integer code = table.get(key);
            if (code != null) {
                prefix = code;
                continue;
            }
            writer.write(prefix, codeSize);
            table.put(key, nextCode);
            nextCode++;
            // The decoder's table lags ours by one entry (it cannot add a
            // code until it has read a previous one), so we widen one code
            // later than a naive reader would expect: nextCode > limit.
            if (nextCode > (1 << codeSize) && codeSize < 12) {
                codeSize++;
            }
            if (nextCode >= 4096) {
                writer.write(clearCode, codeSize);
                table.clear();
                codeSize = minCodeSize + 1;
                nextCode = endCode + 1;
            }
            prefix = px;
        }
        writer.write(prefix, codeSize);
        writer.write(endCode, codeSize);
        return writer.toByteArray();
    }

    private static void writeSubBlocks(ByteArrayOutputStream out, byte[] data) {
        for (int i = 0; i < data.length; i += 255) {
            int n = Math.min(255, data.length - i);
            out.write(n);
            out.write(data, i, n);
        }
        out.write(0);
    }

    private static void writeShort(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    private static final class BitWriter {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int acc;
        private int bits;

        void write(int code, int size) {
            acc |= code << bits;
            bits += size;
            while (bits >= 8) {
                out.write(acc & 0xFF);
                acc >>>= 8;
                bits -= 8;
            }
        }

        byte[] toByteArray() {
            if (bits > 0) out.write(acc & 0xFF);
            return out.toByteArray();
        }
    }
}
