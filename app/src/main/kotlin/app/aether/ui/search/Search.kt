@file:OptIn(ExperimentalLayoutApi::class)

package app.aether.ui.search

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.withoutVisualEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.Icon
import app.aether.core.designsystem.component.IconAction
import app.aether.core.designsystem.component.Loading
import app.aether.core.designsystem.component.LocalHaptics
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.SearchField
import app.aether.core.designsystem.component.SearchFieldHeight
import app.aether.core.designsystem.component.SearchFieldMark
import app.aether.core.designsystem.component.SearchFieldWords
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.component.quietClick
import app.aether.core.designsystem.glass.GlassWeight
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.glass.backdrop.backdrops.layerBackdrop
import app.aether.core.designsystem.glass.backdrop.backdrops.rememberLayerBackdrop
import app.aether.core.designsystem.glass.liquidGlass
import app.aether.core.designsystem.glass.liquidTouch
import app.aether.core.designsystem.glass.rememberLiquidState
import app.aether.core.designsystem.motion.Becoming
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.FluidSpring
import app.aether.core.designsystem.theme.Glide
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Motion
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.Album
import app.aether.core.model.Explore
import app.aether.core.model.FeedSection
import app.aether.core.model.MediaKind
import app.aether.core.model.SectionStyle
import app.aether.core.model.Suggestions
import app.aether.core.model.Track
import app.aether.core.model.valueOrNull
import app.aether.ui.LocalActions
import app.aether.ui.LocalPage
import app.aether.ui.LocalRoomsHidden
import app.aether.ui.Route
import app.aether.ui.common.Colophon
import app.aether.ui.common.DockClearance
import app.aether.ui.common.Load
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.rememberLoad
import app.aether.ui.common.rememberPageListState
import app.aether.ui.common.sections
import app.aether.ui.common.stableKey
import app.aether.ui.detail.MoodShelf
import app.aether.ui.placedWhile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt
import app.aether.ui.detail.rememberMoods
import app.aether.core.model.Link
import app.aether.ui.common.ShelfSpace
import kotlinx.coroutines.flow.drop

/** How far under the status bar the field stands while a search is on: beneath the way back, and clear of the frost. */
private val PinnedUnder = 62.dp

/** The field going up, and coming home. */
private val Rise = FluidSpring(0.46f, 0.92f)

/** How far Android's back gesture draws the page back in under the thumb, before it's let go. */
private const val DrawnBack = 0.4f

/** Letters typed within this of one another are asked about together. */
private const val TypedTogetherMs = 90L

/** Questions out at a time while words are typed. */
private const val AskedAtOnce = 2

/** An answer that takes longer than this has the field's dots shown for it; a quicker one needs none. */
private const val WaitShownMs = 350L

/** Lines of words under the field, the typed ones among them, and how many songs and artists follow them. */
private const val MostLines = 6
private const val MostMatches = 5

/**
 * Discover: everything the catalogue holds, behind one field of glass.
 *
 * The page and its searches are two layers with the field between them. Touched, the field rides up to
 * stand under the corner's key, carrying the page with it, which fades as what was looked for before
 * comes in beneath the field; let go, or gone back from, it rides home and the page comes with it, there
 * all along. What each step shows, and what undoes it, is [Searching]'s.
 */
