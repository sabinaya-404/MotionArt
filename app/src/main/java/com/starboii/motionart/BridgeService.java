package com.starboii.motionart;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SharedMemory;
import android.system.OsConstants;
import android.util.Log;

import java.nio.ByteBuffer;

/**
 * Binder endpoint the SystemUI hook pulls the latest artwork payload from.
 * Only callers from com.android.systemui are served; everyone else gets null.
 */
public class BridgeService extends Service {

    static final String KEY_GENERATION = "generation";
    static final String KEY_TRACK_KEY = "track_key";
    static final String KEY_FORMAT = "format";
    static final String KEY_DATA = "data";
    static final String KEY_SHADE_ENABLED = "shade_enabled";
    static final String KEY_SHA256 = "sha256";
    static final String KEY_SHM = "shm";

    private static volatile byte[] spikeData;
    private static volatile long spikeGeneration;

    /** Spike only: queue a large payload for one shared-memory round-trip. */
    static void setSpikePayload(byte[] data, long generation) {
        spikeData = data;
        spikeGeneration = generation;
    }

    private static Bundle spikeBundle() throws Exception {
        byte[] data = spikeData;
        if (data == null) return null;
        SharedMemory shm = SharedMemory.create("motionart-spike", data.length);
        ByteBuffer buffer = shm.map(
                OsConstants.PROT_READ | OsConstants.PROT_WRITE, 0, data.length);
        buffer.put(data);
        SharedMemory.unmap(buffer);
        shm.setProtect(OsConstants.PROT_READ);
        Bundle bundle = new Bundle();
        bundle.putParcelable(KEY_SHM, shm);
        bundle.putString(KEY_SHA256, PayloadHash.sha256Hex(data));
        bundle.putLong(KEY_GENERATION, spikeGeneration);
        bundle.putBoolean(KEY_SHADE_ENABLED, false);
        // Sender deliberately does not close here: the FD must stay valid
        // until Binder marshals it. The receiver closes its duplicate.
        // Integration must close post-transact to avoid one leaked FD per fetch.
        return bundle;
    }

    private static final String PREFS = "bridge_proof";
    private static final String PREF_SHADE_ENABLED = "shade_enabled";

    private static final String SYSTEMUI_PACKAGE = "com.android.systemui";

    private final IMotionArtBridge.Stub binder = new IMotionArtBridge.Stub() {
        @Override
        public Bundle fetchLatest() {
            if (!isSystemUiCaller()) {
                Log.w("MotionArt", "bridge fetch rejected for non-SystemUI caller");
                return null;
            }
            if (spikeData != null) {
                try {
                    return spikeBundle();
                } catch (Exception e) {
                    Log.w("MotionArt", "spike bundle failed", e);
                    return null;
                }
            }
            PayloadEnvelope env = LatestArtwork.get();
            if (env == null) {
                // Companion process restarted: fall back to the encrypted
                // cache on disk and repopulate memory from it.
                try {
                    env = new ArtworkCache(BridgeService.this).getLatest();
                } catch (Throwable t) {
                    Log.w("MotionArt", "cache fetch failed: " + t);
                    return null;
                }
                if (env != null) LatestArtwork.put(env);
            }
            if (env == null) return null;
            Bundle bundle = new Bundle();
            bundle.putLong(KEY_GENERATION, env.generation);
            bundle.putString(KEY_TRACK_KEY, env.trackKey);
            bundle.putString(KEY_FORMAT, env.format);
            bundle.putByteArray(KEY_DATA, env.data);
            bundle.putString(KEY_SHA256, PayloadHash.sha256Hex(env.data));
            boolean shadeEnabled = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean(PREF_SHADE_ENABLED, false);
            bundle.putBoolean(KEY_SHADE_ENABLED, shadeEnabled);
            return bundle;
        }
    };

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
