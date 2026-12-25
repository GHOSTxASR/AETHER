@file:OptIn(ExperimentalFoundationApi::class)

package app.aether.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.art.gentleEdgeRefraction
import app.aether.core.designsystem.component.FingertipLight
import app.aether.core.designsystem.component.GlassPill
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.IconAction
import app.aether.core.designsystem.component.Loading
import app.aether.core.designsystem.component.LocalHaptics
import app.aether.core.designsystem.component.MarkedLine
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.FluidSpring
import app.aether.core.designsystem.theme.Glide
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.Album
import app.aether.core.model.Artist
import app.aether.core.model.Capability
import app.aether.core.model.FeedSection
import app.aether.core.model.Link
import app.aether.core.model.MediaEntity
import app.aether.core.model.MediaKind
import app.aether.core.model.MusicSource
import app.aether.core.model.Outcome
import app.aether.core.model.PageToken
import app.aether.core.model.Playlist
import app.aether.core.model.Podcast
import app.aether.core.model.SearchFilter
import app.aether.core.model.SearchResults
import app.aether.core.model.Track
import app.aether.core.model.valueOrNull
import app.aether.ui.LocalActions
import app.aether.ui.common.CardRow
import app.aether.ui.common.Load
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.TrackList
import app.aether.ui.common.rememberLoad
import app.aether.ui.common.sections
import app.aether.ui.common.stableKey
import app.aether.ui.detail.sleeveTracks
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.aether.core.designsystem.component.CaptionName
import app.aether.ui.common.ShelfSpace
import app.aether.ui.common.rememberSongMark

/**
 * What a search found: the catalogue's results, and its songs alone, asked for at the same moment
 * because the mixed results hold only a few songs, and songs come first.
 */
internal class Found(val results: SearchResults, val songs: List<Track>, val moreSongs: PageToken?)

private suspend fun find(source: MusicSource, words: String, filter: SearchFilter?): Outcome<Found> {
    if (filter != null) return when (val r = source.search(words, filter)) {
        is Outcome.Ok -> Outcome.Ok(Found(r.value, emptyList(), null))
        is Outcome.Err -> r
    }
    return coroutineScope {
        val alone = async { source.searchSongs(words).valueOrNull() }
        val mixed = source.search(words, null)
        val songs = alone.await()
        when (mixed) {
            is Outcome.Ok -> Outcome.Ok(Found(mixed.value, songs?.items.orEmpty(), songs?.next))
            // The songs alone still answer a search whose mixed half didn't.
            is Outcome.Err ->
                if (songs != null && songs.items.isNotEmpty()) Outcome.Ok(Found(SearchResults(emptyList(), emptyList(), null), songs.items, songs.next))
                else mixed
        }
    }
}

/** What was found, sorted into what the page shows, with whatever more of it has been asked for since. */
@Stable
private class Sheet(val found: Found, val chosen: SearchFilter?) {
    private val items = found.results.items

    // The mixed results' songs are the catalogue's best guesses and lead; the songs asked for alone fill in
    // after them, and fill in what the mixed results left out.
    private val listed = listedSongs(items, found.songs)
    val videos = items.filterIsInstance<Track>().filter { it.kind == MediaKind.MUSIC_VIDEO || it.kind == MediaKind.VIDEO }
    val artists = items.filterIsInstance<Artist>()
    val albums = items.filterIsInstance<Album>()
    val playlists = items.filterIsInstance<Playlist>()
    val podcasts = items.filterIsInstance<Podcast>() + items.filterIsInstance<Track>().filter { it.kind == MediaKind.EPISODE }
    val nothing = items.isEmpty() && listed.isEmpty()

    /** A filter that keeps only songs is a list of them; any other is a page of cards. */
    val songsOnly = chosen != null && items.isNotEmpty() && items.all { it is Track && it.kind == MediaKind.SONG }

    private var further by mutableStateOf(emptyList<MediaEntity>())
    private var next by mutableStateOf(if (chosen == null) found.moreSongs else found.results.next)

    /** The songs are listed whole, not only the first few. */
    var opened by mutableStateOf(chosen != null)
    var asking by mutableStateOf(false)
        private set

    /** Everything a filter keeps, so far. */
    val all: List<MediaEntity> by derivedStateOf { (items + further).distinctBy { it.stableKey() } }
    val songs: List<Track> by derivedStateOf { (listed + further.filterIsInstance<Track>().filter { it.kind == MediaKind.SONG }).distinctBy { it.id } }
    val hasMore: Boolean get() = next != null

    /** Asks for the next page, of the songs or of what the filter keeps. */
    suspend fun more(source: MusicSource, words: String) {
        val token = next ?: return
        if (asking) return
        asking = true
        try {
            val page = (if (chosen == null) source.searchSongs(words, token) else source.searchMore(words, token)).valueOrNull()
            if (page == null) {
                // Not answered this time: left to be asked for again, but not at once.
                delay(NotAnsweredMs)
                return
            }
            further = further + page.items
            next = page.next.takeIf { page.items.isNotEmpty() }
        } finally {
            asking = false
        }
    }
}

