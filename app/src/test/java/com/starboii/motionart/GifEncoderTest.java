package com.starboii.motionart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class GifEncoderTest {

    private static final int[] PALETTE = {0xFF0000, 0x00FF00, 0x0000FF, 0xFFFFFF};

    private static byte[] solidFrame(int w, int h, int index) {
        byte[] frame = new byte[w * h];
        Arrays.fill(frame, (byte) index);
        return frame;
    }

    @Test
    public void roundTripsThreeSolidFrames() throws Exception {
        int w = 32, h = 24;
        byte[] gif = GifEncoder.encode(w, h, PALETTE,
                List.of(solidFrame(w, h, 0), solidFrame(w, h, 2), solidFrame(w, h, 3)), 25);

        GifDecoderForTest.Decoded decoded = GifDecoderForTest.decode(gif);
        assertEquals(w, decoded.width());
        assertEquals(h, decoded.height());
        assertEquals(3, decoded.frames().size());
        assertEquals(PALETTE[0], decoded.palette()[0]);
        assertArrayEquals(solidFrame(w, h, 0), decoded.frames().get(0));
        assertArrayEquals(solidFrame(w, h, 2), decoded.frames().get(1));
        assertArrayEquals(solidFrame(w, h, 3), decoded.frames().get(2));
    }

    @Test
    public void patternedFrameRoundTripsExactly() throws Exception {
        int w = 40, h = 40;
        byte[] frame = new byte[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                frame[y * w + x] = (byte) ((x / 4 + y / 4) % 4);
            }
        }
        GifDecoderForTest.Decoded decoded =
                GifDecoderForTest.decode(GifEncoder.encode(w, h, PALETTE, List.of(frame), 10));
        assertArrayEquals(frame, decoded.frames().get(0));
    }

    @Test
    public void largeNoisyFrameForcesDictionaryGrowth() throws Exception {
        int w = 96, h = 96;
        java.util.Random random = new java.util.Random(7);
        byte[] frame = new byte[w * h];
        for (int i = 0; i < frame.length; i++) frame[i] = (byte) random.nextInt(4);
        GifDecoderForTest.Decoded decoded =
                GifDecoderForTest.decode(GifEncoder.encode(w, h, PALETTE, List.of(frame), 10));
        assertArrayEquals(frame, decoded.frames().get(0));
    }

    @Test
    public void fullPaletteNoiseForcesAllCodeWidths() throws Exception {
        int w = 200, h = 200;
        int[] palette = new int[256];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = ((i & 0xF0) << 16) | ((i & 0x0F) << 12) | i;
        }
        java.util.Random random = new java.util.Random(11);
        byte[] frame = new byte[w * h];
        for (int i = 0; i < frame.length; i++) frame[i] = (byte) random.nextInt(256);
        GifDecoderForTest.Decoded decoded = GifDecoderForTest.decode(
                GifEncoder.encode(w, h, palette, List.of(frame), 10));
        assertArrayEquals(frame, decoded.frames().get(0));
    }

    @Test
    public void headerParserAcceptsOurOutput() throws Exception {
        int w = 16, h = 16;
        byte[] gif = GifEncoder.encode(w, h, PALETTE,
                List.of(solidFrame(w, h, 1), solidFrame(w, h, 1)), 40);
        GifHeader.Info info = GifHeader.parse(gif);
        assertEquals(w, info.width());
        assertEquals(h, info.height());
        assertEquals(2, info.frames());
    }

    @Test
    public void rejectsBadInput() {
        assertThrows(IOException.class,
                () -> GifEncoder.encode(0, 10, PALETTE, List.of(new byte[10]), 10));
        assertThrows(IOException.class,
                () -> GifEncoder.encode(10, 10, PALETTE, List.of(), 10));
        assertThrows(IOException.class,
                () -> GifEncoder.encode(10, 10, PALETTE, List.of(new byte[3]), 10));
    }
}
