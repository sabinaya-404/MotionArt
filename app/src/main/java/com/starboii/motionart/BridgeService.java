package com.starboii.motionart;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.RemoteCallbackList;
import android.os.SharedMemory;
import android.system.OsConstants;
import android.util.Log;

import java.nio.ByteBuffer;

/**
 * Binder endpoint the SystemUI hook pulls artwork payloads from.
 * Only callers from com.android.systemui are served; everyone else gets null.
 *
 * Small payloads travel inline as bytes. Payloads over the Binder-safe
 * threshold travel through shared memory: the Bundle then carries the
 * SharedMemory parcelable (an FD) plus metadata, never the bytes.
 */
public class BridgeService extends Service {

    static final String KEY_GENERATION = "generation";
    static final String KEY_TRACK_KEY = "track_key";
    static final String KEY_FORMAT = "format";
    static final String KEY_DATA = "data";
    static final String KEY_SHADE_ENABLED = "shade_enabled";
    static final String KEY_SHA256 = "sha256";
    static final String KEY_SHM = "shm";
    static final String KEY_PLAYING = "playing";
    static final String KEY_ENABLED = "motionart_enabled";
    static final String KEY_CURRENT_TRACK_KEY = "current_track_key";
    static final String KEY_BATTERY_SAVER_ENABLED = "battery_saver_enabled";

    private static final String PREFS = "bridge_proof";
    private static final String PREF_SHADE_ENABLED = "shade_enabled";
    private static final String PREF_BATTERY_SAVER_ENABLED = "battery_saver_enabled";
    private static final String HEALTH_PREFS = "hook_health";

    private static final String SYSTEMUI_PACKAGE = "com.android.systemui";

    // Closed after the transaction that carried it has been marshalled.
    private volatile SharedMemory pendingClose;

    // SystemUI listeners for "a new payload was published" signals.
    private final RemoteCallbackList<IMotionArtArtworkCallback> callbacks =
            new RemoteCallbackList<>();

    private final LatestArtwork.Listener publishListener =
            (generation, trackKey) -> broadcastPublished(generation, trackKey);

    private final IMotionArtBridge.Stub binder = new IMotionArtBridge.Stub() {
        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            try {
                return super.onTransact(code, data, reply, flags);
            } finally {
                synchronized (BridgeService.this) {
                    SharedMemory toClose = pendingClose;
                    pendingClose = null;
                    if (toClose != null) toClose.close();
                }
            }
        }

        @Override
        public void reportHealth(String source, long generation, long appliedAtMs,
                                 int failures, boolean disabled) {
            if (!isSystemUiCaller()) {
                Log.w("MotionArt", "health report rejected for non-SystemUI caller");
                return;
            }
            getSharedPreferences(HEALTH_PREFS, MODE_PRIVATE).edit()
                    .putBoolean(HookHealth.KEY_INSTALLED, true)
                    .putString(HookHealth.KEY_LAST_SOURCE, source == null ? "" : source)
                    .putLong(HookHealth.KEY_LAST_GENERATION, generation)
                    .putLong(HookHealth.KEY_LAST_APPLIED_AT, appliedAtMs)
                    .putInt(HookHealth.KEY_FAILURES, failures)
                    .putBoolean(HookHealth.KEY_DISABLED, disabled)
                    .apply();
        }

        @Override
        public void registerArtworkCallback(IMotionArtArtworkCallback callback) {
            if (!isSystemUiCaller()) {
                Log.w("MotionArt", "callback register rejected for non-SystemUI caller");
                return;
            }
            if (callback != null) callbacks.register(callback);
        }

        @Override
        public void unregisterArtworkCallback(IMotionArtArtworkCallback callback) {
            if (!isSystemUiCaller()) {
                Log.w("MotionArt", "callback unregister rejected for non-SystemUI caller");
                return;
            }
            if (callback != null) callbacks.unregister(callback);
        }

