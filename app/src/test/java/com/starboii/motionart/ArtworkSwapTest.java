package com.starboii.motionart;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ArtworkSwapTest {

    private final Object stock = new Object();
    private final Object animated = new Object();

    @Test
    public void swapsWhenStockIsShowing() {
        assertTrue(SystemUiHook.needsSwap(stock, animated));
    }

    @Test
    public void doesNotReswapSameDrawable() {
        assertFalse(SystemUiHook.needsSwap(animated, animated));
    }

    @Test
    public void neverSwapsToNull() {
        assertFalse(SystemUiHook.needsSwap(stock, null));
        assertFalse(SystemUiHook.needsSwap(null, null));
    }

    @Test
    public void swapsWhenNothingShowingYet() {
        assertTrue(SystemUiHook.needsSwap(null, animated));
    }
}