@Composable
fun SearchScreen() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val page = LocalPage.current
    val reduce = LocalReduceMotion.current
    val source = container.sources.primary
    val catalog = container.catalog
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val search = rememberSaveable(saver = Searching.Saver) { Searching() }
    val face by remember { derivedStateOf { search.face } }
    val recent by remember(container) { container.library.searches() }.collectAsStateWithLifecycle(emptyList())
    val fieldFocus = remember { FocusRequester() }
    val roomsHidden = LocalRoomsHidden.current

    fun look(words: String) {
        if (!search.look(words)) return
        focus.clearFocus()
        search.looked?.let { scope.launch { container.library.searched(it) } }
    }

    fun back() {
        if (search.back()) focus.clearFocus()
    }

    fun openField() {
        fieldFocus.requestFocus()
        keyboard?.show()
    }

    // --- The field's way up and home ---------------------------------------------------------------

    val up = face != Face.Front
    val rise = remember { Glide(if (up) 1f else 0f) }
    LaunchedEffect(up, reduce) {
        if (reduce) rise.snap(if (up) 1f else 0f) else rise.to(if (up) 1f else 0f, Rise)
    }
    // Leaving the room (or Now Playing rising over it) lets the keyboard go. What was typed stays.
    val elsewhere by remember { derivedStateOf { roomsHidden() } }
    LaunchedEffect(elsewhere) { if (elsewhere) focus.clearFocus() }
    // So does Android's own Back, whose first press is the keyboard's; the cursor goes with it. A keyboard put
    // away because the list under the field was dragged leaves the field as it was.
    val keyboardUp = WindowInsets.isImeVisible
    var dragged by remember { mutableStateOf(false) }
    LaunchedEffect(keyboardUp) { if (keyboardUp) dragged = false else if (!dragged) focus.clearFocus() }

    // One step back, under the thumb where it leads to the page itself.
    PredictiveBackHandler(enabled = up && !elsewhere) { progress ->
        val home = search.backToFront && !reduce
        try {
            progress.collect { if (home) rise.follow(1f - it.progress * DrawnBack) }
            back()
        } catch (e: CancellationException) {
            if (home) scope.launch { rise.to(1f, Rise) }
            throw e
        }
    }
    // The same step on the key in the corner, as on every page.
    DisposableEffect(up) {
        actions.stepBack = if (up) ({ back() }) else null
        onDispose { actions.stepBack = null }
    }
    // Each step is a page of its own, and starts as one does: with the dock there.
    LaunchedEffect(search) { snapshotFlow { search.face }.drop(1).collect { actions.showDock() } }
    // Discover chosen again, at its top: the field, ready to type in.
    DisposableEffect(page) {
        page?.again = { openField() }
        onDispose { page?.again = null }
    }

    // --- What the words could be ---------------------------------------------------------------------

    var guesses by remember { mutableStateOf<Suggestions?>(null) }
    var waiting by remember { mutableIntStateOf(0) }
    LaunchedEffect(source) {
        val here = this
        val room = Semaphore(AskedAtOnce)
        var asked = 0
        var shown = 0
        snapshotFlow { if (search.face == Face.Typing) search.words else "" }.collectLatest { words ->
            if (words.isEmpty()) {
                guesses = null
                shown = ++asked
                return@collectLatest
            }
            val key = "suggest:$words"
            val known = catalog.peek<Suggestions>(key)
            if (known != null) {
                guesses = known
                shown = ++asked
                return@collectLatest
            }
            delay(TypedTogetherMs)
            // Typed faster than the catalogue answers, letters wait for one of the questions out to come back,
            // and only the newest of them is then asked about: every letter was a request of its own, and an
            // address that asks for too much at once is turned away (docs/ytmusic-verification.md).
            room.acquire()
            val mine = ++asked
            // Not called off by the next letter, or nothing would come until the typing stopped.
            here.launch {
                waiting++
                try {
                    val answer = source.suggestions(words).valueOrNull() ?: return@launch
                    catalog.put(key, answer)
                    // One answer can overtake another: only what's newer than what's shown takes its place.
                    if (mine > shown) {
                        shown = mine
                        guesses = answer
                    }
                } finally {
                    waiting--
                    room.release()
                }
            }
        }
    }
    var finding by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    val busy = finding || waiting > 0
    LaunchedEffect(busy) {
        if (busy) delay(WaitShownMs)
        slow = busy
    }

    // --- Where the field is --------------------------------------------------------------------------

    val statusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val pinned = with(density) { (statusTop + PinnedUnder).toPx() }
    val front = rememberPageListState()
    var under by remember { mutableStateOf<LazyListState?>(null) }
    SideEffect { page?.list = if (up) under ?: front else front }
    // The field's own place on the page, from the top of the page's first piece.
    val slot = remember { mutableFloatStateOf(with(density) { 330.dp.toPx() }) }
    val home = { if (front.firstVisibleItemIndex > 0) -pinned else slot.floatValue - front.firstVisibleItemScrollOffset }
    val fieldTop = { home().let { it + (pinned - it) * rise.value } }
    val away = {
        val scrolled = if (front.firstVisibleItemIndex > 0) 1f else front.firstVisibleItemScrollOffset / with(density) { 300.dp.toPx() }
        max(scrolled, rise.value).coerceIn(0f, 1f)
    }

    val (explore, retryExplore) = rememberLoad("explore") { source.explore() }
    val moodsAbove = rememberMoods().isNotEmpty()
    val covers = remember(explore) {
        (explore as? Load.Ready<Explore>)?.value?.sections?.flatMap { s -> s.items.filter { it is Album || (it is Track && it.kind == MediaKind.SONG) } }?.map { it.artwork }.orEmpty()
    }
    val coversBackdrop = rememberLayerBackdrop()
    // Pulled past its top the whole page stretches, the field with it.
    val pull = rememberOverscrollEffect()
    val frontThere by remember { derivedStateOf { rise.value < 0.999f } }
    val layerThere by remember { derivedStateOf { search.face != Face.Front || rise.value > 0.001f } }

    Box(Modifier.fillMaxSize().overscroll(pull)) {
        AnimatedVisibility(covers.isNotEmpty(), enter = fadeIn(Motion.fluid(0.6f, 1f)), exit = fadeOut(Motion.fluid(0.35f, 1f)), modifier = Modifier.placedWhile { frontThere }) {
            DriftingCovers(covers, away, Modifier.layerBackdrop(coversBackdrop))
        }
        LazyColumn(
            Modifier
                .fillMaxSize()
                .placedWhile { frontThere }
                .graphicsLayer {
                    // The page goes up with the field, and is gone before the field has stopped.
                    translationY = fieldTop() - home()
                    alpha = 1f - Becoming.ramp(rise.value, 0f, 0.55f)
                },
            state = front,
            overscrollEffect = pull?.withoutVisualEffect(),
        ) {
            item(key = "head") {
                val head = remember { arrayOfNulls<LayoutCoordinates>(1) }
                Column(
                    Modifier.fillMaxWidth().onPlaced { head[0] = it }.padding(top = statusTop + 174.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Txt("Discover", Type.Monument, align = TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    // The field's place: it stands here itself while nothing's being looked for.
                    Spacer(Modifier.fillMaxWidth().height(SearchFieldHeight).onPlaced { at ->
                        head[0]?.takeIf { it.isAttached }?.let { slot.floatValue = it.localPositionOf(at).y }
                    })
                }
            }
            if (recent.isNotEmpty()) item(key = "recent") {
                RecentSearches(recent, onLook = ::look, onForget = { scope.launch { container.library.forgetSearch(it) } }, onAll = ::openField)
            }
            item(key = "browse-moods") { MoodShelf("Browse by mood") }
            when (explore) {
                Load.Loading -> item(key = "loading") { Loading() }
                is Load.Failed -> item(key = "failed") { Notice(explore.title, explore.body, action = "Try again", onAction = retryExplore) }
                is Load.Ready -> {
                    if (explore.value.links.isNotEmpty()) sections(listOf(FeedSection("Ways in", explore.value.links, strapline = "Explore", style = SectionStyle.GRID)), topSpace = 32.dp)
                    // The catalogue's own wall of moods is the shelf above again: it's here only if that couldn't be had.
                    sections(if (moodsAbove) explore.value.sections.filterNot { s -> s.items.isNotEmpty() && s.items.all { it is Link } } else explore.value.sections, tileLimit = 12, onAllTiles = { actions.go(Route.Moods) })
                    item(key = "colophon") { Colophon() }
                }
            }
        }
        if (layerThere) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = fieldTop() - pinned
                        alpha = Becoming.ramp(rise.value, 0.3f, 0.9f)
                    }
                    // A touch on nothing: with nothing typed the field closes, and otherwise only the keyboard goes.
                    .pointerInput(Unit) { detectTapGestures { if (search.face == Face.Recent) back() else focus.clearFocus() } },
            ) {
                Under(
                    search = search,
                    face = face,
                    recent = recent,
                    guesses = guesses,
                    top = statusTop + PinnedUnder + SearchFieldHeight,
                    onLook = ::look,
                    onFill = { search.type(it); openField() },
                    onForget = { scope.launch { container.library.forgetSearch(it) } },
                    onList = { under = it },
                    onDrag = { dragged = true; keyboard?.hide() },
                    onFinding = { finding = it },
                )
            }
        }
        SearchField(
            text = search.text,
            onText = search::type,
            onSearch = { look(search.text) },
            loading = slow,
            focusRequester = fieldFocus,
            onFocus = { if (it) search.open() else search.letGo() },
            // Over the drifting covers, the field refracts them, as the tab bar refracts the page.
            backdrop = if (covers.isNotEmpty() && !up) coversBackdrop else null,
            modifier = Modifier
                .offset { IntOffset(0, fieldTop().roundToInt()) }
                // A drag that begins on the field scrolls the page it belongs to.
                .scrollable(front, Orientation.Vertical, enabled = !up, reverseDirection = true)
                .padding(horizontal = Space.edge),
        )
    }
}

