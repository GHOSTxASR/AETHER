@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.aether.ui.library

import app.aether.ui.folderPreview
import app.aether.core.designsystem.theme.Motion
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.detectTapGestures
import app.aether.ui.common.ConfirmDialog
import app.aether.ui.common.PageAction
import app.aether.ui.common.PageMenu
import app.aether.ui.common.ExpandingSearch
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import app.aether.ui.common.rememberPageListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.designsystem.component.AlbumCard
import app.aether.core.designsystem.component.GlassCircle
import app.aether.core.designsystem.component.GlassPill
import app.aether.core.designsystem.component.GlassSegments
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.component.Strapline
import app.aether.core.designsystem.theme.Space
import app.aether.ui.common.TrackList
import app.aether.core.designsystem.component.ArtistCard
import app.aether.core.designsystem.component.FolderFile
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.songCount
import app.aether.core.model.Artwork
import app.aether.core.model.Track
import app.aether.ui.LocalActions
import app.aether.ui.Route
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.NameDialog
import app.aether.ui.detail.BackLine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import app.aether.R
import app.aether.ui.common.Colophon
import app.aether.ui.detail.SleeveActions
import app.aether.ui.detail.SleeveHead
import app.aether.ui.detail.SleeveLabel
import app.aether.ui.detail.sleeveTracks
import app.aether.ui.FolderLink
import app.aether.player.Downloads
import app.aether.ui.FolderPreview
import app.aether.ui.rememberStagedRows
import app.aether.ui.common.ListOrder
import app.aether.ui.common.OrderBy
import app.aether.ui.common.OrderKey
import app.aether.ui.common.inOrder
import app.aether.ui.common.rememberDerived
import app.aether.ui.common.rememberOrdering
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import app.aether.ui.common.ShelfSpace
import app.aether.ui.common.halfPage
import app.aether.ui.detail.UnderKeys
import app.aether.ui.detail.HeadKey
import app.aether.ui.common.Carried
import app.aether.ui.common.CarriedSong
import app.aether.ui.common.rememberReorder
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.DisposableEffect
import app.aether.core.designsystem.component.LocalHaptics
import kotlin.math.roundToInt
import app.aether.core.data.PlaylistEntry

private enum class Shelf(val label: String) { Playlists("Playlists"), Kept("Kept"), Phone("On this phone"), Songs("Songs"), Albums("Albums"), Artists("Artists"), History("History") }

