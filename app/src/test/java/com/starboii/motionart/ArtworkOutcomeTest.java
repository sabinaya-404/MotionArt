package com.starboii.motionart;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ArtworkOutcomeTest {

    private static TrackIdentity track(String title, String artist) {
        return TrackIdentity.from(title, artist, null, 0);
    }

    @Test
    public void matchingTrackShowsItsOutcome() {
        TrackIdentity identity = track("Timeless", "The Weeknd");
        ArtworkOutcome outcome = ArtworkOutcome.of(identity.trackKey,
                ArtworkOutcome.Kind.BAKED_ANIMATION);
        assertEquals(ArtworkOutcome.Kind.BAKED_ANIMATION,
                ArtworkOutcome.reasonFor(outcome, identity));
    }

    @Test
    public void liveAnimationShowsForMatchingTrack() {
        TrackIdentity identity = track("Dracula", "Tame Impala");
        ArtworkOutcome outcome = ArtworkOutcome.of(identity.trackKey,
                ArtworkOutcome.Kind.LIVE_ANIMATION);
        assertEquals(ArtworkOutcome.Kind.LIVE_ANIMATION,
                ArtworkOutcome.reasonFor(outcome, identity));
        assertEquals("Live artwork showing",
                ArtworkOutcome.Kind.LIVE_ANIMATION.displayText);
    }

    @Test
    public void otherTracksOutcomeDoesNotLeakAcross() {
        TrackIdentity identity = track("Timeless", "The Weeknd");
        TrackIdentity other = track("Cry", "Cigarettes After Sex");
        ArtworkOutcome outcome = ArtworkOutcome.of(other.trackKey,
                ArtworkOutcome.Kind.NO_COVER_FOUND);
        assertEquals(ArtworkOutcome.Kind.NO_RESULT_YET,
                ArtworkOutcome.reasonFor(outcome, identity));
    }

    @Test
    public void nullAndEmptyOutcomesAreNoResultYet() {
        TrackIdentity identity = track("Timeless", "The Weeknd");
        assertEquals(ArtworkOutcome.Kind.NO_RESULT_YET,
                ArtworkOutcome.reasonFor(null, identity));
        assertEquals(ArtworkOutcome.Kind.NO_RESULT_YET,
                ArtworkOutcome.reasonFor(ArtworkOutcome.none(), identity));
        assertEquals(ArtworkOutcome.Kind.NO_RESULT_YET,
                ArtworkOutcome.reasonFor(
                        ArtworkOutcome.of(identity.trackKey, ArtworkOutcome.Kind.COVER_SHOWING),
                        null));
        assertEquals(ArtworkOutcome.Kind.NO_RESULT_YET,
                ArtworkOutcome.of(null, ArtworkOutcome.Kind.BAKED_ANIMATION).kind);
    }
}
