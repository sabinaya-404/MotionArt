package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FetchRetryPolicyTest {

    @Test
    public void neverFailedTrackSchedulesImmediately() {
        assertTrue(FetchRetryPolicy.shouldSchedule(null, 0, 0, 1_000));
    }

    @Test
    public void transientDelaysDoubleUntilTheCap() {
        assertEquals(30_000L,
                FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.TRANSIENT, 1));
        assertEquals(60_000L,
                FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.TRANSIENT, 2));
        assertEquals(120_000L,
                FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.TRANSIENT, 3));
        assertEquals(240_000L,
                FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.TRANSIENT, 4));
        assertEquals(FetchRetryPolicy.MAX_DELAY_MS,
                FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.TRANSIENT, 9));
    }

    @Test
    public void transcodeFailuresUseTheTransientBackoff() {
        assertEquals(FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.TRANSIENT, 2),
                FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.TRANSCODE_FAILED, 2));
    }

    @Test
    public void noEntryWaitsForTheManifestWindow() {
        assertEquals(FetchRetryPolicy.NO_ENTRY_DELAY_MS,
                FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.NO_ENTRY, 1));
        assertEquals(FetchRetryPolicy.NO_ENTRY_DELAY_MS,
                FetchRetryPolicy.retryDelayMs(FetchRetryPolicy.Kind.NO_ENTRY, 7));
    }

    @Test
    public void scheduleWaitsUntilTheRetryTime() {
        long next = 60_000;
        assertFalse(FetchRetryPolicy.shouldSchedule(
                FetchRetryPolicy.Kind.TRANSIENT, 1, next, next - 1));
        assertTrue(FetchRetryPolicy.shouldSchedule(
                FetchRetryPolicy.Kind.TRANSIENT, 1, next, next));
    }

    @Test
    public void transientAttemptsAreBounded() {
        long now = 100_000;
        assertTrue(FetchRetryPolicy.shouldSchedule(
                FetchRetryPolicy.Kind.TRANSIENT,
                FetchRetryPolicy.MAX_ATTEMPTS - 1, 0, now));
        assertFalse(FetchRetryPolicy.shouldSchedule(
                FetchRetryPolicy.Kind.TRANSIENT,
                FetchRetryPolicy.MAX_ATTEMPTS, 0, now));
        assertFalse(FetchRetryPolicy.shouldSchedule(
                FetchRetryPolicy.Kind.TRANSCODE_FAILED,
                FetchRetryPolicy.MAX_ATTEMPTS, 0, now));
    }

    @Test
    public void noEntryStaysRetryableAfterItsWindow() {
        long now = 100_000;
        assertFalse(FetchRetryPolicy.shouldSchedule(
                FetchRetryPolicy.Kind.NO_ENTRY, 3, now + 1, now));
        assertTrue(FetchRetryPolicy.shouldSchedule(
                FetchRetryPolicy.Kind.NO_ENTRY, 3, now, now));
        assertTrue(FetchRetryPolicy.shouldSchedule(
                FetchRetryPolicy.Kind.NO_ENTRY, 99, now, now));
    }
}
