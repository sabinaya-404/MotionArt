package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GenerationGuardTest {

    @Test
    public void acceptsIncreasingGenerations() {
        GenerationGuard guard = new GenerationGuard();
        assertTrue(guard.tryAccept(1));
        assertTrue(guard.tryAccept(2));
        assertEquals(2, guard.lastSeen());
    }

    @Test
    public void rejectsStaleAndDuplicateGenerations() {
        GenerationGuard guard = new GenerationGuard();
        assertTrue(guard.tryAccept(5));
        assertFalse(guard.tryAccept(5));
        assertFalse(guard.tryAccept(4));
        assertFalse(guard.tryAccept(0));
        assertEquals(5, guard.lastSeen());
    }
}
