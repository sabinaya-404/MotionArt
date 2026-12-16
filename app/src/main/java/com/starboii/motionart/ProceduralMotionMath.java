package com.starboii.motionart;

/** Pure math for procedural zoom/pan over a static cover. */
final class ProceduralMotionMath {

    static final float MAX_ZOOM = 1.28f;

    private ProceduralMotionMath() {
    }

    static float clamp01(float progress) {
        if (progress < 0f) return 0f;
        if (progress > 1f) return 1f;
        return progress;
    }

    static float scaleFor(float progress) {
        return 1f + (MAX_ZOOM - 1f) * clamp01(progress);
    }

    /** Horizontal drift as a fraction of width: -0.5 (start) to +0.5 (end). */
    static float panFractionFor(float progress) {
        return clamp01(progress) - 0.5f;
    }

    /**
     * Pixel pan offset, limited to the zoom margin so the bitmap always
     * covers the bounds (zero pan at scale 1.0, when there is no margin).
     */
    static float panOffsetPx(float progress, float scaledW, float boundsW) {
        float excess = Math.max(0f, scaledW - boundsW);
        return panFractionFor(progress) * excess;
    }
}
