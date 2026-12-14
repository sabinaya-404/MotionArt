package com.starboii.motionart;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure bookkeeping for the artwork cache: which entries exist, how large
 * they are, when they were stored and last used. No Android APIs and no
 * clock of its own; callers pass the current time, which keeps every rule
 * unit-testable.
 */
final class CacheIndex {

    static final class Entry {
        final String fileName;
        final String trackKey;
        final long sizeBytes;
        final long storedAtMs;
        long lastAccessMs;

        Entry(String fileName, String trackKey, long sizeBytes,
              long storedAtMs, long lastAccessMs) {
            this.fileName = fileName;
            this.trackKey = trackKey;
            this.sizeBytes = sizeBytes;
            this.storedAtMs = storedAtMs;
            this.lastAccessMs = lastAccessMs;
        }
    }

    private final long maxTotalBytes;
    private final long ttlMs;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private long totalBytes;

    CacheIndex(long maxTotalBytes, long ttlMs) {
        this.maxTotalBytes = maxTotalBytes;
        this.ttlMs = ttlMs;
    }

    synchronized void put(Entry entry) {
        Entry previous = entries.put(entry.fileName, entry);
        if (previous != null) totalBytes -= previous.sizeBytes;
        totalBytes += entry.sizeBytes;
    }

    synchronized Entry get(String fileName) {
        return entries.get(fileName);
    }

    synchronized void touch(String fileName, long nowMs) {
        Entry entry = entries.get(fileName);
        if (entry != null) entry.lastAccessMs = nowMs;
    }

    synchronized void remove(String fileName) {
        Entry removed = entries.remove(fileName);
        if (removed != null) totalBytes -= removed.sizeBytes;
    }

    synchronized int size() {
        return entries.size();
    }

    synchronized long totalBytes() {
        return totalBytes;
    }

    /** Entry with the most recent access time, or null when empty. */
    synchronized Entry newest() {
        Entry best = null;
        for (Entry e : entries.values()) {
            if (best == null || e.lastAccessMs >= best.lastAccessMs) best = e;
        }
        return best;
    }

    /**
     * File names to evict, least recently used first, until the total is
     * within the limit. The just-accessed entries sort last, so they are
     * the last candidates.
     */
    synchronized List<String> planEviction() {
        List<Entry> sorted = new ArrayList<>(entries.values());
        sorted.sort((a, b) -> Long.compare(a.lastAccessMs, b.lastAccessMs));
        List<String> evict = new ArrayList<>();
        long projected = totalBytes;
        for (Entry e : sorted) {
            if (projected <= maxTotalBytes) break;
            evict.add(e.fileName);
            projected -= e.sizeBytes;
        }
        return evict;
    }

    /** File names whose stored age exceeds the TTL at {@code nowMs}. */
    synchronized List<String> planExpiry(long nowMs) {
        List<String> expired = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (nowMs - e.storedAtMs > ttlMs) expired.add(e.fileName);
        }
        return expired;
    }

    synchronized String serialize() {
        StringBuilder sb = new StringBuilder();
        Base64.Encoder encoder = Base64.getEncoder();
        for (Entry e : entries.values()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(encoder.encodeToString(e.fileName.getBytes(StandardCharsets.UTF_8)))
                    .append('|')
                    .append(encoder.encodeToString(e.trackKey.getBytes(StandardCharsets.UTF_8)))
                    .append('|').append(e.sizeBytes)
                    .append('|').append(e.storedAtMs)
                    .append('|').append(e.lastAccessMs);
        }
        return sb.toString();
    }

    static CacheIndex deserialize(String data, long maxTotalBytes, long ttlMs) {
        CacheIndex index = new CacheIndex(maxTotalBytes, ttlMs);
        if (data == null || data.isBlank()) return index;
        Base64.Decoder decoder = Base64.getDecoder();
        for (String line : data.split("\n")) {
            if (line.isBlank()) continue;
            String[] parts = line.split("\\|", -1);
            if (parts.length != 5) {
                throw new IllegalArgumentException("malformed index line");
            }
            String fileName = new String(decoder.decode(parts[0]), StandardCharsets.UTF_8);
            String trackKey = new String(decoder.decode(parts[1]), StandardCharsets.UTF_8);
            index.put(new Entry(fileName, trackKey,
                    Long.parseLong(parts[2]),
                    Long.parseLong(parts[3]),
                    Long.parseLong(parts[4])));
        }
        return index;
    }

    /** Snapshot for tests and debugging; not used for persistence. */
    synchronized List<Entry> entriesSnapshot() {
        List<Entry> list = new ArrayList<>(entries.values());
        Collections.reverse(list);
        return list;
    }
}
