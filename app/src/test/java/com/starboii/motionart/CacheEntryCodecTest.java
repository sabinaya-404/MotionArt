package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class CacheEntryCodecTest {

    private static PayloadEnvelope sample(long generation) {
        byte[] gif = "GIF89a synthetic cache payload".getBytes(StandardCharsets.US_ASCII);
        return PayloadEnvelope.create(generation, "track-a", PayloadEnvelope.FORMAT_GIF, gif);
    }

    @Test
    public void roundTripRestoresEnvelope() throws Exception {
        ArtworkCipher cipher = new ArtworkCipherTest.JceCipher();
        PayloadEnvelope original = sample(42);
        byte[] encoded = CacheEntryCodec.encode(original, cipher);
        assertEquals(original, CacheEntryCodec.decode(encoded, cipher));
    }

    @Test
    public void encodedBytesDoNotContainPlaintextArtwork() throws Exception {
        ArtworkCipher cipher = new ArtworkCipherTest.JceCipher();
        byte[] encoded = CacheEntryCodec.encode(sample(1), cipher);
        String asText = new String(encoded, StandardCharsets.ISO_8859_1);
        assertFalse(asText.contains("synthetic cache payload")); // header is identity only
    }

    @Test
    public void tamperedEntryFailsDecoding() throws Exception {
        ArtworkCipher cipher = new ArtworkCipherTest.JceCipher();
        byte[] encoded = CacheEntryCodec.encode(sample(1), cipher);
        encoded[encoded.length - 1] ^= 0x01;
        byte[] tampered = encoded;
        assertThrows(Exception.class, () -> CacheEntryCodec.decode(tampered, cipher));
    }

    @Test
    public void unknownVersionIsRejected() throws Exception {
        ArtworkCipher cipher = new ArtworkCipherTest.JceCipher();
        byte[] encoded = CacheEntryCodec.encode(sample(1), cipher);
        encoded[0] = 99;
        assertThrows(Exception.class, () -> CacheEntryCodec.decode(encoded, cipher));
    }

    @Test
    public void truncatedEntryIsRejected() throws Exception {
        ArtworkCipher cipher = new ArtworkCipherTest.JceCipher();
        byte[] encoded = CacheEntryCodec.encode(sample(1), cipher);
        byte[] truncated = new byte[5];
        System.arraycopy(encoded, 0, truncated, 0, truncated.length);
        assertThrows(Exception.class, () -> CacheEntryCodec.decode(truncated, cipher));
    }

    @Test
    public void swappingTrackKeyInHeaderFailsAuthentication() throws Exception {
        ArtworkCipher cipher = new ArtworkCipherTest.JceCipher();
        byte[] encoded = CacheEntryCodec.encode(sample(1), cipher);
        // Header layout: version(1) + generation(8) + trackLen(2) + trackKey.
        // Rewrite "track-a" to "track-b": AAD must reject the moved ciphertext.
        int trackOffset = 1 + 8 + 2;
        encoded[trackOffset + 6] = (byte) 'b';
        assertThrows(Exception.class, () -> CacheEntryCodec.decode(encoded, cipher));
    }

    @Test
    public void headerParsesWithoutDecrypting() throws Exception {
        ArtworkCipher cipher = new ArtworkCipherTest.JceCipher();
        byte[] encoded = CacheEntryCodec.encode(sample(7), cipher);
        CacheEntryCodec.Header header = CacheEntryCodec.readHeader(encoded);
        assertEquals(7, header.generation());
        assertEquals("track-a", header.trackKey());
        assertEquals(PayloadEnvelope.FORMAT_GIF, header.format());
        assertTrue(header.headerLength() > 0 && header.headerLength() < encoded.length);
        assertThrows(Exception.class, () -> CacheEntryCodec.readHeader(new byte[3]));
    }

    @Test
    public void fileNameIsHashOfTrackKey() {
        String name = CacheEntryCodec.fileNameFor("track-a");
        assertTrue(name.endsWith(".enc"));
        assertEquals(64 + 4, name.length());
        assertFalse(name.contains("track-a"));
        assertEquals(name, CacheEntryCodec.fileNameFor("track-a"));
        assertFalse(name.equals(CacheEntryCodec.fileNameFor("track-b")));
    }
}
