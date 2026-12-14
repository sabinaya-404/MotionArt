package com.starboii.motionart;

import android.service.notification.NotificationListenerService;
import android.util.Log;

/**
 * Notification listener that unlocks MediaSession access.
 *
 * Session observation lands in the next step; this class currently only
 * tracks the listener lifecycle so the companion can show grant state.
 */
public class PlaybackListenerService extends NotificationListenerService {

    private static final String TAG = "MotionArt";

    private static volatile PlaybackListenerService instance;

    static boolean isConnected() {
        return instance != null;
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instance = this;
        Log.i(TAG, "notification listener connected");
    }

    @Override
    public void onListenerDisconnected() {
        if (instance == this) instance = null;
        Log.i(TAG, "notification listener disconnected");
        super.onListenerDisconnected();
    }
}
