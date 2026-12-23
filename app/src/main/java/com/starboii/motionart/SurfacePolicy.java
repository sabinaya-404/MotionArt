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
     * Battery-saver gate: when the user opts in and the device is in
     * power-save mode, artwork is not applied so animation stops and
     * decoding work is avoided. Compression of the check into one
     * place keeps the hook simple.
     */
    static boolean shouldApplyWithBattery(boolean deviceLocked, boolean shadeEnabled,
                                          boolean batterySaverEnabled, boolean deviceInSaver) {
        return shouldApply(deviceLocked, shadeEnabled)
                && !(batterySaverEnabled && deviceInSaver);
    }

}
