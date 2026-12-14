package com.starboii.motionart;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Resources;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.IBinder;
import android.widget.ImageView;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import pl.droidsonroids.gif.GifDrawable;

/**
 * SystemUI artwork integration.
 *
 * Hooks MiuiMediaControlPanel.setArtwork(...) on the verified HyperOS 1 target.
 * After the native method returns, the album-art ImageView receives animated
 * artwork: the newest payload pulled from the companion bridge when available,
 * otherwise the bundled synthetic animation. Stock artwork is left untouched
 * whenever lookup, IPC, or decoding fails.
 */
final class SystemUiHook {

    static final String PANEL =
            "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaControlPanel";
    static final String MEDIA_DATA = "com.android.systemui.media.MediaData";
    static final String MEDIA_HOLDER = "com.android.systemui.media.MediaViewHolder";
    static final String BRIDGE_COMPONENT = "com.starboii.motionart/.BridgeService";

    private static volatile Method albumViewGetter;
    private static volatile GifDrawable synthetic;
    private static volatile IMotionArtBridge bridge;
    private static volatile boolean bindRequested;
    private static volatile GifDrawable ipcDrawable;
    private static volatile long ipcGeneration = -1;

    private static final GenerationGuard fetchGuard = new GenerationGuard();

    /** Stock drawable per album view, captured before our first swap on it. */
    private static final Map<ImageView, Drawable> ORIGINALS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile boolean shadeBlockLogged;

    private static final ServiceConnection BRIDGE_CONNECTION = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            bridge = IMotionArtBridge.Stub.asInterface(service);
            Diag.log("bridge connected");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            bridge = null;
            bindRequested = false;
        }
    };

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
                        applyArtwork(chain.getArg(1));
                    } catch (Throwable t) {
                        Reflect.onRuntimeFailure("artwork-swap",
                                "callback setArtwork, after: apply artwork", t);
                    }
                }
                return result;
            });

            Diag.ok("artwork-swap",
                    "target=" + PANEL + "#setArtwork("
                            + MEDIA_DATA + ", " + MEDIA_HOLDER + ") mode=bridge-pull");
            return true;
        } catch (Throwable t) {
            Diag.fail("artwork-swap",
                    PANEL + "#setArtwork(" + MEDIA_DATA + ", " + MEDIA_HOLDER + ")", t);
            return false;
        }
    }

    private static void applyArtwork(Object holder) throws Exception {
        if (holder == null || albumViewGetter == null) return;
        Object viewObj = albumViewGetter.invoke(holder);
        if (!(viewObj instanceof ImageView)) return;
        ImageView albumView = (ImageView) viewObj;
        Context hostContext = albumView.getContext();

        ensureBridge(hostContext);

        GifDrawable anim = null;
        String source = null;
        FetchResult fetched = fetchLatest();
        boolean shadeEnabled = fetched != null && fetched.shadeEnabled;
        if (!SurfacePolicy.shouldApply(isDeviceLocked(hostContext), shadeEnabled)) {
            restoreStock(albumView);
            return;
        }
        PayloadEnvelope env = fetched != null ? fetched.envelope : null;
        if (env != null) {
            if (env.generation == ipcGeneration && ipcDrawable != null) {
                anim = ipcDrawable;
                source = "ipc gen=" + env.generation;
            } else if (fetchGuard.tryAccept(env.generation)) {
                anim = new GifDrawable(env.data);
                ipcDrawable = anim;
                ipcGeneration = env.generation;
                source = "ipc gen=" + env.generation;
            } else {
                // Stale payload: leave whatever is on screen untouched.
                Diag.log("stale ipc payload ignored gen=" + env.generation);
                return;
            }
        }
        if (anim == null) {
            anim = syntheticFor(hostContext);
            source = "bundled";
        }
        if (anim == null) return;

        if (needsSwap(albumView.getDrawable(), anim)) {
            synchronized (ORIGINALS) {
                if (!ORIGINALS.containsKey(albumView)) {
                    ORIGINALS.put(albumView, albumView.getDrawable());
                }
            }
            albumView.setImageDrawable(anim);
            Diag.log("artwork applied from " + source);
        }
        shadeBlockLogged = false;
        if (anim instanceof Animatable) {
            ((Animatable) anim).start();
        }
    }

    private static void ensureBridge(Context hostContext) {
        if (bridge != null || bindRequested || hostContext == null) return;
        try {
            Intent intent = new Intent();
            intent.setComponent(ComponentName.unflattenFromString(BRIDGE_COMPONENT));
            bindRequested = hostContext.bindService(intent, BRIDGE_CONNECTION,
                    Context.BIND_AUTO_CREATE);
            if (!bindRequested) {
                Diag.log("bridge bind requested returned false");
            }
        } catch (Throwable t) {
            bindRequested = false;
            Reflect.onRuntimeFailure("bridge-bind", "bindService to companion bridge", t);
        }
    }

    /**
     * The same player view is reused between lockscreen and shade, so a
     * blocked surface must actively restore the stock drawable and stop
     * our animation, not just skip applying.
     */
    private static void restoreStock(ImageView albumView) {
        Drawable current = albumView.getDrawable();
        if (SurfacePolicy.isAppliedDrawable(current, ipcDrawable, synthetic)) {
            stop(ifAnimatable(ipcDrawable));
            stop(ifAnimatable(synthetic));
            Drawable original = ORIGINALS.get(albumView);
            if (original != null && current != original) {
                albumView.setImageDrawable(original);
            }
            shadeBlockLogged = false;
            Diag.log("surface policy: shade animation off, stock restored");
        } else if (!shadeBlockLogged) {
            shadeBlockLogged = true;
            Diag.log("surface policy: shade animation off, keeping stock");
        }
    }

    private static Animatable ifAnimatable(Drawable d) {
        return d instanceof Animatable ? (Animatable) d : null;
    }

    private static void stop(Animatable anim) {
        if (anim != null) anim.stop();
    }

    private static boolean isDeviceLocked(Context context) {
        KeyguardManager km = (KeyguardManager)
                context.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceLocked();
    }

    private static final class FetchResult {
        final PayloadEnvelope envelope;
        final boolean shadeEnabled;

        FetchResult(PayloadEnvelope envelope, boolean shadeEnabled) {
            this.envelope = envelope;
            this.shadeEnabled = shadeEnabled;
        }
    }

    private static FetchResult fetchLatest() throws Exception {
        IMotionArtBridge local = bridge;
        if (local == null) return null;
        Bundle bundle = local.fetchLatest();
        if (bundle == null) return null;
        PayloadEnvelope env = PayloadEnvelope.create(
                bundle.getLong(BridgeService.KEY_GENERATION),
                bundle.getString(BridgeService.KEY_TRACK_KEY),
                bundle.getString(BridgeService.KEY_FORMAT),
                bundle.getByteArray(BridgeService.KEY_DATA));
        boolean shadeEnabled = bundle.getBoolean(BridgeService.KEY_SHADE_ENABLED, false);
        return new FetchResult(env, shadeEnabled);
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
