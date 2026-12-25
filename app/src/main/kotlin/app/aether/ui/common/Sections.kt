package app.aether.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.art.edgeRefraction
import app.aether.core.designsystem.art.gentleEdgeRefraction
import app.aether.core.designsystem.component.AlbumCard
import app.aether.core.designsystem.component.ArtistCard
import app.aether.core.designsystem.component.FolderFile
import app.aether.core.designsystem.component.GlassPanel
import app.aether.core.designsystem.component.LinkTile
import app.aether.core.designsystem.component.PanelDivider
import app.aether.core.designsystem.component.PodcastCard
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.component.TrackCard
import app.aether.core.designsystem.component.TrackRow
import app.aether.core.designsystem.component.StepIndicator
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import app.aether.core.designsystem.theme.Space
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
import app.aether.ui.RowsPerFrame
import app.aether.ui.shelvesOf
import app.aether.core.designsystem.theme.separate
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.platform.LocalContext
import app.aether.ui.FolderLink
import app.aether.ui.FolderLinkWidth
import app.aether.ui.FolderPreview
import app.aether.ui.detail.SleeveList
import androidx.compose.runtime.remember
import app.aether.core.model.songCount
import androidx.compose.foundation.layout.heightIn
import app.aether.core.designsystem.component.cardHeight

/** One section of any feed: its heading, then its items in the form that suits them. */
@Composable
fun SectionBlock(section: FeedSection, modifier: Modifier = Modifier, topSpace: Dp = ShelfSpace.Above, playAsList: Boolean = false) {
    val actions = LocalActions.current
    Column(modifier.separate().fillMaxWidth().padding(top = topSpace)) {
        SectionHeading(
            section.title,
            strapline = section.strapline,
            onMore = section.more?.let { d -> { actions.nav.open(Route.Browse(d, section.title)) } },
        )
        val tracks = section.items.filterIsInstance<Track>()
        when {
            section.style == SectionStyle.ROWS && tracks.isNotEmpty() -> {
                Spacer(Modifier.height(4.dp))
                QuickPicks(tracks)
            }
            section.style == SectionStyle.LIST && tracks.isNotEmpty() -> {
                Spacer(Modifier.height(ShelfSpace.Heading))
                TrackList(tracks.take(6))
            }
            section.items.all { it is Link } -> {
                Spacer(Modifier.height(ShelfSpace.Heading))
                LinkGrid(section.items.filterIsInstance<Link>())
            }
            else -> CardRow(section.items, wide = section.wide, playAsList = playAsList)
        }
    }
}

/** The spaces of a shelf, one set for every shelf on every page: above its heading, down to its cards, between them, and under them. */
object ShelfSpace {
    val Above = 32.dp
    val Heading = 16.dp
    val Between = 12.dp
    val Under = 22.dp
}

/**
 * The row a shelf's cards stand in: on the page's line at rest, bending light at the screen's edges as they
 * pass, with where it is beneath it ([indicator]). A row of folders ([folders]) has the gentler edge. A row
 * is as tall as what's seen of it; where that changes as it's scrolled, [tallest] holds it, and the page with it.
 */
@Composable
fun ShelfRow(modifier: Modifier = Modifier, folders: Boolean = false, indicator: Boolean = true, tallest: Dp? = null, cards: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyRow(
            state = state,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (tallest != null) Modifier.heightIn(min = tallest + ShelfSpace.Heading + ShelfSpace.Under) else Modifier)
                .then(if (folders) Modifier.gentleEdgeRefraction(state) else Modifier.edgeRefraction(state)),
            // The top inset doubles as the heading gap. Keep clearance below for the lens.
            contentPadding = PaddingValues(start = Space.edge, end = Space.edge, top = ShelfSpace.Heading, bottom = ShelfSpace.Under),
            horizontalArrangement = Arrangement.spacedBy(ShelfSpace.Between),
            // Everything on a shelf stands on one line: a folder among sleeves is shorter than they are.
            verticalAlignment = Alignment.Bottom,
            content = cards,
        )
        // Beneath the cards (the row keeps room above for what it lifts), where the row is.
        if (indicator) StepIndicator(state, Modifier.offset(y = (-6).dp))
    }
}

/** A song as a card, wherever it stands: marked while it's the one that's on, and held for its menu. */
@Composable
fun SongCard(track: Track, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp? = null, wide: Boolean = false, small: Boolean = false) {
    val actions = LocalActions.current
    val mark = rememberSongMark(track.id)
    TrackCard(
        track, onClick = { actions.touch(track, onClick) }, modifier, width, wide, small,
        current = mark.current, sounding = mark.sounding, onHold = { actions.openMenu(track) },
    )
}

/** Half a page's width, for two things side by side on its lines, [gap] apart. */
@Composable
fun halfPage(gap: Dp = ShelfSpace.Between): Dp = (LocalConfiguration.current.screenWidthDp.dp - Space.edge * 2 - gap) / 2

