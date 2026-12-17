package com.starboii.motionart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import org.junit.Test;

public class Fmp4ParserTest {

    private static final int TIMESCALE = 1000;

    private static byte[] box(String tag, byte[] payload) {
        ByteBuffer out = ByteBuffer.allocate(8 + payload.length).order(ByteOrder.BIG_ENDIAN);
        out.putInt(8 + payload.length);
        out.put(tag.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        out.put(payload);
        return out.array();
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.writeBytes(part);
        return out.toByteArray();
    }

    private static byte[] ints(int... values) {
        ByteBuffer buf = ByteBuffer.allocate(values.length * 4).order(ByteOrder.BIG_ENDIAN);
        for (int v : values) buf.putInt(v);
        return buf.array();
    }

    private static final byte[] SPS = {0x67, 0x64, 0x00, 0x1F};
    private static final byte[] PPS = {0x68, (byte) 0xEE, 0x3C};

    private static byte[] moov() {
        byte[] avcC = concat(
                new byte[]{1, 0x64, 0x00, 0x1F, (byte) 0xFF, (byte) 0xE1},
                new byte[]{0, (byte) SPS.length}, SPS,
                new byte[]{1, 0, (byte) PPS.length}, PPS);
        byte[] avc1Payload = concat(new byte[78], box("avcC", avcC));
        byte[] stsd = concat(new byte[8], box("avc1", avc1Payload));
        byte[] stbl = box("stbl", box("stsd", stsd));
        byte[] minf = box("minf", stbl);
        byte[] mdhdPayload = concat(new byte[12], ints(TIMESCALE), new byte[4]);
        byte[] mdia = box("mdia", concat(box("mdhd", mdhdPayload), minf));

        byte[] tkhdPayload = new byte[84];
        ByteBuffer tkhd = ByteBuffer.wrap(tkhdPayload).order(ByteOrder.BIG_ENDIAN);
        tkhd.putInt(12, 1);          // track_ID
        tkhd.putInt(76, 360 << 16);  // width 16.16
        tkhd.putInt(80, 360 << 16);  // height 16.16
        byte[] trak = box("trak", concat(box("tkhd", tkhdPayload), mdia));
        return box("moov", trak);
    }

    private static byte[] moofWithSamples(int dataOffset) {
        byte[] tfhd = box("tfhd", concat(ints(0x020018), ints(1), ints(40), ints(100)));
        byte[] tfdt = box("tfdt", concat(ints(0), ints(500)));
        // data-offset + duration + size + flags per sample, 2 samples
        byte[] trunPayload = concat(ints(0x00000701), ints(2), ints(dataOffset),
                ints(40), ints(2), ints(0x02000000),
                ints(40), ints(2), ints(0x00010000));
        return box("moof", concat(box("mfhd", ints(1)), box("traf",
                concat(tfhd, tfdt, box("trun", trunPayload)))));
    }

    @Test
    public void parsesTrackSetup() {
        Fmp4Parser.Track track = Fmp4Parser.parseTrack(moov());
        assertEquals(1, track.trackId());
        assertEquals(TIMESCALE, track.timescale());
        assertEquals(360, track.width());
        assertEquals(360, track.height());
        assertArrayEquals(new byte[]{0, 0, 0, 1, SPS[0], SPS[1], SPS[2], SPS[3]}, track.csd0());
        assertArrayEquals(new byte[]{0, 0, 0, 1, PPS[0], PPS[1], PPS[2]}, track.csd1());
    }

    @Test
    public void parsesSamplesWithTimestampsAndSyncFlags() {
        byte[] ftyp = box("ftyp", "iso5".getBytes());
        byte[] moov = moov();
        byte[] moof = moofWithSamples(moofPlaceholder());
        int moofStart = ftyp.length + moov.length;
        int dataOffset = moof.length + 8; // mdat payload follows moof header
        moof = moofWithSamples(dataOffset);
        byte[] mdat = box("mdat", new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
        byte[] file = concat(ftyp, moov, moof, mdat);

        List<Fmp4Parser.Sample> samples =
                Fmp4Parser.parseSamples(file, 1, TIMESCALE);
        assertEquals(2, samples.size());
        assertEquals(moofStart + dataOffset, samples.get(0).offset());
        assertEquals(2, samples.get(0).size());
        assertEquals(500_000, samples.get(0).ptsUs()); // tfdt 500 ms
        assertTrue(samples.get(0).sync());
        assertEquals(540_000, samples.get(1).ptsUs());
        assertEquals(false, samples.get(1).sync());
    }

    private static int moofPlaceholder() {
        return 0;
    }

    @Test
    public void readsEveryTrafAndTrunOfTheVideoTrack() {
        // Real HLS fragments mux audio and split video into several truns;
        // missing any of them fed the decoder a gap-filled stream.
        byte[] audioTraf = box("traf", concat(
                box("tfhd", concat(ints(0x020000), ints(2))),
                box("trun", concat(ints(0x000201), ints(1), ints(10),
                        ints(5), ints(5)))));
        byte[] videoTraf1 = box("traf", concat(
                box("tfhd", concat(ints(0x020000), ints(1))),
                box("tfdt", concat(ints(0), ints(100))),
                box("trun", concat(ints(0x000201), ints(2), ints(100),
                        ints(10), ints(10)))));
        byte[] videoTraf2 = box("traf", concat(
                box("tfhd", concat(ints(0x020000), ints(1))),
                box("tfdt", concat(ints(0), ints(102))),
                box("trun", concat(ints(0x000201), ints(2), ints(200),
                        ints(10), ints(10)))));
        byte[] moof = box("moof", concat(
                box("mfhd", ints(1)), audioTraf, videoTraf1, videoTraf2));
        // Real bytes behind the declared offsets, so the bounds check passes.
        byte[] file = concat(box("ftyp", "iso5".getBytes()), moov(), moof,
                box("mdat", new byte[400]));

        List<Fmp4Parser.Sample> samples = Fmp4Parser.parseSamples(file, 1, TIMESCALE);
        assertEquals(4, samples.size());
        assertEquals(100_000, samples.get(0).ptsUs());
        assertEquals(102_000, samples.get(3).ptsUs());
        assertEquals(10, samples.get(3).size());
    }

    @Test
    public void rejectsGarbage() {
        assertNull(Fmp4Parser.parseTrack(new byte[]{1, 2, 3}));
        assertNull(Fmp4Parser.parseSamples(new byte[]{1, 2, 3}, 1, TIMESCALE));
        assertNull(Fmp4Parser.parseSamples(moov(), 1, TIMESCALE)); // no moof
    }
}
