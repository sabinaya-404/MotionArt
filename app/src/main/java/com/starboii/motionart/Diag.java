package com.starboii.motionart;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Diagnostics sink. Installed by the module entry point before any hook runs. */
final class Diag {

    private static final String PREFIX = "MotionArt: ";

    interface Logger {
        void log(String message);
        void log(Throwable t);
    }

    private static volatile Logger logger;
    private static final Set<String> ONCE_KEYS = ConcurrentHashMap.newKeySet();

    private Diag() {
    }

    static void setLogger(Logger l) {
        logger = l;
    }

    static void ok(String hook, String detail) {
        log("hook=" + hook + " ok " + detail);
    }

    static void fail(String hook, String target, Throwable t) {
        log("hook=" + hook + " failed target=" + target + " exception=" + describe(t));
        log(t);
    }

    static void failureOnce(String hook, String target, Throwable t) {
        if (!ONCE_KEYS.add(hook + "@" + target)) return;
        log("hook=" + hook + " runtime failure target=" + target + " exception=" + describe(t));
        log(t);
    }

    static void log(String message) {
        Logger l = logger;
        if (l != null) {
            try {
                l.log(PREFIX + message);
            } catch (Throwable ignored) {
                // Diagnostics must never break the host process.
            }
        }
    }

    static void log(Throwable t) {
        Logger l = logger;
        if (l != null && t != null) {
            try {
                l.log(t);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String describe(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (sb.length() > 0) sb.append(" <- ");
            sb.append(c.getClass().getSimpleName());
            if (c.getMessage() != null) sb.append(": ").append(c.getMessage());
        }
        return sb.toString();
    }
}
