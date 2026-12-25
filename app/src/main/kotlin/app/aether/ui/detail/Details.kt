@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.aether.ui.detail

import app.aether.ui.folderPreview
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import app.aether.ui.common.rememberPageListState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.designsystem.component.DragSheet
import app.aether.core.designsystem.component.GlassButton
import app.aether.core.designsystem.component.GlassCircle
import app.aether.core.designsystem.component.GlassPanel
import app.aether.core.designsystem.component.GlassPill
import app.aether.core.designsystem.component.Strapline
import app.aether.core.designsystem.component.rememberDragState
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.Loading
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.component.quietClick
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.songCount
import app.aether.core.model.AlbumPage
import app.aether.core.model.Charts
import app.aether.core.model.Destination
import app.aether.core.model.Feed
import app.aether.core.model.FeedSection
import app.aether.core.model.MediaId
import app.aether.core.model.Outcome
import app.aether.core.model.PageToken
import app.aether.core.model.PlaylistPage
import app.aether.core.model.SectionStyle
import app.aether.core.model.Track
import app.aether.ui.LocalActions
import app.aether.ui.Route
import app.aether.ui.common.Load
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.SectionBlock
import app.aether.ui.common.TrackList
import app.aether.ui.common.rememberLoad
import kotlinx.coroutines.launch
import app.aether.ui.common.Colophon
import app.aether.ui.common.pageLoading
import app.aether.core.designsystem.component.FolderFile
import app.aether.core.designsystem.theme.separate
import app.aether.ui.common.sections
import app.aether.ui.pageLanded
import app.aether.ui.rememberStagedRows
import app.aether.ui.shelvesOf
import app.aether.ui.common.ListOrder
import app.aether.ui.common.OrderBy
import app.aether.ui.common.OrderKey
import app.aether.ui.common.inOrder
import app.aether.ui.common.rememberDerived
import app.aether.ui.common.rememberOrdering
import kotlinx.coroutines.flow.first
import app.aether.ui.common.OverPage
import androidx.compose.foundation.layout.heightIn
import app.aether.core.designsystem.component.Icon
import app.aether.ui.common.SheetHead
import kotlinx.coroutines.delay

/** The space a page leaves at its top for the shell's floating back key and the blurred status bar. */
@Composable
fun BackLine() {
    Spacer(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).height(64.dp))
}

@Composable
fun AlbumScreen(id: MediaId) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val source = container.sources.of(id) ?: return
    // An album filed by its music videos can be read before it can be played: which song each of them is
    // takes a little more asking. The page is up meanwhile, and what's asked of its songs is done once
    // they're known.
    var early by remember(id) { mutableStateOf<AlbumPage?>(null) }
    val (load, retry) = rememberLoad("album:$id") { source.album(id) { early = it } }
    val known = load is Load.Ready
    val page = (load as? Load.Ready<AlbumPage>)?.value ?: early
    val songs = page?.tracks.orEmpty()
    var wish by remember(id) { mutableStateOf<((List<Track>) -> Unit)?>(null) }
    val ask: ((List<Track>) -> Unit) -> Unit = { act -> if (known) act(songs) else wish = act }
    LaunchedEffect(known, wish) {
        val act = wish ?: return@LaunchedEffect
        if (known) {
            wish = null
            act(songs)
        } else {
            delay(WishToldMs)
            actions.keep.note("Finding the album's own songs")
        }
    }
    val saved by remember(id) { container.library.isSaved(id) }.collectAsStateWithLifecycle(false)
    val play: (Int) -> Unit = { i -> ask { all -> actions.touch(all[i]) { actions.play(all, i) } } }
    val openMenu: (Int) -> Unit = { i -> ask { all -> actions.openMenu(all[i]) } }
    val staged = rememberStagedRows(page != null)
    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        when {
            page == null && load is Load.Failed -> { item { BackLine() }; item { Notice(load.title, load.body, action = "Try again", onAction = retry) } }
            page == null -> { item { BackLine() }; pageLoading() }
            else -> {
                item(key = "hero") {
                    AlbumHero(page, onArtist = page.album.artists.firstOrNull()?.id?.let { a -> { actions.nav.open(Route.Artist(a)) } })
                }
                item(key = "actions") {
                    Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = UnderKeys), horizontalAlignment = Alignment.CenterHorizontally) {
                        SleeveActions(page.tracks, saved = saved, onSave = { scope.launch { container.library.save(page.album, !saved) } }, follows = app.aether.KeepSync.album(id), ask = ask)
                    }
                }
                val n = staged.value
                if (n > 0) sleeveTracks(page.tracks, keyPrefix = "t", count = n, artists = false, fixed = true, onMenu = openMenu, onPlay = play)
                if (n != Int.MAX_VALUE) return@LazyColumn
                page.description?.let { d -> item { Description(d) } }
                item(key = "colophon") { Colophon() }
            }
        }
    }
}

