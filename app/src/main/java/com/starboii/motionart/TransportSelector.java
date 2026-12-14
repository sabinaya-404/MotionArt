package com.starboii.motionart;

/**
 * Chooses the IPC transport for a payload by size. Binder transactions
 * fail around 1 MB total, so anything over the envelope's Binder-safe
 * cap must travel via shared memory instead of inline bytes.
 */
final class TransportSelector {

    private TransportSelector() {
    }

    static boolean useSharedMemory(int payloadBytes) {
        return payloadBytes > PayloadEnvelope.MAX_PAYLOAD_BYTES;
    }
}
