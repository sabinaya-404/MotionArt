package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GifQuantizerTest {

    @Test
    public void smallImagesKeepTheirExactColors() {
        int[] argb = {0xFF112233, 0xFF445566, 0xFF778899, 0xFF112233};
        int[] palette = GifQuantizer.quantize(argb, 256);
        assertEquals(3, palette.length);
        byte[] indices = GifQuantizer.index(argb, palette);
        for (int i = 0; i < argb.length; i++) {
            assertEquals(argb[i] & 0xFFFFFF, palette[indices[i] & 0xFF]);
        }
    }

    @Test
    public void largeGradientIsReducedWithinLimit() {
        int[] argb = new int[64 * 64];
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                int r = x * 4, g = y * 4, b = (x + y) * 2;
                argb[y * 64 + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        int[] palette = GifQuantizer.quantize(argb, 256);
        assertTrue(palette.length <= 256);
        assertTrue(palette.length > 16);

        byte[] indices = GifQuantizer.index(argb, palette);
        long totalError = 0;
        for (int i = 0; i < argb.length; i++) {
            int want = argb[i], got = palette[indices[i] & 0xFF];
            for (int shift = 0; shift <= 16; shift += 8) {
                int d = ((want >> shift) & 0xFF) - ((got >> shift) & 0xFF);
                totalError += (long) d * d;
            }
        }
        double meanSquaredError = totalError / (double) (argb.length * 3);
        assertTrue("mse=" + meanSquaredError, meanSquaredError < 50);
    }

    @Test
    public void respectsRequestedMaximum() {
        int[] argb = new int[1000];
        for (int i = 0; i < argb.length; i++) argb[i] = 0xFF000000 | (i * 7919);
        assertTrue(GifQuantizer.quantize(argb, 16).length <= 16);
        assertTrue(GifQuantizer.quantize(argb, 64).length <= 64);
    }

    @Test
    public void exactColorsMapToThemselves() {
        int[] argb = {0xFF102030, 0xFF405060, 0xFF708090};
        int[] palette = GifQuantizer.quantize(argb, 256);
        byte[] indices = GifQuantizer.index(argb, palette);
        for (int i = 0; i < argb.length; i++) {
            assertEquals(argb[i] & 0xFFFFFF, palette[indices[i] & 0xFF]);
        }
    }
}
