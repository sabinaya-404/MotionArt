package com.starboii.motionart;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Independent minimal GIF decoder used only by tests, written directly
 * from the spec (not from GifEncoder), so encoder bugs cannot hide by
 * being mirrored here.
 */
final class GifDecoderForTest {

    record Decoded(int width, int height, int[] palette, List<byte[]> frames) {
    }

    private GifDecoderForTest() {
    }

    static Decoded decode(byte[] data) {
        if (!new String(data, 0, 6, StandardCharsets.US_ASCII).startsWith("GIF8")) {
            throw new IllegalStateException("not a gif");
        }
        int width = u16(data, 6);
        int height = u16(data, 8);
        int packed = data[10] & 0xFF;
        int pos = 13;
        int[] palette = new int[0];
        if ((packed & 0x80) != 0) {
            int entries = 1 << ((packed & 0x07) + 1);
            palette = new int[entries];
            for (int i = 0; i < entries; i++) {
                int r = data[pos] & 0xFF, g = data[pos + 1] & 0xFF, b = data[pos + 2] & 0xFF;
                palette[i] = (r << 16) | (g << 8) | b;
                pos += 3;
            }
        }
        List<byte[]> frames = new ArrayList<>();
        while (true) {
            int marker = data[pos++] & 0xFF;
            if (marker == 0x3B) break;
            if (marker == 0x21) {
                pos++; // label
                pos = skipSubBlocks(data, pos);
            } else if (marker == 0x2C) {
                int imagePacked = data[pos + 8] & 0xFF;
                pos += 9;
                if ((imagePacked & 0x80) != 0) {
                    pos += 3 * (1 << ((imagePacked & 0x07) + 1));
                }
                int minCode = data[pos++] & 0xFF;
                int[] end = {0};
                byte[] payload = collectSubBlocks(data, pos, end);
                pos = end[0];
                int[] indices = lzwDecode(payload, minCode);
                byte[] frame = new byte[indices.length];
                for (int i = 0; i < indices.length; i++) frame[i] = (byte) indices[i];
                frames.add(frame);
            } else {
                throw new IllegalStateException("unknown marker " + marker + " at " + (pos - 1));
            }
        }
        return new Decoded(width, height, palette, frames);
    }

    private static int[] lzwDecode(byte[] payload, int minCode) {
        int clear = 1 << minCode;
        int eoi = clear + 1;
        List<int[]> table = new ArrayList<>();
        for (int i = 0; i < clear; i++) table.add(new int[]{i});
        table.add(new int[0]);
        table.add(new int[0]);

        int codeSize = minCode + 1;
        int bitPos = 0;
        List<Integer> out = new ArrayList<>();
        int[] prev = null;
        while (true) {
            int code = readBits(payload, bitPos, codeSize);
            if (code < 0) throw new IllegalStateException("ran out of data");
            bitPos += codeSize;
            if (code == clear) {
                table = new ArrayList<>();
                for (int i = 0; i < clear; i++) table.add(new int[]{i});
                table.add(new int[0]);
                table.add(new int[0]);
                codeSize = minCode + 1;
                prev = null;
                continue;
            }
            if (code == eoi) break;
            int[] entry;
            if (code < table.size() && table.get(code).length > 0) {
                entry = table.get(code);
            } else if (code == table.size() && prev != null) {
                entry = new int[prev.length + 1];
                System.arraycopy(prev, 0, entry, 0, prev.length);
                entry[prev.length] = prev[0];
            } else {
                throw new IllegalStateException("bad code " + code + " table " + table.size());
            }
            for (int v : entry) out.add(v);
            if (prev != null) {
                int[] added = new int[prev.length + 1];
                System.arraycopy(prev, 0, added, 0, prev.length);
                added[prev.length] = entry[0];
                table.add(added);
            }
            if (table.size() == (1 << codeSize) && codeSize < 12) codeSize++;
            prev = entry;
        }
        int[] result = new int[out.size()];
        for (int i = 0; i < result.length; i++) result[i] = out.get(i);
        return result;
    }

    private static int readBits(byte[] data, int pos, int size) {
        int value = 0;
        for (int i = 0; i < size; i++) {
            int bit = pos + i;
            int byteIndex = bit / 8;
            if (byteIndex >= data.length) return -1;
            value |= ((data[byteIndex] >> (bit % 8)) & 1) << i;
        }
        return value;
    }

    private static int skipSubBlocks(byte[] data, int pos) {
        while (true) {
            int n = data[pos++] & 0xFF;
            if (n == 0) return pos;
            pos += n;
        }
    }

    private static byte[] collectSubBlocks(byte[] data, int pos, int[] end) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        while (true) {
            int n = data[pos++] & 0xFF;
            if (n == 0) break;
            out.write(data, pos, n);
            pos += n;
        }
        end[0] = pos;
        return out.toByteArray();
    }

    private static int u16(byte[] d, int o) {
        return (d[o] & 0xFF) | ((d[o + 1] & 0xFF) << 8);
    }
}
