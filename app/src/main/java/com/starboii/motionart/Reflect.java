package com.starboii.motionart;

import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/** Reflection lookups and hook installation that name what failed. */
final class Reflect {

    static final class LookupException extends RuntimeException {
        LookupException(String target, Throwable cause) {
            super(target, cause);
        }
    }

    private Reflect() {
    }

    static Class<?> findClass(String name, ClassLoader cl) {
        try {
            return Class.forName(name, false, cl);
        } catch (Throwable t) {
            throw new LookupException("class " + name, t);
        }
    }

    static Method findMethod(Class<?> owner, String name, Class<?>... parameterTypes) {
        String target = "method " + owner.getName() + "#" + name + describe(parameterTypes);
        for (Class<?> k = owner; k != null; k = k.getSuperclass()) {
            try {
                Method m = k.getDeclaredMethod(name, parameterTypes);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                // keep walking up the hierarchy
            } catch (Throwable t) {
                throw new LookupException(target, t);
            }
        }
        throw new LookupException(target, new NoSuchMethodException(name));
    }

    /** First field of the given type walking up the hierarchy, or null. */
    static Field findFieldOfType(Class<?> owner, Class<?> type) {
        for (Class<?> k = owner; k != null; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (f.getType() == type) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        return null;
    }

    static void hook(XposedInterface xposed, Executable executable,
                     XposedInterface.Hooker hooker) {
        try {
            xposed.hook(executable).intercept(hooker);
        } catch (Throwable t) {
            throw new LookupException("hook " + executable, t);
        }
    }

    static void onRuntimeFailure(String hook, String target, Throwable t) {
        boolean tripped = FailureGuard.recordFailure(hook);
        Diag.failureOnce(hook, target, t);
        if (tripped) {
            Diag.log("hook=" + hook + " auto-disabled after "
                    + FailureGuard.MAX_RUNTIME_FAILURES_PER_HOOK + " runtime failures");
        }
    }

    private static String describe(Class<?>[] parameterTypes) {
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < parameterTypes.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(parameterTypes[i].getSimpleName());
        }
        return sb.append(')').toString();
    }
}
