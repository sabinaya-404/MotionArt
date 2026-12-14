package com.starboii.motionart;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Animatable;
import android.widget.ImageView;

import java.io.InputStream;
import java.lang.reflect.Method;

import pl.droidsonroids.gif.GifDrawable;

import io.github.libxposed.api.XposedInterface;

/**
 * SystemUI artwork integration.
 *
 * Hooks MiuiMediaControlPanel.setArtwork(...) on the verified HyperOS 1 target.
 * After the native method returns, the album-art ImageView receives a synthetic
 * animated drawable for this milestone. Stock artwork is left untouched whenever
 * decoding or lookup fails.
 */
final class SystemUiHook {

    static final String PANEL =
            "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaControlPanel";
    static final String MEDIA_DATA = "com.android.systemui.media.MediaData";
    static final String MEDIA_HOLDER = "com.android.systemui.media.MediaViewHolder";

    private static volatile Method albumViewGetter;
    private static volatile GifDrawable synthetic;

    private SystemUiHook() {
    }

    /** Pure swap decision, kept free of Android types for unit testing. */
    static boolean needsSwap(Object current, Object replacement) {
        return replacement != null && current != replacement;
    }

    static boolean install(ClassLoader cl, XposedInterface xposed) {
        try {
            Class<?> panelCls = Reflect.findClass(PANEL, cl);
            Class<?> dataCls = Reflect.findClass(MEDIA_DATA, cl);
            Class<?> holderCls = Reflect.findClass(MEDIA_HOLDER, cl);
            Method setArtwork = Reflect.findMethod(panelCls, "setArtwork", dataCls, holderCls);
            albumViewGetter = Reflect.findMethod(holderCls, "getAlbumView");

            Reflect.hook(xposed, setArtwork, chain -> {
                Object result = chain.proceed();
                if (!FailureGuard.isDisabled("artwork-swap")) {
                    try {
                        applySynthetic(chain.getArg(1));
                    } catch (Throwable t) {
                        Reflect.onRuntimeFailure("artwork-swap",
                                "callback setArtwork, after: apply synthetic artwork", t);
                    }
                }
                return result;
            });

            Diag.ok("artwork-swap",
                    "target=" + PANEL + "#setArtwork("
                            + MEDIA_DATA + ", " + MEDIA_HOLDER + ") mode=synthetic-swap");
            return true;
        } catch (Throwable t) {
            Diag.fail("artwork-swap",
                    PANEL + "#setArtwork(" + MEDIA_DATA + ", " + MEDIA_HOLDER + ")", t);
            return false;
        }
    }

    private static void applySynthetic(Object holder) throws Exception {
        if (holder == null || albumViewGetter == null) return;
        Object viewObj = albumViewGetter.invoke(holder);
        if (!(viewObj instanceof ImageView)) return;
        ImageView albumView = (ImageView) viewObj;

        GifDrawable anim = syntheticFor(albumView.getContext());
        if (anim == null) return;

        if (needsSwap(albumView.getDrawable(), anim)) {
            albumView.setImageDrawable(anim);
            Diag.log("synthetic artwork applied");
        }
        if (anim instanceof Animatable) {
            ((Animatable) anim).start();
        }
    }

    private static GifDrawable syntheticFor(Context hostContext)
            throws Exception {
        GifDrawable local = synthetic;
        if (local != null) return local;
        synchronized (SystemUiHook.class) {
            if (synthetic == null) {
                // hostContext is SystemUI's context; our resource IDs only
                // resolve through our own package context.
                Context moduleContext = hostContext.createPackageContext(
                        "com.starboii.motionart", Context.CONTEXT_IGNORE_SECURITY);
                Resources res = moduleContext.getResources();
                try (InputStream in = res.openRawResource(R.raw.synthetic_animation)) {
                    // Loops forever: the asset's NETSCAPE loop count is 0
                    // (infinite) and GifDrawable repeats by default.
                    synthetic = new GifDrawable(in.readAllBytes());
                }
            }
            return synthetic;
        }
    }
}
