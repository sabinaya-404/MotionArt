package com.starboii.motionart;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Per-hook runtime failure circuit breaker. */
final class FailureGuard {

    static final int MAX_RUNTIME_FAILURES_PER_HOOK = 20;

    private static final Map<String, AtomicInteger> FAILURES = new ConcurrentHashMap<>();
    private static final Set<String> DISABLED = ConcurrentHashMap.newKeySet();

    private FailureGuard() {
    }

    static boolean isDisabled(String hook) {
        return DISABLED.contains(hook);
    }

    static int failureCount(String hook) {
        AtomicInteger count = FAILURES.get(hook);
        return count == null ? 0 : count.get();
    }

    /** Returns true only for the call that trips the breaker. */
    static boolean recordFailure(String hook) {
        if (DISABLED.contains(hook)) return false;
        int failures = FAILURES.computeIfAbsent(hook, k -> new AtomicInteger()).incrementAndGet();
        return failures >= MAX_RUNTIME_FAILURES_PER_HOOK && DISABLED.add(hook);
    }

    /** Test-only: clears all failure counts and disabled hooks between tests. */
    static void resetForTest() {
        FAILURES.clear();
        DISABLED.clear();
    }
}