/** The listener's own archive. */
@Composable
fun LibraryScreen() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var shelf by rememberSaveable { mutableStateOf(Shelf.Playlists) }
    var naming by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    // What the library holds is read by the shelf that shows it, never here. This room stays made while
    // another is open: read for the whole page, a song listened to, a like, or each second of a download
    // drew every shelf again, unseen, under whatever was being done.
    val library = container.library
    val liked = library.liked.collectAsStateWithLifecycle(library.likedNow().orEmpty())
    val playlists = remember(library) { library.playlistsWithPreview() }.collectAsStateWithLifecycle(emptyList())
    val saved = library.savedPlaylists.collectAsStateWithLifecycle(emptyList())
    val savedTimes = library.savedPlaylistTimes.collectAsStateWithLifecycle(emptyMap())
    val albums = library.albums.collectAsStateWithLifecycle(emptyList())
    val artists = library.artists.collectAsStateWithLifecycle(emptyList())
    val kept = container.downloads.entries.collectAsStateWithLifecycle()
    val snapshots = container.snapshots.all.collectAsStateWithLifecycle()
    val online = container.online.now.collectAsStateWithLifecycle()
    // The phone's own music (read only with the listener's permission) and the history: only while they show.
    val music = if (shelf == Shelf.Phone) rememberPhoneMusic() else null
    val days = if (shelf == Shelf.History) rememberDays() else null
    // Each shelf as the listener last ordered it; newest first until they choose.
    val playlistOrder = rememberOrdering("playlists", ListOrder.Playlists)
    val keptOrder = rememberOrdering("kept", ListOrder.Songs)
    val likedOrder = rememberOrdering("liked", ListOrder.Songs)
    val phoneOrder = rememberOrdering("phone", ListOrder.PhoneSongs)
    val albumOrder = rememberOrdering("albums", ListOrder.Albums)
    val artistOrder = rememberOrdering("artists", ListOrder.Artists)
    val folders by rememberDerived(playlistOrder) {
        // Made or saved, then changed: the listener's own by when they made and last changed them, the
        // catalogue's by when they came into the library.
        val own = playlists.value.map { p ->
            Shelved(
                FolderPreview("folder:local:${p.id}", p.title, songCount(p.count), p.preview.firstOrNull()?.artwork ?: Artwork.None, p.preview.map { FolderFile(it.title, it.artwork) }),
                Route.LocalPlaylist(p.id),
                added = p.createdAt,
                modified = p.updatedAt,
            )
        }
        // The catalogue's playlists in the Library: saved ones, and ones songs were kept from.
        val held = snapshots.value
        val catalogue = (saved.value + held.values.filter { it.keptFrom }.map { it.playlist }).distinctBy { it.id }.map { p ->
            val at = savedTimes.value[p.id.value] ?: held[p.id]?.keptAt ?: 0L
            val songs = held[p.id]?.songs.orEmpty()
            // With no connection, a folder says how much of it is here.
            val here = if (online.value) 0 else songs.count { kept.value[it]?.status == Downloads.Status.Kept }
            val away = !online.value && here == 0
            val detail = if (online.value) p.author else if (away) "Needs a connection" else "$here of ${songs.size} kept"
            Shelved(FolderPreview("folder:${p.id}", p.title, detail, p.artwork, emptyList()), Route.Playlist(p.id), added = at, modified = at, away = away)
        }
        val first = liked.value
        val likes = Shelved(
            FolderPreview(LikedFolderKey, "Liked songs", songCount(first.size), first.firstOrNull()?.artwork ?: Artwork.None, first.take(3).map { FolderFile(it.title, it.artwork) }),
            Route.Liked,
        )
        listOf(likes) + (own + catalogue).distinctBy { it.folder.key }.inOrder(playlistOrder.order, OrderBy(name = { it.folder.title }, added = { it.added }, modified = { it.modified }))
    }
    val likedShown by rememberDerived(likedOrder) { liked.value.inOrder(likedOrder.order, OrderBy.Songs) }
    val keptShown by rememberDerived(keptOrder) { kept.value.values.filter { it.status == Downloads.Status.Kept }.map { it.track }.inOrder(keptOrder.order, OrderBy.Songs) }
    val noneKept by rememberDerived { kept.value.isEmpty() }
    val coming by rememberDerived { kept.value.values.any { it.comingDown } }
    val albumsShown by rememberDerived(albumOrder) { albums.value.inOrder(albumOrder.order, OrderBy(name = { it.title }, artist = { a -> a.artists.joinToString { it.name } })) }
    val artistsShown by rememberDerived(artistOrder) { artists.value.inOrder(artistOrder.order, OrderBy(name = { it.name })) }
    val playLiked: (Int) -> Unit = { i -> actions.play(likedShown, i) }
    val playKept: (Int) -> Unit = { i -> actions.play(keptShown, i) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
            item {
                // The settings key floats in the shell's top corner, over the frost. Over the room's
                // name, the keeper's crossed keys.
                Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().padding(top = 60.dp, start = Space.edge, end = Space.edge).height(48.dp), contentAlignment = Alignment.Center) {
                        Image(painterResource(R.drawable.emblem_keys), contentDescription = null, modifier = Modifier.height(40.dp))
                    }
                    Txt("Library", Type.Monument)
                    Spacer(Modifier.height(16.dp))
                    GlassSegments(Shelf.entries.map { it.label }, shelf.ordinal, { shelf = Shelf.entries[it] }, Modifier.padding(horizontal = Space.edge))
                    Spacer(Modifier.height(Space.l))
                }
            }
            when (shelf) {
                Shelf.Playlists -> {
                    item(key = "order:playlists") {
                        val progress = when (val transfer = container.transfer.state.collectAsStateWithLifecycle().value) {
                            is app.aether.transfer.Transfer.State.Reading -> "Reading"
                            is app.aether.transfer.Transfer.State.Finding ->
                                if (transfer.total > 0) "${transfer.done * 100 / transfer.total}%" else "Finding"
                            is app.aether.transfer.Transfer.State.Done -> "Done"
                            else -> null
                        }
                        Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(bottom = 6.dp)) {
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OrderKey(playlistOrder, Modifier.width(IntrinsicSize.Max))
                                GlassPill("Import", small = true, onClick = { importing = true })
                                GlassPill("New", icon = Glyph.Plus, small = true, onClick = { naming = true })
                            }
                            if (progress != null) {
                                Strapline(progress, Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
                            }
                        }
                    }
                    val shelved = folders
                    items((shelved.size + 1) / 2, key = { shelved[it * 2].folder.key }, contentType = { "folders" }) { row ->
                        FolderPair(shelved[row * 2], shelved.getOrNull(row * 2 + 1))
                    }
                    val songs = liked.value
                    if (songs.isNotEmpty()) item(key = "recently-added") {
                        SectionHeading("Recently added", Modifier.padding(top = ShelfSpace.Above, bottom = ShelfSpace.Heading), strapline = "Liked songs")
                        TrackList(remember(songs) { songs.take(3) }, playContext = songs)
                    }
                }
                Shelf.Songs -> {
                    val songs = likedShown
                    if (songs.isEmpty()) item { Notice("No liked songs yet", "Tap the heart on Now Playing to keep a song here.") }
                    else {
                        item(key = "play:liked") { PlayRow(songs, Modifier.padding(bottom = UnderKeys)) }
                        item(key = "order:liked") { OrderKey(likedOrder, Modifier.padding(bottom = UnderKeys)) }
                        sleeveTracks(songs, keyPrefix = "liked", onPlay = playLiked)
                    }
                }
                Shelf.Kept -> {
                    val ready = keptShown
                    if (noneKept) item { Notice("Nothing kept yet", "Hold a song and choose Keep on this phone, or keep a whole playlist from its page. Kept songs play without a connection.") }
                    else {
                        if (coming) item(key = "coming") {
                            Box(Modifier.fillMaxWidth().padding(bottom = UnderKeys), contentAlignment = Alignment.Center) {
                                val under = kept.value.values.filter { it.comingDown }
                                if (under.isNotEmpty()) Strapline("Keeping ${under.size}  ·  ${(under.sumOf { it.progress.toDouble() } / under.size * 100).toInt()}%")
                            }
                        }
                        if (ready.isNotEmpty()) {
                            item(key = "play:kept") { PlayRow(ready, Modifier.padding(bottom = UnderKeys)) }
                            item(key = "order:kept") { OrderKey(keptOrder, Modifier.padding(bottom = UnderKeys)) }
                            sleeveTracks(ready, keyPrefix = "kept", onPlay = playKept)
                        }
                    }
                }
                Shelf.Phone -> if (music != null) phoneShelf(music, phoneOrder, actions::play)
                Shelf.Albums -> {
                    val shown = albumsShown
                    if (shown.isEmpty()) item { Notice("No albums yet", "Save an album with the heart on its page.") }
                    else {
                        item(key = "order:albums") { OrderKey(albumOrder, Modifier.padding(bottom = UnderKeys)) }
                        items(shown.chunked(2), key = { "album:${it.first().id}" }, contentType = { "albums" }) { pair ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(bottom = ShelfSpace.Between), horizontalArrangement = Arrangement.spacedBy(ShelfSpace.Between)) {
                                pair.forEach { AlbumCard(it, onClick = { actions.open(it) }, width = halfPage()) }
                            }
                        }
                    }
                }
                Shelf.Artists -> {
                    val shown = artistsShown
                    if (shown.isEmpty()) item { Notice("No artists yet", "Follow an artist from their page.") }
                    else {
                        item(key = "order:artists") { OrderKey(artistOrder, Modifier.padding(bottom = UnderKeys)) }
                        items(shown.chunked(2), key = { "artist:${it.first().id}" }, contentType = { "artists" }) { pair ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(bottom = ShelfSpace.Between), horizontalArrangement = Arrangement.spacedBy(ShelfSpace.Between)) {
                                pair.forEach { ArtistCard(it, onClick = { actions.open(it) }, width = halfPage()) }
                            }
                        }
                    }
                }
                Shelf.History -> historyRows(days?.value)
            }
            if (shelf != Shelf.History || days?.value != null) item(key = "colophon") { Colophon() }
        }
        if (naming) NameDialog("New playlist", "", hint = "Its name", onDone = { name -> naming = false; scope.launch { container.library.createPlaylist(name) } }, onDismiss = { naming = false })
        if (importing) ImportPane(onClose = { importing = false })
    }
}

