package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class PayloadHashTest {

    @Test
    public void emptyInputMatchesKnownSha256Vector() {
        assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                PayloadHash.sha256Hex(new byte[0]));
    }

    @Test
    public void deterministicForSameBytes() {
        byte[] data = "GIF89a synthetic".getBytes(StandardCharsets.US_ASCII);
        assertEquals(PayloadHash.sha256Hex(data), PayloadHash.sha256Hex(data.clone()));
    }

    @Test
    public void differsForDifferentBytes() {
        assertNotEquals(PayloadHash.sha256Hex(new byte[]{1}),
                PayloadHash.sha256Hex(new byte[]{2}));
    }
}
