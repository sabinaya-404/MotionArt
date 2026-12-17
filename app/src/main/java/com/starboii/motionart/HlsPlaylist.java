package com.starboii.motionart;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure parsing of HLS playlists for the live-artwork fetcher. No Android
 * or network types, so the rules are unit-testable off-device.
 */
final class HlsPlaylist {

    /** One ranged read: uri, byte offset, byte length (-1 = to end). */
    record Segment(String uri, long offset, long length) {
    }

    private static final Pattern BANDWIDTH = Pattern.compile("BANDWIDTH=(\\d+)");
    private static final Pattern BYTERANGE = Pattern.compile("(\\d+)(?:@(\\d+))?");

    private HlsPlaylist() {
    }

    static boolean isMaster(String playlist) {
        return playlist != null && playlist.contains("#EXT-X-STREAM-INF");
    }

    /**
     * Lowest-bandwidth AVC variant of a master playlist (smallest download
     * that still decodes on every device), falling back to the lowest
     * bandwidth variant of any codec. Null when none can be found.
     */
    static String selectVariant(String master, String baseUrl) {
        if (master == null) return null;
        String bestAvc = null;
        long bestAvcBw = Long.MAX_VALUE;
        String bestAny = null;
        long bestAnyBw = Long.MAX_VALUE;
        String pending = null; // stream-inf attributes awaiting their uri line
        for (String raw : master.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXT-X-I-FRAME-STREAM-INF")) continue;
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                pending = line;
            } else if (line.startsWith("#")) {
                continue;
            } else if (pending != null) {
                Matcher bw = BANDWIDTH.matcher(pending);
                long bandwidth = bw.find() ? Long.parseLong(bw.group(1)) : Long.MAX_VALUE;
                String uri = resolve(baseUrl, line);
                if (bandwidth < bestAnyBw) {
                    bestAnyBw = bandwidth;
                    bestAny = uri;
                }
                if (pending.contains("avc1") && bandwidth < bestAvcBw) {
                    bestAvcBw = bandwidth;
                    bestAvc = uri;
                }
                pending = null;
            }
        }
        return bestAvc != null ? bestAvc : bestAny;
    }

    /**
     * Ranged reads for a media playlist in playback order: the init segment
     * (EXT-X-MAP) first when present, then each segment. Segments without a
     * byte range read the whole resource.
     */
    static List<Segment> parseSegments(String media, String baseUrl) {
        List<Segment> out = new ArrayList<>();
        if (media == null) return out;
        long pendingOffset = -1;
        long pendingLength = -1;
        String lastUri = null;
        long lastEnd = 0;
        for (String raw : media.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXT-X-MAP:")) {
                Segment map = attributeSegment(line, "URI=\"", baseUrl);
                if (map != null) out.add(map);
            } else if (line.startsWith("#EXT-X-BYTERANGE:")) {
                Matcher m = BYTERANGE.matcher(line.substring("#EXT-X-BYTERANGE:".length()));
                if (m.find()) {
                    pendingLength = Long.parseLong(m.group(1));
                    pendingOffset = m.group(2) != null ? Long.parseLong(m.group(2)) : -1;
                }
            } else if (line.startsWith("#")) {
                continue; // other tags (KEY is not supported; see fetcher)
            } else {
                String uri = resolve(baseUrl, line);
                long offset = 0;
                long length = -1;
                if (pendingLength >= 0) {
                    offset = pendingOffset >= 0 ? pendingOffset
                            : (uri.equals(lastUri) ? lastEnd : 0);
                    length = pendingLength;
                    lastEnd = offset + length;
                }
                lastUri = uri;
                pendingOffset = -1;
                pendingLength = -1;
                out.add(new Segment(uri, offset, length));
            }
        }
        return out;
    }

    /** Sum of EXTINF durations in milliseconds (0 when none are listed). */
    static long totalDurationMs(String media) {
        if (media == null) return 0;
        double seconds = 0;
        for (String raw : media.split("\n")) {
            String line = raw.trim();
            if (!line.startsWith("#EXTINF:")) continue;
            String value = line.substring("#EXTINF:".length());
            int comma = value.indexOf(',');
            if (comma >= 0) value = value.substring(0, comma);
            try {
                seconds += Double.parseDouble(value.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return Math.round(seconds * 1000);
    }

    /** True when the media playlist encrypts segments (unsupported). */
    static boolean isEncrypted(String media) {
        return media != null && media.contains("#EXT-X-KEY:") && !media.contains("METHOD=NONE");
    }

    private static Segment attributeSegment(String line, String key, String baseUrl) {
        int start = line.indexOf(key);
        if (start < 0) return null;
        start += key.length();
        int end = line.indexOf('"', start);
        if (end < 0) return null;
        String uri = resolve(baseUrl, line.substring(start, end));
        long offset = 0;
        long length = -1;
        int br = line.indexOf("BYTERANGE=\"", end);
        if (br >= 0) {
            Matcher m = BYTERANGE.matcher(line.substring(br + "BYTERANGE=\"".length()));
            if (m.find()) {
                length = Long.parseLong(m.group(1));
                offset = m.group(2) != null ? Long.parseLong(m.group(2)) : 0;
            }
        }
        return new Segment(uri, offset, length);
    }

    private static String resolve(String baseUrl, String uri) {
        try {
            return URI.create(baseUrl).resolve(uri).toString();
        } catch (Exception e) {
            return uri;
        }
    }
}
