package com.starboii.motionart;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Parses MusicBrainz recording search responses and picks the verified match. */
final class MusicBrainzParser {

    record ReleaseRef(String id, String title) {
    }

    record Candidate(String recordingId, String title, String artist,
                     List<ReleaseRef> releases) {
    }

    private MusicBrainzParser() {
    }

    /** Escapes a term for embedding inside a quoted Lucene query phrase. */
    static String escapeQueryTerm(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** True when the response is a MusicBrainz error payload. */
    static boolean hasErrorField(String json) {
        if (json == null) return false;
        try {
            return new JSONObject(json).has("error");
        } catch (JSONException e) {
            return false;
        }
    }

    static List<Candidate> parseRecordingSearch(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        JSONArray recordings = root.optJSONArray("recordings");
        List<Candidate> out = new ArrayList<>();
        if (recordings == null) return out;
        for (int i = 0; i < recordings.length(); i++) {
            JSONObject rec = recordings.optJSONObject(i);
            if (rec == null) continue;
            String id = rec.optString("id", "");
            String title = rec.optString("title", "");
            if (id.isBlank() || title.isBlank()) continue;

            StringBuilder artist = new StringBuilder();
            JSONArray credits = rec.optJSONArray("artist-credit");
            if (credits != null) {
                for (int j = 0; j < credits.length(); j++) {
                    JSONObject credit = credits.optJSONObject(j);
                    if (credit == null) continue;
                    String name = credit.optString("name", "");
                    if (name.isBlank()) {
                        JSONObject artistObj = credit.optJSONObject("artist");
                        if (artistObj != null) name = artistObj.optString("name", "");
                    }
                    if (!name.isBlank()) {
                        if (artist.length() > 0) artist.append(", ");
                        artist.append(name);
                    }
                }
            }

            List<ReleaseRef> releases = new ArrayList<>();
            JSONArray releaseArr = rec.optJSONArray("releases");
            if (releaseArr != null) {
                for (int j = 0; j < releaseArr.length(); j++) {
                    JSONObject rel = releaseArr.optJSONObject(j);
                    if (rel == null) continue;
                    String relId = rel.optString("id", "");
                    if (!relId.isBlank()) {
                        releases.add(new ReleaseRef(relId, rel.optString("title", "")));
                    }
                }
            }
            out.add(new Candidate(id, title, artist.toString(), List.copyOf(releases)));
        }
        return out;
    }

    /** Title with a trailing featured-artist parenthetical removed, for matching. */
    static String matchTitle(String title) {
        if (title == null) return "";
        return title.replaceAll(
                "\\s*\\((?:feat\\.?|ft\\.?|featuring)[^)]*\\)\\s*$", "").trim();
    }

    /**
     * First candidate whose title and primary artist match the track
     * exactly after normalization. When the track's album is known, the
     * chosen release must match it too; otherwise any release qualifies.
     */
    static ReleaseRef selectRelease(List<Candidate> candidates, TrackIdentity identity) {
        if (identity == null) return null;
        String wantTitle = TrackIdentity.normalize(matchTitle(identity.title));
        String wantArtist = TrackIdentity.normalize(identity.artist);
        String wantAlbum = TrackIdentity.normalize(identity.album);
        for (Candidate candidate : candidates) {
            if (!TrackIdentity.normalize(matchTitle(candidate.title())).equals(wantTitle)) continue;
            String candidateArtist = TrackIdentity.normalize(
                    TrackIdentity.primaryArtist(candidate.artist()));
            if (!candidateArtist.equals(wantArtist)) continue;
            if (candidate.releases().isEmpty()) continue;
            if (!wantAlbum.isBlank()) {
                for (ReleaseRef release : candidate.releases()) {
                    if (TrackIdentity.normalize(release.title()).equals(wantAlbum)) {
                        return release;
                    }
                }
                continue;
            }
            return candidate.releases().get(0);
        }
        return null;
    }
}
