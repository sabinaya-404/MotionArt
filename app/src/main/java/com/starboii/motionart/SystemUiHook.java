package com.starboii.motionart;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.PowerManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SharedMemory;
import android.view.View;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.libxposed.api.XposedInterface;
import pl.droidsonroids.gif.GifDrawable;

/**
 * SystemUI artwork integration.
 *
 * Hooks MiuiMediaControlPanel.setArtwork(...) on the verified HyperOS 1 target.
 * After the native method returns, the album-art ImageView receives the newest
 * payload pulled from the companion bridge, but only when that payload belongs
 * to the track the panel currently shows. Stock artwork is left untouched
 * whenever there is no matching payload, or lookup, IPC, or decoding fails.
 */
final class SystemUiHook {

    static final String PANEL =
            "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaControlPanel";
    static final String MEDIA_DATA = "com.android.systemui.media.MediaData";
    static final String MEDIA_HOLDER = "com.android.systemui.media.MediaViewHolder";
    static final String BRIDGE_COMPONENT = "com.starboii.motionart/.BridgeService";

    private static volatile Method albumViewGetter;
    private static volatile Field holderMediaDataField;
    private static volatile Field panelMediaDataField;
    private static volatile WeakReference<Object> lastPanel;
    private static volatile IMotionArtBridge bridge;
    private static volatile boolean bindRequested;
    private static volatile Drawable ipcDrawable;
    private static volatile long ipcGeneration = -1;
    private static volatile String ipcTrackKey;
    private static volatile WeakReference<Object> lastMediaData;

    private static final GenerationGuard fetchGuard = new GenerationGuard();

    /** Stock drawable per album view, captured before our first swap on it. */
    private static final Map<ImageView, Drawable> ORIGINALS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Every drawable we have applied; used to never mistake ours for stock. */
    private static final Set<Drawable> OWNED =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static volatile boolean shadeBlockLogged;
    private static volatile boolean mismatchLogged;
    private static volatile String lastAnimStateLogged = "";