/**
 * What's under the field while a search is on: earlier searches, what the typed words could be, or what
 * was found. The results stay made beneath the words typed over them, so going back to them is only
 * showing them; and as the field rides home, what was last here goes with it.
 */
@Composable
private fun Under(
    search: Searching,
    face: Face,
    recent: List<String>,
    guesses: Suggestions?,
    top: Dp,
    onLook: (String) -> Unit,
    onFill: (String) -> Unit,
    onForget: (String) -> Unit,
    onList: (LazyListState) -> Unit,
    onDrag: () -> Unit,
    onFinding: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val last = remember { object { var face = Face.Recent; var looked: String? = null; var filter: String? = null } }
    if (face != Face.Front) {
        last.face = face
        last.looked = search.looked
        last.filter = search.filter
    }
    val room = remember(top, ime, density) { UnderField(top + 14.dp, ime, density) }
    val looked = last.looked
    val results = last.face == Face.Results
    if (looked != null) key(looked) {
        Box(Modifier.fillMaxSize().placedWhile { results }) {
            Results(looked, last.filter, search::choose, room, onShow = results, onList = onList, onDrag = onDrag, onFinding = onFinding)
        }
    }
    if (!results) {
        val list = rememberLazyListState()
        LaunchedEffect(list) { onList(list) }
        LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) onDrag() } }
        val typed = if (last.face == Face.Typing) search.words else ""
        // New words, new list: its top, not wherever the last one had been scrolled to.
        LaunchedEffect(typed) { if (list.canScrollBackward) list.scrollToItem(0) }
        Words(typed, recent, guesses, list, room, onLook, onFill, onForget)
    }
    // What's scrolled up goes to black before it reaches the field.
    Box(
        Modifier.fillMaxWidth().height(top + 26.dp).background(
            Brush.verticalGradient(0f to Color.Black, (top + 4.dp) / (top + 26.dp) to Color.Black, 1f to Color.Transparent),
        ),
    )
}