/** Song rows, four to a pane of glass, paged sideways: Quick picks. */
@Composable
fun QuickPicks(tracks: List<Track>) {
    val actions = LocalActions.current
    val columns = tracks.chunked(4)
    val width = LocalConfiguration.current.screenWidthDp.dp - Space.edge * 2 - 24.dp
    val state = rememberLazyListState()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        LazyRow(
            state = state,
            flingBehavior = rememberSnapFlingBehavior(state),
            modifier = Modifier.fillMaxWidth().edgeRefraction(state, edgeFraction = 0.12f, liftFraction = 0.06f),
            contentPadding = PaddingValues(horizontal = Space.edge, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(columns) { column ->
                GlassPanel(Modifier.width(width), frost = column.firstOrNull { !it.artwork.isEmpty }?.artwork) {
                    column.forEachIndexed { i, t ->
                        if (i > 0) PanelDivider()
                        val mark = rememberSongMark(t.id)
                        TrackRow(t, onClick = { actions.touch(t) { actions.play(listOf(t)) } }, playing = mark.current, onLongClick = { actions.openMenu(t) })
                    }
                }
            }
        }
        StepIndicator(state, Modifier.padding(top = 6.dp))
    }
}

/** Tracks, everywhere in the app, set as on a record's sleeve (see [SleeveList]). */
@Composable
fun TrackList(tracks: List<Track>, numbered: Boolean = false, playContext: List<Track> = tracks, alone: Boolean = false, artists: Boolean = true) {
    SleeveList(tracks, playContext, alone, artists)
}

/**
 * A row of cards that bends light at the screen's edges as they pass. With [playAsList], a song or video
 * in it plays with the row's others after it (an artist's music videos, one after another), as a list
 * does; otherwise it plays with its radio.
 */
@Composable
fun CardRow(items: List<MediaEntity>, wide: Boolean = false, playAsList: Boolean = false) {
    val actions = LocalActions.current
    // The catalogue sometimes lists a card twice; a repeated key would end the app.
    val cards = remember(items) { items.distinctBy { it.stableKey() }.sleeveFirst() }
    val folders = cards.count { it is Playlist }
    val songs = remember(cards, playAsList) { if (playAsList) cards.filterIsInstance<Track>() else emptyList() }
    ShelfRow(folders = folders > 0 && folders == cards.size, tallest = if (folders in 1 until cards.size) cardHeight(wide) else null) {
        items(cards, key = { it.stableKey() }) { card ->
            val at = if (card is Track) songs.indexOf(card) else -1
            if (at >= 0 && songs.size > 1) SongCard(card as Track, onClick = { actions.play(songs, at) }, wide = wide)
            else EntityCard(card, wide)
        }
    }
}

/** A shelf of folders and sleeves starts with a sleeve: a folder is shorter, and first it left a hole under the heading. */
internal fun List<MediaEntity>.sleeveFirst(): List<MediaEntity> {
    val sleeve = indexOfFirst { it !is Playlist }
    return if (sleeve <= 0) this else listOf(this[sleeve]) + filterIndexed { i, _ -> i != sleeve }
}

/** Moods, genres, ways in: two columns of photographs, each fading to black under its name. */
@Composable
fun LinkGrid(links: List<Link>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TileGap)) {
        links.chunked(2).forEach { LinkRow(it) }
    }
}

private val TileGap = ShelfSpace.Between

/** Two tiles side by side. */
@Composable
private fun LinkRow(pair: List<Link>, modifier: Modifier = Modifier) {
    val actions = LocalActions.current
    val context = LocalContext.current
    Row(modifier.separate().fillMaxWidth().padding(horizontal = Space.edge), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
        pair.forEach { link ->
            LinkTile(link.title, MoodPictures.of(context, link.title), onClick = { actions.open(link) }, modifier = Modifier.weight(1f))
        }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
    }
}

/**
 * Sections as rows of a list. A grid of tiles comes row by row, so a shelf of fifty moods and genres
 * is made as it's reached, not all at once in the frame it first appears. [count] is how many rows may
 * be made so far, for a page that's still arriving; a shelf of cards, or two pictures side by side, counts
 * as a frame's worth of them (six covers with their frost, made at once, held the page's slide up). [each] is
 * put on every row of a [whole] page.
 */
