package com.starboii.motionart;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * One artwork payload travelling from companion to SystemUI.
 *
 * Pure data plus validation, with no Android types, so the rules are
 * unit-testable off-device. Wire format is a later concern; this class
 * only defines what a valid payload is.
 */
final class PayloadEnvelope {

    /**
     * Hard sanity bound for any payload. Payloads above BINDER_SAFE_BYTES
     * travel via shared memory, never as inline Binder bytes.
     */
    static final int MAX_PAYLOAD_BYTES = 16 * 1024 * 1024;

    /** Largest payload marshalled inline in a Binder transaction. */
    static final int BINDER_SAFE_BYTES = 900_000;

    static final String FORMAT_GIF = "image/gif";
    static final String FORMAT_JPEG = "image/jpeg";

    final long generation;
    final String trackKey;
    final String format;
    final byte[] data;

    private PayloadEnvelope(long generation, String trackKey, String format, byte[] data) {
        this.generation = generation;
        this.trackKey = trackKey;
        this.format = format;
        this.data = data;
    }

    /** Returns a validated envelope, or throws IllegalArgumentException. */
    static PayloadEnvelope create(long generation, String trackKey, String format, byte[] data) {
        if (generation <= 0) {
            throw new IllegalArgumentException("generation must be positive: " + generation);
        }
        if (trackKey == null || trackKey.isBlank()) {
            throw new IllegalArgumentException("trackKey must not be blank");
        }
        if (format == null || format.isBlank()) {
            throw new IllegalArgumentException("format must not be blank");
        }
        if (data == null || data.length == 0) {
            throw new IllegalArgumentException("data must not be empty");
        }
        if (data.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("data too large: " + data.length);
        }
        if (FORMAT_GIF.equals(format)) {
            requireGifHeader(data);
        } else if (FORMAT_JPEG.equals(format)) {
            requireJpegHeader(data);
        } else {
            throw new IllegalArgumentException("unsupported format: " + format);
        }
        return new PayloadEnvelope(generation, trackKey, format, Arrays.copyOf(data, data.length));
    }

    static boolean hasJpegHeader(byte[] data) {
        return data != null && data.length >= 3
                && (data[0] & 0xFF) == 0xFF
                && (data[1] & 0xFF) == 0xD8
                && (data[2] & 0xFF) == 0xFF;
    }

    private static void requireJpegHeader(byte[] data) {
        if (!hasJpegHeader(data)) {
            throw new IllegalArgumentException("data is not a JPEG (bad header)");
        }
    }

    private static void requireGifHeader(byte[] data) {
        byte[] header = "GIF8".getBytes(StandardCharsets.US_ASCII);
        if (data.length < header.length) {
            throw new IllegalArgumentException("data too short for GIF header");
        }
        for (int i = 0; i < header.length; i++) {
            if (data[i] != header[i]) {
                throw new IllegalArgumentException("data is not a GIF (bad header)");
            }
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PayloadEnvelope other)) return false;
        return generation == other.generation
                && trackKey.equals(other.trackKey)
                && format.equals(other.format)
                && Arrays.equals(data, other.data);
    }

    @Override
    public int hashCode() {
        int h = Long.hashCode(generation);
        h = 31 * h + trackKey.hashCode();
        h = 31 * h + format.hashCode();
        h = 31 * h + Arrays.hashCode(data);
        return h;
    }
}
