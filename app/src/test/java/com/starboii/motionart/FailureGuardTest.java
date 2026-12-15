package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

public class FailureGuardTest {

    @Before
    public void setUp() {
        FailureGuard.resetForTest();
    }

    @Test
    public void notDisabledBeforeLimit() {
        for (int i = 0; i < FailureGuard.MAX_RUNTIME_FAILURES_PER_HOOK - 1; i++) {
            assertFalse(FailureGuard.recordFailure("hook-a"));
        }
        assertFalse(FailureGuard.isDisabled("hook-a"));
    }

    @Test
    public void tripsExactlyAtLimit() {
        boolean tripped = false;
        for (int i = 0; i < FailureGuard.MAX_RUNTIME_FAILURES_PER_HOOK; i++) {
            tripped = FailureGuard.recordFailure("hook-a");
        }
        assertTrue(tripped);
        assertTrue(FailureGuard.isDisabled("hook-a"));
    }

    @Test
    public void staysDisabledAndTripsOnlyOnce() {
        for (int i = 0; i < FailureGuard.MAX_RUNTIME_FAILURES_PER_HOOK; i++) {
            FailureGuard.recordFailure("hook-a");
        }
        assertFalse(FailureGuard.recordFailure("hook-a"));
        assertTrue(FailureGuard.isDisabled("hook-a"));
    }

    @Test
    public void failureCountTracksAndResets() {
        assertEquals(0, FailureGuard.failureCount("hook-a"));
        FailureGuard.recordFailure("hook-a");
        FailureGuard.recordFailure("hook-a");
        assertEquals(2, FailureGuard.failureCount("hook-a"));
        FailureGuard.resetForTest();
        assertEquals(0, FailureGuard.failureCount("hook-a"));
    }

    @Test
    public void hooksAreIndependent() {
        for (int i = 0; i < FailureGuard.MAX_RUNTIME_FAILURES_PER_HOOK; i++) {
            FailureGuard.recordFailure("hook-a");
        }
        assertTrue(FailureGuard.isDisabled("hook-a"));
        assertFalse(FailureGuard.isDisabled("hook-b"));
        assertFalse(FailureGuard.recordFailure("hook-b"));
    }
}
