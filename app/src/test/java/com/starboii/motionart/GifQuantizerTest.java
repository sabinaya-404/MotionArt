package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GifQuantizerTest {

    @Test
    public void paletteIsTwoHundredSixteenDistinctColors() {
        int[] palette = GifQuantizer.palette();
        assertEquals(216, palette.length);
        assertEquals(216, java.util.Arrays.stream(palette).distinct().count());
    }

    @Test
    public void exactPaletteColorsMapToThemselves() {
        int[] palette = GifQuantizer.palette();
        int[] argb = new int[palette.length];
        for (int i = 0; i < palette.length; i++) argb[i] = 0xFF000000 | palette[i];
        byte[] indices = GifQuantizer.index(argb, palette);
        for (int i = 0; i < palette.length; i++) {
            assertEquals(i, indices[i] & 0xFF);
        }
    }

    @Test
    public void nearColorsShareAnIndexAndFarColorsDiffer() {
        int[] palette = GifQuantizer.palette();
        byte[] indices = GifQuantizer.index(new int[]{
                0xFF000000,
                0xFF020202,
                0xFFFFFFFF,
                0xFFFF0000,
        }, palette);
        assertEquals(indices[0], indices[1]);
        assertTrue(indices[2] != indices[3]);
    }
}