/** Room for the field above a list, and for whichever is taller below it, the dock or the keyboard. */
private class UnderField(private val top: Dp, private val ime: WindowInsets, private val density: Density) : PaddingValues {
    override fun calculateTopPadding() = top
    override fun calculateBottomPadding() = maxOf(DockClearance, with(density) { ime.getBottom(this).toDp() } + 24.dp)
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
}

/**
 * Lines of words under the field, their marks and their words in line with its own: earlier searches with
 * nothing typed; then what's typed and what it could become. The key at a line's end puts its words in the
 * field to be added to (or forgets an earlier search); the songs and artists the words already name follow.
 */
@Composable
private fun Words(
    typed: String,
    recent: List<String>,
    guesses: Suggestions?,
    list: LazyListState,
    room: PaddingValues,
    onLook: (String) -> Unit,
    onFill: (String) -> Unit,
    onForget: (String) -> Unit,
) {
    val actions = LocalActions.current
    val offered = if (typed.isEmpty()) emptyList() else remember(typed, recent, guesses) { lines(typed, recent, guesses?.queries.orEmpty(), MostLines) }
    // Songs first here too, as in the results; otherwise in the catalogue's order.
    val matches = if (typed.isEmpty()) emptyList() else remember(guesses) {
        guesses?.items.orEmpty().sortedBy { if (it is Track && it.kind == MediaKind.SONG) 0 else 1 }.take(MostMatches)
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = room) {
        if (typed.isEmpty()) {
            items(recent, key = { "before:$it" }) { q ->
                WordsLine(
                    q, "", Glyph.History, onLook = { onLook(q) }, key = Glyph.Close, keyLabel = "Remove $q from recent searches", onKey = { onForget(q) },
                    modifier = Modifier.animateItem(LineFade, LinePlace, LineFade),
                )
            }
        } else {
            items(offered, key = { "words:${it.words.lowercase()}" }) { line ->
                WordsLine(
                    line.words, typed, if (line.before) Glyph.History else Glyph.Search, onLook = { onLook(line.words) },
                    key = Glyph.Fill.takeIf { line.words != typed }, keyLabel = "Put ${line.words} in the field", onKey = { onFill(line.words) },
                )
            }
            if (matches.isNotEmpty()) item(key = "gap") { Spacer(Modifier.height(10.dp)) }
            items(matches, key = { "match:${it.stableKey()}" }) { m ->
                EntityLine(m, onClick = { if (m is Track) actions.touch(m) { actions.open(m) } else actions.open(m) }, onMenu = (m as? Track)?.let { t -> { actions.openMenu(t) } })
            }
        }
    }
}

