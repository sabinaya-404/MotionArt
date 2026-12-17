package com.starboii.motionart;

import android.content.ComponentName;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Notification listener that unlocks MediaSession access, then observes
 * the active session: track metadata and playback state, package-agnostic.
 */
public class PlaybackListenerService extends NotificationListenerService {

    private static final String TAG = "MotionArt";

    private static volatile PlaybackListenerService instance;
    private static volatile TrackIdentity currentIdentity;
    private static volatile boolean currentPlaying;
    private static volatile String currentPackage;
    private static volatile ArtworkOutcome currentOutcome = ArtworkOutcome.none();

    private MediaSessionManager sessionManager;
    private ComponentName listenerComponent;
    private MediaController activeController;
    // Every controller we hold a callback on, matched by session token:
    // getActiveSessions returns fresh wrapper instances on each call.
    private final List<MediaController> registeredControllers = new ArrayList<>();
    private TrackPublisher publisher;
    private String lastLoggedState = "";

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
            controllers -> refreshActiveController();

    // Registered on every active controller, not just the selected one:
    // another player starting playback must be able to take over, which
    // only refreshActiveController (preferring STATE_PLAYING) can decide.
    private final MediaController.Callback controllerCallback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            refreshActiveController();
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            refreshActiveController();
        }

        @Override
        public void onSessionDestroyed() {
            // That session leaves the active list; refresh picks any
            // remaining session or clears state when none are left.
            refreshActiveController();
            Log.i(TAG, "media session destroyed");
        }
    };

    static boolean isConnected() {
        return instance != null;
    }

    static TrackIdentity currentIdentity() {
        return currentIdentity;
    }

    static boolean isCurrentPlaying() {
        return currentPlaying;
    }

    /** Latest per-track artwork outcome, recorded by the publisher (FR-029). */
    static void recordOutcome(String trackKey, ArtworkOutcome.Kind kind) {
        currentOutcome = ArtworkOutcome.of(trackKey, kind);
    }

    static ArtworkOutcome currentOutcome() {
        return currentOutcome;
    }

    private static void clearOutcome() {
        currentOutcome = ArtworkOutcome.none();
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        Log.i(TAG, "notification listener connected");
        try {
            SharedPreferences prefs = getSharedPreferences("bridge_proof", MODE_PRIVATE);
            GenerationCounter counter = new GenerationCounter(
                    new PrefsGenerationStore(prefs, "generation"));
            publisher = new TrackPublisher(ArtworkCache.getInstance(this), counter,
                    getApplicationContext());
            sessionManager = getSystemService(MediaSessionManager.class);
            listenerComponent = new ComponentName(this, PlaybackListenerService.class);
            if (sessionManager != null) {
                sessionManager.addOnActiveSessionsChangedListener(
                        sessionsChanged, listenerComponent);
                refreshActiveController();
            }
        } catch (Throwable t) {
            Log.w(TAG, "session observation setup failed", t);
        }
    }

    @Override
    public void onListenerDisconnected() {
        try {
            if (sessionManager != null) {
                sessionManager.removeOnActiveSessionsChangedListener(sessionsChanged);
            }
        } catch (Throwable t) {
            Log.w(TAG, "session listener removal failed", t);
        }
        detachController();
        if (instance == this) instance = null;
        currentIdentity = null;
        currentPlaying = false;
        currentPackage = null;
        clearOutcome();
        Log.i(TAG, "notification listener disconnected");
        super.onListenerDisconnected();
    }

    private void refreshActiveController() {
        if (sessionManager == null || listenerComponent == null) return;
        try {
            List<MediaController> controllers =
                    sessionManager.getActiveSessions(listenerComponent);
            MediaController next = null;
            for (MediaController candidate : controllers) {
                PlaybackState s = candidate.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                    next = candidate;
                    break;
                }
            }
            if (next == null && !controllers.isEmpty()) next = controllers.get(0);
            syncRegistrations(controllers);
            if (sameSession(next, activeController)) {
                if (next != null) updateFromController(next);
                return;
            }
            activeController = next;
            if (next != null) {
                updateFromController(next);
            } else {
                currentIdentity = null;
                currentPlaying = false;
                currentPackage = null;
                clearOutcome();
                LatestArtwork.clear();
                if (publisher != null) publisher.resetSession();
                Log.i(TAG, "no active media session");
            }
        } catch (Throwable t) {
            Log.w(TAG, "active session refresh failed", t);
        }
    }

    private void detachController() {
        for (MediaController controller : registeredControllers) {
            try {
                controller.unregisterCallback(controllerCallback);
            } catch (Throwable ignored) {
            }
        }
        registeredControllers.clear();
        activeController = null;
    }

    /** Keeps callback registrations in step with the sessions that exist. */
    private void syncRegistrations(List<MediaController> controllers) {
        registeredControllers.removeIf(registered -> {
            boolean stillActive = false;
            for (MediaController controller : controllers) {
                if (sameSession(registered, controller)) {
                    stillActive = true;
                    break;
                }
            }
            if (!stillActive) {
                try {
                    registered.unregisterCallback(controllerCallback);
                } catch (Throwable ignored) {
                }
            }
            return !stillActive;
        });
        Handler handler = null;
        for (MediaController controller : controllers) {
            boolean alreadyRegistered = false;
            for (MediaController registered : registeredControllers) {
                if (sameSession(registered, controller)) {
                    alreadyRegistered = true;
                    break;
                }
            }
            if (!alreadyRegistered) {
                if (handler == null) handler = new Handler(Looper.getMainLooper());
                controller.registerCallback(controllerCallback, handler);
                registeredControllers.add(controller);
            }
        }
    }

    private static boolean sameSession(MediaController a, MediaController b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.getSessionToken().equals(b.getSessionToken());
    }

    private void updateFromController(MediaController controller) {
        if (controller == null) return;
        MediaMetadata metadata = controller.getMetadata();
        String title = null;
        String artist = null;
        String album = null;
        long durationMs = -1;
        if (metadata != null) {
            title = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            if (title == null || title.isBlank()) {
                title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
            }
            artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
            album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM);
            durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        }
        currentIdentity = TrackIdentity.from(title, artist, album, durationMs);
        PlaybackState state = controller.getPlaybackState();
        currentPlaying = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        currentPackage = controller.getPackageName();
        String stateKey = (currentIdentity != null ? currentIdentity.trackKey : "null")
                + "|" + currentPlaying + "|" + currentPackage;
        if (!stateKey.equals(lastLoggedState)) {
            lastLoggedState = stateKey;
            if (currentIdentity != null) {
                Log.i(TAG, "track: " + currentIdentity.title + " by " + currentIdentity.artist
                        + " playing=" + currentPlaying + " pkg=" + currentPackage
                        + " key=" + currentIdentity.trackKey);
            } else {
                Log.i(TAG, "session without usable metadata pkg=" + currentPackage
                        + " playing=" + currentPlaying);
            }
        }
        if (currentIdentity != null && publisher != null) {
            try {
                publisher.publishIfChanged(currentIdentity);
            } catch (Throwable t) {
                Log.w(TAG, "track publish failed", t);
            }
        }
    }
}
