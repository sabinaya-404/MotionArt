package com.starboii.motionart;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * Encrypted on-disk artwork cache in app-private, no-backup storage.
 *
 * Writes go through a temp file plus rename. Reads decrypt and
 * re-validate; any corruption removes the entry and reports a miss.
 * Limits here are the current defaults (see {@link #MAX_TOTAL_BYTES} and
 * {@link #TTL_MS}), not user settings.
 */
final class ArtworkCache {

    private static final String TAG = "MotionArtCache";
    private static final String DIR_NAME = "artwork-cache";
    private static final String INDEX_NAME = "index.txt";

    /** Variant name of the baked animation; versioned to force re-bakes. */
    static final String BAKED_VARIANT = "baked-v2";

    /** Variant name of the genuine live-artwork clip (transcoded GIF). */
    static final String LIVE_VARIANT = "live-v10";

    static final long MAX_TOTAL_BYTES = 64L * 1024 * 1024;
    static final long TTL_MS = 30L * 24 * 60 * 60 * 1000;

    private final File dir;
    private final ArtworkCipher cipher = new KeystoreCipher();
    private final CacheIndex index;

    private static volatile ArtworkCache instance;

    /** Single shared instance per process, so the in-memory index stays coherent. */
    static ArtworkCache getInstance(Context context) {
        ArtworkCache local = instance;
        if (local != null) return local;
        synchronized (ArtworkCache.class) {
            if (instance == null) {
                instance = new ArtworkCache(context.getApplicationContext());
            }
            return instance;
        }
    }

    private ArtworkCache(Context context) {
        dir = new File(context.getNoBackupFilesDir(), DIR_NAME);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        CacheIndex loaded = loadIndex();
        if (loaded != null) {
            index = loaded;
        } else {
            // Index missing/corrupt while entries exist: rebuild from the
            // plaintext entry headers instead of sweeping the whole cache.
            index = rebuildIndex();
            persistIndex();
        }
        sweepOrphans();
    }

    /** Deletes entry files the index does not know (lost-index leftovers). */
    private void sweepOrphans() {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = f.getName();
            boolean keep = name.equals(INDEX_NAME)
                    || (name.endsWith(".enc") && index.get(name) != null);
            if (!keep) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    synchronized PayloadEnvelope put(PayloadEnvelope env) throws Exception {
        return putAt(env, env.trackKey);
    }

    /**
     * Stores a derived rendition (for example the baked animation) beside
     * the track's main entry. The envelope keeps the real track key so
     * SystemUI's track validation is unchanged; only the file name differs.
     */
    synchronized PayloadEnvelope putVariant(PayloadEnvelope env, String variant)
            throws Exception {
        return putAt(env, env.trackKey + "|" + variant);
    }

    synchronized PayloadEnvelope getVariant(String trackKey, String variant) {
        return getAt(trackKey, trackKey + "|" + variant);
    }

    private PayloadEnvelope putAt(PayloadEnvelope env, String storageKey) throws Exception {
        String fileName = CacheEntryCodec.fileNameFor(storageKey);
        byte[] encoded = CacheEntryCodec.encode(env, cipher);
        File temp = new File(dir, fileName + ".tmp");
        File target = new File(dir, fileName);
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(encoded);
            out.flush();
        }
        if (!temp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            throw new java.io.IOException("cache rename failed for " + fileName);
        }
        long now = System.currentTimeMillis();
        index.put(new CacheIndex.Entry(fileName, encoded.length, now, now));
        maintain(now);
        persistIndex();
        return env;
    }

    synchronized PayloadEnvelope get(String trackKey) {
        return getAt(trackKey, trackKey);
    }

    private PayloadEnvelope getAt(String expectedTrackKey, String storageKey) {
        String fileName = CacheEntryCodec.fileNameFor(storageKey);
        CacheIndex.Entry entry = index.get(fileName);
        if (entry == null) return null;

        long now = System.currentTimeMillis();
        if (now - entry.storedAtMs > TTL_MS) {
            deleteEntry(fileName);
            persistIndex();
            return null;
        }
        try {
            byte[] encoded = Files.readAllBytes(new File(dir, fileName).toPath());
            PayloadEnvelope env = CacheEntryCodec.decode(encoded, cipher);
            if (!env.trackKey.equals(expectedTrackKey)) {
                Log.w(TAG, "cache entry track mismatch, deleting: " + fileName);
                deleteEntry(fileName);
                persistIndex();
                return null;
            }
            // Touch in memory only: rewriting the whole index on every
            // read is wasted I/O. The access time reaches disk on the next
            // write/delete persist; eviction order after a restart may be
            // slightly stale, which is harmless for LRU at this scale.
            index.touch(fileName, now);
            return env;
        } catch (Exception e) {
            if (isAuthenticationFailure(e) || e instanceof java.io.IOException) {
                Log.w(TAG, "cache entry unreadable, deleting: " + fileName, e);
                deleteEntry(fileName);
                persistIndex();
            } else {
                // Transient failure (e.g. keystore unavailable): keep the
                // entry so a later read can still succeed.
                Log.w(TAG, "cache entry temporarily unreadable, keeping: " + fileName, e);
            }
            return null;
        }
    }

    /**
     * Best cached entry for one specific track: its live artwork when
     * present, else its baked animation, else its static cover. Used to warm the bridge slot
     * after a companion restart, where the track must come from the live
     * session, never from whichever entry was accessed most recently.
     */
    synchronized PayloadEnvelope getBestForTrack(String trackKey) {
        if (trackKey == null) return null;
        PayloadEnvelope live = getVariant(trackKey, LIVE_VARIANT);
        if (live != null && PayloadEnvelope.FORMAT_GIF.equals(live.format)) return live;
        PayloadEnvelope baked = getVariant(trackKey, BAKED_VARIANT);
        if (baked != null && PayloadEnvelope.FORMAT_GIF.equals(baked.format)) return baked;
        return get(trackKey);
    }

    private void maintain(long now) {
        deleteAll(index.planExpiry(now));
        deleteAll(index.planEviction());
    }

    private void deleteAll(List<String> fileNames) {
        for (String fileName : fileNames) {
            deleteEntry(fileName);
        }
    }

    private void deleteEntry(String fileName) {
        //noinspection ResultOfMethodCallIgnored
        new File(dir, fileName).delete();
        index.remove(fileName);
    }

    private static boolean isAuthenticationFailure(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof javax.crypto.AEADBadTagException
                    || c instanceof javax.crypto.BadPaddingException) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the stored index, an empty index only when no index and no
     * entries exist, or null when the index is missing/corrupt but entry
     * files remain (the caller then rebuilds instead of sweeping).
     */
    private CacheIndex loadIndex() {
        File indexFile = new File(dir, INDEX_NAME);
        try {
            if (!indexFile.isFile()) {
                return hasEntryFiles()
                        ? null
                        : new CacheIndex(MAX_TOTAL_BYTES, TTL_MS);
            }
            String data = new String(Files.readAllBytes(indexFile.toPath()),
                    StandardCharsets.UTF_8);
            return CacheIndex.deserialize(data, MAX_TOTAL_BYTES, TTL_MS);
        } catch (Exception e) {
            Log.w(TAG, "cache index unreadable, will rebuild from entry headers", e);
            return null;
        }
    }

    private boolean hasEntryFiles() {
        File[] files = dir.listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (f.getName().endsWith(".enc")) return true;
        }
        return false;
    }

    /** Rebuilds an index from each entry file's plaintext header. */
    private CacheIndex rebuildIndex() {
        CacheIndex rebuilt = new CacheIndex(MAX_TOTAL_BYTES, TTL_MS);
        File[] files = dir.listFiles();
        if (files == null) return rebuilt;
        for (File f : files) {
            if (!f.getName().endsWith(".enc")) continue;
            try {
                byte[] encoded = Files.readAllBytes(f.toPath());
                CacheEntryCodec.Header header = CacheEntryCodec.readHeader(encoded);
                long mtime = f.lastModified();
                rebuilt.put(new CacheIndex.Entry(f.getName(),
                        f.length(), mtime, mtime));
            } catch (Exception e) {
                Log.w(TAG, "cache entry header unreadable, will sweep: " + f.getName(), e);
            }
        }
        Log.i(TAG, "cache index rebuilt with " + rebuilt.size() + " entries");
        return rebuilt;
    }

    private void persistIndex() {
        File temp = new File(dir, INDEX_NAME + ".tmp");
        File target = new File(dir, INDEX_NAME);
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(index.serialize().getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Exception e) {
            Log.w(TAG, "cache index persist failed: " + e);
            return;
        }
        // rename(2) replaces the destination atomically on Android; only
        // fall back to delete-then-rename if the platform refuses.
        if (!temp.renameTo(target)) {
            if (target.delete()) {
                //noinspection ResultOfMethodCallIgnored
                temp.renameTo(target);
            } else {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                Log.w(TAG, "cache index persist failed: rename refused");
            }
        }
    }
}
