package com.starboii.motionart;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ProceduralMotionMathTest {

    private static final float EPS = 0.0001f;

    @Test
    public void scaleStartsAtOneAndZoomsIn() {
        assertEquals(1f, ProceduralMotionMath.scaleFor(0f), EPS);
        assertEquals(1.09f, ProceduralMotionMath.scaleFor(0.5f), EPS);
        assertEquals(1.18f, ProceduralMotionMath.scaleFor(1f), EPS);
    }

    @Test
    public void scaleClampsOutOfRangeProgress() {
        assertEquals(1f, ProceduralMotionMath.scaleFor(-1f), EPS);
        assertEquals(1.18f, ProceduralMotionMath.scaleFor(2f), EPS);
    }

    @Test
    public void panOffsetNeverExceedsZoomMargin() {
        // No margin at scale 1.0: no pan, so no uncovered strip.
        assertEquals(0f, ProceduralMotionMath.panOffsetPx(0f, 1000f, 1000f), EPS);
        assertEquals(0f, ProceduralMotionMath.panOffsetPx(1f, 1000f, 1000f), EPS);
        // Zoomed: pan stays within the excess on each side.
        assertEquals(-90f, ProceduralMotionMath.panOffsetPx(0f, 1180f, 1000f), EPS);
        assertEquals(0f, ProceduralMotionMath.panOffsetPx(0.5f, 1180f, 1000f), EPS);
        assertEquals(90f, ProceduralMotionMath.panOffsetPx(1f, 1180f, 1000f), EPS);
        // Scaled smaller than bounds: never negative excess.
        assertEquals(0f, ProceduralMotionMath.panOffsetPx(1f, 800f, 1000f), EPS);
    }

    @Test
    public void panSweepsAcrossCenter() {
        assertEquals(-0.5f, ProceduralMotionMath.panFractionFor(0f), EPS);
        assertEquals(0f, ProceduralMotionMath.panFractionFor(0.5f), EPS);
        assertEquals(0.5f, ProceduralMotionMath.panFractionFor(1f), EPS);
        assertEquals(-0.5f, ProceduralMotionMath.panFractionFor(-3f), EPS);
        assertEquals(0.5f, ProceduralMotionMath.panFractionFor(4f), EPS);
    }
}
