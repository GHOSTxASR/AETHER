package app.aether.ui.home

import app.aether.core.model.FeedSection
import app.aether.core.model.MediaId
import app.aether.core.model.SectionStyle
import app.aether.core.model.Track
import app.aether.core.model.ArtistRef
import app.aether.core.data.Played
import app.aether.core.transfer.publicTrackLink
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class HomeShelvesTest {
    private val songs = (1..8).map { Track(MediaId.of("local", "$it"), "Song $it", emptyList()) }
    private val row = FeedSection("Sélection", songs, style = SectionStyle.ROWS)

    @Test fun uniqueHomeItemsAndLocalFallback() {
        val home = homeShelves(listOf(row, row), songs.take(6), true)
        assertEquals(songs.take(4), home.recent)
        assertEquals(songs.slice(4..5), home.again?.items)
        assertEquals(songs.takeLast(2), home.picks?.items)
        assertEquals(emptyList(), home.feed)
    }

    @Test fun hiddenShelvesDoNotConsumeTheCatalogue() {
        val home = homeShelves(listOf(row), songs, true, HomeShelf.entries.toSet())
        assertNull(home.picks)
        assertEquals(row, home.feed.single().section)
    }

    @Test fun filteredResultsKeepSourceTitleAndOrder() {
        val home = homeShelves(listOf(row), songs, false)
        assertEquals(row, home.feed.single().section)
        assertEquals(emptyList(), home.recent)
    }

    @Test fun movingAShelfRetainsItsVisibility() {
        val start = HomeArrangement(hidden = setOf(HomeShelf.Moods))
        val moved = start.move(1, -1)
        assertEquals(HomeShelf.Again, moved.order.first())
        assertEquals(start, moved.move(0, 1))
    }

    @Test fun shareLinksExcludeLocalAndUnknownSources() {
        assertNull(publicTrackLink(MediaId.of("local", "abcdefghijk")))
        assertNull(publicTrackLink(MediaId.of("custom", "abcdefghijk")))
        assertNull(publicTrackLink(MediaId.of("ytm", "bad")))
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk", publicTrackLink(MediaId.of("ytm", "abcdefghijk")))
    }

    @Test fun localDiscoveryRequiresRepeatPlaysAndDistinctMatches() {
        val artist = ArtistRef("A", MediaId.of("test", "artist"))
        val tracks = songs.map { it.copy(artists = listOf(artist)) }
        val today = 20L * 86_400_000L
        val history = listOf(
            Played(today, tracks[0]), Played(today, tracks[1]), Played(today, tracks[2]),
            Played(10, tracks[0]), Played(9, tracks[1]), Played(8, tracks[3]), Played(7, tracks[3]),
        )
        val sections = historySections(history, listOf(tracks[0]), today)
        assertEquals(listOf(tracks[3]), sections[HomeShelf.Favourites]?.items)
        assertEquals(tracks.slice(1..2), sections[HomeShelf.Related]?.items)
        assertEquals(emptyMap(), historySections(emptyList(), tracks, today))
    }
}