/** How long a touch waits for an album's songs before it's said what it's waiting for. */
private const val WishToldMs = 450L

/**
 * A playlist, as a record's sleeve: the folder that was touched flies up and stays open at the head;
 * the tracklist under it; the label's credit at the foot. Long playlists keep loading as the list
 * nears its end.
 */
@Composable
fun PlaylistScreen(id: MediaId) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val source = container.sources.of(id) ?: return
    val (load, retry) = rememberLoad("playlist:$id") { source.playlist(id) }
    val saved by remember(id) { container.library.isSaved(id) }.collectAsStateWithLifecycle(false)
    val more = remember(id) { mutableStateListOf<Track>() }
    var next by remember(id) { mutableStateOf<PageToken?>(null) }
    var started by remember(id) { mutableStateOf(false) }
    val page = (load as? Load.Ready<PlaylistPage>)?.value
    LaunchedEffect(page) { if (page != null && !started) { started = true; next = page.next } }
    // The service doesn't say when a song came to its playlist: no Date added here.
    val ordering = rememberOrdering("yt:${id.value}", ListOrder.CataloguePlaylist, ListOrder.Own)
    val order = ordering.order
    // Sorted, the whole playlist is fetched first, so songs never jump about as pages arrive.
    LaunchedEffect(order, next) {
        val token = next ?: return@LaunchedEffect
        if (order == ListOrder.Own || more.size > 5_000) return@LaunchedEffect
        val r = source.tracksMore(token)
        if (r is Outcome.Ok) { more += r.value.items; next = r.value.next } else next = null
    }
    // What it holds, remembered on the phone as it loads, so its kept songs can be found offline.
    LaunchedEffect(page, more.size) { page?.let { container.snapshots.seen(it.playlist, (it.tracks + more).map { t -> t.id }) } }
    // Songs kept from this page put it in the Library: the ones newly kept while it's open, not ones
    // kept long ago from somewhere else.
    val keptBefore = remember(id) { arrayOfNulls<Set<MediaId>>(1) }
    LaunchedEffect(id, page, more.size) {
        val before = keptBefore[0] ?: container.downloads.kept().keys.toSet().also { keptBefore[0] = it }
        val ids = page?.let { (it.tracks + more).mapTo(HashSet()) { t -> t.id } } ?: return@LaunchedEffect
        container.downloads.entries.first { all -> all.keys.any { it in ids && it !in before } }
        container.snapshots.keptFrom(id)
    }
    // The whole of it so far, in its order: worked out when it changes, not at every step of the list's making.
    val all by rememberDerived(page, order) { page?.let { (it.tracks + more).inOrder(order, OrderBy.Songs) }.orEmpty() }
    val play: (Int) -> Unit = { i -> actions.play(all, i) }
    // Offline, what's on the phone of it. Read only when the page couldn't be had.
    val snapshots = container.snapshots.all.collectAsStateWithLifecycle()
    val entries = container.downloads.entries.collectAsStateWithLifecycle()
    val keptHere by rememberDerived(id) {
        snapshots.value[id]?.songs?.mapNotNull { s -> entries.value[s]?.takeIf { it.status == app.aether.player.Downloads.Status.Kept }?.track }.orEmpty()
    }
    val playKept: (Int) -> Unit = { i -> actions.play(keptHere, i) }
    // The folder that was touched stands open at once; the list is made a row a frame on the way, and
    // shows once the page has landed.
    val preview = folderPreview("folder:$id")
    val landed = pageLanded()
    val staged = rememberStagedRows(load !is Load.Loading)
    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        item { BackLine() }
        when (load) {
            Load.Loading -> {
                if (preview != null) item(key = "head") {
                    SleeveHead(preview.title, preview.detail, preview.artwork, preview.files) { SleeveActions(emptyList(), saved = null, onSave = null) }
                }
                if (landed) pageLoading()
            }
            is Load.Failed -> {
                // Offline, a playlist with songs kept from it opens on those songs.
                val snapshot = snapshots.value[id]
                val kept = keptHere
                if (snapshot == null || kept.isEmpty()) {
                    item { Notice(load.title, load.body, action = "Try again", onAction = retry) }
                } else {
                    item(key = "head") {
                        SleeveHead(snapshot.playlist.title, "${kept.size} of ${snapshot.songs.size} kept on this phone", snapshot.playlist.artwork, kept.take(3).map { FolderFile(it.title, it.artwork) }) {
                            SleeveActions(kept, saved = null, onSave = null)
                        }
                    }
                    val n = staged.value
                    if (n > 0) sleeveTracks(kept, keyPrefix = "t", count = n, onPlay = playKept)
                    if (n == Int.MAX_VALUE) item(key = "colophon") { Colophon() }
                }
            }
            is Load.Ready -> {
                val p = load.value
                val songs = all
                val whole = order == ListOrder.Own || next == null
                item(key = "head") {
                    // The folder stays as it was when touched, its pictures already in memory: it never
                    // reloads into something else once its list arrives.
                    val files = preview?.files ?: remember(p.tracks.firstOrNull()?.id) { songs.take(3).map { FolderFile(it.title, it.artwork) } }
                    SleeveHead(preview?.title ?: p.playlist.title, preview?.detail ?: p.playlist.author ?: songCount(songs.size), preview?.artwork ?: p.playlist.artwork, files) {
                        // The listener's own, in their account: it can be kept here, in step with it.
                        SleeveActions(songs, saved = saved, onSave = { scope.launch { container.library.save(p.playlist, !saved) } }, last = if (p.editable) ({ app.aether.ui.library.AdoptKey(p.playlist) }) else null)
                    }
                }
                val n = staged.value
                if (n <= 0) return@LazyColumn
                if (p.tracks.size > 1) item(key = "order") { OrderKey(ordering, Modifier.padding(bottom = UnderKeys)) }
                if (whole) sleeveTracks(songs, keyPrefix = "t", count = n, onPlay = play)
                // The foot, once every row may be made.
                if (n != Int.MAX_VALUE) return@LazyColumn
                if (!whole) item(key = "gathering") { Loading() }
                if (order == ListOrder.Own) next?.let { token ->
                    item(key = "more:${token.value.hashCode()}") {
                        LaunchedEffect(token) {
                            val r = source.tracksMore(token)
                            if (r is Outcome.Ok) { more += r.value.items; next = r.value.next } else next = null
                        }
                        Loading()
                    }
                }
                item(key = "label") { SleeveLabel(p.playlist.artwork, p.playlist.title, p.playlist.author, songs) }
                p.description?.let { d -> item { Description(d) } }
                item(key = "colophon") { Colophon() }
            }
        }
    }
}

