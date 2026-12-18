package com.starboii.motionart;

/**
 * One-way signal from the companion bridge to the SystemUI hook that a
 * new artwork payload is available to pull. Carries no artwork bytes:
 * payloads still travel through fetchLatest (inline or SharedMemory).
 */
interface IMotionArtArtworkCallback {
    oneway void onArtworkPublished(long generation, String trackKey);
}
