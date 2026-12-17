package com.starboii.motionart;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/**
 * On-disk format for one encrypted cache entry.
 *
 * Layout: [version=1][generation:8][trackKeyLen:2][trackKey][formatLen:2][format][encrypted bytes]
 * The header is plaintext (identity metadata); only artwork bytes are
 * encrypted, with AAD = trackKey + "|" + format so a ciphertext cannot be
 * moved onto a different track or format undetected.
 */
final class CacheEntryCodec {

    private static final int VERSION = 1;

    private CacheEntryCodec() {
    }

    static byte[] encode(PayloadEnvelope env, ArtworkCipher cipher)
            throws IOException, GeneralSecurityException {
        byte[] trackBytes = env.trackKey.getBytes(StandardCharsets.UTF_8);
        byte[] formatBytes = env.format.getBytes(StandardCharsets.UTF_8);
        if (trackBytes.length > 0xFFFF || formatBytes.length > 0xFFFF) {
            throw new IOException("header field too long");
        }
        byte[] encrypted = cipher.encrypt(env.data, aad(env.trackKey, env.format));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(VERSION);
        writeLong(out, env.generation);
        writeShort(out, trackBytes.length);
        out.write(trackBytes);
        writeShort(out, formatBytes.length);
        out.write(formatBytes);
        out.write(encrypted);
        return out.toByteArray();
    }

    /** Plaintext entry header (generation, track key, format, header size). */
    record Header(long generation, String trackKey, String format, int headerLength) {
    }

    /** Parses the plaintext header without decrypting the artwork bytes. */
    static Header readHeader(byte[] fileBytes) throws IOException {
        if (fileBytes == null || fileBytes.length < 1 + 8 + 2 + 2) {
            throw new IOException("entry too short");
        }
        int pos = 0;
        int version = fileBytes[pos++] & 0xFF;
        if (version != VERSION) {
            throw new IOException("unsupported entry version: " + version);
        }
        long generation = readLong(fileBytes, pos);
        pos += 8;
        int trackLen = readShort(fileBytes, pos);
        pos += 2;
        if (pos + trackLen + 2 > fileBytes.length) {
            throw new IOException("truncated track key");
        }
        String trackKey = new String(fileBytes, pos, trackLen, StandardCharsets.UTF_8);
        pos += trackLen;
        int formatLen = readShort(fileBytes, pos);
        pos += 2;
        if (pos + formatLen > fileBytes.length) {
            throw new IOException("truncated format");
        }
        String format = new String(fileBytes, pos, formatLen, StandardCharsets.UTF_8);
        pos += formatLen;
        return new Header(generation, trackKey, format, pos);
    }

    static PayloadEnvelope decode(byte[] fileBytes, ArtworkCipher cipher)
            throws IOException, GeneralSecurityException {
        Header header = readHeader(fileBytes);
        long generation = header.generation();
        String trackKey = header.trackKey();
        String format = header.format();

        byte[] encrypted = Arrays.copyOfRange(fileBytes, header.headerLength(), fileBytes.length);
        byte[] data = cipher.decrypt(encrypted, aad(trackKey, format));
        try {
            return PayloadEnvelope.create(generation, trackKey, format, data);
        } catch (IllegalArgumentException e) {
            throw new IOException("invalid envelope in entry", e);
        }
    }

    /** File name for a track: SHA-256 hex of the track key, no readable identity. */
    static String fileNameFor(String trackKey) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(trackKey.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString() + ".enc";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static byte[] aad(String trackKey, String format) {
        return (trackKey + "|" + format).getBytes(StandardCharsets.UTF_8);
    }

    private static void writeLong(ByteArrayOutputStream out, long v) {
        for (int shift = 56; shift >= 0; shift -= 8) {
            out.write((int) ((v >>> shift) & 0xFF));
        }
    }

    private static long readLong(byte[] b, int pos) {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            v = (v << 8) | (b[pos + i] & 0xFFL);
        }
        return v;
    }

    private static void writeShort(ByteArrayOutputStream out, int v) {
        out.write((v >>> 8) & 0xFF);
        out.write(v & 0xFF);
    }

    private static int readShort(byte[] b, int pos) {
        return ((b[pos] & 0xFF) << 8) | (b[pos + 1] & 0xFF);
    }
}
