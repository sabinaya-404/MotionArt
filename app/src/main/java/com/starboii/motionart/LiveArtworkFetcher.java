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
    // HLS media playlists are small text; segments share the source cap.
    private static final long MAX_SOURCE_BYTES = 32L * 1024 * 1024;
    // Community clips can run a minute or more. Sample the whole clip at
    // 8 fps downscaled to 320px: at 12 fps the full clip would need ~700
    // frames and blow the payload cap, while 8 fps plays the complete
    // video story with choppy-but-continuous motion.
    private static final int OUTPUT_SIZE = 320;
    private static final long FRAME_INTERVAL_MS = 125;
    private static final int MAX_FRAMES = 520;
    private static final int MAX_GIF_BYTES = 15 * 1024 * 1024;
    private static final long FALLBACK_WINDOW_MS = 4_000;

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
        File temp = null;
        try {
            temp = File.createTempFile("live-artwork", ".mp4", context.getCacheDir());
            if (!downloadSource(entry.url(), temp)) {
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

    /** Downloads an MP4 clip directly, or assembles an HLS (.m3u8) stream. */
    private static boolean downloadSource(String url, File dest) {
        if (CommunityCanvasIndex.isMp4(url)) {
            return download(url, dest, MAX_SOURCE_BYTES);
        }
        if (url.toLowerCase(java.util.Locale.ROOT).contains(".m3u8")) {
            return downloadHls(url, dest);
        }
        Log.i(TAG, "live-artwork: unsupported source format: " + url);
        return false;
    }

    /**
     * HLS: pick the lowest-bandwidth AVC variant, then append the init
     * segment and each media segment (honouring byte ranges) up to the
     * source byte cap. Encrypted streams are skipped, not decrypted.
     */
    private static boolean downloadHls(String url, File dest) {
        byte[] first = downloadBytes(url, MAX_MANIFEST_BYTES);
        if (first == null) return false;
        String firstText = new String(first, StandardCharsets.UTF_8);
        String mediaUrl = url;
        String media;
        if (HlsPlaylist.isMaster(firstText)) {
            mediaUrl = HlsPlaylist.selectVariant(firstText, url);
            if (mediaUrl == null) {
                Log.i(TAG, "live-artwork: no usable hls variant");
                return false;
            }
            byte[] second = downloadBytes(mediaUrl, MAX_MANIFEST_BYTES);
            if (second == null) return false;
            media = new String(second, StandardCharsets.UTF_8);
        } else {
            media = firstText;
        }
        if (HlsPlaylist.isEncrypted(media)) {
            Log.i(TAG, "live-artwork: encrypted hls stream skipped");
            return false;
        }
        List<HlsPlaylist.Segment> segments = HlsPlaylist.parseSegments(media, mediaUrl);
        if (segments.isEmpty()) return false;
        long total = 0;
        try (FileOutputStream out = new FileOutputStream(dest)) {
            for (HlsPlaylist.Segment segment : segments) {
                long copied = appendRange(segment, out, MAX_SOURCE_BYTES - total);
                if (copied <= 0) return false; // a missing segment leaves a broken stream
                total += copied;
            }
        } catch (Exception e) {
            Log.w(TAG, "live-artwork: hls assembly failed", e);
            return false;
        }
        Log.i(TAG, "live-artwork: hls assembled bytes=" + total
                + " segments=" + segments.size());
        return total > 0;
    }

    /** Appends one ranged read; returns bytes written (0 on failure). */
    private static long appendRange(HlsPlaylist.Segment segment, java.io.OutputStream out,
                                    long budget) {
        if (budget <= 0) return 0;
        HttpURLConnection conn = open(segment.uri());
        if (conn == null) return 0;
        try {
            if (segment.length() > 0) {
                conn.setRequestProperty("Range", "bytes=" + segment.offset()
                        + "-" + (segment.offset() + segment.length() - 1));
            } else if (segment.offset() > 0) {
                conn.setRequestProperty("Range", "bytes=" + segment.offset() + "-");
            }
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK
                    && code != HttpURLConnection.HTTP_PARTIAL) {
                return 0;
            }
            try (InputStream in = conn.getInputStream()) {
                // A server that ignores Range answers 200 with the whole
                // body, so discard up to the requested offset ourselves.
                long skip = segment.offset() > 0 && code == HttpURLConnection.HTTP_OK
                        ? segment.offset() : 0;
                while (skip > 0) {
                    long skipped = in.skip(skip);
                    if (skipped <= 0) return 0;
                    skip -= skipped;
                }
                long limit = segment.length() > 0 ? segment.length() : Long.MAX_VALUE;
                byte[] buf = new byte[8192];
                long copied = 0;
                int read;
                while (copied < limit
                        && (read = in.read(buf, 0,
                        (int) Math.min(buf.length, limit - copied))) != -1) {
                    if (copied + read > budget) read = (int) (budget - copied);
                    if (read <= 0) break;
                    out.write(buf, 0, read);
                    copied += read;
                }
                return copied;
            }
        } catch (Exception e) {
            Log.w(TAG, "live-artwork: segment failed: " + segment.uri(), e);
            return 0;
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] transcode(File videoFile) throws Exception {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(videoFile.getAbsolutePath());
            long durationMs = parseDurationMs(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            long windowMs = durationMs > 0 ? durationMs : FALLBACK_WINDOW_MS;
            int frameCount = (int) Math.max(2, Math.min(MAX_FRAMES,
                    Math.round(windowMs / (double) FRAME_INTERVAL_MS)));
            int delayCs = (int) Math.max(2,
                    Math.round(windowMs / (double) frameCount / 10.0));
            List<byte[]> frames = new ArrayList<>(frameCount);
            int size = OUTPUT_SIZE;
            int[] pixels = new int[size * size];
            int[] palette = null;
            for (int i = 0; i < frameCount; i++) {
                Bitmap frame = sampleFrame(retriever, windowMs, frameCount, i);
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
            Log.i(TAG, "live-artwork: sampled " + frames.size() + " frames"
                    + " delayCs=" + delayCs + " windowMs=" + windowMs
                    + " durationMs=" + durationMs);
            byte[] gif = GifEncoder.encode(size, size, palette, frames, delayCs);
            // Frame cost varies by content; if this clip encodes over the
            // envelope cap, stride the sampled frames (delay doubles each
            // pass) and re-encode until it fits - adapting fps per clip
            // instead of failing the whole live fetch.
            while (gif.length > MAX_GIF_BYTES && frames.size() > 48) {
                List<byte[]> strides = new ArrayList<>((frames.size() + 1) / 2);
                for (int i = 0; i < frames.size(); i += 2) {
                    strides.add(frames.get(i));
                }
                frames = strides;
                delayCs *= 2;
                gif = GifEncoder.encode(size, size, palette, frames, delayCs);
                Log.i(TAG, "live-artwork: strided to " + frames.size() + " frames"
                        + " delayCs=" + delayCs + " bytes=" + gif.length);
            }
            if (gif.length > PayloadEnvelope.MAX_PAYLOAD_BYTES) return null;
            GifHeader.requireWithinLimits(GifHeader.parse(gif),
                    GifHeader.MAX_DIMENSION, GifHeader.MAX_FRAMES);
            return gif;
        } finally {
            retriever.release();
        }
    }

    private static Bitmap sampleFrame(MediaMetadataRetriever retriever,
                                      long windowMs, int frameCount, int index) {
        long timeUs = windowMs * 1000L * index / frameCount;
        Bitmap frame = retriever.getFrameAtTime(timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST);
        if (frame == null && index == 0) {
            // Probe: HLS-assembled fMP4 sometimes refuses CLOSEST while a
            // sync frame still decodes. Log enough to decide the next step.
            Bitmap sync = retriever.getFrameAtTime(timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            Log.i(TAG, "live-artwork: probe first frame null; sync="
                    + (sync != null) + " durationMs=" + windowMs);
            if (sync != null) sync.recycle();
        }
        return frame;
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
