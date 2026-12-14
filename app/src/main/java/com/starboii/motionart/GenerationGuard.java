package com.starboii.motionart;

/**
 * Monotonic generation check. Only payloads newer than everything seen
 * so far are accepted, so a slow fetch for a previous track can never
 * overwrite the current track's artwork.
 */
final class GenerationGuard {

    private long lastSeen;

    synchronized boolean tryAccept(long generation) {
        if (generation <= lastSeen) return false;
        lastSeen = generation;
        return true;
    }

    synchronized long lastSeen() {
        return lastSeen;
    }
}
