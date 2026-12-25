// Carrying a row through a list, after BitChord's queue (app/.../PlayerQueue.kt, kushagrasinghx/BitChord;
// GPL-3.0). Written for Up next; the shelves of Listen are arranged with it too.
package app.aether.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.theme.FluidSpring
import app.aether.core.designsystem.theme.FluidValue
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Motion
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import app.aether.core.designsystem.theme.Corners
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.draw.alpha
import app.aether.core.designsystem.component.TrackRow
import app.aether.core.designsystem.component.Strapline
import app.aether.core.designsystem.component.IconAction
import app.aether.core.designsystem.component.Glyph
import app.aether.core.model.Track

/** A row that can be carried: the name it keeps wherever it goes, and where it stands in what it's moved within. */
internal interface Carried {
    val key: String
    val index: Int
}

/**
 * A row in hand: a card of its own, risen a little out of its list, dark beneath so that what it passes over
 * doesn't show through, and lit at its rim as the tab bar's selector is. [lifted] is how far it has risen;
 * null, it's a row like any other.
 */
internal fun Modifier.carriedCard(lifted: (() -> Float)?): Modifier = if (lifted == null) this else this
    .graphicsLayer {
        val l = lifted()
        val k = 1f + 0.035f * l
        scaleX = k
        scaleY = k
        shadowElevation = 16.dp.toPx() * l
        shape = Corners.Medium
        clip = false
    }
    .behindRow { outline ->
        val l = lifted().coerceIn(0f, 1f)
        if (l > 0.004f) {
            drawOutline(outline, Color(0xFF151515).copy(alpha = 0.96f * l))
            drawOutline(outline, Ink.White.copy(alpha = 0.22f * l), style = Stroke(1.dp.toPx()))
        }
    }

/** A card behind a row, a little wider than it: the row's words and cover stay on the page's line, and clear of the card's rim. */
private fun Modifier.behindRow(draw: DrawScope.(Outline) -> Unit): Modifier = drawWithCache {
    val out = 12.dp.toPx()
    val outline = Corners.Medium.createOutline(Size(size.width + 2 * out, size.height), layoutDirection, this)
    onDrawBehind { translate(-out, 0f) { draw(outline) } }
}

/**
 * One song in a list that's put in order by hand (Up next, a playlist being edited): touched, it plays; its
 * handle moves it, and so does a long press anywhere on it. [editing], it can be taken out as well. [lifted]
 * is the copy drawn under the finger while it's carried, which answers nothing itself: the touch stays with
 * the row in the list.
 */
