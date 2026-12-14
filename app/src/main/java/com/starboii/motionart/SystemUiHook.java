package com.starboii.motionart;

import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;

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
    private static volatile AnimatedImageDrawable synthetic;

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

        AnimatedImageDrawable anim = syntheticFor(albumView.getContext());
        if (anim == null) return;

        if (needsSwap(albumView.getDrawable(), anim)) {
            albumView.setImageDrawable(anim);
            Diag.log("synthetic artwork applied");
        }
        anim.start();
    }

    private static AnimatedImageDrawable syntheticFor(android.content.Context context)
            throws Exception {
        AnimatedImageDrawable local = synthetic;
        if (local != null) return local;
        synchronized (SystemUiHook.class) {
            if (synthetic == null) {
                try (InputStream in = context.getResources()
                        .openRawResource(R.raw.synthetic_animation)) {
                    byte[] bytes = in.readAllBytes();
                    Drawable d = ImageDecoder.decodeDrawable(
                            ImageDecoder.createSource(ByteBuffer.wrap(bytes)));
                    if (d instanceof AnimatedImageDrawable) {
                        AnimatedImageDrawable anim = (AnimatedImageDrawable) d;
                        anim.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                        synthetic = anim;
                    }
                }
            }
            return synthetic;
        }
    }
}
