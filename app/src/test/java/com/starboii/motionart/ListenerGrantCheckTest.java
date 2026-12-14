package com.starboii.motionart;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ListenerGrantCheckTest {

    private static final String PKG = "com.starboii.motionart";

    @Test
    public void grantedWhenOwnPackageListed() {
        String enabled = "com.example.other/com.example.OtherService:"
                + PKG + "/com.starboii.motionart.PlaybackListenerService";
        assertTrue(ListenerGrantCheck.isGranted(enabled, PKG));
    }

    @Test
    public void notGrantedWhenAbsentOrEmpty() {
        assertFalse(ListenerGrantCheck.isGranted(null, PKG));
        assertFalse(ListenerGrantCheck.isGranted("", PKG));
        assertFalse(ListenerGrantCheck.isGranted("com.example.other/Other", PKG));
    }

    @Test
    public void similarPackageNamesDoNotMatch() {
        assertFalse(ListenerGrantCheck.isGranted(
                "com.starboii.motionart2/com.starboii.motionart2.Service", PKG));
        assertFalse(ListenerGrantCheck.isGranted(
                "com.starboii.motionartx/Service", PKG));
    }
}
