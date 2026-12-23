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
    public void animationRequiresPlayingOnAllowedSurface() {
        assertTrue(SurfacePolicy.shouldAnimate(true, false, true));   // lockscreen playing
        assertFalse(SurfacePolicy.shouldAnimate(true, false, false)); // lockscreen paused
        assertTrue(SurfacePolicy.shouldAnimate(false, true, true));   // shade opted-in playing
        assertFalse(SurfacePolicy.shouldAnimate(false, true, false)); // shade opted-in paused
        assertFalse(SurfacePolicy.shouldAnimate(false, false, true)); // shade default
    }

    @Test
    public void batterySaverBlocksOnlyWhenOptedInAndActive() {
        // Opted in + saver on -> blocked everywhere applies.
        assertFalse(SurfacePolicy.shouldApplyWithBattery(true, false, true, true));
        assertFalse(SurfacePolicy.shouldApplyWithBattery(false, true, true, true));
        // Opted in but saver off -> normal behavior.
        assertTrue(SurfacePolicy.shouldApplyWithBattery(true, false, true, false));
        // Not opted in -> saver state irrelevant.
        assertTrue(SurfacePolicy.shouldApplyWithBattery(true, false, false, true));
        assertTrue(SurfacePolicy.shouldApplyWithBattery(false, true, false, true));
        // Shade default still blocked regardless of saver.
        assertFalse(SurfacePolicy.shouldApplyWithBattery(false, false, true, false));
    }
}
