package com.starboii.motionart;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TrackIdentityTest {

    @Test
    public void normalizeFoldsCaseAccentsAndPunctuation() {
        assertEquals("beyonce crazy in love",
                TrackIdentity.normalize("Beyoncé - CRAZY IN LOVE!"));
        assertEquals("hello world", TrackIdentity.normalize("  Héllo   World  "));
    }

    @Test
    public void cleanedTitleStripsPackagingNoise() {
        assertEquals("Stronger", TrackIdentity.cleanedTitle("Stronger (Official Video)"));
        assertEquals("Stronger", TrackIdentity.cleanedTitle("Stronger [Official Audio]"));
        assertEquals("Stronger", TrackIdentity.cleanedTitle("Stronger | Official Video"));
        assertEquals("Stronger", TrackIdentity.cleanedTitle("Stronger (Lyrical)"));
    }

    @Test
    public void primaryArtistDropsCollaborators() {
        assertEquals("Kanye West", TrackIdentity.primaryArtist("Kanye West feat. Daft Punk"));
        assertEquals("Jay-Z", TrackIdentity.primaryArtist("Jay-Z & Beyoncé"));
        assertEquals("A", TrackIdentity.primaryArtist("A x B"));
        assertEquals("Solo Artist", TrackIdentity.primaryArtist("Solo Artist"));
    }

    @Test
    public void sameSongDifferentFormatsShareTrackKey() {
        TrackIdentity a = TrackIdentity.from("Stronger (Official Video)", "Kanye West", "Graduation", 312_000);
        TrackIdentity b = TrackIdentity.from("stronger", "KANYE WEST feat. Someone", null, 312_000);
        assertNotNull(a);
        assertNotNull(b);
        assertEquals(a.trackKey, b.trackKey);
        assertEquals("stronger|kanye west", a.trackKey);
    }

    @Test
    public void albumIsMetadataNotIdentity() {
        TrackIdentity withAlbum = TrackIdentity.from("Song", "Artist", "Album One", 1000);
        TrackIdentity noAlbum = TrackIdentity.from("Song", "Artist", null, 1000);
        assertEquals(withAlbum.trackKey, noAlbum.trackKey);
        assertEquals("Album One", withAlbum.album);
        assertEquals("", noAlbum.album);
    }

    @Test
    public void blankTitleOrArtistIsUnmatchable() {
        assertNull(TrackIdentity.from("", "Artist", null, 0));
        assertNull(TrackIdentity.from("Song", "  ", null, 0));
        assertNull(TrackIdentity.from(null, null, null, 0));
    }

    @Test
    public void nonLatinTitlesAndArtistsDoNotCollide() {
        TrackIdentity a = TrackIdentity.from("千本桜", "初音ミク", null, 0);
        TrackIdentity b = TrackIdentity.from("ロミオ", "初音ミク", null, 0);
        TrackIdentity c = TrackIdentity.from("千本桜", "ほかの歌手", null, 0);
        assertNotNull(a);
        assertNotNull(b);
        assertNotNull(c);
        assertTrue(!a.trackKey.equals(b.trackKey));
        assertTrue(!a.trackKey.equals(c.trackKey));
        assertTrue(a.trackKey.contains("千本桜"));
    }

    @Test
    public void symbolsOnlyTitleIsUnmatchable() {
        assertNull(TrackIdentity.from("!!!", "Artist", null, 0));
        assertNull(TrackIdentity.from("Song", "!!!", null, 0));
    }

    @Test
    public void devanagariArtistIsKept() {
        TrackIdentity identity = TrackIdentity.from("Kesariya", "अरिजीत सिंह", null, 0);
        assertNotNull(identity);
        assertTrue(identity.trackKey.endsWith("अरिजीत सिंह"));
    }

    @Test
    public void differentSongsHaveDifferentKeys() {
        TrackIdentity a = TrackIdentity.from("Song One", "Artist", null, 0);
        TrackIdentity b = TrackIdentity.from("Song Two", "Artist", null, 0);
        assertTrue(a != null && b != null);
        assertTrue(!a.trackKey.equals(b.trackKey));
    }
}
