package app.aether.ui.home

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.designsystem.theme.separate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.VisibilityThreshold
import app.aether.core.designsystem.component.GlassPill
import app.aether.core.designsystem.component.PillToggle
import app.aether.core.designsystem.component.Strapline
import app.aether.core.designsystem.component.fadesUnderHead
import app.aether.core.designsystem.component.LocalHaptics
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Motion
import app.aether.ui.common.Carried
import app.aether.ui.common.Grip
import app.aether.ui.common.carriedCard
import app.aether.ui.common.rememberReorder
import kotlin.math.roundToInt
import app.aether.ui.common.SheetHead
import app.aether.ui.common.GripReach

internal enum class HomeShelf(val id: String, val label: String) {
    Picks("picks", "Top picks"),
    Again("again", "Listen again"),
    Moods("moods", "Find your mood"),
    Recent("recent", "Recently played"),
    Mixes("mixes", "Your stations"),
    Favourites("rediscover", "Rediscover"),
    Related("related", "Because you played"),
    Phone("phone", "On this phone"),
    Yours("yours", "Your playlists"),
}

internal data class HomeArrangement(
    val order: List<HomeShelf> = HomeShelf.entries,
    val hidden: Set<HomeShelf> = emptySet(),
) {
    fun move(index: Int, offset: Int) = copy(order = order.toMutableList().apply {
        add(index + offset, removeAt(index))
    })
}

internal class HomeArrangementSettings(context: Context) {
    private val preferences: SharedPreferences =
        context.getSharedPreferences("aether", Context.MODE_PRIVATE)

    fun read(): HomeArrangement {
        val entries = preferences.getString(Key, null).orEmpty().split(',')
        val byId = HomeShelf.entries.associateBy { it.id }
        val order = entries.mapNotNull { byId[it.removePrefix("-")] }
        val hidden = entries.filter { it.startsWith("-") }
            .mapNotNull { byId[it.removePrefix("-")] }.toSet() - HomeShelf.Phone
        return HomeArrangement((order + HomeShelf.entries).distinct(), hidden)
    }

    fun save(arrangement: HomeArrangement) {
        val edit = preferences.edit()
        if (arrangement == HomeArrangement()) {
            edit.remove(Key)
        } else {
            edit.putString(Key, arrangement.order.joinToString(",") {
                if (it in arrangement.hidden) "-${it.id}" else it.id
            })
        }
        edit.apply()
    }

    private companion object {
        const val Key = "home_shelf_arrangement"
    }
}

/** The key at the foot of the listener's own shelves that opens [ArrangeShelves]. */
@Composable
internal fun ArrangeKey(onClick: () -> Unit) {
    Box(Modifier.separate().fillMaxWidth().padding(top = Space.l), contentAlignment = Alignment.Center) {
        GlassPill("Arrange shelves", onClick = onClick, small = true)
    }
}

/** A shelf's row as the list holds it: the shelf, and its place. */
private class ShelfPlace(val shelf: HomeShelf, override val index: Int) : Carried {
    override val key get() = shelf.id
}

/**
 * Listen's own shelves in their order: carried by their handles, or by a long press anywhere on the row,
 * as songs are in Up next, and each switched on or off. What's on the phone stays on the page: it's what's
 * left to play with no connection. The page behind takes the new order as a shelf is let go.
 */
