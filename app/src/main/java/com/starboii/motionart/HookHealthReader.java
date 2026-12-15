package com.starboii.motionart;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Reads hook health snapshots the SystemUI hook reported through the
 * bridge into companion-local preferences.
 */
final class HookHealthReader {

    private static volatile SharedPreferences prefs;

    private HookHealthReader() {
    }

    static void start(Context context) {
        if (prefs == null) {
            prefs = context.getApplicationContext()
                    .getSharedPreferences("hook_health", Context.MODE_PRIVATE);
        }
    }

    static String snapshotText() {
        SharedPreferences p = prefs;
        if (p == null) return "Hook health: not available yet.";
        return HookHealth.format(
                p.getBoolean(HookHealth.KEY_INSTALLED, false),
                p.getString(HookHealth.KEY_LAST_SOURCE, ""),
                p.getLong(HookHealth.KEY_LAST_GENERATION, -1),
                p.getLong(HookHealth.KEY_LAST_APPLIED_AT, 0),
                p.getInt(HookHealth.KEY_FAILURES, 0),
                p.getBoolean(HookHealth.KEY_DISABLED, false));
    }
}
