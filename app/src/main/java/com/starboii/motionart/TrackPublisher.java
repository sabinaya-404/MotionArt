package com.starboii.motionart;

import android.content.Context;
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
    private final Context appContext;
    private String lastPublishedKey;
    private String providerAttemptedKey;
    private String liveAttemptedKey;
    // Last live-fetch failure for a track, so publishIfChanged can retry
    // it after the policy delay instead of never trying that track again
    // within this listener connection.
    private String liveFailureKey;
    private FetchRetryPolicy.Kind liveFailureKind;
    private int liveFailureCount;
    private long liveNextAttemptAtMs;
    // Tracks whose bake is currently running, so one track never bakes
    // twice concurrently. Cleared when the bake finishes, success or
    // failure: the cached variant itself is the guard against re-baking,
    // and a failed or evicted bake may retry on a later play.
    private final java.util.Set<String> bakedInFlight = new java.util.HashSet<>();

    private final ExecutorService providerExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "MotionArtProvider");
        t.setDaemon(true);
        return t;
    });

    TrackPublisher(ArtworkCache cache, GenerationCounter counter, Context appContext) {
        this.cache = cache;
        this.counter = counter;
        this.appContext = appContext;
    }

    /** Session ended: the next session may publish the same track again. */
    synchronized void resetSession() {
        lastPublishedKey = null;
        providerAttemptedKey = null;
        liveAttemptedKey = null;
        clearLiveFailureState(null);
    }

    synchronized void publishIfChanged(TrackIdentity identity) throws Exception {
        if (identity == null) return;
        if (identity.trackKey.equals(lastPublishedKey)) {
            // Same track seen again (metadata/playback tick): a live fetch
            // that failed earlier may be due for its retry by now. The
            // schedule guard itself decides in-flight / not-due / resolved.
            scheduleLiveFetch(identity);
            return;
        }

        PayloadEnvelope live = cache.getVariant(identity.trackKey, LIVE);
        if (live != null && PayloadEnvelope.FORMAT_GIF.equals(live.format)) {
            try {
                GifHeader.validateForTransport(live.format, live.data);
                publish(live, "live");
                PlaybackListenerService.recordOutcome(identity.trackKey,
                        ArtworkOutcome.Kind.LIVE_ANIMATION);
                lastPublishedKey = identity.trackKey;
                // Cached live artwork resolves this track: no fetch needed.
                liveAttemptedKey = identity.trackKey;
                clearLiveFailureState(identity.trackKey);
                return;
            } catch (Exception e) {
                // Corrupt live variant: fall through to baked/static below.
                Log.w(TAG, "live variant unusable, falling back key="
                        + identity.trackKey, e);
            }
        }
        // Album-level live artwork: one canvas per album, transcoded once
        // and shared by every track on it (stored under the album key).
        String albumKey = identity.albumKey();
        if (albumKey != null) {
            PayloadEnvelope albumLive = cache.getVariant(albumKey, LIVE);
            if (albumLive != null && PayloadEnvelope.FORMAT_GIF.equals(albumLive.format)) {
                try {
                    GifHeader.validateForTransport(albumLive.format, albumLive.data);
                    long generation = counter.next();
                    PayloadEnvelope env = PayloadEnvelope.create(generation,
                            identity.trackKey, PayloadEnvelope.FORMAT_GIF, albumLive.data);
                    boolean stored = LatestArtwork.put(env);
                    PlaybackListenerService.recordOutcome(identity.trackKey,
                            ArtworkOutcome.Kind.LIVE_ANIMATION);
                    lastPublishedKey = identity.trackKey;
                    liveAttemptedKey = identity.trackKey;
                    clearLiveFailureState(identity.trackKey);
                    Log.i(TAG, "published track key=" + identity.trackKey
                            + " gen=" + generation + " via=live-album stored=" + stored);
                    return;
                } catch (Exception e) {
                    Log.w(TAG, "album live variant unusable, falling back key="
                            + identity.trackKey, e);
                }
            }
        }
        PayloadEnvelope baked = cache.getVariant(identity.trackKey, BAKED);
        if (baked != null && PayloadEnvelope.FORMAT_GIF.equals(baked.format)) {
            try {
                GifHeader.validateForTransport(baked.format, baked.data);
                publish(baked, "baked");
                PlaybackListenerService.recordOutcome(identity.trackKey,
                        ArtworkOutcome.Kind.BAKED_ANIMATION);
                lastPublishedKey = identity.trackKey;
                scheduleLiveFetch(identity);
                return;
            } catch (Exception e) {
                // Corrupt or oversized variant: fall through to the static
                // cover instead of leaving this track unpublished.
                Log.w(TAG, "baked variant unusable, falling back to static cover key="
                        + identity.trackKey, e);
            }
        }
        PayloadEnvelope cached = cache.get(identity.trackKey);
        if (cached != null && PayloadEnvelope.FORMAT_JPEG.equals(cached.format)) {
            GifHeader.validateForTransport(cached.format, cached.data);
            publish(cached, "cache");
            PlaybackListenerService.recordOutcome(identity.trackKey,
                    ArtworkOutcome.Kind.COVER_SHOWING);
            lastPublishedKey = identity.trackKey;
            // No baked variant yet: render one from the cached cover.
            bakeInBackground(identity, cached.data);
            scheduleLiveFetch(identity);
            return;
        }

        // No real cover cached yet: publish nothing, so stock artwork
        // stays on screen while the provider fetch runs.
        lastPublishedKey = identity.trackKey;
        Log.i(TAG, "track key=" + identity.trackKey + " no cached cover, fetching provider");
        scheduleProviderFetch(identity);
        scheduleLiveFetch(identity);
    }

    private static final String BAKED = ArtworkCache.BAKED_VARIANT;
    private static final String LIVE = ArtworkCache.LIVE_VARIANT;

    private void publish(PayloadEnvelope payload, String via) {
        long generation = counter.next();
        try {
            PayloadEnvelope toPublish = PayloadEnvelope.create(
                    generation, payload.trackKey, payload.format, payload.data);
            boolean stored = LatestArtwork.put(toPublish);
            Log.i(TAG, "published track key=" + payload.trackKey + " gen=" + generation
                    + " via=" + via + " stored=" + stored);
        } catch (Exception e) {
            Log.w(TAG, "publish failed key=" + payload.trackKey, e);
        }
    }

    /**
     * Renders our own looping animation from the static cover and stores it
     * as the track's baked variant. Failure is harmless: the static cover
     * stays in use.
     */
    private void bakeInBackground(TrackIdentity identity, byte[] jpeg) {
        synchronized (bakedInFlight) {
            if (!bakedInFlight.add(identity.trackKey)) return;
        }
        providerExecutor.execute(() -> {
            try {
                android.graphics.Bitmap cover = android.graphics.BitmapFactory
                        .decodeByteArray(jpeg, 0, jpeg.length);
                if (cover == null) return;
                byte[] gif;
                try {
                    gif = ArtworkBaker.bake(cover);
                } finally {
                    cover.recycle();
                }
                long generation = counter.next();
                PayloadEnvelope env = PayloadEnvelope.create(
                        generation, identity.trackKey, PayloadEnvelope.FORMAT_GIF, gif);
                cache.putVariant(env, BAKED);
                TrackIdentity nowCurrent = PlaybackListenerService.currentIdentity();
                if (nowCurrent == null || !nowCurrent.trackKey.equals(identity.trackKey)) {
                    // Track changed while baking: keep the variant cached
                    // for its next play, but do not publish it over the
                    // current track's artwork.
                    Log.i(TAG, "baked result not published, track changed: "
                            + identity.trackKey);
                    return;
                }
                boolean stored = LatestArtwork.put(env);
                PlaybackListenerService.recordOutcome(identity.trackKey,
                        ArtworkOutcome.Kind.BAKED_ANIMATION);
                GifHeader.Info info = GifHeader.parse(gif);
                Log.i(TAG, "baked artwork published key=" + identity.trackKey
                        + " gen=" + generation + " bytes=" + gif.length
                        + " " + info.width() + "x" + info.height() + " frames=" + info.frames()
                        + " stored=" + stored);
            } catch (Throwable t) {
                Log.w(TAG, "bake failed key=" + identity.trackKey, t);
            } finally {
                synchronized (bakedInFlight) {
                    bakedInFlight.remove(identity.trackKey);
                }
            }
        });
    }

    /**
     * Fetches and transcodes the track's genuine live clip in the background.
     * One attempt in flight per track; a failure records its kind and arms
     * the retry delay (see FetchRetryPolicy) instead of giving up on the
     * track, so a later tick of the same track retries when due.
     */
    private void scheduleLiveFetch(TrackIdentity identity) {
        if (identity.trackKey.equals(liveAttemptedKey)) return;
        boolean failedBefore = identity.trackKey.equals(liveFailureKey);
        if (!FetchRetryPolicy.shouldSchedule(
                failedBefore ? liveFailureKind : null,
                failedBefore ? liveFailureCount : 0,
                failedBefore ? liveNextAttemptAtMs : 0,
                System.currentTimeMillis())) {
            return;
        }
        liveAttemptedKey = identity.trackKey;
        providerExecutor.execute(() -> {
            LiveArtworkFetcher.Result result =
                    LiveArtworkFetcher.fetchLiveGifResult(appContext, identity);
            if (result.gif == null) {
                recordLiveFailure(identity, toRetryKind(result.failure));
                return;
            }
            byte[] gif = result.gif;
            try {
                GifHeader.validateForTransport(PayloadEnvelope.FORMAT_GIF, gif);
                long generation = counter.next();
                PayloadEnvelope env = PayloadEnvelope.create(
                        generation, identity.trackKey, PayloadEnvelope.FORMAT_GIF, gif);
                String albumKey = identity.albumKey();
                if (albumKey != null) {
                    // Store once per album; sibling tracks rewrap this copy
                    // at publish time instead of each storing their own.
                    PayloadEnvelope albumEnv = PayloadEnvelope.create(
                            generation, albumKey, PayloadEnvelope.FORMAT_GIF, gif);
                    cache.putVariant(albumEnv, LIVE);
                } else {
                    cache.putVariant(env, LIVE);
                }
                TrackIdentity nowCurrent = PlaybackListenerService.currentIdentity();
                if (nowCurrent == null || !nowCurrent.trackKey.equals(identity.trackKey)) {
                    // Track changed while fetching: keep the variant cached
                    // for its next play, but do not publish it now. Do not
                    // record an outcome either, so the current track's
                    // reason is not clobbered by a stale completion.
                    Log.i(TAG, "live result not published, track changed: "
                            + identity.trackKey);
                    resolveLiveAttempt(identity);
                    return;
                }
                boolean stored = LatestArtwork.put(env);
                clearLiveFailureState(identity.trackKey);
                PlaybackListenerService.recordOutcome(identity.trackKey,
                        ArtworkOutcome.Kind.LIVE_ANIMATION);
                GifHeader.Info info = GifHeader.parse(gif);
                Log.i(TAG, "live artwork published key=" + identity.trackKey
                        + " gen=" + generation + " bytes=" + gif.length
                        + " " + info.width() + "x" + info.height() + " frames=" + info.frames()
                        + " stored=" + stored);
            } catch (Throwable t) {
                Log.w(TAG, "live fetch failed key=" + identity.trackKey, t);
                recordLiveFailure(identity, FetchRetryPolicy.Kind.TRANSCODE_FAILED);
            }
        });
    }

    /**
     * Records a failed live attempt for the track and arms its retry time.
     * Consecutive failures of the same track accumulate; a different
     * track's failure starts its own count.
     */
    private synchronized void recordLiveFailure(TrackIdentity identity,
                                                FetchRetryPolicy.Kind kind) {
        if (identity.trackKey.equals(liveAttemptedKey)) {
            liveAttemptedKey = null;
        }
        if (identity.trackKey.equals(liveFailureKey)) {
            liveFailureCount++;
        } else {
            liveFailureKey = identity.trackKey;
            liveFailureCount = 1;
        }
        liveFailureKind = kind;
        liveNextAttemptAtMs = System.currentTimeMillis()
                + FetchRetryPolicy.retryDelayMs(kind, liveFailureCount);
        Log.i(TAG, "live fetch failed key=" + identity.trackKey
                + " kind=" + kind + " failures=" + liveFailureCount
                + " retryInMs=" + FetchRetryPolicy.retryDelayMs(kind, liveFailureCount));
    }

    /** Clears the in-flight marker and failure state for a resolved track. */
    private synchronized void resolveLiveAttempt(TrackIdentity identity) {
        if (identity.trackKey.equals(liveAttemptedKey)) {
            liveAttemptedKey = null;
        }
        clearLiveFailureState(identity.trackKey);
    }

    /** Clears failure state; a null key clears it unconditionally. */
    private synchronized void clearLiveFailureState(String trackKey) {
        if (trackKey == null || trackKey.equals(liveFailureKey)) {
            liveFailureKey = null;
            liveFailureKind = null;
            liveFailureCount = 0;
            liveNextAttemptAtMs = 0;
        }
    }

    private static FetchRetryPolicy.Kind toRetryKind(LiveArtworkFetcher.Failure failure) {
        if (failure == null) return FetchRetryPolicy.Kind.TRANSIENT;
        switch (failure) {
            case NO_ENTRY:
                return FetchRetryPolicy.Kind.NO_ENTRY;
            case TRANSCODE_FAILED:
                return FetchRetryPolicy.Kind.TRANSCODE_FAILED;
            case DOWNLOAD_FAILED:
            default:
                return FetchRetryPolicy.Kind.TRANSIENT;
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
                    PlaybackListenerService.recordOutcome(identity.trackKey,
                            ArtworkOutcome.Kind.NO_COVER_FOUND);
                    clearProviderAttempt(identity);
                    return;
                }
                TrackIdentity nowCurrent = PlaybackListenerService.currentIdentity();
                if (nowCurrent == null || !nowCurrent.trackKey.equals(identity.trackKey)) {
                    // Track changed while fetching: this cover is stale.
                    Log.i(TAG, "provider result discarded, track changed: " + identity.trackKey);
                    clearProviderAttempt(identity);
                    return;
                }
                GifHeader.validateForTransport(PayloadEnvelope.FORMAT_JPEG, jpeg);
                long generation = counter.next();
                PayloadEnvelope env = PayloadEnvelope.create(
                        generation, identity.trackKey, PayloadEnvelope.FORMAT_JPEG, jpeg);
                cache.put(env);
                boolean stored = LatestArtwork.put(env);
                PlaybackListenerService.recordOutcome(identity.trackKey,
                        ArtworkOutcome.Kind.COVER_SHOWING);
                Log.i(TAG, "provider artwork published key=" + identity.trackKey
                        + " gen=" + generation + " bytes=" + jpeg.length
                        + " stored=" + stored);
                bakeInBackground(identity, jpeg);
            } catch (Throwable t) {
                Log.w(TAG, "provider fetch failed key=" + identity.trackKey, t);
                PlaybackListenerService.recordOutcome(identity.trackKey,
                        ArtworkOutcome.Kind.NO_COVER_FOUND);
                clearProviderAttempt(identity);
            }
        });
    }

    /**
     * A failed or stale fetch clears the attempted marker so playing the
     * track again later retries, instead of never fetching for it again
     * within this listener connection.
     */
    private void clearProviderAttempt(TrackIdentity identity) {
        synchronized (TrackPublisher.this) {
            if (identity.trackKey.equals(providerAttemptedKey)) {
                providerAttemptedKey = null;
            }
        }
    }
}
