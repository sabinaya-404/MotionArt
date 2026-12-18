package com.starboii.motionart;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Community live-artwork index: one JSON manifest mapping song + artist to a
 * looping video clip. Matching behavior adapted from BitChord's
 * CommunityCanvas (GPL-3.0, https://github.com/kushagrasinghx/BitChord),
 * reimplemented here in Java; see NOTICE.
 *
 * Contributors write titles loosely ("Song" against "Song (Official
 * Video)"), so matching is by normalized containment rather than equality,
 * with the album check keeping it honest when both sides know the album.
 */
final class CommunityCanvasIndex {

    record Entry(String song, String artist, String album, String url) {
    }

    private CommunityCanvasIndex() {
    }

    static List<Entry> parse(String json) throws JSONException {
        if (json == null) return List.of();
        JSONArray items = new JSONObject(json).optJSONArray("items");
        if (items == null) return List.of();
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject obj = items.optJSONObject(i);
            if (obj == null) continue;
            String song = obj.optString("song", "").trim();
            String artist = obj.optString("artist", "").trim();
            String url = obj.optString("url", "").trim();
            if (song.isBlank() || artist.isBlank() || url.isBlank()) continue;
            out.add(new Entry(song, artist, obj.optString("album", "").trim(), url));
        }
        return List.copyOf(out);
    }

    /**
     * First entry matching the track, or null when the index has no clip
     * for it. Album is preferred, not required: some players report a
     * bogus album (Morphe can send the track title), so a title+artist
     * match without the album still counts when nothing matches it.
     *
     * <p>When no entry matches the track itself, falls back to the album
     * canvas: the index lists tracks individually but the artwork is one
     * clip per album, so an exact album + artist match reuses a sibling
     * track's canvas. Album fallback never guesses: both albums must be
     * known and equal.
     */
    static Entry find(List<Entry> entries, TrackIdentity identity) {
        if (entries == null || identity == null) return null;
        String wantTitle = TrackIdentity.normalize(identity.title);
        String wantArtist = TrackIdentity.normalize(identity.artist);
        String wantAlbum = TrackIdentity.normalize(identity.album);
        if (wantTitle.isEmpty() || wantArtist.isEmpty()) return null;
        Entry loose = null;
        Entry albumMatch = null;
        for (Entry entry : entries) {
            String song = TrackIdentity.normalize(entry.song());
            String credited = TrackIdentity.normalize(entry.artist());
            String listed = TrackIdentity.normalize(entry.album());
            boolean artistOk = !credited.isEmpty()
                    && (wantArtist.contains(credited) || credited.contains(wantArtist));
            if (artistOk && !wantAlbum.isEmpty() && listed.equals(wantAlbum)
                    && albumMatch == null) {
                albumMatch = entry;
            }
            boolean titleOk = !song.isEmpty()
                    && (wantTitle.contains(song) || song.contains(wantTitle));
            if (!titleOk || !artistOk) continue;
            if (listed.isEmpty() || wantAlbum.isEmpty() || listed.equals(wantAlbum)) {
                return entry;
            }
            if (loose == null) loose = entry;
        }
        return loose != null ? loose : albumMatch;
    }

    /** True for direct MP4 clip URLs (the transcode MVP supports these first). */
    static boolean isMp4(String url) {
        if (url == null) return false;
        int query = url.indexOf('?');
        String clean = (query >= 0 ? url.substring(0, query) : url)
                .toLowerCase(java.util.Locale.ROOT);
        return clean.endsWith(".mp4");
    }
}
