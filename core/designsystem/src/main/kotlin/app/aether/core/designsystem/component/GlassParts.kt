package app.aether.core.designsystem.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import app.aether.core.designsystem.glass.drawLensRim
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.glass.GlassWeight
import app.aether.core.designsystem.glass.LocalGlassBackdrop
import app.aether.core.designsystem.glass.backdrop.Backdrop
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.glass.liquidGlass
import app.aether.core.designsystem.glass.liquidTouch
import app.aether.core.designsystem.glass.rememberLiquidState
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Motion
import app.aether.core.designsystem.theme.retained
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.Artwork
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import kotlin.math.abs

/*
 * Words and marks always sit on glass, and it is always the tab bar's glass: a capsule, a circle, a
 * segmented bar, a grouped panel. Floating, it refracts what passes under it; on a page it's the
 * same glass over the room's black. Every key swells and leans under the finger as the bar does, and
 * a choice is marked the way the bar marks its room: a lit drop that slides to it.
 */

/**
 * The lit drop the tab bar marks its room with, drawn inside [shape] at [amount] (0 to 1): a brighter
 * frost and a brighter rim. [amount] is read while drawing, so it can ride a spring for nothing.
 */
fun Modifier.litDrop(shape: Shape, amount: () -> Float): Modifier = this.drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val fill = Brush.verticalGradient(listOf(Ink.White.copy(alpha = 0.20f), Ink.White.copy(alpha = 0.11f)))
    onDrawBehind {
        val a = amount().coerceIn(0f, 1f)
        if (a > 0.004f) {
            drawOutline(outline, fill, alpha = a)
            // Its edge is the dragged selector's: a lens's rim, light gathered inside it.
            drawLensRim(path, a * 1.1f)
        }
    }
}

/** A capsule of glass holding a few words, a flat mark, or both. [lit] when it's the chosen one. */
@Composable
fun GlassPill(
    text: String?,
    modifier: Modifier = Modifier,
    icon: Glyph? = null,
    trailingIcon: Glyph? = null,
    onClick: (() -> Unit)? = null,
    lit: Boolean = false,
    @Suppress("UNUSED_PARAMETER") live: Boolean = false,
    small: Boolean = false,
) {
    val liquid = rememberLiquidState()
    val haptics = LocalHaptics.current
    val reduce = LocalReduceMotion.current
    val tint by animateColorAsState(if (lit || onClick == null) Ink.White else Ink.White.copy(alpha = 0.78f), Motion.fluid(0.4f, 1f), label = "pill")
    val glow by animateFloatAsState(if (lit) 1f else 0f, Motion.snappy(), label = "lit")
    Row(
        modifier
            .then(if (onClick != null) Modifier.semantics { role = Role.Button; selected = lit } else Modifier)
            .liquidGlass(Corners.Pill, GlassWeight.Key, if (onClick != null) liquid else null)
            .litDrop(Corners.Pill) { glow }
            .then(if (onClick != null) Modifier.liquidTouch(liquid, reduce) { haptics.select(); onClick() } else Modifier)
            // As tall without a mark as with one, so pills side by side are one height.
            .heightIn(min = if (small) 26.dp else 36.dp)
            .padding(horizontal = if (small) 12.dp else 16.dp, vertical = if (small) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, size = if (small) 12.dp else 15.dp, color = tint)
            if (text != null) Spacer(Modifier.width(8.dp))
        }
        if (text != null) Txt(text, if (small) Type.Label.copy(fontSize = Type.Label.fontSize * 0.92f) else Type.Label, color = tint, upper = true, maxLines = 1)
        if (trailingIcon != null) {
            Spacer(Modifier.width(8.dp))
            Icon(trailingIcon, size = if (small) 11.dp else 13.dp, color = tint)
        }
    }
}