/** A playlist on the Library's shelf, with what it's ordered by. [away]: none of it is on the phone, and there's no connection to fetch it. */
@Immutable
private data class Shelved(val folder: FolderPreview, val route: Route, val added: Long = 0, val modified: Long = 0, val away: Boolean = false)

/** Two folders to a row, in the middle of it. */
@Composable
private fun FolderPair(one: Shelved, two: Shelved?) {
    // On the page's lines, as every pair on every page is.
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(ShelfSpace.Between)) {
        ShelvedFolder(one)
        if (two != null) ShelvedFolder(two)
    }
}

@Composable
private fun ShelvedFolder(shelved: Shelved) = key(shelved.folder.key) {
    val half = halfPage()
    if (!shelved.away) FolderLink(shelved.folder, shelved.route, width = half)
    else {
        // Grey, and closed.
        val keep = LocalActions.current.keep
        Box {
            FolderLink(shelved.folder, shelved.route, Modifier.graphicsLayer { alpha = 0.32f }, width = half)
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { keep.note("None of its songs are on this phone") } })
        }
    }
}

private val Downloads.Entry.comingDown get() = status == Downloads.Status.Keeping || status == Downloads.Status.Queued

private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMMM"))
    }
}

/** The keys over songs that are already on the phone: shuffle, play, add to the queue, set as on every page that has songs. */
@Composable
internal fun PlayRow(tracks: List<Track>, modifier: Modifier = Modifier, last: (@Composable () -> Unit)? = null) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { SleeveActions(tracks, saved = null, onSave = null, keepKey = false, last = last) }
}

