package com.starboii.motionart;

/** Pure parsing of the system's enabled-notification-listeners setting. */
final class ListenerGrantCheck {

    private ListenerGrantCheck() {
    }

    /**
     * The setting is a colon-separated list of flattened component names
     * (package/class). Granted when one entry's package matches ours.
     */
    static boolean isGranted(String enabledListeners, String ownPackage) {
        if (enabledListeners == null || enabledListeners.isBlank() || ownPackage == null) {
            return false;
        }
        for (String entry : enabledListeners.split(":")) {
            int slash = entry.indexOf('/');
            String pkg = slash >= 0 ? entry.substring(0, slash) : entry;
            if (pkg.equals(ownPackage)) return true;
        }
        return false;
    }
}
