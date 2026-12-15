package com.starboii.motionart;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Shared keys and formatting for hook health data in remote preferences. */
final class HookHealth {

    static final String GROUP = "diagnostics";
    static final String KEY_INSTALLED = "hook_installed";
    static final String KEY_LAST_SOURCE = "last_source";
    static final String KEY_LAST_GENERATION = "last_generation";
    static final String KEY_LAST_APPLIED_AT = "last_applied_at_ms";
    static final String KEY_FAILURES = "failures";
    static final String KEY_DISABLED = "auto_disabled";

    private HookHealth() {
    }

    static String format(boolean installed, String source, long generation,
                         long appliedAtMs, int failures, boolean disabled) {
        if (!installed) return "Hook health: not installed in SystemUI yet.";
        StringBuilder sb = new StringBuilder("Hook: installed");
        if (source != null && !source.isBlank()) {
            sb.append(" · last applied ").append(source);
            if (generation > 0) sb.append(" gen=").append(generation);
            if (appliedAtMs > 0) {
                sb.append(" at ").append(
                        new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(appliedAtMs)));
            }
        }
        sb.append(" · failures ").append(failures);
        if (disabled) sb.append(" · AUTO-DISABLED (restart the SystemUI scope)");
        return sb.toString();
    }
}
