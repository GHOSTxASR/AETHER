@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.aether.ui.home

import androidx.compose.runtime.key
import app.aether.ui.common.rememberPageListState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.designsystem.art.edgeRefraction
import app.aether.core.designsystem.component.FolderFile
import app.aether.core.designsystem.component.GlassPill
import app.aether.core.designsystem.component.Loading
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.songCount
import app.aether.core.model.Artwork
import app.aether.core.model.Feed
import app.aether.core.model.FeedFilter
import app.aether.core.model.FeedSection
import app.aether.core.model.PageToken
import app.aether.ui.LocalActions
import app.aether.ui.Route
import app.aether.ui.Tab
import app.aether.ui.common.Load
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.SectionBlock
import app.aether.ui.common.HomeKey
import app.aether.ui.common.rememberLoad
import app.aether.ui.common.askUntilAnswered
import app.aether.ui.common.rememberReady
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import app.aether.ui.LocalArrival
import app.aether.ui.LocalRoomsHidden
import app.aether.ui.LocalPageSettled
import app.aether.ui.common.Colophon
import app.aether.ui.common.DockClearance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import app.aether.core.designsystem.theme.Motion
import androidx.compose.ui.platform.LocalWindowInfo
import app.aether.ui.FolderLink
import app.aether.ui.FolderPreview
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.layout
import app.aether.core.designsystem.theme.retained
import app.aether.core.designsystem.theme.separate
import androidx.compose.runtime.DisposableEffect
import app.aether.ui.common.ShelfRow
import app.aether.ui.common.ShelfSpace
import app.aether.core.designsystem.component.DragSheet
import app.aether.core.designsystem.component.rememberDragState
import app.aether.ui.common.OverPage

/** How many of the songs last played Home knows. */
private const val LastPlayed = 16

/** What Home has loaded past its first page, and the first page it continues ([anchor], its first section's name). */
private class HomeMore(val anchor: String?, val sections: List<FeedSection>, val next: PageToken?)