@Composable
private fun Description(text: String) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Strapline("About")
        Spacer(Modifier.height(12.dp))
        GlassPanel(Modifier.quietClick { open = !open }) {
            Txt(text, Type.Aside, color = Ink.Grey, align = TextAlign.Center, maxLines = if (open) Int.MAX_VALUE else 5, modifier = Modifier.padding(vertical = 12.dp))
        }
    }
}

@Composable
fun ArtistScreen(id: MediaId) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val source = container.sources.of(id) ?: return
    val (load, retry) = rememberLoad("artist:$id") { source.artist(id) }
    val followed by remember(id) { container.library.isSaved(id) }.collectAsStateWithLifecycle(false)
    val staged = rememberStagedRows(load is Load.Ready)
    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        when (load) {
            Load.Loading -> { item { BackLine() }; pageLoading() }
            is Load.Failed -> { item { BackLine() }; item { Notice(load.title, load.body, action = "Try again", onAction = retry) } }
            is Load.Ready -> {
                val a = load.value
                item(key = "hero") { ArtistHero(a) }
                item {
                    // The same keys, as large and as far apart, as at the head of a record.
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(HeadKeysApart, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                        GlassCircle(Glyph.Shuffle, "Shuffle", { actions.shuffle(a.topTracks) }, size = HeadKey)
                        GlassButton("Play", onClick = {
                            val first = a.topTracks.firstOrNull() ?: return@GlassButton
                            actions.play(listOf(first))
                        })
                        GlassPill(if (followed) "Following" else "Follow", Modifier.height(HeadKey), icon = if (followed) Glyph.Check else Glyph.Plus, lit = followed,
                            onClick = { scope.launch { container.library.follow(a.artist, !followed) } })
                    }
                }
                val n = staged.value
                // Two shelves can share a name ("Singles"): the place keeps the key unique.
                itemsIndexed(a.sections.take(shelvesOf(n)), key = { i, s -> "s:$i:${s.title}" }) { _, section ->
                    if (section.style == SectionStyle.LIST) {
                        Column(Modifier.separate().padding(top = 48.dp)) {
                            app.aether.core.designsystem.component.SectionHeading(section.title)
                            Spacer(Modifier.height(16.dp))
                            TrackList(section.items.filterIsInstance<Track>(), playContext = a.topTracks, artists = false)
                        }
                    } else {
                        // A page's rows are lists: a music video tapped there plays with the rest after it.
                        SectionBlock(section, playAsList = true)
                    }
                }
                if (n != Int.MAX_VALUE) return@LazyColumn
                a.description?.let { d -> item { Description(d) } }
                item(key = "colophon") { Colophon() }
            }
        }
    }
}

