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

    private MediaSessionManager sessionManager;
    private ComponentName listenerComponent;
    private MediaController activeController;
    private TrackPublisher publisher;
    private String lastLoggedState = "";

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
            controllers -> refreshActiveController();

    private final MediaController.Callback controllerCallback = new MediaController.Callback() {
        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            updateFromController(activeController);
        }

        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            updateFromController(activeController);
        }

        @Override
        public void onSessionDestroyed() {
            detachController();
            currentIdentity = null;
            currentPlaying = false;
            currentPackage = null;
            LatestArtwork.clear();
            if (publisher != null) publisher.resetSession();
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

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        Log.i(TAG, "notification listener connected");
        try {
            SharedPreferences prefs = getSharedPreferences("bridge_proof", MODE_PRIVATE);
            GenerationCounter counter = new GenerationCounter(
                    new PrefsGenerationStore(prefs, "generation"));
            publisher = new TrackPublisher(ArtworkCache.getInstance(this), counter);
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
            if (next == activeController) {
                updateFromController(next);
                return;
            }
            detachController();
            activeController = next;
            if (next != null) {
                next.registerCallback(controllerCallback, new Handler(Looper.getMainLooper()));
                updateFromController(next);
            } else {
                currentIdentity = null;
                currentPlaying = false;
                currentPackage = null;
                Log.i(TAG, "no active media session");
            }
        } catch (Throwable t) {
            Log.w(TAG, "active session refresh failed", t);
        }
    }

    private void detachController() {
        if (activeController != null) {
            try {
                activeController.unregisterCallback(controllerCallback);
            } catch (Throwable ignored) {
            }
            activeController = null;
        }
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