/** Listen: the day's music, as an editorial front page. */
@Composable
fun HomeScreen() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val source = container.sources.primary
    var filterTitle by rememberSaveable { mutableStateOf<String?>(null) }
    var filters by remember { mutableStateOf(container.catalog.peek<List<FeedFilter>>("home:filters").orEmpty()) }
    val filter = filters.firstOrNull { it.title == filterTitle }
    val key = HomeKey + filterTitle.orEmpty()
    val (load, retry) = rememberLoad(key) { if (filter == null) source.home() else source.filter(filter) }
    // The rest of the page, loaded further down: its sections and where to continue, kept with the
    // catalogue as one thing, so coming back to Home finds the page as long as it was. (They were
    // kept as three separate entries; when the catalogue let one go and not the others, Home came
    // back with only its first few sections and never asked for the rest.)
    var more by remember(key) { mutableStateOf(container.catalog.peek<HomeMore>("$key:more")) }
    val connected = rememberReady()
    val recent by remember(container) { container.library.recent(LastPlayed) }.collectAsStateWithLifecycle(emptyList())
    val fromHistory by remember(container) { container.library.historyShelves(LastPlayed) }.collectAsStateWithLifecycle(emptyMap())
    val playlists by remember(container) { container.library.playlistsWithPreview() }.collectAsStateWithLifecycle(emptyList())

    val feed = (load as? Load.Ready<Feed>)?.value
    LaunchedEffect(feed) {
        if (feed == null) return@LaunchedEffect
        val anchor = feed.sections.firstOrNull()?.title
        // A fresh first page (or a different one) continues from its own token.
        if (more == null || more?.anchor != anchor) {
            more = HomeMore(anchor, emptyList(), feed.next).also { container.catalog.put("$key:more", it) }
        }
        if (feed.filters.isNotEmpty()) {
            filters = feed.filters
            container.catalog.put("home:filters", feed.filters)
        }
    }

    val unfiltered = filterTitle == null
    val context = LocalContext.current.applicationContext
    val arrangementSettings = remember(context) { HomeArrangementSettings(context) }
    var arrangement by remember(arrangementSettings) { mutableStateOf(arrangementSettings.read()) }
    val arranging = rememberDragState()
    val shelves = remember(feed, more, recent, unfiltered, arrangement.hidden) {
        homeShelves(feed?.sections.orEmpty() + more?.sections.orEmpty(), recent, unfiltered, arrangement.hidden)
    }

    val list = rememberPageListState()
    // The day's capsule rides with the masthead: Home tells it how far the masthead has scrolled up,
    // and that the masthead is gone once it isn't the first row.
    val arrival = LocalArrival.current
    DisposableEffect(list) {
        arrival.homeScroll = { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset else null }
        onDispose { arrival.homeScroll = null }
    }
    OverPage(up = { arranging.visible }, dismiss = { arranging.hide() }) {
        DragSheet(arranging, height = 700.dp) {
            ArrangeShelves(arrangement) {
                arrangementSettings.save(it)
                arrangement = it
            }
        }
    }
    // A finger anywhere on the page, watched without being taken: the figures wait while one is down.
    var touching by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    touching = event.changes.any { it.pressed }
                }
            }
        },
        state = list,
        contentPadding = PaddingValues(bottom = 0.dp),
    ) {
        // A photograph, not the service's abstract backdrop: the first cover on the page.
        item(key = "masthead") { Masthead(Modifier.separate(), onScreen = { list.firstVisibleItemIndex == 0 }, scrolling = { touching || list.isScrollInProgress }) }
        // Every row keeps its place in the list even while it's empty (the library's rows arrive a
        // frame after the page), so coming back restores the page exactly where it was left.
        item(key = "filters") {
            // Only the masthead can be above it: once it's scrolled off the top, it rests.
            if (filters.isNotEmpty()) Filters(filters, filterTitle, onScreen = { list.firstVisibleItemIndex <= 1 }) { t -> filterTitle = if (filterTitle == t) null else t }
        }
        val order = when {
            !unfiltered -> HomeShelf.entries
            load is Load.Failed -> listOf(HomeShelf.Phone) + (arrangement.order - HomeShelf.Phone)
            else -> arrangement.order
        }
        for (shelf in order) {
            if (unfiltered && shelf in arrangement.hidden) continue
            when (shelf) {
                HomeShelf.Picks -> item(key = shelf.id) {
                    shelves.picks?.let { TopPicks(it) }
                }
                HomeShelf.Again -> item(key = shelf.id) {
                    shelves.again?.let { ListenAgain(it) }
                }
                HomeShelf.Recent -> item(key = shelf.id) {
                    if (shelves.recent.isNotEmpty()) RecentPlays(shelves.recent)
                }
                HomeShelf.Phone -> item(key = shelf.id) {
                    if (unfiltered || load is Load.Failed) app.aether.ui.library.OfflineShelves()
                }
                HomeShelf.Yours -> item(key = shelf.id) {
                    if (filterTitle == null && playlists.isNotEmpty()) Column(Modifier.separate().fillMaxWidth().padding(top = ShelfSpace.Above)) {
                        SectionHeading("Your playlists", onMore = { actions.nav.select(Tab.Library) })
                        ShelfRow(folders = true) {
                            items(playlists, key = { it.id }) { p ->
                                FolderLink(
                                    FolderPreview("folder:local:${p.id}", p.title, songCount(p.count), p.preview.firstOrNull()?.artwork ?: Artwork.None, p.preview.map { FolderFile(it.title, it.artwork) }),
                                    Route.LocalPlaylist(p.id),
                                )
                            }
                        }
                    }
                }
                HomeShelf.Mixes -> if (unfiltered) item(key = shelf.id) { app.aether.ui.detail.MixesShelf(recent) }
                HomeShelf.Moods -> if (unfiltered) item(key = shelf.id) { app.aether.ui.detail.HomeMoods() }
                HomeShelf.Favourites, HomeShelf.Related -> if (unfiltered) item(key = shelf.id) {
                    fromHistory[shelf]?.let { SectionBlock(it) }
                }
            }
        }
        if (unfiltered) item(key = "arrange-shelves") {
            ArrangeKey { arranging.show() }
        }
        when (load) {
            Load.Loading -> item(key = "loading") { Loading(Modifier.padding(top = 40.dp, bottom = DockClearance)) }
            is Load.Failed -> item(key = "failed") {
                Notice(load.title, load.body, action = "Try again", onAction = retry)
            }
            is Load.Ready -> {
                items(shelves.feed, key = { it.key }) { SectionBlock(it.section) }
                item(key = "tail") {
                    val m = more
                    val token = m?.next
                    if (m == null || token != null) {
                        if (m != null && token != null) LaunchedEffect(token) {
                            // A filtered page continues the same way as Home itself. The connection dropping
                            // for a moment isn't the end of the page: it's asked for again when that's worth it.
                            var after = HomeMore(m.anchor, m.sections, null)
                            askUntilAnswered(connected, { source.homeMore(token) }) {
                                if (it is Load.Ready) after = HomeMore(m.anchor, m.sections + it.value.sections, it.value.next)
                            }
                            more = after
                            container.catalog.put("$key:more", after)
                        }
                        Loading(Modifier.padding(top = 48.dp, bottom = DockClearance))
                    } else {
                        Colophon()
                    }
                }
            }
        }
    }
}

/**
 * The front page's head: the cub ([Panther]) emerging slowly out of the dark, with "Listen", oversized, across its
 * reflection. Art first, as a jeweller's catalogue opens on a photograph rather than a list. It moves only while it
 * can be seen, and never starts to under a finger, a scroll or a room on the move.
 */