/** A round key of the tab bar's glass with one flat mark; [lit] when it's on. */
@Composable
fun GlassCircle(
    glyph: Glyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 18.dp,
    @Suppress("UNUSED_PARAMETER") live: Boolean = false,
    lit: Boolean = false,
    iconModifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalGlassBackdrop.current,
) {
    val liquid = rememberLiquidState()
    val haptics = LocalHaptics.current
    val glow by animateFloatAsState(if (lit) 1f else 0f, Motion.snappy(), label = "lit")
    Box(
        modifier
            .size(size)
            .semantics { contentDescription = label; role = Role.Button; selected = lit }
            .liquidGlass(Corners.Pill, GlassWeight.Key, liquid, backdrop = backdrop)
            .litDrop(Corners.Pill) { glow }
            .liquidTouch(liquid, LocalReduceMotion.current) { haptics.light(); onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(glyph, iconModifier, size = iconSize) }
}

/**
 * Choices side by side in one capsule of the tab bar's glass; the chosen one is marked by the bar's
 * lit drop, which slides to a new choice on a spring (with a little give) and stretches as it goes,
 * as a drop of water would. A few too many for the room stand a little closer together; more than that,
 * and the bar scrolls: the word at its edge is cut across and goes out in the dark, so that it's plain
 * there's more, and a choice near an edge is brought in from it with what's next to it.
 */
@Composable
fun GlassSegments(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHaptics.current
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    // Where each choice sits in the bar, once laid out.
    val slots = remember(options.size) { mutableStateListOf<Pair<Float, Float>>().apply { repeat(options.size) { add(0f to 0f) } } }
    // Both coordinates are rounded to pixels by layout.
    val x = remember { Animatable(0f, visibilityThreshold = 0.5f) }
    val w = remember { Animatable(0f, visibilityThreshold = 0.5f) }
    val slot = slots.getOrNull(selected)
    LaunchedEffect(selected, slot, reduce) {
        val (sx, sw) = slot ?: return@LaunchedEffect
        if (sw <= 0f) return@LaunchedEffect
        val still = w.value <= 0f || reduce
        val most = scroll.maxValue
        if (most in 1 until Int.MAX_VALUE) {
            val to = (sx + sw / 2f - scroll.viewportSize / 2f).roundToInt().coerceIn(0, most)
            if (still) scroll.scrollTo(to) else launch { scroll.animateScrollTo(to, Motion.fluid(0.46f, 1f)) }
        }
        if (still) {
            x.snapTo(sx); w.snapTo(sw)
        } else {
            // The width answers a little faster than the place: the drop leans into its move.
            launch { w.animateTo(sw, Motion.fluid(0.34f, 0.8f)) }
            x.animateTo(sx, Motion.snappy())
        }
    }
    Layout(
        modifier = modifier
            // Scrolling the page shouldn't rebuild the clip for each letter and drop.
            // A floating bar still needs to sample the live page behind it.
            .then(if (LocalGlassBackdrop.current == null) Modifier.retained() else Modifier)
            .liquidGlass(Corners.Pill, GlassWeight.Key)
            .clip(Corners.Pill),
        content = {
            Layout(
                modifier = Modifier.goesOnPast(scroll).horizontalScroll(scroll).padding(SegmentsInset),
                measurePolicy = Segments,
                content = {
                    Box(
                        Modifier
                            .offset { IntOffset(x.value.roundToInt(), 0) }
                            .graphicsLayer { alpha = if (w.value > 0f) 1f else 0f }
                            .layout { child, _ ->
                                val drop = child.measure(Constraints.fixed(w.value.roundToInt().coerceAtLeast(1), SegmentTall.roundToPx()))
                                layout(drop.width, drop.height) { drop.place(0, 0) }
                            }
                            .litDrop(Corners.Pill) { 1f },
                    )
                    options.forEachIndexed { i, label ->
                        val on = i == selected
                        val ink by animateColorAsState(if (on) Ink.White else Ink.Grey, Motion.fluid(0.4f, 1f), label = "segment")
                        Box(
                            Modifier
                                .onPlaced { c -> if (i < slots.size) slots[i] = c.positionInParent().x to c.size.width.toFloat() }
                                .semantics { role = Role.Tab; this.selected = on }
                                .clip(Corners.Pill)
                                .quietClick { if (!on) { haptics.select(); scope.launch { onSelect(i) } } },
                            contentAlignment = Alignment.Center,
                        ) { Txt(label, Type.Label, color = ink, upper = true, maxLines = 1) }
                    }
                },
            )
        },
    ) { bars, constraints ->
        // As wide as its choices, up to the room there is.
        val natural = bars[0].maxIntrinsicWidth(Constraints.Infinity)
        val wide = if (constraints.hasBoundedWidth) minOf(natural, constraints.maxWidth) else natural
        val bar = bars[0].measure(Constraints.fixedWidth(maxOf(wide, constraints.minWidth)))
        layout(bar.width, bar.height) { bar.place(0, 0) }
    }
}

private val SegmentTall = 36.dp
private val SegmentsInset = 4.dp
private val SegmentsApart = 2.dp

/** The room at a choice's sides: as they stand with room to spare, and the least and the most of it in a bar that's too full. */
private val SegmentSides = 14.dp
private val SegmentSidesLeast = 10.dp
private val SegmentSidesMost = 18.dp

/** The lit drop, then the choices in a row; the least width asked of it is the width that's seen. */
private object Segments : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val tall = SegmentTall.roundToPx()
        val apart = SegmentsApart.roundToPx()
        val words = measurables.drop(1).map { it.maxIntrinsicWidth(tall) }
        val sides = segmentSides(
            words, apart, room = constraints.minWidth, edge = constraints.minWidth + SegmentsInset.roundToPx(),
            usual = SegmentSides.roundToPx(), least = SegmentSidesLeast.roundToPx(), most = SegmentSidesMost.roundToPx(),
        )
        val keys = measurables.drop(1).mapIndexed { i, key -> key.measure(Constraints.fixed(words[i] + sides * 2, tall)) }
        val drop = measurables[0].measure(Constraints())
        return layout(maxOf(keys.sumOf { it.width } + apart * (keys.size - 1).coerceAtLeast(0), constraints.minWidth), tall) {
            drop.place(0, 0)
            var x = 0
            keys.forEach { it.place(x, 0); x += it.width + apart }
        }
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        val keys = measurables.drop(1)
        return keys.sumOf { it.maxIntrinsicWidth(SegmentTall.roundToPx()) + SegmentSides.roundToPx() * 2 } + SegmentsApart.roundToPx() * (keys.size - 1).coerceAtLeast(0)
    }
}

