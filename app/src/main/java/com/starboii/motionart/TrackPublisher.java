package com.starboii.motionart;

import android.content.Context;
import android.util.Log;

import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Publishes artwork for a detected track into the bridge payload slot.
 *
 * Cache hit: republish cached bytes under a fresh generation.
 * Cache miss: publish the synthetic proof payload under the real track
 * key and cache it. Provider fetching replaces the miss path later.
 */
final class TrackPublisher {

    private static final String TAG = "MotionArt";

    private final Context context;
    private final ArtworkCache cache;
    private final GenerationCounter counter;
    private String lastPublishedKey;
    private String providerAttemptedKey;

    private final ExecutorService providerExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MotionArtProvider");
        t.setDaemon(true);
        return t;
    });

    TrackPublisher(Context context, ArtworkCache cache, GenerationCounter counter) {
        this.context = context;
        this.cache = cache;
        this.counter = counter;
    }

    synchronized void publishIfChanged(TrackIdentity identity) throws Exception {
        if (identity == null || identity.trackKey.equals(lastPublishedKey)) return;

        PayloadEnvelope cached = cache.get(identity.trackKey);
        long generation = counter.next();
        PayloadEnvelope toPublish;
        if (cached != null) {
            toPublish = PayloadEnvelope.create(
                    generation, identity.trackKey, cached.format, cached.data);
        } else {
            byte[] bytes;
            try (InputStream in = context.getResources()
                    .openRawResource(R.raw.synthetic_animation)) {
                bytes = in.readAllBytes();
            }
            toPublish = PayloadEnvelope.create(
                    generation, identity.trackKey, PayloadEnvelope.FORMAT_GIF, bytes);
            cache.put(toPublish);
        }
        boolean stored = LatestArtwork.put(toPublish);
        lastPublishedKey = identity.trackKey;
        Log.i(TAG, "published track key=" + identity.trackKey + " gen=" + generation
                + " fromCache=" + (cached != null) + " stored=" + stored);
        if (cached == null || !PayloadEnvelope.FORMAT_JPEG.equals(cached.format)) {
            // No entry yet, or the entry is the synthetic GIF placeholder:
            // a real cover may still be waiting upstream.
            scheduleProviderFetch(identity);
        }
    }

    private void scheduleProviderFetch(TrackIdentity identity) {
        if (identity.trackKey.equals(providerAttemptedKey)) return;
        providerAttemptedKey = identity.trackKey;
        providerExecutor.execute(() -> {
            try {
                byte[] jpeg = CoverArtProvider.fetchFrontCoverJpeg(identity);
                if (jpeg == null) {
                    Log.i(TAG, "provider: no verified cover for key=" + identity.trackKey);
                    return;
                }
                TrackIdentity nowCurrent = PlaybackListenerService.currentIdentity();
                if (nowCurrent == null || !nowCurrent.trackKey.equals(identity.trackKey)) {
                    // Track changed while fetching: this cover is stale.
                    Log.i(TAG, "provider result discarded, track changed: " + identity.trackKey);
                    return;
                }
                long generation = counter.next();
                PayloadEnvelope env = PayloadEnvelope.create(
                        generation, identity.trackKey, PayloadEnvelope.FORMAT_JPEG, jpeg);
                cache.put(env);
                boolean stored = LatestArtwork.put(env);
                Log.i(TAG, "provider artwork published key=" + identity.trackKey
                        + " gen=" + generation + " bytes=" + jpeg.length
                        + " stored=" + stored);
            } catch (Throwable t) {
                Log.w(TAG, "provider fetch failed key=" + identity.trackKey, t);
            }
        });
    }
}