/** The Liked songs folder's name among the folders, so its page knows the folder that was touched. */
internal const val LikedFolderKey = "folder:liked"

/**
 * Liked songs, as every playlist is: a sleeve, its folder open at the head (the one touched flies up
 * to it), its keys under it, and the songs in sides, made a row a frame while the page comes in.
 */
@Composable
fun LikedScreen() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    // Null until the library has answered, so "no liked songs" never shows for a moment while it loads.
    val loaded by container.library.liked.collectAsStateWithLifecycle(container.library.likedNow())
    val liked = loaded.orEmpty()
    // Shared with the Library's Songs: one list, one order.
    val ordering = rememberOrdering("liked", ListOrder.Songs)
    val shown = remember(liked, ordering.order) { liked.inOrder(ordering.order, OrderBy.Songs) }
    val play: (Int) -> Unit = { i -> actions.play(shown, i) }
    val preview = folderPreview(LikedFolderKey)
    val staged = rememberStagedRows(loaded != null)
    // Opened, synced: brought up to date with the account.
    LaunchedEffect(Unit) { container.playlistSync.refresh(app.aether.PlaylistSync.LIKED) }
    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        item { BackLine() }
        item(key = "head") {
            // As it was when touched: the folder never reloads into something else on its page.
            val files = preview?.files ?: remember(liked) { liked.take(3).map { FolderFile(it.title, it.artwork) } }
            SleeveHead("Liked songs", songCount(liked.size), preview?.artwork ?: liked.firstOrNull()?.artwork ?: Artwork.None, files) {
                if (liked.isNotEmpty()) PlayRow(shown) { SyncKey(app.aether.PlaylistSync.LIKED) }
                else SyncKey(app.aether.PlaylistSync.LIKED)
            }
        }
        val n = staged.value
        if (n <= 0 || loaded == null) return@LazyColumn
        if (liked.isEmpty()) item { Notice("No liked songs yet", "Tap the heart on Now Playing to keep a song here.") }
        else {
            if (liked.size > 1) item(key = "order") { OrderKey(ordering, Modifier.padding(bottom = UnderKeys)) }
            sleeveTracks(shown, keyPrefix = "l", count = n, onPlay = play)
        }
        if (n == Int.MAX_VALUE) item(key = "colophon") { Colophon() }
    }
}

