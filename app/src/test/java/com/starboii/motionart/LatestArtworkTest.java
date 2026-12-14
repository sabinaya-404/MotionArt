package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class LatestArtworkTest {

    private static PayloadEnvelope envelope(long generation) {
        byte[] gif = ("GIF89a gen " + generation).getBytes(StandardCharsets.US_ASCII);
        return PayloadEnvelope.create(generation, "track", PayloadEnvelope.FORMAT_GIF, gif);
    }

    @Test
    public void storesNewestPayloadOnly() {
        // Generations in this test only move upward within the JVM run; the
        // shared static store intentionally starts empty per process.
        PayloadEnvelope first = envelope(1_000_001);
        PayloadEnvelope newer = envelope(1_000_002);
        PayloadEnvelope stale = envelope(1_000_001);

        assertTrue(LatestArtwork.put(first));
        assertEquals(first, LatestArtwork.get());
        assertTrue(LatestArtwork.put(newer));
        assertEquals(newer, LatestArtwork.get());
        assertEquals(false, LatestArtwork.put(stale));
        assertEquals(newer, LatestArtwork.get());
    }

    @Test
    public void rejectsNull() {
        assertEquals(false, LatestArtwork.put(null));
    }
}
