package com.starboii.motionart;

/**
 * Reduces ARGB pixels to a GIF palette. Uses a uniform 6x6x6 RGB cube
 * (216 entries) with nearest-colour index mapping. Cheap and deterministic;
 * dithering is a possible later refinement.
 */
final class GifQuantizer {

    private static final int LEVELS = 6;

    private GifQuantizer() {
    }

    /** The fixed cube palette as 0xRRGGBB entries. */
    static int[] palette() {
        int[] palette = new int[LEVELS * LEVELS * LEVELS];
        int step = 255 / (LEVELS - 1);
        int i = 0;
        for (int r = 0; r < LEVELS; r++) {
            for (int g = 0; g < LEVELS; g++) {
                for (int b = 0; b < LEVELS; b++) {
                    palette[i++] = ((r * step) << 16) | ((g * step) << 8) | (b * step);
                }
            }
        }
        return palette;
    }

    /** Maps ARGB pixels to the index of the nearest palette entry. */
    static byte[] index(int[] argb, int[] palette) {
        byte[] out = new byte[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i];
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            int best = 0;
            int bestDist = Integer.MAX_VALUE;
            for (int p = 0; p < palette.length; p++) {
                int pr = (palette[p] >> 16) & 0xFF;
                int pg = (palette[p] >> 8) & 0xFF;
                int pb = palette[p] & 0xFF;
                int dr = r - pr, dg = g - pg, db = b - pb;
                int dist = dr * dr + dg * dg + db * db;
                if (dist < bestDist) {
                    bestDist = dist;
                    best = p;
                    if (dist == 0) break;
                }
            }
            out[i] = (byte) best;
        }
        return out;
    }
}