/**
 * How much room each choice has at its sides, in pixels, for [words] this wide standing [apart] in a [room],
 * the bar's own edge at [edge]: [usual] if they fit so; less, down to [least], if that makes them all fit;
 * and when they can't, whatever between [least] and [most] cuts the word at the edge nearest across its
 * middle. Pure, so it's tested.
 */
internal fun segmentSides(words: List<Int>, apart: Int, room: Int, edge: Int, usual: Int, least: Int, most: Int): Int {
    if (words.isEmpty()) return usual
    val alone = words.sum() + apart * (words.size - 1)
    if (alone + words.size * 2 * usual <= room) return usual
    val all = (room - alone) / (2 * words.size)
    if (all >= least) return all
    var best = usual
    var off = Float.MAX_VALUE
    for (sides in most downTo least) {
        var x = 0
        for (word in words) {
            val seen = (edge - x - sides).toFloat() / word
            if (seen > 0f && seen < 1f && abs(seen - 0.55f) < off) {
                off = abs(seen - 0.55f)
                best = sides
            }
            x += word + sides * 2 + apart
        }
    }
    return best
}

/** Whatever of a scrolled row is past either end goes out in the dark there; an end with nothing past it is as it is. */
private fun Modifier.goesOnPast(scroll: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = if (scroll.maxValue in 1 until Int.MAX_VALUE) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        val most = scroll.maxValue
        if (most !in 1 until Int.MAX_VALUE) return@drawWithContent
        val fade = 40.dp.toPx()
        val before = (scroll.value / fade).coerceIn(0f, 1f)
        val after = ((most - scroll.value) / fade).coerceIn(0f, 1f)
        if (before > 0f) drawRect(
            Brush.horizontalGradient(0f to Color.Black.copy(alpha = 1f - before), 1f to Color.Black, startX = 0f, endX = fade),
            size = Size(fade, size.height), blendMode = BlendMode.DstIn,
        )
        if (after > 0f) drawRect(
            Brush.horizontalGradient(0f to Color.Black, 1f to Color.Black.copy(alpha = 1f - after), startX = size.width - fade, endX = size.width),
            topLeft = Offset(size.width - fade, 0f), size = Size(fade, size.height), blendMode = BlendMode.DstIn,
        )
    }

/**
 * Rows grouped on one pane of the tab bar's glass (iOS's inset grouped list), with hairlines
 * between them. Given [frost], the glass lies over that picture, frosted (see [Frost]).
 */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, frost: Artwork? = null, content: @Composable ColumnScope.() -> Unit) {
    if (frost == null) {
        Column(modifier.fillMaxWidth().liquidGlass(Corners.Large, GlassWeight.Pane).padding(horizontal = 16.dp, vertical = 6.dp), content = content)
        return
    }
    Box(modifier.fillMaxWidth().clip(Corners.Large)) {
        Frost(frost, Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().liquidGlass(Corners.Large, GlassWeight.Control).padding(horizontal = 16.dp, vertical = 6.dp), content = content)
    }
}

@Composable
fun PanelDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 60.dp).height(0.5.dp).background(Ink.Hairline))
}

/**
 * A small label: a section's strapline, a fact about a page. Plain spaced capitals: glass is for what
 * can be touched, and a label in a capsule looked just like the key beside it.
 */
@Composable
fun Strapline(text: String, modifier: Modifier = Modifier, color: Color = Ink.Grey) =
    Txt(text, Type.Label, modifier, color = color, align = TextAlign.Center, upper = true)