@Composable
fun HistoryScreen() {
    val days by rememberDays()
    val staged = rememberStagedRows(days != null)
    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState()) {
        item { BackLine() }
        item { Txt("History", Type.Monument, Modifier.fillMaxWidth(), align = androidx.compose.ui.text.style.TextAlign.Center) }
        val n = staged.value
        historyRows(days, count = n)
        if (days != null && n == Int.MAX_VALUE) item { Colophon() }
    }
}

/** What was listened to on one day, the last first. [play] plays the day from one of its songs. */
private class Day(val date: LocalDate, val tracks: List<Track>, val play: (Int) -> Unit)

/** The last songs listened to, by the day; null until they've been read. */
@Composable
private fun rememberDays(): State<List<Day>?> {
    val library = LocalContainer.current.library
    val actions = LocalActions.current
    return remember(library, actions) {
        library.history(200).map { plays ->
            val zone = ZoneId.systemDefault()
            plays.groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }.map { (date, of) ->
                val tracks = of.map { it.track }
                Day(date, tracks) { i -> actions.play(tracks, i) }
            }
        }.flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(null)
}

/** [count] is how many songs may be made so far, for a page that's still arriving. */
private fun LazyListScope.historyRows(days: List<Day>?, count: Int = Int.MAX_VALUE) {
    days ?: return
    if (days.isEmpty()) item { Notice("Nothing played yet", "Songs you listen to past their first half-minute appear here.") }
    var left = count
    val lengths = days.any { day -> day.tracks.any { it.durationMs != null } }
    days.forEach { day ->
        if (left <= 0) return
        item(key = "d:${day.date}") { Strapline(dayLabel(day.date), Modifier.padding(start = Space.edge, top = 28.dp, bottom = 10.dp)) }
        // The day is the list's name: the columns say what they are by themselves.
        sleeveTracks(day.tracks, keyPrefix = "p:${day.date}", count = left, head = false, lengths = lengths, onPlay = day.play)
        left -= day.tracks.size
    }
}

/** A playlist's song and its place, while its songs are put in order. */
private class EntryPlace(val entry: PlaylistEntry, override val index: Int) : Carried {
    override val key = "e:${entry.entryId}"
}

/**
 * A playlist the listener made, as a record's sleeve: the folder open at its head, the tracklist in
 * sides, the label at its foot. Edit turns the list into one you can reorder and take songs out of;
 * rename it, or let it go.
 */
