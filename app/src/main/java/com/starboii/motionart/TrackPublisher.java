package com.starboii.motionart;

import android.content.Context;
import android.util.Log;

import java.io.InputStream;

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
    }
}
