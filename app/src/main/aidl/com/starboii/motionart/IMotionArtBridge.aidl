package com.starboii.motionart;

import android.os.Bundle;

interface IMotionArtBridge {
    Bundle fetchLatest();
    void reportHealth(String source, long generation, long appliedAtMs, int failures, boolean disabled);
}