private val LineFade = Motion.fluid<Float>(0.3f, 1f)
private val LinePlace = Motion.fluid(0.4f, 0.9f, IntOffset.VisibilityThreshold)

/** One line of words: touch it to look for them, or its [key] for what that does with them. */
@Composable
private fun WordsLine(
    words: String,
    typed: String,
    mark: Glyph,
    onLook: () -> Unit,
    key: Glyph?,
    keyLabel: String,
    onKey: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // What's been typed already is quiet, so the eye goes to what each line would add.
    val said = remember(words, typed) {
        buildAnnotatedString {
            append(words)
            if (typed.isNotEmpty() && words.length > typed.length && words.startsWith(typed, ignoreCase = true)) addStyle(SpanStyle(color = Ink.Grey), 0, typed.length)
        }
    }
    Row(modifier.fillMaxWidth().height(LineHeight), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).fillMaxHeight().semantics { role = Role.Button }.quietClick(onLook).padding(start = Space.edge + SearchFieldMark),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(SearchFieldWords - SearchFieldMark)) { Icon(mark, size = 18.dp, color = Ink.Dim) }
            BasicText(said, style = Type.Typed.copy(color = Ink.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (key != null) IconAction(key, keyLabel, onKey, Modifier.padding(end = Space.edge + 10.dp), size = 16.dp, tint = Ink.Dim)
        else Spacer(Modifier.width(Space.edge + 10.dp))
    }
}

/** How tall a line of words is: a thumb's worth, and seven of them above the keyboard. */
private val LineHeight = 48.dp

/** Recent searches with separate targets to rerun or remove each query. */
@Composable
private fun RecentSearches(recent: List<String>, onLook: (String) -> Unit, onForget: (String) -> Unit, onAll: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 32.dp)) {
        SectionHeading("Recent searches", onMore = if (recent.size > RecentOnPage) onAll else null)
        Spacer(Modifier.height(ShelfSpace.Heading))
        FlowRow(
            Modifier.padding(horizontal = Space.edge),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            recent.take(RecentOnPage).forEach { q -> key(q) { RecentQuery(q, { onLook(q) }, { onForget(q) }) } }
        }
    }
}

/** How many earlier searches stand on the page itself; the rest are under the field. */
private const val RecentOnPage = 4

/** One surface, two distinct targets. Reserve the close key even when the query is long. */
@Composable
private fun RecentQuery(query: String, search: () -> Unit, forget: () -> Unit) {
    val liquid = rememberLiquidState()
    val haptics = LocalHaptics.current
    val remove = "Remove $query from recent searches"
    Row(
        Modifier.liquidGlass(Corners.Pill, GlassWeight.Key, liquid)
            .liquidTouch(liquid, LocalReduceMotion.current),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.weight(1f, fill = false).height(48.dp)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    role = Role.Button, onLongClickLabel = remove, onLongClick = forget,
                    onClick = { haptics.select(); search() },
                ).padding(start = 18.dp),
            contentAlignment = Alignment.Center,
        ) { Txt(query, Type.Label, upper = true, maxLines = 1) }
        Box(
            Modifier.size(48.dp).semantics {
                contentDescription = remove
                role = Role.Button
            }.quietClick(forget),
            contentAlignment = Alignment.Center,
        ) { Icon(Glyph.Close, size = 14.dp, color = Ink.Grey) }
    }
}
