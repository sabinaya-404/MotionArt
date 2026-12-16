package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArtworkBakerTest {

    private static final float EPS = 0.0001f;

    @Test
    public void pingPongStartsAndEndsAtZeroPeaksAtHalf() {
        assertEquals(0f, ArtworkBaker.pingPong(0f), EPS);
        assertEquals(0.5f, ArtworkBaker.pingPong(0.25f), EPS);
        assertEquals(1f, ArtworkBaker.pingPong(0.5f), EPS);
        assertEquals(0.5f, ArtworkBaker.pingPong(0.75f), EPS);
        assertEquals(0f, ArtworkBaker.pingPong(1f), EPS);
    }

    @Test
    public void pingPongClampsAndIsSymmetric() {
        assertEquals(0f, ArtworkBaker.pingPong(-5f), EPS);
        assertEquals(0f, ArtworkBaker.pingPong(5f), EPS);
        for (float p = 0f; p <= 0.5f; p += 0.05f) {
            assertEquals(ArtworkBaker.pingPong(p), ArtworkBaker.pingPong(1f - p), EPS);
        }
    }

    @Test
    public void loopFramesCoverTheWholeCycle() {
        // First and last frames are the same pose, so the GIF loops seamlessly.
        assertEquals(ArtworkBaker.pingPong(0f),
                ArtworkBaker.pingPong((ArtworkBaker.FRAMES - 1) / (float) (ArtworkBaker.FRAMES - 1)),
                EPS);
        // With an even frame count the exact peak falls between frames, so
        // the middle frames must at least get close to it.
        float max = 0f;
        for (int i = 0; i < ArtworkBaker.FRAMES; i++) {
            max = Math.max(max, ArtworkBaker.pingPong(i / (float) (ArtworkBaker.FRAMES - 1)));
        }
        assertTrue(max > 0.9f);
    }
}
