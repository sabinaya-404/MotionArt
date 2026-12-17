package com.starboii.motionart;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Animatable;

/**
 * Draws a static bitmap with a slow procedural zoom/pan (Ken Burns style):
 * zoom from 1.0 to {@link ProceduralMotionMath#MAX_ZOOM} and back over the
 * cycle in {@link #CYCLE_MS}. This is our generated motion over a still
 * cover, not artist animation.
 */
final class ProceduralMotionDrawable extends Drawable implements Animatable {

    /** One zoom-in and back cycle; slow enough to read as ambient motion. */
    private static final long CYCLE_MS = 10_000;

    private final Bitmap bitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private ValueAnimator animator;
    private float progress;

    ProceduralMotionDrawable(Bitmap bitmap) {
        this.bitmap = bitmap;
    }

    private void ensureAnimator() {
        if (animator != null) return;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(CYCLE_MS);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.addUpdateListener(a -> {
            progress = (Float) a.getAnimatedValue();
            invalidateSelf();
        });
    }

    @Override
    public void start() {
        ensureAnimator();
        animator.start();
    }

    @Override
    public void stop() {
        if (animator != null) animator.pause();
    }

    /** Fully releases the animator when this drawable is discarded. */
    void release() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    public boolean isRunning() {
        return animator != null && animator.isRunning();
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || bitmap == null) return;
        float coverScale = Math.max(
                (float) bounds.width() / bitmap.getWidth(),
                (float) bounds.height() / bitmap.getHeight());
        float scale = coverScale * ProceduralMotionMath.scaleFor(progress);
        float scaledW = bitmap.getWidth() * scale;
        float scaledH = bitmap.getHeight() * scale;
        float dx = bounds.left + (bounds.width() - scaledW) / 2f
                + ProceduralMotionMath.panOffsetPx(progress, scaledW, bounds.width());
        float dy = bounds.top + (bounds.height() - scaledH) / 2f;
        canvas.save();
        canvas.clipRect(bounds);
        canvas.drawBitmap(bitmap, null, new RectF(dx, dy, dx + scaledW, dy + scaledH), paint);
        canvas.restore();
    }

    @Override
    public int getIntrinsicWidth() {
        return bitmap == null ? -1 : bitmap.getWidth();
    }

    @Override
    public int getIntrinsicHeight() {
        return bitmap == null ? -1 : bitmap.getHeight();
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
    }

    @Override
    public int getAlpha() {
        return paint.getAlpha();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public ColorFilter getColorFilter() {
        return paint.getColorFilter();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
