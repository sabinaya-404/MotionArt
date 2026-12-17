package com.starboii.motionart;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Fetches genuine live artwork from the community canvas index and
 * transcodes the clip to a looping GIF that fits the existing
 * envelope/cache/hook pipeline unchanged.
 *
 * <p>Behavior adapted from BitChord's CommunityCanvas + canvas playback
 * (GPL-3.0, https://github.com/kushagrasinghx/BitChord), reimplemented
 * here in Java for MotionArt; see NOTICE. HLS (.m3u8) entries are not
 * handled yet — MP4 entries only.
 */
final class LiveArtworkFetcher {

    private static final String TAG = "MotionArt";
    private static final String MANIFEST_URL =
            "https://vivimusicanvas.mkmdevilmi.workers.dev/canvas.json";
    private static final String USER_AGENT =
            "MotionArt/0.1 (https://github.com/sabinaya-404/MotionArt)";
    private static final long MANIFEST_TTL_MS = 30L * 60 * 1000;
    private static final long MAX_MANIFEST_BYTES = 1024 * 1024;
    private static final long MAX_SOURCE_BYTES = 32L * 1024 * 1024;
    private static final int SAMPLE_FRAMES = 24;

    private static List<CommunityCanvasIndex.Entry> cachedEntries = List.of();
    private static long manifestFetchedAtMs;

    private LiveArtworkFetcher() {
    }

    /**
     * Returns transcoded GIF bytes for the track's community clip, or null
     * when the index has no MP4 clip for it or any step fails. Expected
     * misses are logged, not thrown.
     */
    static byte[] fetchLiveGif(Context context, TrackIdentity identity) {
        CommunityCanvasIndex.Entry entry =
                CommunityCanvasIndex.find(manifest(), identity);
        if (entry == null) {
            Log.i(TAG, "live-artwork: no community entry for key=" + identity.trackKey);
            return null;
        }
        if (!CommunityCanvasIndex.isMp4(entry.url())) {
            Log.i(TAG, "live-artwork: entry is not MP4 yet (hls unsupported): " + entry.song());
            return null;
        }
        File temp = null;
        try {
            temp = File.createTempFile("live-artwork", ".mp4", context.getCacheDir());
            if (!download(entry.url(), temp, MAX_SOURCE_BYTES)) {
                Log.i(TAG, "live-artwork: download failed or too large: " + entry.song());
                return null;
            }
            byte[] gif = transcode(temp);
            Log.i(TAG, "live-artwork: transcoded key=" + identity.trackKey
                    + (gif == null ? " failed" : " bytes=" + gif.length));
            return gif;
        } catch (Exception e) {
            Log.w(TAG, "live-artwork: fetch failed key=" + identity.trackKey, e);
            return null;
        } finally {
            if (temp != null) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    private static synchronized List<CommunityCanvasIndex.Entry> manifest() {
        long now = System.currentTimeMillis();
        if (!cachedEntries.isEmpty() && now - manifestFetchedAtMs < MANIFEST_TTL_MS) {
            return cachedEntries;
        }
        byte[] body = downloadBytes(MANIFEST_URL, MAX_MANIFEST_BYTES);
        if (body != null) {
            try {
                List<CommunityCanvasIndex.Entry> parsed =
                        CommunityCanvasIndex.parse(new String(body, StandardCharsets.UTF_8));
                if (!parsed.isEmpty()) {
                    cachedEntries = parsed;
                    Log.i(TAG, "live-artwork: manifest holds " + parsed.size() + " entries");
                }
            } catch (Exception e) {
                Log.w(TAG, "live-artwork: manifest parse failed", e);
            }
        }
        // Serve whatever we already have rather than losing the index for
        // the TTL because one fetch failed.
        manifestFetchedAtMs = now;
        return cachedEntries;
    }

    private static byte[] transcode(File videoFile) throws Exception {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(videoFile.getAbsolutePath());
            long durationMs = parseDurationMs(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            List<byte[]> frames = new ArrayList<>(SAMPLE_FRAMES);
            int size = ArtworkBaker.OUTPUT_SIZE;
            int[] pixels = new int[size * size];
            int[] palette = null;
            for (int i = 0; i < SAMPLE_FRAMES; i++) {
                Bitmap frame = sampleFrame(retriever, durationMs, i);
                if (frame == null) continue;
                Bitmap square = centerSquareScaled(frame, size);
                if (square != frame) frame.recycle();
                try {
                    square.getPixels(pixels, 0, size, 0, 0, size, size);
                } finally {
                    square.recycle();
                }
                if (palette == null) {
                    palette = GifQuantizer.quantize(pixels, 256);
                }
                frames.add(GifQuantizer.index(pixels, palette));
            }
            if (frames.size() < 2 || palette == null) return null;
            int delayCs = durationMs > 0
                    ? clampDelay(Math.round(durationMs / (double) frames.size() / 10.0))
                    : ArtworkBaker.DELAY_CS;
            byte[] gif = GifEncoder.encode(size, size, palette, frames, delayCs);
            GifHeader.requireWithinLimits(GifHeader.parse(gif),
                    GifHeader.MAX_DIMENSION, GifHeader.MAX_FRAMES);
            return gif;
        } finally {
            retriever.release();
        }
    }

    private static Bitmap sampleFrame(MediaMetadataRetriever retriever,
                                      long durationMs, int index) {
        long timeUs = durationMs > 0
                ? durationMs * 1000L * index / SAMPLE_FRAMES
                : index * 125_000L;
        return retriever.getFrameAtTime(timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST);
    }

    private static Bitmap centerSquareScaled(Bitmap source, int size) {
        int side = Math.min(source.getWidth(), source.getHeight());
        int x = (source.getWidth() - side) / 2;
        int y = (source.getHeight() - side) / 2;
        Bitmap cropped = Bitmap.createBitmap(source, x, y, side, side);
        if (side == size) return cropped;
        Bitmap scaled = Bitmap.createScaledBitmap(cropped, size, size, true);
        if (scaled != cropped) cropped.recycle();
        return scaled;
    }

    private static long parseDurationMs(String value) {
        try {
            return value == null ? 0 : Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int clampDelay(long delayCs) {
        if (delayCs < 2) return 2;
        if (delayCs > 100) return 100;
        return (int) delayCs;
    }

    private static byte[] downloadBytes(String url, long maxBytes) {
        HttpURLConnection conn = open(url);
        if (conn == null) return null;
        try {
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                if (!copyBounded(in, out, maxBytes)) return null;
                return out.toByteArray();
            }
        } catch (Exception e) {
            Log.w(TAG, "live-artwork: download failed: " + url, e);
            return null;
        } finally {
            conn.disconnect();
        }
    }

    private static boolean download(String url, File dest, long maxBytes) {
        HttpURLConnection conn = open(url);
        if (conn == null) return false;
        try {
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return false;
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(dest)) {
                return copyBounded(in, out, maxBytes);
            }
        } catch (Exception e) {
            Log.w(TAG, "live-artwork: download failed: " + url, e);
            return false;
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection open(String url) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(30_000);
            return conn;
        } catch (Exception e) {
            Log.w(TAG, "live-artwork: connect failed: " + url, e);
            return null;
        }
    }

    private static boolean copyBounded(InputStream in, java.io.OutputStream out, long maxBytes)
            throws java.io.IOException {
        byte[] buf = new byte[8192];
        long total = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            total += read;
            if (total > maxBytes) return false;
            out.write(buf, 0, read);
        }
        return true;
    }
}
