package com.starboii.motionart;

import android.util.Log;

import io.github.libxposed.api.XposedModule;

/** Modern (libxposed API 102) entry point. Nothing escapes into the framework. */
public class MotionArtHook extends XposedModule {

    @Override
    public void onPackageReady(PackageReadyParam param) {
        try {
            if (!"com.android.systemui".equals(param.getPackageName())) return;

            Diag.setLogger(new Diag.Logger() {
                @Override
                public void log(String message) {
                    MotionArtHook.this.log(Log.INFO, "MotionArt", message);
                }

                @Override
                public void log(Throwable t) {
                    MotionArtHook.this.log(Log.ERROR, "MotionArt", String.valueOf(t), t);
                }
            });

            Diag.log("loaded in " + param.getPackageName()
                    + " sdk=" + android.os.Build.VERSION.SDK_INT
                    + " build=" + android.os.Build.DISPLAY);

            // Target profile gate (FR-020): only the verified HyperOS 1
            // build line gets hooks; anything else stays inactive.
            String incremental = android.os.Build.VERSION.INCREMENTAL == null
                    ? "" : android.os.Build.VERSION.INCREMENTAL;
            if (android.os.Build.VERSION.SDK_INT != 33 || !incremental.startsWith("V816.")) {
                Diag.log("unsupported build profile sdk=" + android.os.Build.VERSION.SDK_INT
                        + " incremental=" + incremental + ", hooks not installed");
                return;
            }

            SystemUiHook.install(param.getClassLoader(), this);
        } catch (Throwable t) {
            try {
                log(Log.ERROR, "MotionArt", "hook=install failed target=MotionArtHook.onPackageReady", t);
            } catch (Throwable ignored) {
            }
        }
    }
}
