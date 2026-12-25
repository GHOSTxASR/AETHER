package app.aether.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.component.TrackRow
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.separate
import app.aether.core.model.Album
import app.aether.core.model.Artist
import app.aether.core.model.FeedSection
import app.aether.core.model.Link
import app.aether.core.model.MediaEntity
import app.aether.core.model.Playlist
import app.aether.core.model.Podcast
import app.aether.core.model.SectionStyle
import app.aether.core.model.Track
import app.aether.ui.LocalActions
import app.aether.ui.Route
import app.aether.ui.common.SectionBlock
import app.aether.ui.common.SongCard
import app.aether.ui.common.ShelfRow
import app.aether.ui.common.ShelfSpace
import app.aether.ui.common.rememberSongMark

internal data class HomeFeedShelf(val key: String, val section: FeedSection)

internal data class HomeShelves(
    val picks: FeedSection?,
    val again: FeedSection?,
    val recent: List<Track>,
    val feed: List<HomeFeedShelf>,
)

internal fun homeShelves(
    sections: List<FeedSection>,
    history: List<Track>,
    unfiltered: Boolean,
    hidden: Set<HomeShelf> = emptySet(),
): HomeShelves {
    val seen = mutableSetOf<Any>()
    fun FeedSection.unique(): FeedSection? {
        val remaining = items.filter { seen.add(it.identity()) }
        return copy(items = remaining).takeIf { remaining.isNotEmpty() }
    }

    // Keep the catalogue independent of the listener's language. Only promote a song rail.
    val picksIndex = if (unfiltered && HomeShelf.Picks !in hidden) {
        val songs = sections.indices.filter { i ->
            val section = sections[i]
            !section.wide && section.items.isNotEmpty() && section.items.all { it is Track }
        }
        songs.firstOrNull { sections[it].style == SectionStyle.ROWS } ?: songs.firstOrNull() ?: -1
    } else -1
    val local = if (unfiltered) history.distinctBy { it.id } else emptyList()

    val recent = if (HomeShelf.Recent in hidden) emptyList() else local.take(4)
    recent.forEach { seen.add(it.identity()) }
    val again = if (HomeShelf.Again in hidden) null else FeedSection("Listen again", local.drop(recent.size)).unique()
    val source = sections.getOrNull(picksIndex)?.unique()
    val picks = source?.copy(title = "Top picks", style = SectionStyle.CAROUSEL, strapline = null)
    val feed = sections.mapIndexedNotNull { index, section ->
        if (index == picksIndex) null
        else section.unique()?.let { HomeFeedShelf("feed:$index:${section.title}", it) }
    }

    return HomeShelves(picks, again, recent, feed)
}

private fun MediaEntity.identity(): Pair<Class<out MediaEntity>, Any> = javaClass to when (this) {
    is Track -> id
    is Album -> id
    is Artist -> id
    is Playlist -> id
    is Podcast -> id
    is Link -> destination
}

@Composable
internal fun TopPicks(section: FeedSection) {
    val actions = LocalActions.current
    Column(Modifier.separate().fillMaxWidth().padding(top = 12.dp)) {
        SectionHeading(section.title, onMore = section.more?.let { destination ->
            { actions.nav.open(Route.Browse(destination, section.title)) }
        })
        ShelfRow {
            items(section.items.filterIsInstance<Track>(), key = { it.id.value }) { track ->
                SongCard(track, onClick = { actions.open(track) })
            }
        }
    }
}

@Composable
internal fun ListenAgain(section: FeedSection) {
    val tracks = section.items.filterIsInstance<Track>()
    if (tracks.size != section.items.size) {
        SectionBlock(section)
        return
    }

    val actions = LocalActions.current
    Column(Modifier.separate().fillMaxWidth().padding(top = ShelfSpace.Above)) {
        SectionHeading(
            section.title,
            strapline = section.strapline,
            onMore = section.more?.let { destination -> { actions.nav.open(Route.Browse(destination, section.title)) } },
        )
        ShelfRow {
            items(tracks.chunked(3), key = { it.first().id.toString() }) { column ->
                // As far apart down as they are across: one wall of covers.
                Column(verticalArrangement = Arrangement.spacedBy(ShelfSpace.Between)) {
                    column.forEach { track -> SongCard(track, onClick = { actions.open(track) }, small = true) }
                }
            }
        }
    }
}

@Composable
internal fun RecentPlays(tracks: List<Track>) {
    val actions = LocalActions.current
    Column(Modifier.separate().fillMaxWidth().padding(top = ShelfSpace.Above)) {
        SectionHeading("Recently played", onMore = { actions.nav.open(Route.History) })
        // A row brings 8 dp of its own above its cover.
        Column(Modifier.padding(start = Space.edge, end = Space.edge, top = ShelfSpace.Heading - 8.dp, bottom = 8.dp)) {
            tracks.forEach { track ->
                val mark = rememberSongMark(track.id)
                TrackRow(track, onClick = { actions.touch(track) { actions.open(track) } }, playing = mark.current, onLongClick = { actions.openMenu(track) })
            }
        }
    }
}
