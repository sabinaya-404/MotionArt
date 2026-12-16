package com.starboii.motionart;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Bakes a looping animated GIF from a static cover using our own motion,
 * palette, and encoder. The motion is a ping-pong zoom/pan, so the loop
 * starts and ends on the same frame.
 */
final class ArtworkBaker {

    static final int OUTPUT_SIZE = 480;
    static final int FRAMES = 16;
    static final int DELAY_CS = 8; // 80 ms per frame, about 1.3 s per loop

    private ArtworkBaker() {
    }

    /** Maps 0..1 across frames to 0..1..0, so frame 0 and the last frame match. */
    static float pingPong(float frameFraction) {
        float p = ProceduralMotionMath.clamp01(frameFraction);
        return p <= 0.5f ? p * 2f : (1f - p) * 2f;
    }

    static byte[] bake(Bitmap cover) throws IOException {
        if (cover == null || cover.getWidth() <= 0 || cover.getHeight() <= 0) {
            throw new IOException("invalid cover bitmap");
        }
        int size = Math.min(OUTPUT_SIZE, Math.max(cover.getWidth(), cover.getHeight()));
        Bitmap frameBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frameBitmap);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        int[] pixels = new int[size * size];
        List<byte[]> frames = new ArrayList<>(FRAMES);
        int[] palette = null;
        try {
            for (int i = 0; i < FRAMES; i++) {
                float progress = pingPong(i / (float) (FRAMES - 1));
                float scale = Math.max(
                        (float) size / cover.getWidth(),
                        (float) size / cover.getHeight())
                        * ProceduralMotionMath.scaleFor(progress);
                float scaledW = cover.getWidth() * scale;
                float scaledH = cover.getHeight() * scale;
                float dx = (size - scaledW) / 2f
                        + ProceduralMotionMath.panOffsetPx(progress, scaledW, size);
                float dy = (size - scaledH) / 2f;

                canvas.drawColor(0xFF000000);
                Matrix matrix = new Matrix();
                matrix.setScale(scale, scale);
                matrix.postTranslate(dx, dy);
                canvas.drawBitmap(cover, matrix, paint);
                frameBitmap.getPixels(pixels, 0, size, 0, 0, size, size);
                if (palette == null) {
                    // One palette for all frames from the first frame keeps
                    // the animation stable; per-frame palettes would shimmer.
                    palette = GifQuantizer.quantize(pixels, 256);
                }
                frames.add(GifQuantizer.index(pixels, palette));
            }
        } finally {
            frameBitmap.recycle();
        }
        return GifEncoder.encode(size, size, palette, frames, DELAY_CS);
    }
}
