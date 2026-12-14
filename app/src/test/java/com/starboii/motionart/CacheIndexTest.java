package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class CacheIndexTest {

    private static CacheIndex.Entry entry(String name, long size, long stored, long accessed) {
        return new CacheIndex.Entry(name, "track-" + name, size, stored, accessed);
    }

    @Test
    public void putGetAndTotalAccounting() {
        CacheIndex index = new CacheIndex(1_000, 10_000);
        index.put(entry("a.enc", 100, 0, 0));
        index.put(entry("b.enc", 250, 0, 0));
        assertEquals(2, index.size());
        assertEquals(350, index.totalBytes());
        assertEquals("track-a.enc", index.get("a.enc").trackKey);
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
    public void newestIsMostRecentlyAccessed() {
        CacheIndex index = new CacheIndex(1_000, 10_000);
        assertNull(index.newest());
        index.put(entry("a.enc", 10, 0, 5));
        index.put(entry("b.enc", 10, 0, 9));
        assertEquals("b.enc", index.newest().fileName);
        index.touch("a.enc", 20);
        assertEquals("a.enc", index.newest().fileName);
    }

    @Test
    public void serializationRoundTrips() {
        CacheIndex index = new CacheIndex(1_000, 10_000);
        index.put(entry("a.enc", 111, 7, 8));
        index.put(new CacheIndex.Entry("b.enc", "track with | pipe", 222, 9, 10));

        CacheIndex restored = CacheIndex.deserialize(index.serialize(), 1_000, 10_000);
        assertEquals(2, restored.size());
        assertEquals(333, restored.totalBytes());
        assertEquals("track with | pipe", restored.get("b.enc").trackKey);
        assertEquals(8, restored.get("a.enc").lastAccessMs);
    }
}
