package com.starboii.motionart;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;

/**
 * Binder endpoint the SystemUI hook pulls the latest artwork payload from.
 * Only callers from com.android.systemui are served; everyone else gets null.
 */
public class BridgeService extends Service {

    static final String KEY_GENERATION = "generation";
    static final String KEY_TRACK_KEY = "track_key";
    static final String KEY_FORMAT = "format";
    static final String KEY_DATA = "data";

    private static final String SYSTEMUI_PACKAGE = "com.android.systemui";

    private final IMotionArtBridge.Stub binder = new IMotionArtBridge.Stub() {
        @Override
        public Bundle fetchLatest() {
            if (!isSystemUiCaller()) {
                Log.w("MotionArt", "bridge fetch rejected for non-SystemUI caller");
                return null;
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
