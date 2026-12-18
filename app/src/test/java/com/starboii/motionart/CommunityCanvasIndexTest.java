package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class CommunityCanvasIndexTest {

    private static final String MANIFEST = """
            {"items":[
              {"song":"Dracula","artist":"Tame Impala","album":"Deadbeat","url":"https://example.test/Song/1.mp4"},
              {"song":"Blinding Lights","artist":"The Weeknd","album":"After Hours","url":"https://example.test/stream.m3u8?token=x"},
              {"song":"No Artist","artist":"","album":"X","url":"https://example.test/a.mp4"},
              {"song":"No Url","artist":"Someone","album":"Y","url":""},
              {"song":"Orphan Track","artist":"Some Band","album":"","url":"https://example.test/b.mp4"}
            ]}""";

    private static TrackIdentity track(String title, String artist, String album) {
        return TrackIdentity.from(title, artist, album, 0);
    }

    @Test
    public void parseSkipsMalformedEntries() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        assertEquals(3, entries.size());
        assertEquals("Dracula", entries.get(0).song());
        assertEquals(CommunityCanvasIndex.parse(null).size(), 0);
        assertEquals(CommunityCanvasIndex.parse("{}").size(), 0);
        assertEquals(CommunityCanvasIndex.parse("{\"items\":[]}").size(), 0);
    }

    @Test
    public void exactMatchWithAlbum() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Dracula", "Tame Impala", "Deadbeat"));
        assertEquals("https://example.test/Song/1.mp4", hit.url());
    }

    @Test
    public void mismatchedAlbumStillMatchesOnTitleAndArtist() throws Exception {
        // Players can report a bogus album (Morphe sends the track title);
        // album is a preference, not a requirement.
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Dracula", "Tame Impala", "Dracula"));
        assertEquals("Dracula", hit.song());
    }

    @Test
    public void albumMatchIsPreferredOverLooseMatch() throws Exception {
        String manifest = """
                {"items":[
                  {"song":"Dracula","artist":"Tame Impala","album":"Other","url":"https://example.test/loose.mp4"},
                  {"song":"Dracula","artist":"Tame Impala","album":"Deadbeat","url":"https://example.test/exact.mp4"}
                ]}""";
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(manifest);
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Dracula", "Tame Impala", "Deadbeat"));
        assertEquals("https://example.test/exact.mp4", hit.url());
    }

    @Test
    public void wrongArtistStillFindsNothing() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        // Album fallback never crosses artists.
        assertNull(CommunityCanvasIndex.find(entries,
                track("Dracula", "Someone Else", "Deadbeat")));
    }

    @Test
    public void differentTitleOnTheSameAlbumReusesTheAlbumCanvas() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Totally Different", "Tame Impala", "Deadbeat"));
        assertEquals("Dracula", hit.song());
    }

    @Test
    public void unknownPlayerAlbumStillMatches() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Dracula", "Tame Impala", null));
        assertEquals("Dracula", hit.song());
    }

    @Test
    public void containmentMatchesLooseContributorTitlesAndCredits() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        // Player title carries suffix noise the contributor omitted.
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Blinding Lights (Official Video)", "Weeknd", "After Hours"));
        assertEquals("Blinding Lights", hit.song());
    }

    @Test
    public void blankEntryAlbumMatchesAnyAlbum() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Orphan Track", "Some Band", "Whatever Album"));
        assertEquals("Orphan Track", hit.song());
    }

    @Test
    public void unrelatedTrackFindsNothing() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        assertNull(CommunityCanvasIndex.find(entries,
                track("Timeless", "The Weeknd", "Hurry Up Tomorrow")));
        assertNull(CommunityCanvasIndex.find(entries, null));
        assertNull(CommunityCanvasIndex.find(null, track("Dracula", "Tame Impala", "Deadbeat")));
    }

    @Test
    public void mp4DetectionIgnoresQueryAndCase() {
        assertTrue(CommunityCanvasIndex.isMp4("https://example.test/a.MP4?x=1"));
        assertTrue(!CommunityCanvasIndex.isMp4("https://example.test/a.m3u8"));
        assertTrue(!CommunityCanvasIndex.isMp4(null));
    }

    @Test
    public void unlistedTrackReusesItsAlbumCanvas() throws Exception {
        // One canvas per album: a track missing from the index still gets
        // its album's artwork from a listed sibling track.
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Some Unlisted Song", "Tame Impala", "Deadbeat"));
        assertEquals("Dracula", hit.song());
    }

    @Test
    public void albumFallbackRequiresMatchingArtist() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        assertNull(CommunityCanvasIndex.find(entries,
                track("Some Unlisted Song", "Someone Else", "Deadbeat")));
    }

    @Test
    public void albumFallbackRequiresAKnownAlbum() throws Exception {
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(MANIFEST);
        assertNull(CommunityCanvasIndex.find(entries,
                track("Some Unlisted Song", "Tame Impala", null)));
    }

    @Test
    public void titleMatchWinsOverAlbumFallback() throws Exception {
        String manifest = """
                {"items":[
                  {"song":"Song A","artist":"Artist","album":"Same","url":"https://example.test/a.mp4"},
                  {"song":"Song B","artist":"Artist","album":"Same","url":"https://example.test/b.mp4"}
                ]}""";
        List<CommunityCanvasIndex.Entry> entries = CommunityCanvasIndex.parse(manifest);
        CommunityCanvasIndex.Entry hit = CommunityCanvasIndex.find(entries,
                track("Song B", "Artist", "Same"));
        assertEquals("https://example.test/b.mp4", hit.url());
    }
}
