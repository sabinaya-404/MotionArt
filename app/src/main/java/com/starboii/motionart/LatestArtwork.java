package com.starboii.motionart;

/** In-memory holder for the newest validated artwork payload. Companion process only. */
final class LatestArtwork {

    private static final GenerationGuard GUARD = new GenerationGuard();
    private static volatile PayloadEnvelope latest;

    private LatestArtwork() {
    }

    /** Stores the envelope if its generation is newer than the current one. */
    static synchronized boolean put(PayloadEnvelope envelope) {
        if (envelope == null || !GUARD.tryAccept(envelope.generation)) return false;
        latest = envelope;
        return true;
    }

    static PayloadEnvelope get() {
        return latest;
    }

    /** Session ended: nothing is current any more. */
    static synchronized void clear() {
        latest = null;
        GUARD.reset();
    }
}