fun LazyListScope.sections(
    sections: List<FeedSection>,
    topSpace: Dp = ShelfSpace.Above,
    tileLimit: Int = Int.MAX_VALUE,
    onAllTiles: (() -> Unit)? = null,
    whole: Boolean = false,
    count: Int = Int.MAX_VALUE,
    each: Modifier = Modifier,
) {
    var left = count
    sections.forEachIndexed { index, section ->
        if (left <= 0) return
        val links = section.items.filterIsInstance<Link>()
        val tracks = section.items.filterIsInstance<Track>()
        if (whole && links.isEmpty() && section.items.isNotEmpty()) {
            // A page of its own: every song, video, album, single, playlist or artist in it, two to a
            // row, down the page.
            if (section.title.isNotBlank()) item(key = "h:$index:${section.title}") {
                SectionHeading(section.title, Modifier.padding(top = topSpace, bottom = ShelfSpace.Heading), strapline = section.strapline)
            } else item(key = "h:$index") { Spacer(Modifier.height(18.dp)) }
            val rows = section.items.distinctBy { it.stableKey() }.chunked(2)
            items(minOf(rows.size, shelvesOf(left)), key = { "g:$index:$it" }) { i -> Box(each) { GridRow(rows[i], wide = section.wide, tracks = tracks) } }
            left -= rows.size * RowsPerFrame
            return@forEachIndexed
        }
        if (links.isNotEmpty() && links.size == section.items.size) {
            val more = if (links.size > tileLimit) onAllTiles else null
            item(key = "h:$index:${section.title}") {
                SectionHeading(section.title, Modifier.padding(top = topSpace, bottom = ShelfSpace.Heading), strapline = section.strapline, onMore = more)
            }
            val rows = links.take(tileLimit).chunked(2)
            items(minOf(rows.size, shelvesOf(left)), key = { "l:$index:$it:${rows[it].first().title}" }) { i ->
                LinkRow(rows[i], Modifier.padding(bottom = TileGap))
            }
            left -= rows.size * RowsPerFrame
        } else {
            item(key = "s:$index:${section.title}") { SectionBlock(section, topSpace = topSpace) }
            left -= RowsPerFrame
        }
    }
}

/**
 * Two cards of a page's grid, each half the width: a song plays among the page's songs; an album, a
 * single, a playlist or an artist opens. A playlist is a folder, at its own size, in its half.
 */
@Composable
private fun GridRow(pair: List<MediaEntity>, wide: Boolean, tracks: List<Track>) {
    val actions = LocalActions.current
    // Each is the whole of its half, whatever width it would have on a shelf (a wide card's is half again as wide).
    val half = halfPage(TileGap)
    Row(Modifier.separate().fillMaxWidth().padding(horizontal = Space.edge).padding(bottom = TileGap), horizontalArrangement = Arrangement.spacedBy(TileGap)) {
        pair.forEach { e ->
            when (e) {
                is Track -> SongCard(e, onClick = { actions.play(tracks, tracks.indexOf(e).coerceAtLeast(0)) }, width = half, wide = wide)
                is Album -> AlbumCard(e, onClick = { actions.open(e) }, width = half)
                is Podcast -> PodcastCard(e, onClick = { actions.open(e) }, width = half)
                is Artist -> ArtistCard(e, onClick = { actions.open(e) }, width = half)
                is Playlist -> PlaylistFolder(e, half)
                is Link -> LinkTile(e.title, MoodPictures.of(LocalContext.current, e.title), onClick = { actions.open(e) }, modifier = Modifier.width(half))
            }
        }
    }
}

/** Any item as a card: playlists are folders, artists are portraits, tracks and albums are covers. */
@Composable
fun EntityCard(entity: MediaEntity, wide: Boolean = false) {
    val actions = LocalActions.current
    when (entity) {
        is Track -> SongCard(entity, onClick = { actions.open(entity) }, wide = wide)
        is Album -> AlbumCard(entity, onClick = { actions.open(entity) })
        is Artist -> ArtistCard(entity, onClick = { actions.open(entity) })
        is Playlist -> PlaylistFolder(entity)
        is Podcast -> PodcastCard(entity, onClick = { actions.open(entity) })
        is Link -> LinkTile(entity.title, MoodPictures.of(LocalContext.current, entity.title), onClick = { actions.open(entity) }, modifier = Modifier.width(FolderLinkWidth))
    }
}

/** One of the catalogue's playlists, as a folder. It names its artists, not its songs: those become its peeking files. */
@Composable
private fun PlaylistFolder(playlist: Playlist, width: Dp = FolderLinkWidth) {
    val preview = remember(playlist) {
        val files = (playlist.subtitle ?: "").split(',', '•', '·', '&').map { it.trim() }.filter { it.isNotEmpty() && !it.endsWith("views") }.take(3)
            .map { FolderFile(it, playlist.artwork) }
        FolderPreview("folder:${playlist.id}", playlist.title, playlist.trackCount?.let { songCount(it) } ?: playlist.author, playlist.artwork, files)
    }
    FolderLink(preview, Route.Playlist(playlist.id), width = width)
}

/** What a card is known by in a list: its kind and its own id, so an album and a playlist never share one. */
internal fun MediaEntity.stableKey(): String = when (this) {
    is Track -> "t:${id}"
    is Album -> "a:${id}"
    is Artist -> "r:${id}"
    is Playlist -> "p:${id}"
    is Podcast -> "c:${id}"
    is Link -> "l:${destination.key}:${destination.params}"
}