    private static final ExecutorService FETCH_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "MotionArtFetch");
        t.setDaemon(true);
        return t;
    });
    private static volatile boolean fetchInFlight;
    private static volatile int fetchSeq;
    private static volatile boolean lastShadeEnabled;
    private static volatile boolean lastPlaying;
    private static volatile boolean lastEnabled = true;
    private static volatile boolean lastBatterySaverEnabled;
    private static volatile String lastAppliedSource;
    private static volatile long lastAppliedGeneration = -1;
    private static volatile long lastAppliedAtMs;
    private static volatile String lastHealthSignature = "";
    private static volatile WeakReference<ImageView> lastAlbumView;
    private static volatile WeakReference<Object> lastHolder;
    private static volatile boolean keyguardListenerRegistered;

    /** Views that already carry our attach listener. */
    private static final Set<ImageView> DETACH_STOP_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    // Companion signals a fresh publish here; we then pull as usual. The
    // bind/attach/keyguard pull triggers remain as fallback. Created
    // lazily on connect: instantiating a Binder Stub in a static field
    // would break host-JVM unit tests that load this class.
    private static volatile IMotionArtArtworkCallback.Stub artworkCallback;

    private static IMotionArtArtworkCallback.Stub artworkCallback() {
        IMotionArtArtworkCallback.Stub callback = artworkCallback;
        if (callback == null) {
            callback = new IMotionArtArtworkCallback.Stub() {
                @Override
                public void onArtworkPublished(long generation, String trackKey) {
                    Diag.log("artwork published gen=" + generation
                            + " key=" + trackKey + ", fetching");
                    scheduleFetch();
                }
            };
            artworkCallback = callback;
        }
        return callback;
    }

    private static final ServiceConnection BRIDGE_CONNECTION = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            bridge = IMotionArtBridge.Stub.asInterface(service);
            Diag.log("bridge connected");
            try {
                bridge.registerArtworkCallback(artworkCallback());
            } catch (Throwable t) {
                Diag.log("artwork callback register failed: " + t);
            }
            writeHealth();
            scheduleFetch();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            IMotionArtBridge old = bridge;
            bridge = null;
            bindRequested = false;
            if (old != null && artworkCallback != null) {
                try {
                    old.unregisterArtworkCallback(artworkCallback);
                } catch (Throwable ignored) {
                }
            }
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
            holderMediaDataField = Reflect.findFieldOfType(holderCls, dataCls);
            panelMediaDataField = Reflect.findFieldOfType(panelCls, dataCls);
            if (holderMediaDataField == null && panelMediaDataField == null) {
                Diag.log("MediaData source field not found;"
                        + " attach/keyguard paths use last bound MediaData");
            }

            Reflect.hook(xposed, setArtwork, chain -> {
                Object result = chain.proceed();
                capturePanel(chain.getThisObject());
                if (!FailureGuard.isDisabled("artwork-swap")) {
                    try {
                        applyArtwork(chain.getArg(1), chain.getArg(0));
                    } catch (Throwable t) {
                        Reflect.onRuntimeFailure("artwork-swap",
                                "callback setArtwork, after: apply artwork", t);
                        writeHealth();
                    }
                }
                return result;
            });

            Diag.ok("artwork-swap",
                    "target=" + PANEL + "#setArtwork("
                            + MEDIA_DATA + ", " + MEDIA_HOLDER + ") mode=bridge-pull");
            writeHealth();

            // Surface switches (lockscreen <-> shade) can happen without a
            // fresh setArtwork bind; attachPlayer is the re-apply trigger.
            try {
                Method attachPlayer = Reflect.findMethod(panelCls, "attachPlayer", holderCls);
                Reflect.hook(xposed, attachPlayer, chain -> {
                    Object result = chain.proceed();
                    capturePanel(chain.getThisObject());
                    if (!FailureGuard.isDisabled("artwork-attach")) {
                        try {
                            Object md = currentMediaData(chain.getArg(0));
                            applyArtwork(chain.getArg(0), md);
                        } catch (Throwable t) {
                            Reflect.onRuntimeFailure("artwork-attach",
                                    "callback attachPlayer, after: apply artwork", t);
                        }
                    }
                    return result;
                });
                Diag.ok("artwork-attach",
                        "target=" + PANEL + "#attachPlayer(" + MEDIA_HOLDER + ")");
            } catch (Throwable t) {
                Diag.fail("artwork-attach", PANEL + "#attachPlayer(" + MEDIA_HOLDER + ")", t);
            }
            return true;
        } catch (Throwable t) {
            Diag.fail("artwork-swap",
                    PANEL + "#setArtwork(" + MEDIA_DATA + ", " + MEDIA_HOLDER + ")", t);
            return false;
        }
    }

    private static void applyArtwork(Object holder, Object mediaData) throws Exception {
        if (holder == null || albumViewGetter == null) return;
        Object viewObj = albumViewGetter.invoke(holder);
        if (!(viewObj instanceof ImageView)) return;
        ImageView albumView = (ImageView) viewObj;
        Context hostContext = albumView.getContext();
        lastAlbumView = new WeakReference<>(albumView);
        lastHolder = new WeakReference<>(holder);
        if (mediaData != null) lastMediaData = new WeakReference<>(mediaData);

        ensureBridge(hostContext);
        ensureKeyguardListener(hostContext);
        ensureDetachStop(albumView, holder);
        scheduleFetch();

        if (!lastEnabled) {
            restoreStock(albumView);
            return;
        }

        boolean locked = isDeviceLocked(hostContext);
        if (!SurfacePolicy.shouldApplyWithBattery(locked, lastShadeEnabled,
                lastBatterySaverEnabled, isDeviceInSaver(hostContext))) {
            restoreStock(albumView);
            return;
        }

        // Show what we already have now; a background fetch upgrades it
        // on the next bind or as soon as the fetch completes (posted).
        // With no payload yet, native stock artwork stays (FR-011).
        if (ipcDrawable == null) return;
        if (mediaData != null) {
            // Advisory only: the bridge already guarantees this payload
            // belongs to the companion's current track. Reject only when
            // the panel positively shows a different track.
            if (trackMismatch(mediaTrackKey(mediaData), ipcTrackKey)) {
                if (!mismatchLogged) {
                    mismatchLogged = true;
                    Diag.log("cached artwork does not match current track, keeping stock");
                }
                restoreStock(albumView);
                return;
            }
        }
        boolean animate = SurfacePolicy.shouldAnimate(locked, lastShadeEnabled, lastPlaying);
        applyDrawable(albumView, ipcDrawable, "ipc gen=" + ipcGeneration, ipcGeneration, animate);
    }

    private static void applyDrawable(ImageView albumView, Drawable anim, String source,
                                      long generation, boolean animate) {
        if (!isMainThread(albumView)) {
            // ValueAnimator-based drawables refuse to start off a Looper
            // thread; attach/lock callbacks can arrive on Binder threads.
            albumView.post(() -> applyDrawable(albumView, anim, source, generation, animate));
            return;
        }
        if (needsSwap(albumView.getDrawable(), anim)) {
            synchronized (ORIGINALS) {
                Drawable current = albumView.getDrawable();
                if (!OWNED.contains(current)) {
                    ORIGINALS.put(albumView, current);
                }
            }
            albumView.setImageDrawable(anim);
            Diag.log("artwork applied from " + source);
            lastAppliedSource = source.startsWith("ipc") ? "ipc" : "bundled";
            lastAppliedGeneration = generation;
            lastAppliedAtMs = System.currentTimeMillis();
            writeHealth();
        }
        shadeBlockLogged = false;
        mismatchLogged = false;
        if (anim instanceof Animatable) {
            Animatable animatable = (Animatable) anim;
            if (animate) {
                animatable.start();
            } else {
                animatable.stop();
            }
            String detail = source + " animate=" + animate
                    + " running=" + animatable.isRunning();
            if (!detail.equals(lastAnimStateLogged)) {
                lastAnimStateLogged = detail;
                Diag.log("animation state " + detail);
            }
        }
    }

    /** Fetches the newest payload off the main thread; single-flight. */
    private static void scheduleFetch() {
        if (fetchInFlight || FailureGuard.isDisabled("bridge-fetch")) return;
        fetchInFlight = true;
        int seq = ++fetchSeq;
        // A wedged Binder call must not block fetches forever: release the
        // single-flight slot after a grace period even if the thread stays stuck.
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (fetchSeq == seq) fetchInFlight = false;
        }, 5_000);
        FETCH_EXECUTOR.execute(() -> {
            try {
                FetchResult fetched = fetchLatest();
                if (fetched == null) return;
                lastShadeEnabled = fetched.shadeEnabled;
                lastPlaying = fetched.playing;
                lastEnabled = fetched.enabled;
                lastBatterySaverEnabled = fetched.batterySaverEnabled;
                PayloadEnvelope env = fetched.envelope;
                if (fetched.currentTrackKey != null
                        && !fetched.currentTrackKey.equals(env.trackKey)) {
                    if (!mismatchLogged) {
                        mismatchLogged = true;
                        Diag.log("ipc payload is not the companion current track, keeping stock");
                    }
                    return;
                }
                Object mdNow = lastMediaData != null ? lastMediaData.get() : null;
                if (mdNow != null && trackMismatch(mediaTrackKey(mdNow), env.trackKey)) {
                    if (!mismatchLogged) {
                        mismatchLogged = true;
                        Diag.log("ipc payload track mismatch, keeping stock");
                    }
                    return;
                }
                if (ipcTrackKey != null && !env.trackKey.equals(ipcTrackKey)) {
                    // New track: generations restart from the companion's
                    // counter, so stale-guard state must not block them.
                    fetchGuard.reset();
                }
                Drawable anim;
                if (env.generation == ipcGeneration && ipcDrawable != null) {
                    anim = ipcDrawable;
                } else if (fetchGuard.tryAccept(env.generation)) {
                    anim = decodePayload(env);
                    checkDecodedBounds(anim);
                    OWNED.add(anim);
                    Drawable previous = ipcDrawable;
                    ipcDrawable = anim;
                    ipcGeneration = env.generation;
                    ipcTrackKey = env.trackKey;
                    if (previous instanceof ProceduralMotionDrawable) {
                        ((ProceduralMotionDrawable) previous).release();
                    }
                } else {
                    Diag.log("stale ipc payload ignored gen=" + env.generation);
                    return;
                }
                ImageView view = lastAlbumView != null ? lastAlbumView.get() : null;
                if (view != null) {
                    String source = "ipc gen=" + env.generation;
                    view.post(() -> {
                        boolean lockedNow = isDeviceLocked(view.getContext());
                        Object mdPost = lastMediaData != null ? lastMediaData.get() : null;
                        String postKey = mdPost != null ? mediaTrackKey(mdPost) : null;
                        if (trackMismatch(postKey, env.trackKey)) {
                            if (!mismatchLogged) {
                                mismatchLogged = true;
                                Diag.log("ipc payload track mismatch, keeping stock");
                            }
                            restoreStock(view);
                        } else if (!lastEnabled) {
                            restoreStock(view);
                        } else if (SurfacePolicy.shouldApplyWithBattery(lockedNow,
                                lastShadeEnabled, lastBatterySaverEnabled,
                                isDeviceInSaver(view.getContext()))) {
                            boolean animate = SurfacePolicy.shouldAnimate(
                                    lockedNow, lastShadeEnabled, lastPlaying);
                            applyDrawable(view, anim, source, env.generation, animate);
                        } else {
                            restoreStock(view);
                        }
                    });
                }
            } catch (Throwable t) {
                Reflect.onRuntimeFailure("bridge-fetch", "background fetchLatest", t);
            } finally {
                fetchInFlight = false;
            }
        });
    }

    private static Drawable decodePayload(PayloadEnvelope env) throws Exception {
        if (PayloadEnvelope.FORMAT_JPEG.equals(env.format)) {
            // Bounds first: never allocate a bitmap whose declared size is
            // already over the cap.
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(env.data, 0, env.data.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0
                    || bounds.outWidth > GifHeader.MAX_DIMENSION
                    || bounds.outHeight > GifHeader.MAX_DIMENSION) {
                throw new IllegalArgumentException("jpeg out of bounds: "
                        + bounds.outWidth + "x" + bounds.outHeight);
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            Bitmap bitmap = BitmapFactory.decodeByteArray(env.data, 0, env.data.length, opts);
            if (bitmap == null) throw new IllegalArgumentException("jpeg decode failed");
            return new ProceduralMotionDrawable(bitmap);
        }
        // GIF: reject by header dimensions/frame count before the decoder
        // allocates anything for this payload.
        GifHeader.Info info = GifHeader.parse(env.data);
        GifHeader.requireWithinLimits(info, GifHeader.MAX_DIMENSION, GifHeader.MAX_FRAMES);
        GifDrawable drawable = new GifDrawable(env.data);
        Diag.log("gif decoded " + info.width() + "x" + info.height()
                + " frames=" + drawable.getNumberOfFrames());
        return drawable;
    }

    private static void checkDecodedBounds(Drawable drawable) {
        int w = drawable.getIntrinsicWidth();
        int h = drawable.getIntrinsicHeight();
        int frames = drawable instanceof GifDrawable
                ? ((GifDrawable) drawable).getNumberOfFrames() : 1;
        if (w <= 0 || h <= 0 || w > GifHeader.MAX_DIMENSION || h > GifHeader.MAX_DIMENSION
                || frames > GifHeader.MAX_FRAMES) {
            throw new IllegalArgumentException(
                    "decoded artwork out of bounds: " + w + "x" + h + ", frames=" + frames);
        }
    }

    private static void ensureBridge(Context hostContext) {
        if (bridge != null || bindRequested || hostContext == null
                || FailureGuard.isDisabled("bridge-bind")) return;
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
        if (OWNED.contains(current)) {
            stop(ifAnimatable(current));
            if (current instanceof ProceduralMotionDrawable) {
                ((ProceduralMotionDrawable) current).release();
            }
            Drawable original = ORIGINALS.get(albumView);
            if (original != null && current != original) {
                albumView.setImageDrawable(original);
            }
            if (!shadeBlockLogged) {
                shadeBlockLogged = true;
                Diag.log("stock artwork restored");
            }
        } else if (!shadeBlockLogged) {
            shadeBlockLogged = true;
            Diag.log("keeping stock artwork");
        }
    }

    private static boolean isMainThread(ImageView view) {
        return view.getHandler() == null
                || view.getHandler().getLooper() == Looper.myLooper();
    }

    private static Animatable ifAnimatable(Drawable d) {
        return d instanceof Animatable ? (Animatable) d : null;
    }

    private static void stop(Animatable anim) {
        if (anim != null) anim.stop();
    }

    /**
     * Stops our animation when the player view leaves the window (screen
     * off, surface switch), and re-evaluates on re-attach.
     */
    private static void ensureDetachStop(ImageView albumView, Object holder) {
        synchronized (DETACH_STOP_VIEWS) {
            if (!DETACH_STOP_VIEWS.add(albumView)) return;
        }
        albumView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (FailureGuard.isDisabled("artwork-attach")) return;
                try {
                    Object md = currentMediaData(holder);
                    applyArtwork(holder, md);
                } catch (Throwable t) {
                    Reflect.onRuntimeFailure("artwork-attach",
                            "re-evaluate artwork on view attach", t);
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                Drawable current = albumView.getDrawable();
                if (OWNED.contains(current)) {
                    stop(ifAnimatable(current));
                }
            }
        });
    }

    /**
     * Surface switches (lock/unlock) can happen without any fresh bind or
     * attach callback. Lock-state changes are the reliable trigger to
     * re-evaluate the surface policy on the shared player view.
     */
    private static void ensureKeyguardListener(Context hostContext) {
        if (keyguardListenerRegistered || hostContext == null
                || FailureGuard.isDisabled("keyguard-state")) return;
        try {
            KeyguardManager km = (KeyguardManager)
                    hostContext.getSystemService(Context.KEYGUARD_SERVICE);
            if (km == null) return;
            km.addKeyguardLockedStateListener(hostContext.getMainExecutor(), locked -> {
                if (FailureGuard.isDisabled("keyguard-state")) return;
                Object holder = lastHolder != null ? lastHolder.get() : null;
                if (holder == null) return;
                try {
                    Object md = currentMediaData(holder);
                    applyArtwork(holder, md);
                } catch (Throwable t) {
                    Reflect.onRuntimeFailure("keyguard-state",
                            "re-evaluate artwork on lock state change", t);
                }
            });
            keyguardListenerRegistered = true;
            Diag.log("keyguard lock-state listener registered");
        } catch (Throwable t) {
            Reflect.onRuntimeFailure("keyguard-state", "register lock state listener", t);
        }
    }

    /** Pushes a health snapshot to the companion bridge, only on change. */
    private static void writeHealth() {
        IMotionArtBridge local = bridge;
        if (local == null) return; // retry on the next event once connected
        int failures = FailureGuard.failureCount("artwork-swap");
        boolean disabled = FailureGuard.isDisabled("artwork-swap");
        String signature = lastAppliedSource + "|" + lastAppliedGeneration
                + "|" + failures + "|" + disabled;
        if (signature.equals(lastHealthSignature)) return;
        lastHealthSignature = signature;
        String source = lastAppliedSource == null ? "" : lastAppliedSource;
        long generation = lastAppliedGeneration;
        long appliedAt = lastAppliedAtMs;
        FETCH_EXECUTOR.execute(() -> {
            try {
                local.reportHealth(source, generation, appliedAt, failures, disabled);
            } catch (Throwable t) {
                Diag.failureOnce("health-write", "bridge reportHealth", t);
            }
        });
    }

    private static boolean isDeviceLocked(Context context) {
        KeyguardManager km = (KeyguardManager)
                context.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isDeviceLocked();
    }

    private static boolean isDeviceInSaver(Context context) {
        PowerManager pm = (PowerManager)
                context.getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isPowerSaveMode();
    }

    /**
     * True only when the panel positively identifies a different track
     * than the payload's. An unknown panel key is not a mismatch: the
     * bridge already vouches that the payload is the companion's
     * current track (see FetchResult.currentTrackKey).
     */
    private static boolean trackMismatch(String panelKey, String payloadKey) {
        return panelKey != null && !TrackIdentity.keysCompatible(panelKey, payloadKey);
    }

    private static final class FetchResult {
        final PayloadEnvelope envelope;
        final boolean shadeEnabled;
        final boolean playing;
        final boolean enabled;
        final boolean batterySaverEnabled;
        final String currentTrackKey;

        FetchResult(PayloadEnvelope envelope, boolean shadeEnabled, boolean playing,
                    boolean enabled, boolean batterySaverEnabled, String currentTrackKey) {
            this.envelope = envelope;
            this.shadeEnabled = shadeEnabled;
            this.playing = playing;
            this.enabled = enabled;
            this.batterySaverEnabled = batterySaverEnabled;
            this.currentTrackKey = currentTrackKey;
        }
    }

    private static FetchResult fetchLatest() throws Exception {
        IMotionArtBridge local = bridge;
        if (local == null) return null;
        Bundle bundle = local.fetchLatest();
        if (bundle == null) return null;

        if (bundle.containsKey(BridgeService.KEY_SHM)) {
            byte[] data = readSharedMemory(bundle);
            String expected = bundle.getString(BridgeService.KEY_SHA256);
            if (expected != null && !PayloadHash.sha256Hex(data).equals(expected)) {
                throw new SecurityException("shm payload hash mismatch");
            }
            PayloadEnvelope env = PayloadEnvelope.create(
                    bundle.getLong(BridgeService.KEY_GENERATION),
                    bundle.getString(BridgeService.KEY_TRACK_KEY),
                    bundle.getString(BridgeService.KEY_FORMAT),
                    data);
            boolean shadeEnabled = bundle.getBoolean(BridgeService.KEY_SHADE_ENABLED, false);
            boolean playing = bundle.getBoolean(BridgeService.KEY_PLAYING, false);
            return new FetchResult(env, shadeEnabled, playing,
                    bundle.getBoolean(BridgeService.KEY_ENABLED, true),
                    bundle.getBoolean(BridgeService.KEY_BATTERY_SAVER_ENABLED, false),
                    bundle.getString(BridgeService.KEY_CURRENT_TRACK_KEY));
        }

        byte[] data = bundle.getByteArray(BridgeService.KEY_DATA);
        String expectedHash = bundle.getString(BridgeService.KEY_SHA256);
        if (expectedHash != null && data != null
                && !PayloadHash.sha256Hex(data).equals(expectedHash)) {
            throw new SecurityException("payload hash mismatch");
        }
        PayloadEnvelope env = PayloadEnvelope.create(
                bundle.getLong(BridgeService.KEY_GENERATION),
                bundle.getString(BridgeService.KEY_TRACK_KEY),
                bundle.getString(BridgeService.KEY_FORMAT),
                data);
        boolean shadeEnabled = bundle.getBoolean(BridgeService.KEY_SHADE_ENABLED, false);
        boolean playing = bundle.getBoolean(BridgeService.KEY_PLAYING, false);
        return new FetchResult(env, shadeEnabled, playing,
                bundle.getBoolean(BridgeService.KEY_ENABLED, true),
                bundle.getBoolean(BridgeService.KEY_BATTERY_SAVER_ENABLED, false),
                bundle.getString(BridgeService.KEY_CURRENT_TRACK_KEY));
    }

    private static byte[] readSharedMemory(Bundle bundle) throws Exception {
        SharedMemory shm = bundle.getParcelable(
                BridgeService.KEY_SHM, SharedMemory.class);
        if (shm == null) throw new SecurityException("missing shared memory");
        try {
            ByteBuffer buffer = shm.mapReadOnly();
            byte[] data = new byte[buffer.remaining()];
            buffer.get(data);
            SharedMemory.unmap(buffer);
            return data;
        } finally {
            shm.close();
        }
    }

    /**
     * The holder's current MediaData when the resolved field provides one,
     * else the last bound MediaData. Attach/keyguard re-evaluations must
     * not validate against a previous track's cached MediaData.
     */
    private static void capturePanel(Object panel) {
        if (panel != null) lastPanel = new WeakReference<>(panel);
    }

    private static Object currentMediaData(Object holder) {
        Field holderField = holderMediaDataField;
        if (holderField != null && holder != null) {
            try {
                Object value = holderField.get(holder);
                if (value != null) return value;
            } catch (Throwable ignored) {
            }
        }
        // The panel keeps the current MediaData in its own field (updated
        // by bindPlayer before setArtwork); prefer it over our cached copy
        // so attach/keyguard re-evaluations validate the displayed track.
        Field panelField = panelMediaDataField;
        Object panel = lastPanel != null ? lastPanel.get() : null;
        if (panelField != null && panel != null) {
            try {
                Object value = panelField.get(panel);
                if (value != null) return value;
            } catch (Throwable ignored) {
            }
        }
        return lastMediaData != null ? lastMediaData.get() : null;
    }

    /** Track key of the panel's current MediaData, or null when unknown. */
    private static String mediaTrackKey(Object mediaData) {
        try {
            Object song = mediaData.getClass().getMethod("getSong").invoke(mediaData);
            Object artist = mediaData.getClass().getMethod("getArtist").invoke(mediaData);
            TrackIdentity identity = TrackIdentity.from(
                    song == null ? null : song.toString(),
                    artist == null ? null : artist.toString(), null, -1);
            return identity == null ? null : identity.trackKey;
        } catch (Throwable t) {
            return null;
        }
    }
}
