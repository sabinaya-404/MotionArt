package com.starboii.motionart;

/**
 * Why artwork is or is not animating for a track (FR-029/FR-039). The
 * publisher records the latest outcome per track key; the companion
 * shows it only when it belongs to the currently detected track.
 */
final class ArtworkOutcome {

    enum Kind {
        LIVE_ANIMATION("Live artwork showing"),
        BAKED_ANIMATION("Baked animation showing"),
        COVER_SHOWING("Cover showing"),
        NO_COVER_FOUND("No matching cover found; showing stock artwork"),
        NO_RESULT_YET("No artwork result yet for this track");

        final String displayText;

        Kind(String displayText) {
            this.displayText = displayText;
        }
    }

    private static final ArtworkOutcome NONE = new ArtworkOutcome(null, Kind.NO_RESULT_YET);

    final String trackKey;
    final Kind kind;

    private ArtworkOutcome(String trackKey, Kind kind) {
        this.trackKey = trackKey;
        this.kind = kind;
    }

    static ArtworkOutcome none() {
        return NONE;
    }

    static ArtworkOutcome of(String trackKey, Kind kind) {
        if (trackKey == null || kind == null) return NONE;
        return new ArtworkOutcome(trackKey, kind);
    }

    /** Reason to display for {@code identity}; other tracks' outcomes never leak across. */
    static Kind reasonFor(ArtworkOutcome outcome, TrackIdentity identity) {
        if (outcome == null || identity == null || outcome.trackKey == null
                || !outcome.trackKey.equals(identity.trackKey)) {
            return Kind.NO_RESULT_YET;
        }
        return outcome.kind;
    }
}
