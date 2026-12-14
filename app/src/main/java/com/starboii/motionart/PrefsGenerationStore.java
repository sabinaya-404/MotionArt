package com.starboii.motionart;

import android.content.SharedPreferences;

/** GenerationCounter.Store backed by SharedPreferences, written synchronously. */
final class PrefsGenerationStore implements GenerationCounter.Store {

    private final SharedPreferences prefs;
    private final String key;

    PrefsGenerationStore(SharedPreferences prefs, String key) {
        this.prefs = prefs;
        this.key = key;
    }

    @Override
    public long get() {
        return prefs.getLong(key, 0);
    }

    @Override
    public void put(long value) {
        // Synchronous: apply() can lose the increment if the process dies
        // right after the tap, reusing a generation.
        prefs.edit().putLong(key, value).commit();
    }
}
