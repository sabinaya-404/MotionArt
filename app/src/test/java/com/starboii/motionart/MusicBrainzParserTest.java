package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.json.JSONException;
import org.junit.Test;

public class MusicBrainzParserTest {

    private static final String FIXTURE = """
            {"recordings":[
              {"id":"rec-1","title":"Stronger",
               "artist-credit":[{"name":"Kanye West","artist":{"name":"Kanye West"}}],
               "releases":[{"id":"rel-graduation","title":"Graduation"},
                           {"id":"rel-single","title":"Stronger"}]},
              {"id":"rec-2","title":"Stronger",
               "artist-credit":[{"name":"Another Artist"}],
               "releases":[{"id":"rel-other","title":"Other Album"}]}
            ]}""";

    @Test
    public void parsesRecordingsArtistsAndReleases() throws Exception {
        List<MusicBrainzParser.Candidate> candidates =
                MusicBrainzParser.parseRecordingSearch(FIXTURE);
        assertEquals(2, candidates.size());
        assertEquals("rec-1", candidates.get(0).recordingId());
        assertEquals("Kanye West", candidates.get(0).artist());
        assertEquals(2, candidates.get(0).releases().size());
        assertEquals("rel-graduation", candidates.get(0).releases().get(0).id());
    }

    @Test
    public void selectsMatchingCandidateAndAlbumRelease() throws Exception {
        List<MusicBrainzParser.Candidate> candidates =
                MusicBrainzParser.parseRecordingSearch(FIXTURE);
        TrackIdentity identity = TrackIdentity.from("Stronger (Official Video)", "Kanye West", "Graduation", 312_000);
        MusicBrainzParser.ReleaseRef release = MusicBrainzParser.selectRelease(candidates, identity);
        assertNotNull(release);
        assertEquals("rel-graduation", release.id());
    }

    @Test
    public void unknownAlbumFallsBackToFirstRelease() throws Exception {
        List<MusicBrainzParser.Candidate> candidates =
                MusicBrainzParser.parseRecordingSearch(FIXTURE);
        TrackIdentity identity = TrackIdentity.from("Stronger", "Kanye West feat. Daft Punk", null, 312_000);
        MusicBrainzParser.ReleaseRef release = MusicBrainzParser.selectRelease(candidates, identity);
        assertNotNull(release);
        assertEquals("rel-graduation", release.id());
    }

    @Test
    public void albumMismatchRejectsCandidate() throws Exception {
        List<MusicBrainzParser.Candidate> candidates =
                MusicBrainzParser.parseRecordingSearch(FIXTURE);
        TrackIdentity identity = TrackIdentity.from("Stronger", "Kanye West", "Wrong Album", 312_000);
        assertNull(MusicBrainzParser.selectRelease(candidates, identity));
    }

    @Test
    public void wrongArtistNeverMatches() throws Exception {
        List<MusicBrainzParser.Candidate> candidates =
                MusicBrainzParser.parseRecordingSearch(FIXTURE);
        TrackIdentity identity = TrackIdentity.from("Stronger", "Someone Else", null, 0);
        assertNull(MusicBrainzParser.selectRelease(candidates, identity));
    }

    @Test
    public void featuredArtistSuffixInTitleStillMatches() throws Exception {
        String json = "{\"recordings\":[{\"id\":\"r1\","
                + "\"title\":\"Rapp Snitch Knishes\","
                + "\"artist-credit\":[{\"name\":\"MF DOOM\"}],"
                + "\"releases\":[{\"id\":\"mm-food\",\"title\":\"Mm..Food\"}]}]}";
        List<MusicBrainzParser.Candidate> candidates =
                MusicBrainzParser.parseRecordingSearch(json);
        TrackIdentity identity = TrackIdentity.from(
                "Rapp Snitch Knishes (feat. Mr. Fantastik)", "MF DOOM", null, 0);
        MusicBrainzParser.ReleaseRef release =
                MusicBrainzParser.selectRelease(candidates, identity);
        assertNotNull(release);
        assertEquals("mm-food", release.id());
    }

    @Test
    public void escapesQuotesAndBackslashesInQueryTerms() {
        assertEquals("say \\\"hi\\\" \\\\ now",
                MusicBrainzParser.escapeQueryTerm("say \"hi\" \\ now"));
        assertEquals("", MusicBrainzParser.escapeQueryTerm(null));
    }

    @Test
    public void errorFieldDetectionIgnoresTracksTitledError() {
        assertTrue(MusicBrainzParser.hasErrorField("{\"error\":\"busy\"}"));
        assertTrue(!MusicBrainzParser.hasErrorField(
                "{\"recordings\":[{\"title\":\"error\"}]}"));
        assertTrue(!MusicBrainzParser.hasErrorField(null));
        assertTrue(!MusicBrainzParser.hasErrorField("not json"));
    }

    @Test
    public void emptyAndInvalidResponses() throws Exception {
        assertEquals(0, MusicBrainzParser.parseRecordingSearch("{\"recordings\":[]}").size());
        assertThrows(JSONException.class, () -> MusicBrainzParser.parseRecordingSearch("not json"));
    }
}
