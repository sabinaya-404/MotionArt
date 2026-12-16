package com.starboii.motionart;

import android.net.Uri;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Fetches static front-cover artwork from the Cover Art Archive via a
 * MusicBrainz recording search. Network and JSON work happens on the
 * caller's (background) thread. MusicBrainz allows at most one search
 * request per second; searches are throttled accordingly.
 */
final class CoverArtProvider {

    private static final String USER_AGENT =
            "MotionArt/0.1 (https://github.com/sabinaya-404/MotionArt)";
    private static final int MAX_IMAGE_BYTES = PayloadEnvelope.MAX_PAYLOAD_BYTES;

    private static long lastSearchMs;

    private CoverArtProvider() {
    }

    static boolean isJpeg(byte[] data) {
        return data != null && data.length >= 3
                && (data[0] & 0xFF) == 0xFF
                && (data[1] & 0xFF) == 0xD8
                && (data[2] & 0xFF) == 0xFF;
    }

    /** Returns JPEG bytes for the track's front cover, or null when none verified. */
    static byte[] fetchFrontCoverJpeg(TrackIdentity identity) throws Exception {
        String json = null;
        // MusicBrainz search regularly answers {"error": "server busy"};
        // back off and retry instead of treating it as "no match".
        for (int attempt = 0; attempt < 3; attempt++) {
            json = searchRecordings(identity);
            if (json != null && !MusicBrainzParser.hasErrorField(json)) break;
            Log.i("MotionArt", "provider: musicbrainz busy (attempt " + (attempt + 1) + ")");
            if (attempt < 2) Thread.sleep(2000L * (attempt + 1));
        }
        if (json == null || MusicBrainzParser.hasErrorField(json)) {
            Log.i("MotionArt", "provider: search unavailable for key=" + identity.trackKey);
            return null;
        }
        List<MusicBrainzParser.Candidate> candidates =
                MusicBrainzParser.parseRecordingSearch(json);
        MusicBrainzParser.ReleaseRef release =
                MusicBrainzParser.selectRelease(candidates, identity);
        if (release == null) {
            Log.i("MotionArt", "provider: no matching release for key=" + identity.trackKey);
            return null;
        }
        String url = "https://coverartarchive.org/release/" + release.id() + "/front-500";
        byte[] image = getBytes(url);
        if (!isJpeg(image)) {
            Log.i("MotionArt", "provider: cover image unavailable for release " + release.id());
            return null;
        }
        return image;
    }

    private static String searchRecordings(TrackIdentity identity) throws Exception {
        throttleSearch();
        String query = "recording:\"" + MusicBrainzParser.escapeQueryTerm(identity.title)
                + "\" AND artist:\"" + MusicBrainzParser.escapeQueryTerm(identity.artist) + "\"";
        String url = Uri.parse("https://musicbrainz.org/ws/2/recording/")
                .buildUpon()
                .appendQueryParameter("query", query)
                .appendQueryParameter("fmt", "json")
                .appendQueryParameter("limit", "5")
                .appendQueryParameter("inc", "artists+releases")
                .build()
                .toString();
        byte[] body = getBytes(url);
        return body == null ? null : new String(body, StandardCharsets.UTF_8);
    }

    private static synchronized void throttleSearch() throws InterruptedException {
        long now = System.currentTimeMillis();
        long waitMs = lastSearchMs + 1000 - now;
        if (waitMs > 0) Thread.sleep(waitMs);
        lastSearchMs = System.currentTimeMillis();
    }

    private static byte[] getBytes(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(15_000);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int read;
                while ((read = in.read(buf)) != -1) {
                    out.write(buf, 0, read);
                    if (out.size() > MAX_IMAGE_BYTES) return null;
                }
                return out.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
    }
}
