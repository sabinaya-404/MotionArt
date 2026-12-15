package com.starboii.motionart;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** Reads the hook's health snapshot from libxposed remote preferences. */
final class HookHealthReader {

    private static volatile XposedService service;
    private static boolean started;

    private HookHealthReader() {
    }

    static synchronized void start(Runnable onChanged) {
        if (started) return;
        started = true;
        Handler main = new Handler(Looper.getMainLooper());
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService s) {
                service = s;
                main.post(onChanged);
            }

            @Override
            public void onServiceDied(XposedService s) {
                if (service == s) service = null;
                main.post(onChanged);
            }
        });
    }

    static String snapshotText() {
        XposedService s = service;
        if (s == null) return "Hook health: LSPosed service not bound yet.";
        try {
            SharedPreferences prefs = s.getRemotePreferences(HookHealth.GROUP);
            return HookHealth.format(
                    prefs.getBoolean(HookHealth.KEY_INSTALLED, false),
                    prefs.getString(HookHealth.KEY_LAST_SOURCE, ""),
                    prefs.getLong(HookHealth.KEY_LAST_GENERATION, -1),
                    prefs.getLong(HookHealth.KEY_LAST_APPLIED_AT, 0),
                    prefs.getInt(HookHealth.KEY_FAILURES, 0),
                    prefs.getBoolean(HookHealth.KEY_DISABLED, false));
        } catch (Throwable t) {
            return "Hook health: unavailable (" + t.getMessage() + ")";
        }
    }
}
