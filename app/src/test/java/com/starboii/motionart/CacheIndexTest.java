package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class CacheIndexTest {

    private static CacheIndex.Entry entry(String name, long size, long stored, long accessed) {
        return new CacheIndex.Entry(name, size, stored, accessed);
    }

    @Test
    public void putGetAndTotalAccounting() {
        CacheIndex index = new CacheIndex(1_000, 10_000);
        index.put(entry("a.enc", 100, 0, 0));
        index.put(entry("b.enc", 250, 0, 0));
        assertEquals(2, index.size());
        assertEquals(350, index.totalBytes());
        assertEquals(100, index.get("a.enc").sizeBytes);
    }

    @Test
    public void replaceSameFileUpdatesSizeNotCount() {
        CacheIndex index = new CacheIndex(1_000, 10_000);
        index.put(entry("a.enc", 100, 0, 0));
        index.put(entry("a.enc", 300, 5, 5));
        assertEquals(1, index.size());
        assertEquals(300, index.totalBytes());
    }

    @Test
    public void evictsLeastRecentlyUsedFirstUntilWithinLimit() {
        CacheIndex index = new CacheIndex(300, 10_000);
        index.put(entry("old.enc", 200, 0, 0));
        index.put(entry("mid.enc", 200, 0, 10));
        index.put(entry("new.enc", 200, 0, 20));
        assertEquals(List.of("old.enc", "mid.enc"), index.planEviction());
    }

    @Test
    public void touchProtectsFromEviction() {
        CacheIndex index = new CacheIndex(300, 10_000);
        index.put(entry("a.enc", 200, 0, 0));
        index.put(entry("b.enc", 200, 0, 10));
        index.touch("a.enc", 99);
        assertEquals(List.of("b.enc"), index.planEviction());
    }

    @Test
    public void expiryUsesStoredTimeAndTtlBoundary() {
        CacheIndex index = new CacheIndex(1_000, 100);
        index.put(entry("a.enc", 10, 50, 90));
        assertTrue(index.planExpiry(150).isEmpty());       // age == ttl, still valid
        assertEquals(List.of("a.enc"), index.planExpiry(151)); // age > ttl, expired
    }

    @Test
    public void serializationRoundTrips() {
        CacheIndex index = new CacheIndex(1_000, 10_000);
        index.put(entry("a.enc", 111, 7, 8));
        index.put(new CacheIndex.Entry("b.enc", 222, 9, 10));

        String serialized = index.serialize();
        // Track keys are no longer stored in the index (privacy): the
        // serialized form must not contain a track identity field.
        assertEquals(4, serialized.split("\n")[0].split("\\|", -1).length);

        CacheIndex restored = CacheIndex.deserialize(serialized, 1_000, 10_000);
        assertEquals(2, restored.size());
        assertEquals(333, restored.totalBytes());
        assertEquals(222, restored.get("b.enc").sizeBytes);
        assertEquals(8, restored.get("a.enc").lastAccessMs);
    }

    @Test
    public void legacyFiveFieldLinesStillParse() {
        // Legacy format: base64(file) | base64(trackKey) | size | stored | accessed
        String legacy = java.util.Base64.getEncoder().encodeToString(
                        "a.enc".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                + "|" + java.util.Base64.getEncoder().encodeToString(
                        "secret track".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                + "|111|7|8";
        CacheIndex restored = CacheIndex.deserialize(legacy, 1_000, 10_000);
        assertEquals(1, restored.size());
        assertEquals(111, restored.get("a.enc").sizeBytes);
        assertEquals(7, restored.get("a.enc").storedAtMs);
        assertEquals(8, restored.get("a.enc").lastAccessMs);
    }
}
