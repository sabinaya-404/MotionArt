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
}
