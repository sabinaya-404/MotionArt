package com.starboii.motionart;

import java.text.Normalizer;
import java.util.Locale;

/**
 * A playing track reduced to a stable identity for cache keying and
 * artwork matching. Pure logic over MediaSession metadata strings.
 *
 * The key is normalized title + primary artist only. Album arrives late
 * or not at all on some players, so it is kept as metadata, not identity.
 */
final class TrackIdentity {

    final String trackKey;
    final String title;
    final String artist;
    final String album;
    final long durationMs;

    private TrackIdentity(String trackKey, String title, String artist,
                          String album, long durationMs) {
        this.trackKey = trackKey;
        this.title = title;
        this.artist = artist;
        this.album = album;
        this.durationMs = durationMs;
    }

    /** Returns null when title or artist is blank after normalization. */
    static TrackIdentity from(String rawTitle, String rawArtist, String rawAlbum, long durationMs) {
        String title = cleanedTitle(rawTitle);
        String artist = primaryArtist(rawArtist);
        String normTitle = normalize(title);
        String normArtist = normalize(artist);
        if (normTitle.isEmpty() || normArtist.isEmpty()) return null;
        String key = normTitle + "|" + normArtist;
        String album = rawAlbum == null ? "" : rawAlbum.trim();
        return new TrackIdentity(key, title, artist, album, durationMs);
    }

    /**
     * Storage identity shared by every track on the same album by the
     * same primary artist, for album-level artwork (one canvas per
     * album). Null when the player reported no usable album; a bogus
     * album (some players send the track title) just degrades to a
     * per-track key, which is harmless.
     */
    String albumKey() {
        if (album == null || album.isBlank()) return null;
        String normAlbum = normalize(album);
        String normArtist = normalize(artist);
        if (normAlbum.isEmpty() || normArtist.isEmpty()) return null;
        return "album|" + normAlbum + "|" + normArtist;
    }

    /** Strips packaging noise players add to titles (suffixes, brackets, pipes). */
    static String cleanedTitle(String raw) {
        if (raw == null) return "";
        String cleaned = NOISE.matcher(raw).replaceAll(" ");
        int pipe = cleaned.indexOf(" | ");
        if (pipe >= 0) cleaned = cleaned.substring(0, pipe);
        cleaned = cleaned.replaceAll("\\s+", " ").trim();
        return cleaned.isBlank() ? raw.trim() : cleaned;
    }

    /** First credited artist only; feat./collaborator suffixes are dropped. */
    static String primaryArtist(String raw) {
        if (raw == null) return "";
        String[] parts = ARTIST_SEPARATORS.split(raw);
        if (parts.length == 0) return "";
        return parts[0].replaceAll("\\s+", " ").trim();
    }

    /**
     * Loose compatibility between two track keys from different sources
     * (companion MediaSession metadata vs SystemUI MediaData): exact
     * match, or title and artist each containing the other, as in
     * CommunityCanvasIndex matching. Malformed keys only match exactly.
     */
    static boolean keysCompatible(String a, String b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        String[] pa = a.split("\\|", -1);
        String[] pb = b.split("\\|", -1);
        if (pa.length != 2 || pb.length != 2) return false;
        if (pa[0].isEmpty() || pa[1].isEmpty() || pb[0].isEmpty() || pb[1].isEmpty()) {
            return false;
        }
        boolean titleOk = pa[0].contains(pb[0]) || pb[0].contains(pa[0]);
        boolean artistOk = pa[1].contains(pb[1]) || pb[1].contains(pa[1]);
        return titleOk && artistOk;
    }

    /** Case, accents, and punctuation folded away for comparison. */
    static String normalize(String s) {
        if (s == null) return "";
        String folded = Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}\\p{M}\\s]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return folded;
    }

    private static final java.util.regex.Pattern NOISE = java.util.regex.Pattern.compile(
            "\\((?:from|official|lyrical|video|audio)[^)]*\\)|\\[[^]]*]|"
                    + "\\b(?:official (?:video|audio|music video)|lyrical|full song|4k video)\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private static final java.util.regex.Pattern ARTIST_SEPARATORS = java.util.regex.Pattern.compile(
            "\\s*,\\s*|\\s*&\\s*|\\s+×\\s+|\\s+x\\s+|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bfeaturing\\b|\\bwith\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);
}

