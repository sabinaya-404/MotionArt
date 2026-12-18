package com.starboii.motionart;

import android.os.Bundle;

import com.starboii.motionart.IMotionArtArtworkCallback;

interface IMotionArtBridge {
    Bundle fetchLatest();
    void reportHealth(String source, long generation, long appliedAtMs, int failures, boolean disabled);
    void registerArtworkCallback(IMotionArtArtworkCallback callback);
    void unregisterArtworkCallback(IMotionArtArtworkCallback callback);
}
