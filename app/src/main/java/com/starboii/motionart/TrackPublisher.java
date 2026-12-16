package com.starboii.motionart;

import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Publishes artwork for a detected track into the bridge payload slot.
 *
 * Cache hit with a real cover: republish under a fresh generation.
 * Cache miss (or a legacy synthetic GIF entry): publish nothing, so the
 * stock artwork stays, and fetch the real cover in the background.
 */
final class TrackPublisher {

    private static final String TAG = "MotionArt";

    private final ArtworkCache cache;
    private final GenerationCounter counter;
    private String lastPublishedKey;
    private String providerAttemptedKey;

    private final ExecutorService providerExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "MotionArtProvider");
        t.setDaemon(true);
        return t;
    });

    TrackPublisher(ArtworkCache cache, GenerationCounter counter) {
        this.cache = cache;
        this.counter = counter;
    }

    /** Session ended: the next session may publish the same track again. */
    synchronized void resetSession() {
        lastPublishedKey = null;
        providerAttemptedKey = null;
    }

    synchronized void publishIfChanged(TrackIdentity identity) throws Exception {
        if (identity == null || identity.trackKey.equals(lastPublishedKey)) return;
        lastPublishedKey = identity.trackKey;

        PayloadEnvelope cached = cache.get(identity.trackKey);
        if (cached != null && PayloadEnvelope.FORMAT_JPEG.equals(cached.format)) {
            GifHeader.validateForTransport(cached.format, cached.data);
            long generation = counter.next();
            PayloadEnvelope toPublish = PayloadEnvelope.create(
                    generation, identity.trackKey, cached.format, cached.data);
            boolean stored = LatestArtwork.put(toPublish);
            Log.i(TAG, "published track key=" + identity.trackKey + " gen=" + generation
                    + " fromCache=true stored=" + stored);
            return;
        }

        // No real cover cached yet: publish nothing, so stock artwork
        // stays on screen while the provider fetch runs.
        Log.i(TAG, "track key=" + identity.trackKey + " no cached cover, fetching provider");
        scheduleProviderFetch(identity);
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
                GifHeader.validateForTransport(PayloadEnvelope.FORMAT_JPEG, jpeg);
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
