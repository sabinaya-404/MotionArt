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
    public void panSweepsAcrossCenter() {
        assertEquals(-0.5f, ProceduralMotionMath.panFractionFor(0f), EPS);
        assertEquals(0f, ProceduralMotionMath.panFractionFor(0.5f), EPS);
        assertEquals(0.5f, ProceduralMotionMath.panFractionFor(1f), EPS);
        assertEquals(-0.5f, ProceduralMotionMath.panFractionFor(-3f), EPS);
        assertEquals(0.5f, ProceduralMotionMath.panFractionFor(4f), EPS);
    }
}
