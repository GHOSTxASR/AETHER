package app.aether.ui.common

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.IconAction
import app.aether.core.designsystem.component.Strapline
import app.aether.core.designsystem.glass.GlassWeight
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.glass.liquidGlass
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.FluidSpring
import app.aether.core.designsystem.theme.Glide
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Motion
import app.aether.core.designsystem.theme.Space
import app.aether.ui.LocalActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Arrangement
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.theme.Type
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/**
 * What a page puts over everything: a question ([Dialog]), a sheet of its own ([OverPage]). The shell
 * draws it, above the frost, the dock and the keys in the corners, where its glass has the whole page
 * beneath it to blur and nothing under it can be touched. (Drawn on the page itself, as these were, the
 * glass had nothing to sample: the page's words ran through the question's, and the tab bar and the
 * corner keys stood over it and still answered.)
 */
@Stable
class Overlays {
    internal class Layer(val up: () -> Boolean, val dismiss: () -> Unit, val content: @Composable (Layer) -> Unit) {
        /** Its page still asks for it; a question let go of stays until its spring has closed it. */
        var open by mutableStateOf(true)
    }

    internal val layers = mutableStateListOf<Layer>()

    /** Something of a page's is over it: what moves by itself on the page rests, and Back isn't the page's. */
    val up: Boolean get() = layers.any { it.open && it.up() }

    /** Puts everything away: something else is taking the screen (another page asked for, Now Playing rising). */
    fun closeAll() = layers.toList().forEach { if (it.open) it.dismiss() }
}

/** Has the shell draw [content] over everything for as long as this is on the page; [up] while it can be seen. */
@Composable
fun OverPage(up: () -> Boolean, dismiss: () -> Unit, content: @Composable () -> Unit) {
    val overlays = LocalActions.current.overlays
    val now by rememberUpdatedState(content)
    val puts by rememberUpdatedState(dismiss)
    DisposableEffect(overlays) {
        val layer = Overlays.Layer(up, { puts() }) { now() }
        overlays.layers += layer
        onDispose { overlays.layers -= layer }
    }
}

/**
 * A pane of the sheets' glass in the middle of the screen (of what the keyboard leaves of it), over a
 * darkened room. It springs up from a little under its size and goes back the same way, whatever takes
 * it away: one of its keys, a touch outside it, Back, its page. Under the system's back gesture it gives
 * a little with the thumb first. As what's in it changes, it grows or shrinks to it.
 */
@Composable
fun Dialog(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val overlays = LocalActions.current.overlays
    val now by rememberUpdatedState(content)
    val puts by rememberUpdatedState(onDismiss)
    DisposableEffect(overlays) {
        val layer = Overlays.Layer(up = { true }, { puts() }) { DialogPane(it, gone = { overlays.layers -= it }) { now() } }
        overlays.layers += layer
        onDispose { layer.open = false }
    }
}

/** What the pages have put over everything, in the order they asked. */
@Composable
fun OverlayHost(overlays: Overlays) {
    overlays.layers.forEach { layer -> key(layer) { layer.content(layer) } }
}

@Composable
private fun DialogPane(layer: Overlays.Layer, gone: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val reduce = LocalReduceMotion.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val shown = remember { Glide(0f, 0.002f) }
    LaunchedEffect(layer.open) {
        if (layer.open) shown.to(1f, Comes)
        else {
            // The keyboard goes with it, not after it.
            focus.clearFocus()
            shown.to(0f, Goes)
            gone()
        }
    }
    PredictiveBackHandler(enabled = layer.open) { progress ->
        try {
            progress.collect { if (!reduce) shown.follow(1f - FluidSpring.rubberBand(it.progress, 1f, GivesUnderBack)) }
            layer.dismiss()
        } catch (e: CancellationException) {
            scope.launch { if (layer.open) shown.to(1f, Comes) }
            throw e
        }
    }
    val tallest = (LocalConfiguration.current.screenHeightDp * 0.82f).dp
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black, alpha = RoomDims * shown.value.coerceIn(0f, 1f)) }
            // Going, it's already not there to be touched: a finger on the page is the page's.
            .then(if (layer.open) Modifier.pointerInput(layer) { detectTapGestures { layer.dismiss() } } else Modifier.clearAndSetSemantics { })
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(horizontal = Space.edge)
                .fillMaxWidth()
                .heightIn(max = tallest)
                .graphicsLayer {
                    val p = shown.value
                    if (!reduce) {
                        val k = PaneGrowsFrom + (1f - PaneGrowsFrom) * p
                        scaleX = k
                        scaleY = k
                    }
                    alpha = p.coerceIn(0f, 1f)
                }
                .liquidGlass(Corners.Large, GlassWeight.Pane)
                .then(
                    if (layer.open) Modifier.pointerInput(layer) { detectTapGestures { } }
                    else Modifier.pointerInput(layer) {
                        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                    },
                )
                .animateContentSize(Motion.fluid(0.4f, 1f, IntSize(1, 1)))
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/** The top of a pane that has no key of its own to close it: what it is, in the middle, and the cross that puts it away. */
@Composable
fun DialogHead(label: String, onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
        Strapline(label)
        // Its mark on the pane's own line; what answers the finger round it is its full size.
        IconAction(Glyph.Close, "Close", onClose, Modifier.align(Alignment.CenterEnd).offset(x = 17.dp), size = 14.dp, tint = Ink.Grey)
    }
}

/** A sheet's name on the page's line, and what can be done to all of it at the other end: the same head on every sheet. */
@Composable
internal fun SheetHead(title: String, keys: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.edge).heightIn(min = 64.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(title, Type.Display, maxLines = 1, modifier = Modifier.weight(1f).semantics { heading() })
        keys()
    }
}

/** A line across a pane, under a field or between two things. */
@Composable
fun PaneRule(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(0.5.dp).background(Ink.Hairline))
}

/** How a small pane comes out of what opened it (a menu, a question), and the size it starts at. */
internal const val PaneGrowsFrom = 0.84f
internal val PaneComes = Motion.fluid(0.34f, 0.86f, 0.002f)

private val Comes = FluidSpring(0.36f, 0.84f)
private val Goes = FluidSpring(0.26f, 1f)

/** How dark the room goes under a question: the sheets' own. */
private const val RoomDims = 0.6f

/** How much of it gives under the back gesture. */
private const val GivesUnderBack = 0.9f
