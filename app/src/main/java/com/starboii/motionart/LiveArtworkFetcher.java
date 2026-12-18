package com.starboii.motionart;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.util.Log;

import java.nio.ByteBuffer;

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
 * here in Java for MotionArt; see NOTICE. MP4 entries download directly;
 * HLS entries are assembled from their segments and remuxed to a plain
 * MP4 before decoding (see transcodeWithFmp4).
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
    /** Frames kept in memory during a codec decode (even clip coverage). */
    private static final int MAX_KEPT_FRAMES = 240;
    private static final int MAX_GIF_BYTES = 15 * 1024 * 1024;
    private static final long FALLBACK_WINDOW_MS = 4_000;

    private static List<CommunityCanvasIndex.Entry> cachedEntries = List.of();
    private static long manifestFetchedAtMs;

    private LiveArtworkFetcher() {
    }

    /**
     * Why a live fetch produced no GIF, so the caller can decide whether
     * retrying the same track is worthwhile (see FetchRetryPolicy).
     */
    enum Failure {
        /** The community index has no clip for this track. */
        NO_ENTRY,
        /** The manifest, clip download, or a local I/O step failed. */
        DOWNLOAD_FAILED,
        /** The clip downloaded but transcoding produced no GIF. */
        TRANSCODE_FAILED
    }

    /** Outcome of a live fetch: GIF bytes, or the failure kind. */
    static final class Result {
        final byte[] gif;
        final Failure failure;

        private Result(byte[] gif, Failure failure) {
            this.gif = gif;
            this.failure = failure;
        }

        static Result success(byte[] gif) {
            return new Result(gif, null);
        }

        static Result failed(Failure failure) {
            return new Result(null, failure);
        }
    }

    /**
     * Returns transcoded GIF bytes for the track's community clip, or null
     * when the index has no clip for it or any step fails. Expected
     * misses are logged, not thrown.
     */
    static byte[] fetchLiveGif(Context context, TrackIdentity identity) {
        return fetchLiveGifResult(context, identity).gif;
    }

    /** Like {@link #fetchLiveGif} but reports why a fetch failed. */
    static Result fetchLiveGifResult(Context context, TrackIdentity identity) {
        List<CommunityCanvasIndex.Entry> entries = manifest();
        if (entries.isEmpty()) {
            // No index at all is a fetch problem, not a stable miss.
            Log.i(TAG, "live-artwork: manifest unavailable for key="
                    + identity.trackKey);
            return Result.failed(Failure.DOWNLOAD_FAILED);
        }
        CommunityCanvasIndex.Entry entry =
                CommunityCanvasIndex.find(entries, identity);
        if (entry == null) {
            Log.i(TAG, "live-artwork: no community entry for key=" + identity.trackKey);
            return Result.failed(Failure.NO_ENTRY);
        }
        File temp = null;
        boolean downloaded = false;
        try {
            temp = File.createTempFile("live-artwork", ".mp4", context.getCacheDir());
            if (!downloadSource(entry.url(), temp)) {
                Log.i(TAG, "live-artwork: download failed or too large: " + entry.song());
                return Result.failed(Failure.DOWNLOAD_FAILED);
            }
            downloaded = true;
            byte[] gif = transcode(temp);
            Log.i(TAG, "live-artwork: transcoded key=" + identity.trackKey
                    + (gif == null ? " failed" : " bytes=" + gif.length));
            return gif == null
                    ? Result.failed(Failure.TRANSCODE_FAILED)
                    : Result.success(gif);
        } catch (Exception e) {
            Log.w(TAG, "live-artwork: fetch failed key=" + identity.trackKey, e);
            return Result.failed(downloaded
                    ? Failure.TRANSCODE_FAILED : Failure.DOWNLOAD_FAILED);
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
    static boolean downloadSource(String url, File dest) {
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
        // The platform extractor treats a zero moov duration as an empty
        // stream, so restore it from the playlist's EXTINF total.
        patchZeroDuration(dest, HlsPlaylist.totalDurationMs(media));
        return total > 0;
    }

    /**
     * Writes the real duration into mvhd/mdhd boxes that declare 0, so
     * extractors don't dismiss the stream as empty. Leaves other bytes
     * untouched.
     */
    private static void patchZeroDuration(File file, long durationMs) {
        if (durationMs <= 0) return;
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "rw")) {
            byte[] head = new byte[(int) Math.min(raf.length(), 262144)];
            raf.readFully(head);
            for (String box : new String[]{"mvhd", "mdhd"}) {
                int at = indexOf(head, box);
                if (at < 0) continue;
                int version = head[at + 4] & 0xFF;
                java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(head).order(java.nio.ByteOrder.BIG_ENDIAN);
                if (version == 0) {
                    long timescale = buf.getInt(at + 16) & 0xFFFFFFFFL;
                    long duration = buf.getInt(at + 20) & 0xFFFFFFFFL;
                    if (timescale > 0 && duration == 0) {
                        raf.seek(at + 20);
                        raf.writeInt((int) (durationMs * timescale / 1000L));
                        Log.i(TAG, "live-artwork: patched " + box + " duration timescale=" + timescale);
                    }
                } else if (version == 1) {
                    long timescale = buf.getInt(at + 24) & 0xFFFFFFFFL;
                    long duration = buf.getLong(at + 28);
                    if (timescale > 0 && duration == 0) {
                        raf.seek(at + 28);
                        raf.writeLong(durationMs * timescale / 1000L);
                        Log.i(TAG, "live-artwork: patched " + box + " duration timescale=" + timescale);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "live-artwork: duration patch failed", e);
        }
    }

    private static int indexOf(byte[] data, String ascii) {
        byte[] needle = ascii.getBytes(StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i + needle.length <= data.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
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

    static byte[] transcode(File videoFile) throws Exception {
        byte[] gif = transcodeWithRetriever(videoFile);
        if (gif == null) {
            // HLS-assembled fragmented MP4 can open yet produce no frames
            // through the retriever; the codec path decodes it properly.
            Log.i(TAG, "live-artwork: retriever decode empty, using codec path");
            gif = transcodeWithFmp4(videoFile);
        }
        if (gif == null) {
            gif = transcodeWithCodec(videoFile);
        }
        return gif;
    }

    /**
     * Decodes a fragmented MP4 by parsing its boxes ourselves and feeding
     * MediaCodec sample by sample (the platform extractor cannot read some
     * HLS CMAF streams on this build).
     */
    private static byte[] transcodeWithFmp4(File videoFile) {
        File muxed = null;
        try {
            byte[] data = java.nio.file.Files.readAllBytes(videoFile.toPath());
            if (data.length > MAX_SOURCE_BYTES) return null;
            Fmp4Parser.Track track = Fmp4Parser.parseTrack(data);
            if (track == null) return null;
            List<Fmp4Parser.Sample> samples =
                    Fmp4Parser.parseSamples(data, track.trackId(), track.timescale());
            if (samples == null) return null;

            int syncCount = 0;
            for (Fmp4Parser.Sample s : samples) if (s.sync()) syncCount++;
            Log.i(TAG, "live-artwork: fmp4 path samples=" + samples.size()
                    + " sync=" + syncCount
                    + " " + track.width() + "x" + track.height()
                    + " timescale=" + track.timescale());

            // Preferred: feed the codec Annex B samples directly. The
            // remux+retriever route below yields black frames on this
            // build (the retriever returns non-null black bitmaps), and
            // hand-feeding length-prefixed MP4 samples makes the OMX
            // decoder drop nearly every frame.
            byte[] gif = transcodeWithAnnexB(data, track, samples);
            if (gif != null) return gif;

            // Fallback: remux the parsed samples into a plain MP4 and
            // decode it the normal way.
            muxed = new File(videoFile.getParentFile(),
                    "remux-" + System.nanoTime() + ".mp4");
            muxToMp4(data, track, samples, muxed);
            Log.i(TAG, "live-artwork: remuxed bytes=" + muxed.length());
            gif = transcodeWithRetriever(muxed);
            return gif != null ? gif : transcodeWithCodec(muxed);
        } catch (Throwable t) {
            Log.w(TAG, "live-artwork: fmp4 decode failed", t);
            return null;
        } finally {
            if (muxed != null) {
                //noinspection ResultOfMethodCallIgnored
                muxed.delete();
            }
        }
    }

    /**
     * Decodes samples by converting each from MP4 length-prefixed NALs to
     * Annex B start codes and feeding MediaCodec directly. Device OMX
     * H.264 decoders expect Annex B; length-prefixed input is dropped.
     */
    private static byte[] transcodeWithAnnexB(byte[] data, Fmp4Parser.Track track,
                                              List<Fmp4Parser.Sample> samples) {
        MediaCodec codec = null;
        try {
            long minPtsUs = Long.MAX_VALUE;
            for (Fmp4Parser.Sample s : samples) {
                minPtsUs = Math.min(minPtsUs, s.ptsUs());
            }

            MediaFormat format = MediaFormat.createVideoFormat(
                    "video/avc", track.width(), track.height());
            format.setByteBuffer("csd-0", ByteBuffer.wrap(track.csd0()));
            if (track.csd1() != null) {
                format.setByteBuffer("csd-1", ByteBuffer.wrap(track.csd1()));
            }
            codec = MediaCodec.createDecoderByType("video/avc");
            codec.configure(format, null, null, 0);
            codec.start();

            int size = OUTPUT_SIZE;
            int[] pixels = new int[size * size];
            int[] palette = null;
            List<byte[]> frames = new ArrayList<>();
            long lastPtsUs = 0;
            int next = 0;
            int inputs = 0;
            int outputs = 0;
            boolean inputDone = false;
            boolean outputDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (!outputDone) {
                if (!inputDone) {
                    int inIndex = codec.dequeueInputBuffer(10_000);
                    if (inIndex >= 0) {
                        if (next < samples.size()) {
                            Fmp4Parser.Sample sample = samples.get(next++);
                            ByteBuffer in = codec.getInputBuffer(inIndex);
                            if (in == null) return null;
                            in.clear();
                            if (!writeAnnexB(in, data, sample)) return null;
                            int count = in.position();
                            codec.queueInputBuffer(inIndex, 0, count,
                                    sample.ptsUs() - minPtsUs,
                                    sample.sync()
                                            ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                            inputs++;
                        } else {
                            codec.queueInputBuffer(inIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        }
                    }
                }
                int outIndex = codec.dequeueOutputBuffer(info, 10_000);
                if (outIndex >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                    if (info.size > 0) {
                        outputs++;
                        Image image = codec.getOutputImage(outIndex);
                        if (image != null) {
                            yuvToArgb(image, pixels, size);
                            palette = addFrame(pixels, frames, palette);
                            lastPtsUs = info.presentationTimeUs;
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false);
                }
            }
            Log.i(TAG, "live-artwork: annexb end inputs=" + inputs
                    + " outputs=" + outputs + " frames=" + frames.size()
                    + " lastPtsUs=" + lastPtsUs);
            if (frames.size() < 2 || palette == null) return null;
            int delayCs = (int) Math.max(2,
                    Math.round(lastPtsUs / (double) frames.size() / 10_000.0));
            return encodeGif(size, palette, frames, delayCs);
        } catch (Throwable t) {
            Log.w(TAG, "live-artwork: annexb decode failed", t);
            return null;
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Throwable ignored) {
                }
                codec.release();
            }
        }
    }

    /** Writes one sample as Annex B (start-code) NAL units; false if it doesn't fit. */
    private static boolean writeAnnexB(ByteBuffer out, byte[] data,
                                       Fmp4Parser.Sample sample) {
        int pos = (int) sample.offset();
        int remaining = sample.size();
        while (remaining >= 4) {
            int nalLen = ((data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16)
                    | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            if (nalLen <= 0 || nalLen > remaining - 4) return false;
            if (out.remaining() < 4 + nalLen) return false;
            out.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 1);
            out.put(data, pos + 4, nalLen);
            pos += 4 + nalLen;
            remaining -= 4 + nalLen;
        }
        return remaining == 0;
    }

    /** Writes decoded samples as a standard MP4 the platform can demux. */
    private static void muxToMp4(byte[] data, Fmp4Parser.Track track,
                                 List<Fmp4Parser.Sample> samples, File out)
            throws Exception {
        MediaMuxer muxer = new MediaMuxer(out.getAbsolutePath(),
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try {
            MediaFormat format = MediaFormat.createVideoFormat(
                    "video/avc", track.width(), track.height());
            format.setByteBuffer("csd-0", ByteBuffer.wrap(track.csd0()));
            if (track.csd1() != null) {
                format.setByteBuffer("csd-1", ByteBuffer.wrap(track.csd1()));
            }
            format.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            int muxTrack = muxer.addTrack(format);
            muxer.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (int i = 0; i < samples.size(); i++) {
                Fmp4Parser.Sample sample = samples.get(i);
                // Uniform timing in decode order: the original pts are
                // B-frame reordered and muxers require chronological data.
                info.set(0, sample.size(), i * 33_333L,
                        sample.sync() ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                ByteBuffer frame = ByteBuffer.allocate(sample.size());
                frame.put(data, (int) sample.offset(), sample.size());
                frame.flip();
                muxer.writeSampleData(muxTrack, frame, info);
            }
        } finally {
            try {
                muxer.stop();
            } catch (Throwable ignored) {
            }
            muxer.release();
        }
    }

    /** Indexes one frame, keeping even clip coverage under the cap. */
    private static int[] addFrame(int[] pixels, List<byte[]> frames, int[] palette) {
        if (palette == null) {
            palette = GifQuantizer.quantize(pixels, 256);
        }
        frames.add(GifQuantizer.index(pixels, palette));
        if (frames.size() > MAX_KEPT_FRAMES) {
            List<byte[]> half = new ArrayList<>(frames.size() / 2);
            for (int i = 0; i < frames.size(); i += 2) half.add(frames.get(i));
            frames.clear();
            frames.addAll(half);
        }
        return palette;
    }

    private static byte[] transcodeWithRetriever(File videoFile) throws Exception {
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
            return encodeGif(size, palette, frames, delayCs);
        } finally {
            retriever.release();
        }
    }

    /**
     * Single-pass MediaCodec decode for streams the retriever cannot
     * render (HLS fMP4). Frames are kept with even coverage of the whole
     * clip: fill to {@link #MAX_KEPT_FRAMES}, then drop every other frame
     * whenever the cap is reached, so the final set spans the clip.
     */
    private static byte[] transcodeWithCodec(File videoFile) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            extractor.setDataSource(videoFile.getAbsolutePath());
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    track = i;
                    format = f;
                    break;
                }
            }
            if (track < 0 || format == null) return null;
            extractor.selectTrack(track);
            String mime = format.getString(MediaFormat.KEY_MIME);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : 0;
            long slotUs = durationUs > 0
                    ? Math.max(FRAME_INTERVAL_MS * 1000L, durationUs / MAX_KEPT_FRAMES)
                    : 0;
            long nextSlotUs = 0;
            int size = OUTPUT_SIZE;
            int[] pixels = new int[size * size];
            int[] palette = null;
            List<byte[]> frames = new ArrayList<>();
            long lastPtsUs = 0;
            int samplesRead = 0;
            boolean inputDone = false;
            boolean outputDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            Log.i(TAG, "live-artwork: codec path track=" + track + " mime=" + mime
                    + " durationUs=" + durationUs);
            while (!outputDone) {
                if (!inputDone) {
                    int inIndex = codec.dequeueInputBuffer(10_000);
                    if (inIndex >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIndex);
                        int sampleSize = inBuf == null ? -1 : extractor.readSampleData(inBuf, 0);
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inIndex, 0, sampleSize,
                                    extractor.getSampleTime(), 0);
                            samplesRead++;
                            extractor.advance();
                        }
                    }
                }
                int outIndex = codec.dequeueOutputBuffer(info, 10_000);
                if (outIndex >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                    boolean keep = slotUs == 0 || info.presentationTimeUs >= nextSlotUs;
                    if (keep && info.size > 0) {
                        Image image = codec.getOutputImage(outIndex);
                        if (image != null) {
                            yuvToArgb(image, pixels, size);
                            if (palette == null) {
                                palette = GifQuantizer.quantize(pixels, 256);
                            }
                            frames.add(GifQuantizer.index(pixels, palette));
                            lastPtsUs = info.presentationTimeUs;
                            if (slotUs > 0) nextSlotUs = info.presentationTimeUs + slotUs;
                            if (frames.size() > MAX_KEPT_FRAMES) {
                                List<byte[]> half = new ArrayList<>(frames.size() / 2);
                                for (int i = 0; i < frames.size(); i += 2) half.add(frames.get(i));
                                frames = half;
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false);
                }
            }
            Log.i(TAG, "live-artwork: codec path end samples=" + samplesRead
                    + " frames=" + frames.size() + " lastPtsUs=" + lastPtsUs);
            if (frames.size() < 2 || palette == null) return null;
            long totalUs = durationUs > 0 ? durationUs : lastPtsUs;
            int delayCs = (int) Math.max(2,
                    Math.round(totalUs / (double) frames.size() / 10_000.0));
            Log.i(TAG, "live-artwork: codec decoded " + frames.size() + " frames"
                    + " delayCs=" + delayCs + " durationUs=" + durationUs
                    + " lastPtsUs=" + lastPtsUs);
            return encodeGif(size, palette, frames, delayCs);
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Throwable ignored) {
                }
                codec.release();
            }
            extractor.release();
        }
    }

    /** Cover-fits one decoded YUV frame into {@code size} square ARGB pixels. */
    private static void yuvToArgb(Image image, int[] out, int size) {
        Image.Plane[] planes = image.getPlanes();
        java.nio.ByteBuffer yBuf = planes[0].getBuffer();
        java.nio.ByteBuffer uBuf = planes[1].getBuffer();
        java.nio.ByteBuffer vBuf = planes[2].getBuffer();
        int yRow = planes[0].getRowStride();
        int yPix = planes[0].getPixelStride();
        int uRow = planes[1].getRowStride();
        int uPix = planes[1].getPixelStride();
        int vRow = planes[2].getRowStride();
        int vPix = planes[2].getPixelStride();
        int srcW = image.getWidth();
        int srcH = image.getHeight();
        int side = Math.min(srcW, srcH);
        int x0 = (srcW - side) / 2;
        int y0 = (srcH - side) / 2;
        int i = 0;
        for (int dy = 0; dy < size; dy++) {
            int sy = y0 + dy * side / size;
            for (int dx = 0; dx < size; dx++) {
                int sx = x0 + dx * side / size;
                int y = (yBuf.get(sy * yRow + sx * yPix) & 0xFF) - 16;
                int u = (uBuf.get((sy / 2) * uRow + (sx / 2) * uPix) & 0xFF) - 128;
                int v = (vBuf.get((sy / 2) * vRow + (sx / 2) * vPix) & 0xFF) - 128;
                int r = clamp8((298 * y + 409 * v + 128) >> 8);
                int g = clamp8((298 * y - 100 * u - 208 * v + 128) >> 8);
                int b = clamp8((298 * y + 516 * u + 128) >> 8);
                out[i++] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static int clamp8(int value) {
        return value < 0 ? 0 : Math.min(value, 255);
    }

    /** Encodes frames, striding (delay doubles) until the payload fits. */
    private static byte[] encodeGif(int size, int[] palette, List<byte[]> frames,
                                   int delayCs) throws Exception {
        byte[] gif = GifEncoder.encode(size, size, palette, frames, delayCs);
        // Frame cost varies by content; if this clip encodes over the
        // envelope cap, stride the frames and re-encode until it fits -
        // adapting fps per clip instead of failing the whole live fetch.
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
    }

    private static Bitmap sampleFrame(MediaMetadataRetriever retriever,
                                      long windowMs, int frameCount, int index) {
        long timeUs = windowMs * 1000L * index / frameCount;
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