@Composable
internal fun CarriedSong(
    track: Track,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    /** Automix is bringing this song in: it can't be moved or taken out until it plays. */
    mixingIn: Boolean = false,
    editing: Boolean = false,
    lifted: (() -> Float)? = null,
    onRemove: () -> Unit = {},
    onStart: () -> Unit = {},
    onMove: (Float) -> Unit = {},
    onEnd: () -> Unit = {},
) {
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    val still = lifted != null || current || mixingIn
    Row(
        modifier
            .fillMaxWidth()
            .then(if (mixingIn) Modifier.alpha(0.55f) else Modifier)
            .then(if (current) Modifier.behindRow { drawOutline(it, Ink.White.copy(alpha = 0.08f)) } else Modifier)
            .carriedCard(lifted)
            .then(
                if (still) Modifier else Modifier.pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(onDragStart = { start() }, onDragEnd = { end() }, onDragCancel = { end() }) { change, amount ->
                        change.consume()
                        move(amount.y)
                    }
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { TrackRow(track, onClick = if (lifted == null) onPlay else ({}), playing = current, trailing = {}) }
        when {
            current -> Strapline("Current", Modifier.padding(start = 12.dp))
            // Already playing, rising under the song that's on: it stays where it is until it's on itself.
            mixingIn -> Strapline("Mixing in", Modifier.padding(start = 12.dp))
            else -> {
                if (editing) {
                    if (lifted == null) IconAction(Glyph.Close, "Take out ${track.title}", onRemove, size = 14.dp, tint = Ink.Grey)
                    else Spacer(Modifier.size(48.dp))
                }
                Box(Modifier.offset(x = GripReach)) { Grip("Move ${track.title}", lifted == null, onStart = start, onMove = move, onEnd = end, lit = { lifted != null }) }
            }
        }
    }
}

/** How far the handle's target reaches past its hairlines: it's the hairlines that end on the page's line. */
internal val GripReach = 15.dp

/**
 * What a row is moved by: three hairlines, as iOS draws its own, in a full-size target. [lit] while the
 * row is in hand.
 */
@Composable
internal fun Grip(label: String, enabled: Boolean, onStart: () -> Unit, onMove: (Float) -> Unit, onEnd: () -> Unit, lit: () -> Boolean) {
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    Box(
        Modifier
            .size(48.dp)
            .semantics { contentDescription = label }
            .then(
                if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start() },
                        onDragEnd = { end() },
                        onDragCancel = { end() },
                    ) { change, amount ->
                        change.consume()
                        move(amount.y)
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp, 12.dp)) {
            val c = Ink.White.copy(alpha = if (lit()) 0.95f else 0.45f)
            for (k in 0..2) {
                val y = size.height * k / 2f
                drawLine(c, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

/**
 * How far in from either end of the list a carried song starts scrolling it, and how fast it scrolls
 * once it's right at the edge: about six rows a second (BitChord's numbers).
 */
private val EdgeZone = 40.dp
private val EdgeSpeed = 340.dp

/**
 * The pace, in pixels a second, to scroll the list at while a song spanning [top] to [bottom] is held
 * in a list showing [viewportStart] to [viewportEnd]: negative towards its start, positive towards its
 * end, nothing while it's clear of both. From a fifth of [speed] as it enters the [zone], so the list
 * visibly moves at once, up to all of it at the edge.
 */
internal fun edgeScrollSpeed(top: Float, bottom: Float, viewportStart: Int, viewportEnd: Int, zone: Float, speed: Float): Float {
    if (zone <= 0f) return 0f
    val intoStart = (viewportStart + zone) - top
    val intoEnd = bottom - (viewportEnd - zone)
    val reach = when {
        intoStart > 0f && intoEnd <= 0f -> -intoStart
        intoEnd > 0f && intoStart <= 0f -> intoEnd
        else -> return 0f
    }
    val ramp = speed * (0.2f + 0.8f * (abs(reach) / zone).coerceAtMost(1f))
    return if (reach < 0f) -ramp else ramp
}

@Composable
internal fun <T : Carried> rememberReorder(list: LazyListState, rows: List<T>, clear: PaddingValues = PaddingValues(), onMove: (Int, Int) -> Unit): Reorder<T> {
    val scope = rememberCoroutineScope()
    val drag = remember(list) { Reorder<T>(list, scope) }
    drag.rows = rows
    drag.onMove = onMove
    with(LocalDensity.current) {
        drag.edgeZone = EdgeZone.toPx()
        drag.edgeSpeed = EdgeSpeed.toPx()
        drag.clearTop = clear.calculateTopPadding().toPx()
        drag.clearFoot = clear.calculateBottomPadding().toPx()
    }
    // Held near either edge, the song scrolls the list under itself. The finger stays put, so each
    // frame's scroll is settled as if the list had moved and the song hadn't: it trades places with
    // the rows going past on the same terms.
    val direction = drag.autoScrollDir
    LaunchedEffect(drag, direction) {
        if (direction == 0) return@LaunchedEffect
        list.scroll {
            var previous = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                // A dropped frame paid back in full lands as a lurch, so it isn't.
                val seconds = ((now - previous) / 1_000_000_000f).coerceAtMost(1f / 30f)
                previous = now
                if (scrollBy(drag.autoScrollSpeed * seconds) == 0f) break
                drag.scrolled()
            }
        }
    }
    return drag
}

/**
 * The one move a list can have at a time (BitChord's `QueueDrag`, written for Up next: its "song" is
 * whatever row is in hand). Everything turns on where the finger
 * holds the song's middle in the list's view; only the finger moves it. Swaps are read off the live
 * layout against it, each sent to the queue the moment the song crosses a neighbour, and the song itself
 * is drawn at [heldTop] over the list, never from its own row, which jumps a whole row the frame a swap
 * lands. Let go, it settles into its row on a spring.
 */
@Stable
internal class Reorder<T : Carried>(private val list: LazyListState, private val scope: CoroutineScope) {
    var rows: List<T> = emptyList()
    var onMove: (Int, Int) -> Unit = { _, _ -> }
    var edgeZone = 0f
    var edgeSpeed = 0f

    /** What stands over the list's own top and foot (a page's keys, the dock): a row is carried between them. */
    var clearTop = 0f
    var clearFoot = 0f

    /** The song in hand; null at rest. */
    var held by mutableStateOf<T?>(null)
        private set

    /** Where the song in hand is drawn: its top in the list's view, kept on screen. */
    var heldTop by mutableFloatStateOf(0f)
        private set

    /** How far it has lifted out of the list. */
    val lift = Animatable(0f)

    /** -1, 0 or 1: state, as it starts and stops the scrolling. */
    var autoScrollDir by mutableIntStateOf(0)
        private set

    /** Signed, pixels a second. Not state: only the scrolling reads it, once a frame. */
    var autoScrollSpeed = 0f
        private set

    private var heldCenter = 0f
    private var heldSize = 0

    /** Where the last swap sent will put the song, until the list shows it there. */
    private var awaiting: Int? = null
    private var landing: Job? = null

    fun start(key: String): Boolean {
        if (held != null) return false
        val entry = rows.firstOrNull { it.key == key } ?: return false
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return false
        heldSize = item.size
        heldCenter = item.offset + item.size / 2f
        heldTop = item.offset.toFloat()
        awaiting = null
        held = entry
        scope.launch { lift.animateTo(1f, Motion.bouncy()) }
        return true
    }

    fun drag(deltaY: Float) = settle(deltaY)

    fun scrolled() = settle(0f)

    /** Let go: into its row on a spring, then the row shows again. [settle] false: gone at once. */
    fun end(key: String, settle: Boolean = true) {
        if (held?.key != key || landing?.isActive == true) return
        awaiting = null
        setAutoScroll(0f)
        val slot = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        if (!settle || slot == null) {
            held = null
            scope.launch { lift.snapTo(0f) }
            return
        }
        landing = scope.launch {
            coroutineScope {
                launch {
                    // Into its row as the row is now, every frame: a list still moving under it (a fling,
                    // a song arriving above) mustn't leave it landing where its row was when it was let go.
                    val glide = FluidValue(heldTop, FluidSpring.Snappy)
                    var target = slot.offset.toFloat()
                    var last = withFrameNanos { it }
                    while (true) {
                        val now = withFrameNanos { it }
                        list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.let { target = it.offset.toFloat() }
                        glide.retarget(target)
                        heldTop = glide.step(((now - last) / 1e9f).coerceIn(0f, 1f / 30f))
                        last = now
                        if (glide.resting) break
                    }
                }
                launch { lift.animateTo(0f, Motion.snappy()) }
            }
            held = null
        }
    }

    private fun settle(deltaY: Float) {
        val key = held?.key ?: return
        if (landing?.isActive == true) return
        val rows = rows
        val info = list.layoutInfo
        val items = info.visibleItemsInfo
        val half = heldSize / 2f
        // Stopped at the ends of the songs it can trade with, where those are on screen.
        var center = heldCenter + deltaY
        rows.firstOrNull()?.let { f -> items.firstOrNull { it.key == f.key }?.let { center = center.coerceAtLeast(it.offset + half) } }
        rows.lastOrNull()?.let { l -> items.firstOrNull { it.key == l.key }?.let { center = center.coerceAtMost(it.offset + it.size - half) } }
        heldCenter = center
        val top = center - half
        val minTop = info.viewportStartOffset + clearTop
        heldTop = top.coerceIn(minTop, (info.viewportEndOffset - clearFoot - heldSize).coerceAtLeast(minTop))

        // Its row is out of view: nothing to swap against until the list brings it back.
        val dragged = items.firstOrNull { it.key == key } ?: return setAutoScroll(0f)
        aimAutoScroll(top, key)
        // A swap already sent but not laid out yet: deciding another off the old layout would send it twice.
        awaiting?.let {
            if (dragged.index != it) return
            awaiting = null
        }
        val target = items
            .filter { item -> item.key != key && rows.any { it.key == item.key } }
            .minByOrNull { abs(it.offset + it.size / 2f - center) }
            ?: return
        // Half a row of overlap a swap, so a song isn't traded back and forth over a pixel of travel.
        if (abs(center - (target.offset + target.size / 2f)) > target.size / 2f) return
        // The list keeps its place by its first visible row: move that one while there's list above it
        // and the whole list follows by a row. Wait for the scroll to bring the next one in.
        if (target.index == list.firstVisibleItemIndex && list.canScrollBackward) return
        val from = rows.firstOrNull { it.key == key }?.index ?: return
        val to = rows.firstOrNull { it.key == target.key }?.index ?: return
        onMove(from, to)
        awaiting = target.index
    }

    /** Only while there's a song that way to trade with, and list left to scroll. */
    private fun aimAutoScroll(top: Float, key: String) {
        val info = list.layoutInfo
        val speed = edgeScrollSpeed(top, top + heldSize, (info.viewportStartOffset + clearTop).toInt(), (info.viewportEndOffset - clearFoot).toInt(), edgeZone, edgeSpeed)
        val blocked = when {
            speed < 0f -> rows.firstOrNull()?.key == key || !list.canScrollBackward
            speed > 0f -> rows.lastOrNull()?.key == key || !list.canScrollForward
            else -> true
        }
        setAutoScroll(if (blocked) 0f else speed)
    }

    private fun setAutoScroll(speed: Float) {
        autoScrollSpeed = speed
        val direction = when {
            speed > 0f -> 1
            speed < 0f -> -1
            else -> 0
        }
        if (autoScrollDir != direction) autoScrollDir = direction
    }
}
