package com.starboii.motionart;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class PayloadEnvelopeTest {

    private static byte[] gifBytes() {
        return "GIF89a synthetic test payload".getBytes(StandardCharsets.US_ASCII);
    }

    @Test
    public void acceptsValidGifPayloadAndCopiesBytes() {
        byte[] data = gifBytes();
        PayloadEnvelope env = PayloadEnvelope.create(7, "track-a", PayloadEnvelope.FORMAT_GIF, data);
        assertEquals(7, env.generation);
        assertEquals("track-a", env.trackKey);
        assertArrayEquals(data, env.data);
        data[0] = 'X';
        assertEquals('G', (char) env.data[0]); // defensive copy held
    }

    @Test
    public void rejectsNonPositiveGeneration() {
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(0, "t", PayloadEnvelope.FORMAT_GIF, gifBytes()));
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(-1, "t", PayloadEnvelope.FORMAT_GIF, gifBytes()));
    }

    @Test
    public void rejectsBlankTrackKeyAndFormat() {
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(1, "  ", PayloadEnvelope.FORMAT_GIF, gifBytes()));
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(1, "t", "", gifBytes()));
    }

    @Test
    public void rejectsEmptyAndOversizedData() {
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(1, "t", PayloadEnvelope.FORMAT_GIF, new byte[0]));
        byte[] big = new byte[PayloadEnvelope.MAX_PAYLOAD_BYTES + 1];
        System.arraycopy(gifBytes(), 0, big, 0, 4);
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(1, "t", PayloadEnvelope.FORMAT_GIF, big));
    }

    @Test
    public void acceptsJpegPayload() {
        byte[] jpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};
        PayloadEnvelope env = PayloadEnvelope.create(1, "t", PayloadEnvelope.FORMAT_JPEG, jpeg);
        assertEquals(PayloadEnvelope.FORMAT_JPEG, env.format);
    }

    @Test
    public void rejectsNonJpegDataForJpegFormat() {
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(1, "t", PayloadEnvelope.FORMAT_JPEG, gifBytes()));
    }

    @Test
    public void rejectsNonGifDataForGifFormat() {
        byte[] notGif = "PNG....".getBytes(StandardCharsets.US_ASCII);
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(1, "t", PayloadEnvelope.FORMAT_GIF, notGif));
    }

    @Test
    public void rejectsUnsupportedFormat() {
        assertThrows(IllegalArgumentException.class,
                () -> PayloadEnvelope.create(1, "t", "image/png", gifBytes()));
    }
}
