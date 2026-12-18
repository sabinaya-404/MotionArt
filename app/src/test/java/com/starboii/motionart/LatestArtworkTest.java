package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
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

    @Test
    public void notifiesListenerOnlyForAcceptedPublishes() {
        LatestArtwork.clear();
        java.util.List<String> events = new java.util.ArrayList<>();
        LatestArtwork.setListener((generation, trackKey) ->
                events.add(generation + "|" + trackKey));
        try {
            assertTrue(LatestArtwork.put(envelope(1)));
            // Same generation again: rejected as stale, no second signal.
            assertEquals(false, LatestArtwork.put(envelope(1)));
            assertEquals(1, events.size());
            assertEquals("1|track", events.get(0));
        } finally {
            LatestArtwork.setListener(null);
            LatestArtwork.clear();
        }
    }

    @Test
    public void listenerFailureDoesNotFailThePublish() {
        LatestArtwork.clear();
        LatestArtwork.setListener((generation, trackKey) -> {
            throw new RuntimeException("listener boom");
        });
        try {
            assertTrue(LatestArtwork.put(envelope(1)));
            assertEquals(1, LatestArtwork.get().generation);
        } finally {
            LatestArtwork.setListener(null);
            LatestArtwork.clear();
        }
    }
}