@Composable
internal fun ArrangeShelves(arrangement: HomeArrangement, onChange: (HomeArrangement) -> Unit) {
    val haptics = LocalHaptics.current
    val list = rememberLazyListState()
    // The order as it stands under the finger; the page hears of it when the row is let go.
    var order by remember(arrangement.order) { mutableStateOf(arrangement.order) }
    val places = remember(order) { order.mapIndexed { i, shelf -> ShelfPlace(shelf, i) } }
    val drag = rememberReorder(list, places) { from, to ->
        haptics.tick()
        order = arrangement.copy(order = order).move(from, to - from).order
    }
    fun carried(shelf: HomeShelf, by: Int) = onChange(arrangement.copy(order = order).move(order.indexOf(shelf), by))
    Column(Modifier.fillMaxSize()) {
        SheetHead("Arrange Listen") {
            if (arrangement != HomeArrangement()) GlassPill("Reset", onClick = { onChange(HomeArrangement()) }, small = true)
        }
        Txt("Carry a shelf by its handle to move it. Switched off, it's left out.", Type.Meta, color = Ink.Grey, modifier = Modifier.padding(horizontal = Space.edge).padding(bottom = Space.s))
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().fadesUnderHead(list).padding(horizontal = Space.edge), state = list) {
                items(places, key = { it.key }) { place ->
                    val held = drag.held?.key == place.key
                    if (held) DisposableEffect(Unit) { onDispose { drag.end(place.key, settle = false) } }
                    ShelfLine(
                        place.shelf,
                        hidden = place.shelf in arrangement.hidden,
                        onToggle = {
                            val hidden = arrangement.hidden
                            onChange(arrangement.copy(order = order, hidden = if (place.shelf in hidden) hidden - place.shelf else hidden + place.shelf))
                        },
                        onStart = { if (drag.start(place.key)) haptics.strong() },
                        onMove = drag::drag,
                        onEnd = {
                            drag.end(place.key)
                            if (order != arrangement.order) onChange(arrangement.copy(order = order))
                        },
                        modifier = (if (held) Modifier.alpha(0f) else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = Motion.fluid(0.35f, 0.9f, IntOffset.VisibilityThreshold)))
                            // Without a finger to carry it (a screen reader), it's moved a place at a time.
                            .semantics {
                                customActions = listOfNotNull(
                                    if (place.index > 0) CustomAccessibilityAction("Move up") { carried(place.shelf, -1); true } else null,
                                    if (place.index < order.lastIndex) CustomAccessibilityAction("Move down") { carried(place.shelf, 1); true } else null,
                                )
                            },
                    )
                }
            }
            // The shelf in hand, over the list where the finger holds it.
            drag.held?.let { place ->
                Box(Modifier.matchParentSize().padding(horizontal = Space.edge).clearAndSetSemantics { }) {
                    ShelfLine(
                        place.shelf,
                        hidden = place.shelf in arrangement.hidden,
                        lifted = { drag.lift.value },
                        modifier = Modifier.offset { IntOffset(0, drag.heldTop.roundToInt()) },
                    )
                }
            }
        }
    }
}

/** One shelf: its name, its switch, its handle. [lifted] is the copy drawn under the finger while it's carried. */
@Composable
private fun ShelfLine(
    shelf: HomeShelf,
    hidden: Boolean,
    modifier: Modifier = Modifier,
    lifted: (() -> Float)? = null,
    onToggle: () -> Unit = {},
    onStart: () -> Unit = {},
    onMove: (Float) -> Unit = {},
    onEnd: () -> Unit = {},
) {
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    Box(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .carriedCard(lifted)
            .then(
                if (lifted != null) Modifier else Modifier.pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(onDragStart = { start() }, onDragEnd = { end() }, onDragCancel = { end() }) { change, amount ->
                        change.consume()
                        move(amount.y)
                    }
                },
            ),
    ) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Txt(shelf.label, Type.TitleSmall, color = if (hidden) Ink.Dim else Ink.White, maxLines = 1, modifier = Modifier.weight(1f))
            if (shelf == HomeShelf.Phone) Strapline("Always here", Modifier.padding(horizontal = 4.dp))
            else PillToggle(on = !hidden, onToggle = onToggle, label = shelf.label)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.offset(x = GripReach)) { Grip("Move ${shelf.label}", lifted == null, onStart, onMove, onEnd, lit = { lifted != null }) }
        }
        if (lifted == null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(0.5.dp).background(Ink.Hairline))
    }
}