/** Any other page of sections: a mood, new releases, a shelf's "See all", a podcast. */
@Composable
fun BrowseScreen(destination: Destination, title: String?) {
    val container = LocalContainer.current
    val source = container.sources.of(destination.source) ?: return
    val (load, retry) = rememberLoad("browse:${destination.key}:${destination.params}") { source.browse(destination) }
    FeedPage(title, load, retry, whole = true)
}

@Composable
private fun FeedPage(title: String?, load: Load<Feed>, retry: () -> Unit, whole: Boolean = false, extra: (@Composable () -> Unit)? = null) {
    val staged = rememberStagedRows(load is Load.Ready)
    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        item { BackLine() }
        item {
            // The shelf that was opened names the page ("Singles & EPs"); the service's own title for
            // it, when it says something else (the artist's name), stands small above it.
            val own = (load as? Load.Ready)?.value?.title?.takeIf { it.isNotBlank() }
            val name = title?.takeIf { it.isNotBlank() } ?: own ?: ""
            val over = own?.takeIf { title != null && !title.contains(it, ignoreCase = true) && !it.contains(title, ignoreCase = true) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (over != null) {
                    Strapline(over)
                    Spacer(Modifier.height(10.dp))
                }
                app.aether.core.designsystem.component.FittedName(name, Type.name(name), modifier = Modifier.fillMaxWidth())
            }
        }
        if (extra != null) item { extra() }
        when (load) {
            Load.Loading -> pageLoading()
            is Load.Failed -> item { Notice(load.title, load.body, action = "Try again", onAction = retry) }
            is Load.Ready -> {
                // A page the service sends with nothing on it says so, rather than standing blank.
                if (load.value.sections.all { it.items.isEmpty() }) item { Notice("Nothing here", "YouTube Music sent this page with nothing on it. Try again later.", action = "Try again", onAction = retry) }
                val n = staged.value
                sections(load.value.sections, topSpace = 48.dp, whole = whole, count = n)
                if (n == Int.MAX_VALUE) item(key = "colophon") { Colophon() }
            }
        }
    }
}

/** The charts, for any of the countries they're kept for. */
@Composable
fun ChartsScreen() {
    val container = LocalContainer.current
    val source = container.sources.primary
    val country by container.settings.chartsCountry.collectAsStateWithLifecycle()
    val picker = rememberDragState()
    val (load, retry) = rememberLoad("charts:${country ?: ""}") { source.charts(country) }
    val charts = (load as? Load.Ready<Charts>)?.value
    Box(Modifier.fillMaxSize()) {
        FeedPage(
            "Charts",
            when (load) {
                is Load.Ready -> Load.Ready(Feed(load.value.sections, title = "Charts"))
                is Load.Failed -> load
                Load.Loading -> Load.Loading
            },
            retry,
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Strapline("Weekly, daily and trending")
                Spacer(Modifier.height(14.dp))
                GlassPill(charts?.country?.name ?: "Where you are", trailingIcon = Glyph.Down, onClick = { if (charts != null) picker.show() })
            }
        }
        OverPage(up = { picker.visible }, dismiss = { picker.hide() }) {
            DragSheet(picker) {
                val chosen = charts?.country?.code
                SheetHead("Country")
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = Space.edge)) {
                    items(charts?.countries.orEmpty(), key = { it.code }) { c ->
                        Row(
                            Modifier.fillMaxWidth().quietClick { container.settings.setChartsCountry(c.code); picker.hide() }.heightIn(min = 52.dp).padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt(c.name, Type.TitleSmall, color = if (c.code == chosen) Ink.White else Ink.White.copy(alpha = 0.86f), maxLines = 1, modifier = Modifier.weight(1f))
                            if (c.code == chosen) Icon(Glyph.Check, size = 15.dp, color = Ink.White)
                        }
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Ink.Hairline))
                    }
                }
            }
        }
    }
}

@Composable
fun MoodsScreen() {
    val container = LocalContainer.current
    val (load, retry) = rememberLoad("moods") { container.sources.primary.moods() }
    val staged = rememberStagedRows(load is Load.Ready)
    LazyColumn(Modifier.fillMaxSize(), state = rememberPageListState(), contentPadding = PaddingValues(bottom = 0.dp)) {
        item { BackLine() }
        item { Txt("Moods & genres", Type.Monument, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) }
        when (load) {
            Load.Loading -> pageLoading()
            is Load.Failed -> item { Notice(load.title, load.body, action = "Try again", onAction = retry) }
            is Load.Ready -> {
                val n = staged.value
                sections(load.value.map { group -> FeedSection(group.title, group.moods, style = SectionStyle.GRID) }, topSpace = 48.dp, count = n)
                if (n == Int.MAX_VALUE) item(key = "colophon") { Colophon() }
            }
        }
    }
}