@Composable
fun LocalPlaylistScreen(id: Long) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    // Made once for the page (made again on every recomposition, they read the database again), and
    // starting from what the library last read, so the page has its songs and its keys on its first frame.
    val playlist by remember(id) { container.library.playlist(id) }.collectAsStateWithLifecycle(container.library.playlistNow(id))
    val entries by remember(id) { container.library.entries(id) }.collectAsStateWithLifecycle(container.library.entriesNow(id).orEmpty())
    val haptics = LocalHaptics.current
    var renaming by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val p = playlist
    val ordering = rememberOrdering("local:$id", ListOrder.OwnPlaylist, ListOrder.Own)
    val order = ordering.order
    val own = remember(entries) { entries.map { it.track } }
    // As the listener chose them to stand; Date added is when each came (its entry's number), newest first.
    val tracks = remember(entries, order) { entries.inOrder(order, OrderBy.songs({ it.track }, added = { it.entryId })).map { it.track } }
    // What the search finds: every word typed, somewhere in a song's name, its artists or its album.
    val found = remember(tracks, query) {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) tracks
        else tracks.filter { t -> val hay = "${t.title} ${t.artistLine} ${t.album?.title.orEmpty()}".lowercase(); words.all { it in hay } }
    }
    val play: (Int) -> Unit = { i -> actions.play(found, i) }
    // The folder that was touched stands open at once; the list is made a row a frame on the way, and
    // shows once the page has landed.
    val preview = folderPreview("folder:local:$id")
    val staged = rememberStagedRows(p != null)
    // Opened, synced: brought up to date with the account.
    LaunchedEffect(id) { container.playlistSync.refresh(app.aether.PlaylistSync.playlist(id)) }
    Box(Modifier.fillMaxSize()) {
        // Searching, the page rises so the field stands near the top and what it finds has the room below,
        // with a screen's room at the foot to rise into however little is found.
        val list = rememberPageListState()
        val rise = with(LocalDensity.current) { 330.dp.toPx() }
        // While its songs are put in order the list is the page's own: it follows the finger at once.
        var working by remember(entries) { mutableStateOf(entries) }
        val places = remember(working, editing) { if (editing) working.mapIndexed { i, e -> EntryPlace(e, i) } else emptyList() }
        val status = with(LocalDensity.current) { WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp() }
        val carry = rememberReorder(list, places, clear = PaddingValues(top = status + 64.dp, bottom = 168.dp)) { from, to ->
            haptics.tick()
            working = working.toMutableList().apply { add(to, removeAt(from)) }
        }
        // Back ends the arranging before it leaves the page.
        BackHandler(enabled = editing) { editing = false }
        // And comes back down as the search closes, the page as it was.
        var risen by remember { mutableStateOf(false) }
        LaunchedEffect(searching) {
            val spring = app.aether.core.designsystem.theme.Motion.fluid(0.5f, 1f, 0.5f)
            if (searching) {
                risen = true
                list.animateScrollBy(rise, spring)
            } else if (risen) {
                risen = false
                list.animateScrollBy(-(list.firstVisibleItemIndex * 2000f + list.firstVisibleItemScrollOffset), spring)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = if (searching) 900.dp else 0.dp)) {
            item { BackLine() }
            if (p == null) {
                if (preview != null) item(key = "head") { SleeveHead(preview.title, preview.detail, preview.artwork, preview.files) {} }
                else item { Notice("This playlist is gone", "It may have been deleted.") }
                return@LazyColumn
            }
            item(key = "head") {
                // As it was when touched: the folder never reloads into something else on its page.
                val files = preview?.files ?: remember(tracks) { tracks.take(3).map { FolderFile(it.title, it.artwork) } }
                SleeveHead(p.title, songCount(entries.size), preview?.artwork ?: tracks.firstOrNull()?.artwork ?: Artwork.None, files) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (tracks.isNotEmpty()) {
                            // The search key opens into a field across the row; the keys come back when it closes.
                            ExpandingSearch(
                                open = searching,
                                query = query,
                                onOpen = { searching = it; if (!it) query = "" },
                                onQuery = { query = it },
                                hint = "Search this playlist",
                                modifier = Modifier.padding(horizontal = Space.edge),
                            ) {
                                SleeveActions(
                                    tracks, saved = null, onSave = null, keepKey = false,
                                    third = { GlassCircle(Glyph.Search, "Search this playlist", { searching = true }, size = HeadKey) },
                                    last = { SyncKey(app.aether.PlaylistSync.playlist(id)) },
                                )
                            }
                        }
                        if (editing) {
                            Spacer(Modifier.height(16.dp))
                            GlassPill("Done", icon = Glyph.Check, onClick = { editing = false }, lit = true, small = true)
                        }
                        p.description?.let {
                            Spacer(Modifier.height(16.dp))
                            Txt(it, Type.Aside, color = Ink.Grey, align = TextAlign.Center, modifier = Modifier.padding(horizontal = 28.dp))
                        }
                    }
                }
            }
            val n = staged.value
            if (n <= 0) return@LazyColumn
            if (entries.size > 1 && !editing && !searching) item(key = "order") { OrderKey(ordering, Modifier.padding(bottom = UnderKeys)) }
            if (entries.isEmpty()) item { Notice("No songs yet", "Hold a song anywhere and choose Add to playlist.") }
            if (searching && query.isNotBlank() && found.isEmpty()) item { Notice("Unavailable", "No song in this playlist matches \u201c${query.trim()}\u201d.") }
            if (!editing) {
                sleeveTracks(found, keyPrefix = "t", count = n, onPlay = play)
            } else items(places, key = { it.key }) { place ->
                val held = carry.held?.key == place.key
                // Scrolled far enough to be let go of, the row takes its gesture with it: the move ends here.
                if (held) DisposableEffect(Unit) { onDispose { carry.end(place.key, settle = false) } }
                CarriedSong(
                    place.entry.track,
                    onPlay = { actions.play(working.map { it.track }, place.index) },
                    editing = true,
                    onRemove = { scope.launch { container.library.remove(id, place.entry.entryId) } },
                    onStart = { if (carry.start(place.key)) haptics.strong() },
                    onMove = carry::drag,
                    onEnd = {
                        carry.end(place.key)
                        // The playlist hears of the move once, when the song is let go.
                        val to = working.indexOfFirst { it.entryId == place.entry.entryId }
                        if (to >= 0 && entries.getOrNull(to)?.entryId != place.entry.entryId) scope.launch { container.library.move(id, place.entry.entryId, to) }
                    },
                    modifier = Modifier.padding(horizontal = Space.edge)
                        .then(if (held) Modifier.alpha(0f) else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = Motion.fluid(0.35f, 0.9f, IntOffset.VisibilityThreshold))),
                )
            }
            // The foot, once every row may be made.
            if (n != Int.MAX_VALUE) return@LazyColumn
            if (tracks.isNotEmpty()) item(key = "label") { SleeveLabel(tracks.first().artwork, p.title, "Kept by you", tracks) }
            item(key = "colophon") { Colophon() }
        }
        // The song in hand, over the list where the finger holds it.
        carry.held?.let { place ->
            CarriedSong(
                place.entry.track,
                onPlay = {},
                editing = true,
                lifted = { carry.lift.value },
                modifier = Modifier.padding(horizontal = Space.edge).offset { IntOffset(0, carry.heldTop.roundToInt()) }.clearAndSetSemantics { },
            )
        }
        if (p != null) PageMenu(
            entries = listOfNotNull(
                PageAction(Glyph.Edit, "Rename") { renaming = true },
                if (tracks.isNotEmpty()) PageAction(if (editing) Glyph.Check else Glyph.Queue, if (editing) "Done editing" else "Edit songs") { editing = !editing; searching = false; query = "" } else null,
                PageAction(Glyph.Share, "Export") { exporting = true },
                PageAction(Glyph.Trash, "Delete") { deleting = true },
            ),
        )
        if (exporting && p != null) ExportPane(id, p.title, onClose = { exporting = false })
        if (renaming && p != null) NameDialog("Rename", p.title, hint = p.title, onDone = { name -> renaming = false; scope.launch { container.library.editPlaylist(id, name, p.description) } }, onDismiss = { renaming = false })
        if (deleting && p != null) ConfirmDialog(
            title = "Delete \u201c${p.title}\u201d?",
            body = "The playlist goes for good. Its songs stay wherever else they are, and songs kept on this phone stay kept.",
            confirm = "Delete",
            onConfirm = {
                deleting = false
                container.keepSync.stop(app.aether.KeepSync.local(id))
                scope.launch { container.library.deletePlaylist(id) }
                actions.nav.back()
            },
            onDismiss = { deleting = false },
        )
    }
}