        @Override
        public Bundle fetchLatest() {
            if (!isSystemUiCaller()) {
                Log.w("MotionArt", "bridge fetch rejected for non-SystemUI caller");
                return null;
            }
            // The companion is authoritative about its current track: only
            // ever serve artwork belonging to it. With no live session,
            // serve nothing rather than resurrecting an old cached track.
            TrackIdentity current = PlaybackListenerService.currentIdentity();
            if (current == null) return null;
            PayloadEnvelope env = LatestArtwork.get();
            if (env == null || !current.trackKey.equals(env.trackKey)) {
                // In-memory slot empty (companion restart) or still holding
                // the previous track: fall back to the encrypted cache
                // entry for the live track and repopulate memory.
                try {
                    env = ArtworkCache.getInstance(BridgeService.this)
                            .getBestForTrack(current.trackKey);
                    if (env == null && current.albumKey() != null) {
                        // Shared album canvas: rewrap under this track's key.
                        PayloadEnvelope albumLive = ArtworkCache
                                .getInstance(BridgeService.this)
                                .getVariant(current.albumKey(), ArtworkCache.LIVE_VARIANT);
                        if (albumLive != null
                                && PayloadEnvelope.FORMAT_GIF.equals(albumLive.format)) {
                            env = PayloadEnvelope.create(albumLive.generation,
                                    current.trackKey, albumLive.format, albumLive.data);
                        }
                    }
                } catch (Throwable t) {
                    Log.w("MotionArt", "cache fetch failed: " + t);
                    return null;
                }
                if (env != null) LatestArtwork.put(env);
            }
            if (env == null || !current.trackKey.equals(env.trackKey)) return null;

            boolean shadeEnabled = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean(PREF_SHADE_ENABLED, false);
            boolean playing = PlaybackListenerService.isCurrentPlaying();
            boolean enabled = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean("motionart_enabled", true);
            boolean batterySaverEnabled = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean(PREF_BATTERY_SAVER_ENABLED, false);
            try {
                if (TransportSelector.useSharedMemory(env.data.length)) {
                    return shmBundle(env, current.trackKey, shadeEnabled, playing,
                            enabled, batterySaverEnabled);
                }
            } catch (Exception e) {
                Log.w("MotionArt", "shared memory bundle failed, serving inline", e);
            }
            Bundle bundle = new Bundle();
            bundle.putLong(KEY_GENERATION, env.generation);
            bundle.putString(KEY_TRACK_KEY, env.trackKey);
            bundle.putString(KEY_FORMAT, env.format);
            bundle.putByteArray(KEY_DATA, env.data);
            bundle.putString(KEY_SHA256, PayloadHash.sha256Hex(env.data));
            bundle.putBoolean(KEY_SHADE_ENABLED, shadeEnabled);
            bundle.putBoolean(KEY_PLAYING, playing);
            bundle.putBoolean(KEY_ENABLED, enabled);
            bundle.putBoolean(KEY_BATTERY_SAVER_ENABLED, batterySaverEnabled);
            bundle.putString(KEY_CURRENT_TRACK_KEY, current.trackKey);
            return bundle;
        }
    };

    private synchronized Bundle shmBundle(PayloadEnvelope env, String currentTrackKey,
                                          boolean shadeEnabled,
                                          boolean playing, boolean enabled,
                                          boolean batterySaverEnabled) throws Exception {
        SharedMemory shm = SharedMemory.create("motionart-payload", env.data.length);
        try {
            ByteBuffer buffer = shm.map(
                    OsConstants.PROT_READ | OsConstants.PROT_WRITE, 0, env.data.length);
            buffer.put(env.data);
            SharedMemory.unmap(buffer);
            shm.setProtect(OsConstants.PROT_READ);
        } catch (Exception e) {
            shm.close();
            throw e;
        }
        pendingClose = shm;
        Bundle bundle = new Bundle();
        bundle.putParcelable(KEY_SHM, shm);
        bundle.putLong(KEY_GENERATION, env.generation);
        bundle.putString(KEY_TRACK_KEY, env.trackKey);
        bundle.putString(KEY_FORMAT, env.format);
        bundle.putString(KEY_SHA256, PayloadHash.sha256Hex(env.data));
        bundle.putBoolean(KEY_SHADE_ENABLED, shadeEnabled);
        bundle.putBoolean(KEY_PLAYING, playing);
        bundle.putBoolean(KEY_ENABLED, enabled);
        bundle.putBoolean(KEY_BATTERY_SAVER_ENABLED, batterySaverEnabled);
        bundle.putString(KEY_CURRENT_TRACK_KEY, currentTrackKey);
        return bundle;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // Any accepted publish (live, baked, provider, cache warm) signals
        // registered SystemUI listeners so the hook pulls without waiting
        // for the next panel bind.
        LatestArtwork.setListener(publishListener);
    }

    @Override
    public void onDestroy() {
        LatestArtwork.setListener(null);
        callbacks.kill();
        super.onDestroy();
    }

    private void broadcastPublished(long generation, String trackKey) {
        int count = callbacks.beginBroadcast();
        try {
            for (int i = 0; i < count; i++) {
                try {
                    callbacks.getBroadcastItem(i)
                            .onArtworkPublished(generation, trackKey);
                } catch (RemoteException e) {
                    Log.w("MotionArt", "artwork callback failed: " + e.getMessage());
                }
            }
        } finally {
            callbacks.finishBroadcast();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    private boolean isSystemUiCaller() {
        int uid = android.os.Binder.getCallingUid();
        String[] packages = getPackageManager().getPackagesForUid(uid);
        if (packages == null) return false;
        for (String pkg : packages) {
            if (SYSTEMUI_PACKAGE.equals(pkg)) return true;
        }
        return false;
    }
}
