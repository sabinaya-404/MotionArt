package com.starboii.motionart;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GenerationGuardTest {

    @Test
    public void acceptsIncreasingGenerations() {
        GenerationGuard guard = new GenerationGuard();
        assertTrue(guard.tryAccept(1));
        assertTrue(guard.tryAccept(2));
        assertFalse(guard.tryAccept(2));
    }

    @Test
    public void resetAllowsGenerationsAgain() {
        GenerationGuard guard = new GenerationGuard();
        assertTrue(guard.tryAccept(9));
        guard.reset();
        assertTrue(guard.tryAccept(1));
    }

    @Test
    public void rejectsStaleAndDuplicateGenerations() {
        GenerationGuard guard = new GenerationGuard();
        assertTrue(guard.tryAccept(5));
        assertFalse(guard.tryAccept(5));
        assertFalse(guard.tryAccept(4));
        assertFalse(guard.tryAccept(0));
        assertTrue(guard.tryAccept(6));
    }
}
