package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class HlsPlaylistTest {

    private static final String BASE = "https://example.test/Song/1.m3u8";

    private static final String MASTER = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=500,CODECS="avc1.64001f",URI="iframes.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,CODECS="avc1.64001f",RESOLUTION=768x768
            hi.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=293430,CODECS="avc1.64001f",RESOLUTION=360x360
            https://cdn.test/lo.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=200000,CODECS="hvc1.2.20000000.L123.B0"
            hevc.m3u8
            """;

    private static final String MEDIA = """
            #EXTM3U
            #EXT-X-TARGETDURATION:5
            #EXT-X-MAP:URI="clip-.mp4",BYTERANGE="897@0"
            #EXTINF:4.56667,
            #EXT-X-BYTERANGE:146333@897
            clip-.mp4
            #EXTINF:3.86667,
            #EXT-X-BYTERANGE:140345@147230
            clip-.mp4
            #EXTINF:2.6,
            #EXT-X-BYTERANGE:43218
            clip-.mp4
            #EXT-X-ENDLIST
            """;

    @Test
    public void isMasterDetectsStreamInf() {
        assertTrue(HlsPlaylist.isMaster(MASTER));
        assertFalse(HlsPlaylist.isMaster(MEDIA));
        assertFalse(HlsPlaylist.isMaster(null));
    }

    @Test
    public void selectsLowestBandwidthAvcVariant() {
        assertEquals("https://cdn.test/lo.m3u8",
                HlsPlaylist.selectVariant(MASTER, BASE));
    }

    @Test
    public void fallsBackToLowestBandwidthAnyCodec() {
        String hevcOnly = """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=900,CODECS="hvc1.1"
                a.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=300,CODECS="hvc1.2"
                b.m3u8
                """;
        assertEquals("https://example.test/Song/b.m3u8",
                HlsPlaylist.selectVariant(hevcOnly, BASE));
        assertNull(HlsPlaylist.selectVariant("#EXTM3U\n", BASE));
    }

    @Test
    public void parsesInitSegmentAndRanges() {
        List<HlsPlaylist.Segment> segments = HlsPlaylist.parseSegments(MEDIA, BASE);
        assertEquals(4, segments.size());
        assertEquals(new HlsPlaylist.Segment("https://example.test/Song/clip-.mp4", 0, 897),
                segments.get(0));
        assertEquals(897, segments.get(1).offset());
        assertEquals(146333, segments.get(1).length());
        assertEquals(147230, segments.get(2).offset());
        // No explicit offset: continues where the previous range ended.
        assertEquals(147230 + 140345, segments.get(3).offset());
        assertEquals(43218, segments.get(3).length());
    }

    @Test
    public void segmentsWithoutRangesReadWholeResource() {
        String media = """
                #EXTM3U
                #EXTINF:4.0,
                a.ts
                #EXTINF:4.0,
                b.ts
                """;
        List<HlsPlaylist.Segment> segments = HlsPlaylist.parseSegments(media, BASE);
        assertEquals(2, segments.size());
        assertEquals(-1, segments.get(0).length());
        assertEquals("https://example.test/Song/a.ts", segments.get(0).uri());
    }

    @Test
    public void detectsEncryption() {
        assertTrue(HlsPlaylist.isEncrypted("#EXT-X-KEY:METHOD=AES-128,URI=\"k\""));
        assertFalse(HlsPlaylist.isEncrypted("#EXT-X-KEY:METHOD=NONE"));
        assertFalse(HlsPlaylist.isEncrypted(MEDIA));
    }
}