private const val NotAnsweredMs = 4_000L

/** Songs shown before "More songs": enough to choose from, few enough that what follows is near (PODIUM, D-80). */
private const val SongsAtFirst = 5

/** A filter's page asks for what follows once its end is this many rows away. */
private const val RowsFromEnd = 6

/** How many groups a search's results come in: songs, artists, albums, videos, playlists and podcasts. */
private const val Groups = 6

private val Arrives = FluidSpring(0.42f, 1f)

/** How dark what's here goes while what a filter keeps is being asked for. */
private const val Outgoing = 0.32f

/**
 * Results under the catalogue's own filters: songs first, always (as in PODIUM and BitChord), then
 * artists, albums, videos, playlists and podcasts. The catalogue's top result leads its own kind
 * rather than standing above the songs. With a filter chosen, everything it keeps, down the page, more of it
 * coming as its end does. While that's asked for, what was here stays, dimmed, and the filters stay put.
 */
@Composable
internal fun Results(
    words: String,
    filter: String?,
    onFilter: (String) -> Unit,
    room: PaddingValues,
    onShow: Boolean,
    onList: (LazyListState) -> Unit,
    onDrag: () -> Unit,
    onFinding: (Boolean) -> Unit,
) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val source = container.sources.primary
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState(cacheWindow = LazyLayoutCacheWindow(ahead = 1200.dp, behind = 1200.dp))
    LaunchedEffect(onShow) { if (onShow) onList(list) }
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) onDrag() } }

    var filters by remember { mutableStateOf(container.catalog.peek<Found>("search:$words:null")?.results?.filters.orEmpty()) }
    val chosen = filters.firstOrNull { it.label == filter }
    val (load, retry) = rememberLoad("search:$words:${chosen?.key}") { find(source, words, chosen) }
    LaunchedEffect(load) { if (load is Load.Ready && filters.isEmpty()) filters = load.value.results.filters }
    val waiting = load is Load.Loading
    val fresh = remember(load, chosen) { (load as? Load.Ready<Found>)?.let { Sheet(it.value, chosen) } }
    val held = remember { arrayOfNulls<Sheet>(1) }
    SideEffect { if (fresh != null) held[0] = fresh }
    val sheet = fresh ?: held[0]
    // The page says so itself while it has nothing to show; over what's already there, the field does.
    val over = waiting && sheet != null
    LaunchedEffect(over) { onFinding(over) }
    DisposableEffect(Unit) { onDispose { onFinding(false) } }

    // Its groups are made a frame apart, and what's new comes up from the dark.
    val made = remember(sheet) { mutableIntStateOf(1) }
    LaunchedEffect(sheet) {
        while (made.intValue < Groups) {
            withFrameNanos { }
            made.intValue++
        }
    }
    val light = remember { Glide(0f) }
    LaunchedEffect(sheet) {
        if (sheet == null) return@LaunchedEffect
        if (light.value > Outgoing) light.snap(Outgoing)
        light.to(1f, Arrives)
    }
    LaunchedEffect(waiting) { if (waiting && sheet != null) light.to(Outgoing, Arrives) }
    val each = Modifier.graphicsLayer { alpha = light.value }

    // A filter's page goes on for as long as there's more of it.
    if (sheet != null && sheet.chosen != null) LaunchedEffect(sheet, list) {
        snapshotFlow {
            val info = list.layoutInfo
            val end = (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - RowsFromEnd
            if (end && !sheet.asking && sheet.hasMore) info.totalItemsCount else -1
        }.collect { if (it >= 0) scope.launch { sheet.more(source, words) } }
    }
    // A song chosen from the results brings its own radio: what follows is what's like it, never the other
    // songs that happen to share its name.
    val onSong = remember(sheet) { { i: Int -> sheet?.songs?.getOrNull(i)?.let(actions::playRadio); Unit } }

    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = room) {
        if (filters.isNotEmpty()) item(key = "filters") { Filters(filters, filter, onFilter) }
        when {
            load is Load.Failed -> item(key = "failed") { Notice(load.title, load.body, action = "Try again", onAction = retry) }
            sheet == null -> item(key = "loading") { Loading() }
            sheet.nothing -> item(key = "nothing") { Notice("Nothing by that name", "Try fewer words, or another spelling.") }
            sheet.songsOnly -> {
                item(key = "top") { Spacer(Modifier.height(12.dp)) }
                sleeveTracks(sheet.songs, "kept", head = false, each = each, onPlay = onSong)
            }
            sheet.chosen != null -> sections(
                listOf(FeedSection("", sheet.all, wide = sheet.all.all { it is Track && it.kind != MediaKind.SONG })),
                whole = true,
                each = each,
            )
            else -> {
                val songs = sheet.songs
                if (songs.isNotEmpty()) {
                    item(key = "songs") { Box(each) { Group("Songs") } }
                    sleeveTracks(if (sheet.opened) songs else songs.take(SongsAtFirst), "song", head = false, each = each, onPlay = onSong)
                    // First the songs already found, then the catalogue's further pages of them.
                    if (if (sheet.opened) sheet.hasMore else songs.size > SongsAtFirst || sheet.hasMore) item(key = "more songs") {
                        Box(each.fillMaxWidth().padding(top = 14.dp), contentAlignment = Alignment.Center) {
                            GlassPill(if (sheet.asking) "Finding more" else "More songs", small = true, onClick = {
                                if (!sheet.opened && songs.size > SongsAtFirst) sheet.opened = true
                                else { sheet.opened = true; scope.launch { sheet.more(source, words) } }
                            })
                        }
                    }
                }
                var left = made.intValue - 1
                fun group(title: String, items: List<MediaEntity>, wide: Boolean = false) {
                    if (items.isEmpty() || left-- <= 0) return
                    item(key = title) { Column(each) { Group(title); CardRow(items, wide = wide) } }
                }
                group("Artists", sheet.artists)
                group("Albums", sheet.albums)
                group("Videos", sheet.videos, wide = true)
                group("Playlists", sheet.playlists)
                group("Podcasts", sheet.podcasts)
            }
        }
        if (sheet != null && sheet.chosen != null && sheet.asking) item(key = "further") { Loading() }
        item(key = "sources") { FromSources(words) }
    }
}