@Composable
private fun Masthead(modifier: Modifier = Modifier, onScreen: () -> Boolean, scrolling: () -> Boolean) {
    val reduce = LocalReduceMotion.current
    val roomsHidden = LocalRoomsHidden.current
    val settled = LocalPageSettled.current
    val arrival = LocalArrival.current
    // Seen: on show, with the opening film landed. Still: seen, and nothing on the screen moving.
    val seen = { onScreen() && !roomsHidden() && arrival.cornerAlpha >= 1f }
    val still = { seen() && settled() && !scrolling() }
    val emerge = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) { emerge.animateTo(1f, tween(if (reduce) 0 else 2400, easing = Motion.Editorial)) }

    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val height = (window * (438f / 911f)).coerceIn(300.dp, 500.dp)
    Box(modifier.fillMaxWidth().height(height)) {
        Box(Modifier.matchParentSize().padding(top = 36.dp), contentAlignment = Alignment.BottomCenter) {
            // Whole at any width: the film's own black runs out into the page's.
            Panther(
                seen,
                still,
                Modifier.aspectRatio(PantherAspect, matchHeightConstraintsFirst = true).graphicsLayer { alpha = emerge.value },
            )
            // The glass it lies on, falling away into the page, so the name stands clear of the paws.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.7f to Color.Transparent, 0.84f to Color.Black.copy(alpha = 0.42f), 1f to Color.Black)))
        }

        Txt(
            "Listen",
            Type.Monument.copy(fontSize = Type.Monument.fontSize * 1.12f, lineHeight = Type.Monument.lineHeight * 1.12f),
            align = TextAlign.Center,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        )
    }
}

/**
 * Moods and activities as glass capsules, the chosen one lit, on a ribbon that drifts by itself,
 * round and round (the list repeats), slowly enough to read as it passes. A touch stops it at once,
 * and it can be pushed by hand; a moment after you let go, and after any flick has run out, it eases
 * back into its drift, and keeps going for as long as you can see it. It holds still when reduced
 * motion is asked for; scrolled out of sight, under Now Playing or in another room, it asks for no
 * frames at all.
 */
@Composable
private fun Filters(filters: List<FeedFilter>, selected: String?, onScreen: () -> Boolean, onSelect: (String) -> Unit) {
    val count = filters.size
    val state = rememberLazyListState(initialFirstVisibleItemIndex = count * Laps / 2)
    val reduce = LocalReduceMotion.current
    val density = LocalDensity.current
    var touching by remember { mutableStateOf(false) }
    val roomsHidden = LocalRoomsHidden.current
    // Between the list's own steps the ribbon slides as one picture, by fractions of a pixel: the list
    // can only stand on whole pixels, which at this pace came unevenly and read as a stutter. The list
    // is laid out a little wider than the screen and moved only every so often, in step.
    val slide = remember { mutableFloatStateOf(0f) }
    val slack = with(density) { 56.dp.toPx() }
    if (!reduce && count > 1) LaunchedEffect(count) {
        val speed = with(density) { 18.dp.toPx() }
        while (true) {
            // Out of sight it isn't running: not a frame until it can be seen again.
            snapshotFlow { !roomsHidden() && onScreen() }.first { it }
            // Its pace follows a critically damped spring up to speed; a touch stops it outright.
            var pace = 0f
            var resumeAt = 0L
            var then = withFrameNanos { it }
            while (!roomsHidden() && onScreen()) {
                val now = withFrameNanos { it }
                val dt = ((now - then) / 1e9f).coerceIn(0f, 0.05f)
                then = now
                if (touching || state.isScrollInProgress) {
                    pace = 0f
                    resumeAt = now + DriftPauseNanos
                } else if (now >= resumeAt) {
                    pace += (1f - pace) * (1f - kotlin.math.exp(-dt / 0.45f))
                    slide.floatValue += speed * dt * pace
                    if (slide.floatValue >= slack) {
                        // A delta, not a scroll: it never competes with a finger for the list. (A scroll
                        // here lost to the finger with a cancellation, which ended this loop for good:
                        // the ribbon that never moved again once it had been touched.)
                        val whole = slide.floatValue.toInt()
                        state.dispatchRawDelta(whole.toFloat())
                        slide.floatValue -= whole
                    }
                }
            }
        }
    }
    LazyRow(
        state = state,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                // Seen before the row itself takes the touch: any finger on the ribbon holds it.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touching = true
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                    touching = false
                }
            }
            .edgeRefraction(state, liftFraction = 0.1f)
            .layout { measurable, constraints ->
                val wide = constraints.maxWidth + slack.toInt() + 1
                val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
                layout(constraints.maxWidth, placeable.height) {
                    placeable.placeWithLayer(0, 0) { translationX = -slide.floatValue }
                }
            },
        contentPadding = PaddingValues(horizontal = Space.edge, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(count * Laps, key = { it }) { i ->
            val f = filters[i % count]
            // Each capsule a picture, so the ribbon's every step is a few quads, and its words slide
            // with it instead of snapping from pixel to pixel against their glass.
            GlassPill(f.title, onClick = { onSelect(f.title) }, lit = f.title == selected, modifier = Modifier.retained())
        }
    }
}

/** How many times the ribbon's list repeats: enough that no one reaches either end. */
private const val Laps = 2000

/** The ribbon waits this long after a touch, or a flick's end, before drifting on. */
private const val DriftPauseNanos = 1_600_000_000L
