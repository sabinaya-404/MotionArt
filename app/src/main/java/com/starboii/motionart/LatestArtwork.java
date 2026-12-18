package com.starboii.motionart;

/** In-memory holder for the newest validated artwork payload. Companion process only. */
final class LatestArtwork {

    /** Notified after a payload is accepted, so the bridge can signal SystemUI. */
    interface Listener {
        void onPublished(long generation, String trackKey);
    }

    private static final GenerationGuard GUARD = new GenerationGuard();
    private static volatile PayloadEnvelope latest;
    private static volatile Listener listener;

    private LatestArtwork() {
    }

    static void setListener(Listener newListener) {
        listener = newListener;
    }

    /** Stores the envelope if its generation is newer than the current one. */
    static boolean put(PayloadEnvelope envelope) {
        Listener toNotify;
        synchronized (LatestArtwork.class) {
            if (envelope == null || !GUARD.tryAccept(envelope.generation)) return false;
            latest = envelope;
            toNotify = listener;
        }
        // Notify outside the lock: listeners may do binder work and must
        // never block or break the publish itself.
        if (toNotify != null) {
            try {
                toNotify.onPublished(envelope.generation, envelope.trackKey);
            } catch (Throwable ignored) {
            }
        }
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
