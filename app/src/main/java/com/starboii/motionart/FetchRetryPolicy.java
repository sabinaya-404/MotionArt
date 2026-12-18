package com.starboii.motionart;

/**
 * When a failed live-artwork fetch may be retried for the same track.
 * Pure timing logic so the publisher's retry behavior is unit-testable
 * without Android or network. A track with no community entry is a
 * stable answer (retry only after the manifest TTL), while download
 * and transcode failures are usually transient and back off quickly.
 */
final class FetchRetryPolicy {

    enum Kind {
        /** No matching entry in the community index. */
        NO_ENTRY,
        /** Manifest, download, or other transient failure. */
        TRANSIENT,
        /** The clip downloaded but would not transcode. */
        TRANSCODE_FAILED
    }

    static final long NO_ENTRY_DELAY_MS = 30L * 60 * 1000;
    static final long TRANSIENT_BASE_DELAY_MS = 30_000L;
    static final long MAX_DELAY_MS = 5L * 60 * 1000;
    /** Total failed attempts (initial try included) before giving up. */
    static final int MAX_ATTEMPTS = 5;

    private FetchRetryPolicy() {
    }

    /** Delay before the next attempt after {@code failures} failures. */
    static long retryDelayMs(Kind kind, int failures) {
        if (kind == Kind.NO_ENTRY) return NO_ENTRY_DELAY_MS;
        if (failures < 1) failures = 1;
        long delay = TRANSIENT_BASE_DELAY_MS;
        for (int i = 1; i < failures && delay < MAX_DELAY_MS; i++) {
            delay = Math.min(MAX_DELAY_MS, delay * 2);
        }
        return delay;
    }

    /** True when a fetch for the track may be scheduled now. */
    static boolean shouldSchedule(Kind failureKind, int failures,
                                  long nextAttemptAtMs, long nowMs) {
        if (failureKind == null) return true;
        if (nowMs < nextAttemptAtMs) return false;
        return failureKind == Kind.NO_ENTRY || failures < MAX_ATTEMPTS;
    }
}
