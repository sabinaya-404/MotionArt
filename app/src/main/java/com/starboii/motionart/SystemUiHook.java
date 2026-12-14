package com.starboii.motionart;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * Guarded SystemUI integration spike.
 *
 * Hooks MiuiMediaControlPanel.setArtwork(...) on the verified HyperOS 1 target
 * and, after the native method returns, only observes. No view is modified in
 * this step; drawable replacement comes after this hook is proven stable.
 */
final class SystemUiHook {

    static final String PANEL =
            "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaControlPanel";
    static final String MEDIA_DATA = "com.android.systemui.media.MediaData";
    static final String MEDIA_HOLDER = "com.android.systemui.media.MediaViewHolder";

    private SystemUiHook() {
    }

    static boolean install(ClassLoader cl, XposedInterface xposed) {
        try {
            Class<?> panelCls = Reflect.findClass(PANEL, cl);
            Class<?> dataCls = Reflect.findClass(MEDIA_DATA, cl);
            Class<?> holderCls = Reflect.findClass(MEDIA_HOLDER, cl);
            Method setArtwork = Reflect.findMethod(panelCls, "setArtwork", dataCls, holderCls);

            Reflect.hook(xposed, setArtwork, chain -> {
                Object result = chain.proceed();
                if (!FailureGuard.isDisabled("artwork-observe")) {
                    try {
                        Diag.log("setArtwork observed (spike: no-op)");
                    } catch (Throwable t) {
                        Reflect.onRuntimeFailure("artwork-observe",
                                "callback setArtwork, after: observe", t);
                    }
                }
                return result;
            });

            Diag.ok("artwork-observe",
                    "target=" + PANEL + "#setArtwork("
                            + MEDIA_DATA + ", " + MEDIA_HOLDER + ") mode=no-op");
            return true;
        } catch (Throwable t) {
            Diag.fail("artwork-observe",
                    PANEL + "#setArtwork(" + MEDIA_DATA + ", " + MEDIA_HOLDER + ")", t);
            return false;
        }
    }
}
