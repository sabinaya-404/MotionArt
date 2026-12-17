package com.starboii.motionart;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal fragmented-MP4 reader for the live-artwork decoder: track setup
 * (dimensions, timescale, AVC codec config) from moov, and sample offsets,
 * sizes, timestamps and sync flags from moof/traf/trun. Pure byte parsing,
 * unit-testable. Only the shapes HLS CMAF streams actually use are
 * supported; anything else returns null and the caller falls back.
 */
final class Fmp4Parser {

    record Track(int trackId, long timescale, int width, int height,
                 byte[] csd0, byte[] csd1) {
    }

    record Sample(long offset, int size, long ptsUs, boolean sync) {
    }

    private Fmp4Parser() {
    }

    static Track parseTrack(byte[] data) {
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN);
        int moov = payload(buf, 0, data.length, "moov");
        if (moov < 0) return null;
        int moovEnd = boxEnd(buf, moov - 8);
        // Fragments can be muxed with audio, so pick the trak whose sample
        // entry is AVC video, not simply the first one.
        for (int trak : children(buf, moov, moovEnd, "trak")) {
            Track track = parseTrak(buf, data, trak);
            if (track != null) return track;
        }
        return null;
    }

    private static Track parseTrak(ByteBuffer buf, byte[] data, int trak) {
        try {
            int trakEnd = boxEnd(buf, trak - 8);

            int tkhd = payload(buf, trak, trakEnd, "tkhd");
            if (tkhd < 0) return null;
            int tkhdEnd = boxEnd(buf, tkhd - 8);
            int version = buf.get(tkhd) & 0xFF;
            int trackId = buf.getInt(tkhd + (version == 1 ? 20 : 12));
            int width = buf.getInt(tkhdEnd - 8) >> 16;
            int height = buf.getInt(tkhdEnd - 4) >> 16;

            int mdia = payload(buf, trak, trakEnd, "mdia");
            if (mdia < 0) return null;
            int mdiaEnd = boxEnd(buf, mdia - 8);
            int mdhd = payload(buf, mdia, mdiaEnd, "mdhd");
            if (mdhd < 0) return null;
            int mdVersion = buf.get(mdhd) & 0xFF;
            long timescale = Integer.toUnsignedLong(
                    buf.getInt(mdhd + (mdVersion == 1 ? 20 : 12)));
            if (timescale <= 0) return null;

            int minf = payload(buf, mdia, mdiaEnd, "minf");
            int stbl = minf < 0 ? -1 : payload(buf, minf, boxEnd(buf, minf - 8), "stbl");
            int stsd = stbl < 0 ? -1 : payload(buf, stbl, boxEnd(buf, stbl - 8), "stsd");
            int avc1 = stsd < 0 ? -1 : payload(buf, stsd + 8, boxEnd(buf, stsd - 8), "avc1");
            if (avc1 < 0) return null;
            int avcC = payload(buf, avc1 + 78, boxEnd(buf, avc1 - 8), "avcC");
            if (avcC < 0) return null;
            byte[] csd0 = null;
            byte[] csd1 = null;
            int p = avcC + 5; // skip version/profile/compat/level/lengthSize byte
            int spsCount = buf.get(p) & 0x1F;
            p++;
            for (int i = 0; i < spsCount; i++) {
                int len = buf.getShort(p) & 0xFFFF;
                p += 2;
                if (i == 0) csd0 = withStartCode(data, p, len);
                p += len;
            }
            if (p < avcC + avcCBoxLength(buf, avcC)) {
                int ppsCount = buf.get(p) & 0xFF;
                p++;
                if (ppsCount > 0) {
                    int len = buf.getShort(p) & 0xFFFF;
                    p += 2;
                    csd1 = withStartCode(data, p, len);
                }
            }
            if (csd0 == null) return null;
            return new Track(trackId, timescale, width, height, csd0, csd1);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Samples of {@code trackId} in decode order, or null when unsupported. */
    static List<Sample> parseSamples(byte[] data, int trackId, long timescale) {
        try {
            ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN);
            List<Sample> out = new ArrayList<>();
            long[] dataCursor = {0}; // end of the last sample data read
            int pos = 0;
            while (pos + 8 <= data.length) {
                long size = Integer.toUnsignedLong(buf.getInt(pos));
                String tag = tag(buf, pos + 4);
                if (size < 8) break;
                if ("moof".equals(tag)) {
                    appendFragment(buf, pos, (int) size, trackId, timescale,
                            data.length, dataCursor, out);
                }
                pos += (int) size;
            }
            return out.isEmpty() ? null : out;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void appendFragment(ByteBuffer buf, int moofStart, int moofSize,
                                       int trackId, long timescale, int dataLength,
                                       long[] dataCursor, List<Sample> out) {
        int moofEnd = moofStart + moofSize;
        for (int traf : children(buf, moofStart + 8, moofEnd, "traf")) {
            appendTraf(buf, traf, moofStart, trackId, timescale, dataLength, dataCursor, out);
        }
    }

    private static void appendTraf(ByteBuffer buf, int traf, int moofStart,
                                   int trackId, long timescale, int dataLength,
                                   long[] dataCursor, List<Sample> out) {
        int trafEnd = boxEnd(buf, traf - 8);

        int tfhd = payload(buf, traf, trafEnd, "tfhd");
        if (tfhd < 0) return;
        int tfFlags = buf.getInt(tfhd) & 0xFFFFFF;
        int tfTrack = buf.getInt(tfhd + 4);
        if (tfTrack != trackId) return;
        int p = tfhd + 8;
        // Spec default: the base is the end of the previous fragment's data
        // unless the box is explicit or flagged default-base-is-moof.
        long baseDataOffset = (tfFlags & 0x020000) != 0 ? moofStart : dataCursor[0];
        long defaultSize = 0;
        long defaultDuration = 0;
        long defaultFlags = 0;
        if ((tfFlags & 0x01) != 0) {
            baseDataOffset = buf.getLong(p);
            p += 8;
        }
        if ((tfFlags & 0x02) != 0) p += 4;
        if ((tfFlags & 0x08) != 0) {
            defaultDuration = Integer.toUnsignedLong(buf.getInt(p));
            p += 4;
        }
        if ((tfFlags & 0x10) != 0) {
            defaultSize = Integer.toUnsignedLong(buf.getInt(p));
            p += 4;
        }
        if ((tfFlags & 0x20) != 0) {
            defaultFlags = Integer.toUnsignedLong(buf.getInt(p));
        }

        long dts = 0;
        int tfdt = payload(buf, traf, trafEnd, "tfdt");
        if (tfdt >= 0) {
            dts = (buf.get(tfdt) & 0xFF) == 1
                    ? buf.getLong(tfdt + 4) : Integer.toUnsignedLong(buf.getInt(tfdt + 4));
        }

        long runningOffset = baseDataOffset;
        for (int trun : children(buf, traf, trafEnd, "trun")) {
            runningOffset = appendTrun(buf, trun, baseDataOffset, runningOffset,
                    defaultDuration, defaultSize, defaultFlags, dts, timescale,
                    dataLength, out);
        }
        dataCursor[0] = runningOffset;
    }

    /** Appends one trun's samples; returns the next data offset. */
    private static long appendTrun(ByteBuffer buf, int trun, long baseDataOffset,
                                   long runningOffset,
                                   long defaultDuration, long defaultSize, long defaultFlags,
                                   long dts, long timescale, int dataLength, List<Sample> out) {
        int trFlags = buf.getInt(trun) & 0xFFFFFF;
        int count = buf.getInt(trun + 4);
        int r = trun + 8;
        // A trun's data offset is relative to the traf base, not to where
        // the previous trun's data ended; without one, data continues.
        long offset = runningOffset;
        if ((trFlags & 0x01) != 0) {
            offset = baseDataOffset + buf.getInt(r);
            r += 4;
        }
        long firstFlags = -1;
        if ((trFlags & 0x04) != 0) {
            // Applies to the first sample only; the rest use tfhd defaults.
            firstFlags = Integer.toUnsignedLong(buf.getInt(r));
            r += 4;
        }
        for (int i = 0; i < count; i++) {
            long duration = defaultDuration;
            long size = defaultSize;
            long flags = i == 0 && firstFlags >= 0 ? firstFlags : defaultFlags;
            long cto = 0;
            if ((trFlags & 0x100) != 0) {
                duration = Integer.toUnsignedLong(buf.getInt(r));
                r += 4;
            }
            if ((trFlags & 0x200) != 0) {
                size = Integer.toUnsignedLong(buf.getInt(r));
                r += 4;
            }
            if ((trFlags & 0x400) != 0) {
                flags = Integer.toUnsignedLong(buf.getInt(r));
                r += 4;
            }
            if ((trFlags & 0x800) != 0) {
                cto = buf.getInt(r);
                r += 4;
            }
            boolean sync = ((flags >> 16) & 0x1) == 0; // not sample_is_non_sync
            long ptsUs = (dts + cto) * 1_000_000L / timescale;
            // Never hand the codec a range beyond the file (offset drift
            // from an unusual base offset would otherwise throw).
            if (size > 0 && offset >= 0 && offset + size <= dataLength) {
                out.add(new Sample(offset, (int) size, ptsUs, sync));
            }
            offset += size;
            dts += duration;
        }
        return offset;
    }

    private static String tag(ByteBuffer buf, int at) {
        // Indexed single-byte reads only: Android's ByteBuffer lacks the
        // JDK 17 absolute bulk get(int, byte[]) that desugaring passes.
        char[] c = new char[4];
        for (int i = 0; i < 4; i++) c[i] = (char) (buf.get(at + i) & 0xFF);
        return new String(c);
    }

    /** Payload starts of every child box named tag, in order. */
    private static List<Integer> children(ByteBuffer buf, int start, int end, String tag) {
        List<Integer> out = new ArrayList<>();
        int pos = start;
        while (pos + 8 <= end) {
            long size = Integer.toUnsignedLong(buf.getInt(pos));
            if (size < 8 || pos + size > end) break;
            if (tag.equals(tag(buf, pos + 4))) out.add(pos + 8);
            pos += (int) size;
        }
        return out;
    }

    /** Payload start (after size+tag) of the first child box named tag. */
    private static int payload(ByteBuffer buf, int start, int end, String tag) {
        int pos = start;
        while (pos + 8 <= end) {
            long size = Integer.toUnsignedLong(buf.getInt(pos));
            if (size < 8 || pos + size > end) return -1;
            if (tag.equals(tag(buf, pos + 4))) return pos + 8;
            pos += (int) size;
        }
        return -1;
    }

    /** End offset of the box whose header starts at boxStart. */
    private static int boxEnd(ByteBuffer buf, int boxStart) {
        return boxStart + (int) Integer.toUnsignedLong(buf.getInt(boxStart));
    }

    private static int avcCBoxLength(ByteBuffer buf, int avcCPayload) {
        return boxEnd(buf, avcCPayload - 8) - avcCPayload;
    }

    private static byte[] withStartCode(byte[] data, int at, int len) {
        byte[] out = new byte[len + 4];
        out[0] = 0;
        out[1] = 0;
        out[2] = 0;
        out[3] = 1;
        System.arraycopy(data, at, out, 4, len);
        return out;
    }
}
