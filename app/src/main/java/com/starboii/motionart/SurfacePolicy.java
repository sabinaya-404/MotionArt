package com.starboii.motionart;

/**
 * Where the artwork is being shown decides whether animation applies.
 *
 * Lock screen: always animate (default on, no toggle).
 * Notification shade: static stock artwork by default; animate only when
 * the user has explicitly toggled shade animation on in the companion.
 */
final class SurfacePolicy {

    private SurfacePolicy() {
    }

    static boolean shouldApply(boolean deviceLocked, boolean shadeEnabled) {
        return deviceLocked || shadeEnabled;
    }

    /** Animation runs only on an allowed surface while playback is active. */
    static boolean shouldAnimate(boolean deviceLocked, boolean shadeEnabled, boolean playing) {
        return playing && shouldApply(deviceLocked, shadeEnabled);
    }

    /**
     * True when the view currently shows native stock artwork, so it is
     * worth remembering as the restore target before swapping ours in.
     */
    static boolean shouldCaptureOriginal(Object current, Object first, Object second) {
        return !isAppliedDrawable(current, first, second);
    }

    /** True when the view currently shows one of our animated drawables. */
    static boolean isAppliedDrawable(Object current, Object first, Object second) {
        return current != null && (current == first || current == second);
    }
}
