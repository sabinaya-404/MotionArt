package com.starboii.motionart;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SurfacePolicyTest {

    @Test
    public void lockScreenAlwaysApplies() {
        assertTrue(SurfacePolicy.shouldApply(true, false));
        assertTrue(SurfacePolicy.shouldApply(true, true));
    }

    @Test
    public void shadeAppliesOnlyWhenToggledOn() {
        assertFalse(SurfacePolicy.shouldApply(false, false));
        assertTrue(SurfacePolicy.shouldApply(false, true));
    }

    @Test
    public void detectsOurAnimatedDrawables() {
        Object ours = new Object();
        Object other = new Object();
        Object stock = new Object();
        assertTrue(SurfacePolicy.isAppliedDrawable(ours, ours, other));
        assertTrue(SurfacePolicy.isAppliedDrawable(other, ours, other));
        assertFalse(SurfacePolicy.isAppliedDrawable(stock, ours, other));
        assertFalse(SurfacePolicy.isAppliedDrawable(null, ours, other));
    }
}