/** The catalogue's own filters for a search; the chosen one is lit, and lets go when it's touched again. */
@Composable
private fun Filters(filters: List<SearchFilter>, chosen: String?, onFilter: (String) -> Unit) {
    val row = rememberLazyListState()
    LazyRow(
        state = row,
        modifier = Modifier.fillMaxWidth().gentleEdgeRefraction(row),
        contentPadding = PaddingValues(horizontal = Space.edge, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(filters.distinctBy { it.label }, key = { it.label }) { f ->
            GlassPill(f.label, onClick = { onFilter(f.label) }, lit = f.label == chosen, small = true)
        }
    }
}

@Composable
private fun Group(title: String) = SectionHeading(title, Modifier.padding(top = ShelfSpace.Above))

/**
 * A song, an album, an artist or a playlist as one line: a small picture, its name in line with the
 * field's words, and what it is. [onMenu], for a song: the dots at its end, or a long touch.
 */
@Composable
internal fun EntityLine(entity: MediaEntity, onClick: () -> Unit, onMenu: (() -> Unit)? = null) {
    val haptics = LocalHaptics.current
    val kind = when (entity) {
        is Artist -> "Artist"
        is Album -> entity.type ?: "Album"
        is Playlist -> "Playlist"
        is Podcast -> "Podcast"
        is Link -> "Browse"
        is Track -> when (entity.kind) {
            MediaKind.MUSIC_VIDEO, MediaKind.VIDEO -> "Video"
            MediaKind.EPISODE -> "Episode"
            else -> "Song"
        }
    }
    val on = entity is Track && rememberSongMark(entity.id).current
    val said = (if (entity is Track) entity.artistLine else entity.subtitle).orEmpty().split(" • ").filter { it.isNotBlank() }
    val detail = (if (said.firstOrNull() == kind) said else listOf(kind) + said).joinToString("  ·  ")
    Row(
        Modifier
            .fillMaxWidth()
            .height(60.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = FingertipLight,
                onLongClick = onMenu?.let { { haptics.strong(); it() } },
                onClick = { haptics.select(); onClick() },
            )
            .padding(start = Space.edge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TreatedArtwork(
            entity.artwork,
            if (entity is Artist) ArtTreatment.Print else ArtTreatment.Cover,
            Modifier.size(40.dp).clip(if (entity is Artist) Corners.Pill else SmallCover),
            sizeHintPx = 160,
            blank = true,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            CaptionName(entity.title)
            MarkedLine(detail, entity is Track && entity.explicit, Type.Meta, color = if (on) Ink.White.copy(alpha = 0.8f) else Ink.Grey)
        }
        if (onMenu != null) IconAction(Glyph.More, "More for ${entity.title}", onMenu, Modifier.padding(end = Space.edge + 10.dp), size = 18.dp, tint = Ink.Dim)
        else Spacer(Modifier.width(Space.edge + 10.dp))
    }
}

private val SmallCover = RoundedCornerShape(6.dp)

/** Songs from the sources the listener added, under the catalogue's own results. */
@Composable
private fun FromSources(query: String) {
    val container = LocalContainer.current
    val added by container.sources.added.collectAsStateWithLifecycle()
    val others = added.filter { it.id != container.sources.primary.id && it.id != "local" && Capability.SEARCH in it.capabilities }
    if (others.isEmpty()) return
    val found by produceState(emptyList<Track>(), query, others) {
        value = others.flatMap { s -> s.search(query).valueOrNull()?.items?.filterIsInstance<Track>().orEmpty() }
    }
    if (found.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 32.dp)) {
        SectionHeading("From your sources")
        Spacer(Modifier.height(16.dp))
        TrackList(found)
    }
}
