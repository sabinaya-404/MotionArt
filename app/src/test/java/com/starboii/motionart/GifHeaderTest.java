package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class GifHeaderTest {

    /** Minimal GIF: header + logical screen + {@code frames} tiny images + trailer. */
    private static byte[] gif(int width, int height, int frames) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        writeShort(out, width);
        writeShort(out, height);
        out.write(0x70); // no GCT, colour resolution 7
        out.write(0);
        out.write(0);
        for (int f = 0; f < frames; f++) {
            out.write(0x21); // graphic control extension
            out.write(0xF9);
            out.write(4);
            out.write(0);
            writeShort(out, 10);
            out.write(0);
            out.write(0);
            out.write(0x2C); // image descriptor
            writeShort(out, 0);
            writeShort(out, 0);
            writeShort(out, width);
            writeShort(out, height);
            out.write(0);
            out.write(2); // LZW min code size
            out.write(2); // sub-block: 2 data bytes
            out.write(0x44);
            out.write(0x01);
            out.write(0); // sub-block terminator
        }
        out.write(0x3B);
        return out.toByteArray();
    }

    private static void writeShort(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    @Test
    public void parsesDimensionsAndFrameCount() throws Exception {
        GifHeader.Info info = GifHeader.parse(gif(512, 256, 3));
        assertEquals(512, info.width());
        assertEquals(256, info.height());
        assertEquals(3, info.frames());
    }

    @Test
    public void rejectsBadMagicAndTruncation() throws Exception {
        assertThrows(IOException.class, () -> GifHeader.parse(new byte[20]));
        byte[] good = gif(10, 10, 1);
        byte[] truncated = new byte[good.length - 2];
        System.arraycopy(good, 0, truncated, 0, truncated.length);
        assertThrows(IOException.class, () -> GifHeader.parse(truncated));
    }

    @Test
    public void withinLimitsPassesAndOverLimitsThrows() throws Exception {
        GifHeader.requireWithinLimits(GifHeader.parse(gif(2048, 2048, 600)), 2048, 600);
        assertThrows(IllegalArgumentException.class,
                () -> GifHeader.requireWithinLimits(GifHeader.parse(gif(2049, 10, 1)), 2048, 600));
        assertThrows(IllegalArgumentException.class,
                () -> GifHeader.requireWithinLimits(GifHeader.parse(gif(10, 10, 601)), 2048, 600));
    }

    @Test
    public void transportGateIgnoresNonGifAndRejectsOversizedGif() throws Exception {
        byte[] jpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2};
        GifHeader.validateForTransport(PayloadEnvelope.FORMAT_JPEG, jpeg);
        GifHeader.validateForTransport(PayloadEnvelope.FORMAT_GIF, gif(320, 240, 2));
        assertThrows(IllegalArgumentException.class,
                () -> GifHeader.validateForTransport(
                        PayloadEnvelope.FORMAT_GIF, gif(2049, 10, 1)));
        assertThrows(IOException.class,
                () -> GifHeader.validateForTransport(PayloadEnvelope.FORMAT_GIF, jpeg));
    }

    @Test
    public void globalColorTableIsSkipped() throws Exception {
        byte[] base = gif(64, 64, 1);
        // Insert a 2-colour GCT (6 bytes) after the 7-byte LSD and set the flag.
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(base, 0, 10);
        out.write(0x80); // GCT present, size 2^(0+1)=2 entries... packed low bits 0
        out.write(base[11]);
        out.write(base[12]);
        out.write(new byte[]{10, 20, 30, 40, 50, 60});
        out.write(base, 13, base.length - 13);
        GifHeader.Info info = GifHeader.parse(out.toByteArray());
        assertEquals(64, info.width());
        assertEquals(1, info.frames());
    }
}
