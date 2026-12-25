package app.aether.core.designsystem.component

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.theme.Ink
import app.aether.core.model.tailStart
import app.aether.core.model.withoutEmoji
import kotlin.math.roundToInt
import kotlin.math.ceil

/**
 * A song on one line: its [name], who it's [by] in the serif, and the explicit mark last, so that in a list
 * every name starts on the same edge. When it doesn't all fit, what's in brackets after the name gives way
 * first, then who it's by, down to a quarter of the line; past that it's the name that's cut, since a song
 * in a list of many people's is known by both.
 */
@Composable
fun SongLine(
    name: String,
    by: String?,
    explicit: Boolean,
    style: TextStyle,
    byStyle: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Ink.White,
    quiet: Color = Ink.Grey,
) {
    val shown = remember(name) { name.withoutEmoji() }
    val at = remember(shown) { shown.tailStart() }
    val maker = remember(by) { by?.withoutEmoji()?.takeIf { it.isNotBlank() } }
    val side = markSide(style)
    // Where the name's letters end. Cut off, they stop short of the room they had by up to a letter, and what
    // follows would stand a little further off in one line than in the next.
    val end = remember { FloatArray(1) }
    Layout(
        content = {
            BasicText(
                remember(shown, at) { shown.substring(0, at).trimEnd() },
                style = style.copy(color = color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { end[0] = it.getLineRight(0) - it.getLineLeft(0) },
            )
            if (at < shown.length) BasicText(remember(shown, at) { shown.substring(at).trim() }, style = style.copy(color = quiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (maker != null) BasicText(maker, style = byStyle.copy(color = quiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (explicit) ExplicitMark(side, color = quiet)
        },
        modifier = modifier,
    ) { parts, constraints ->
        var i = 1
        val aside = if (at < shown.length) parts[i++] else null
        val who = if (maker != null) parts[i++] else null
        val mark = if (explicit) parts[i].measure(Constraints()) else null
        val space = NameToAside.roundToPx()
        val apart = NameToMaker.roundToPx()
        val beforeMark = MarkGap.roundToPx()
        val whole = if (constraints.hasBoundedWidth) constraints.maxWidth else Constraints.Infinity
        val line = if (whole == Constraints.Infinity) whole else (whole - (mark?.let { it.width + beforeMark } ?: 0)).coerceAtLeast(0)
        val uncut = parts[0].maxIntrinsicWidth(Constraints.Infinity)
        val shares = LineShares.of(
            line = if (line == Constraints.Infinity) Int.MAX_VALUE / 2 else line,
            name = uncut,
            aside = aside?.maxIntrinsicWidth(Constraints.Infinity) ?: 0,
            maker = who?.maxIntrinsicWidth(Constraints.Infinity) ?: 0,
            space = space,
            apart = apart,
            leastAside = LeastAside.roundToPx(),
        )
        val words = parts[0].measure(Constraints(maxWidth = shares.name))
        val letters = if (uncut > shares.name && end[0] > 0f) ceil(end[0]).toInt().coerceAtMost(words.width) else words.width
        val brackets = if (shares.aside > 0) aside?.measure(Constraints(maxWidth = shares.aside)) else null
        val by = if (shares.maker > 0) who?.measure(Constraints(maxWidth = shares.maker + words.width - letters)) else null

        val base = listOfNotNull(words, brackets, by).maxOf { it.baseline() }
        val markTop = mark?.let { (base - style.fontSize.toPx() * MontserratCap / 2f - it.height / 2f).roundToInt() } ?: 0
        val height = maxOf(listOfNotNull(words, brackets, by).maxOf { base - it.baseline() + it.height }, mark?.let { markTop + it.height } ?: 0)
        val wide = letters + (brackets?.let { space + it.width } ?: 0) + (by?.let { apart + it.width } ?: 0) + (mark?.let { beforeMark + it.width } ?: 0)
        layout(wide.coerceIn(constraints.minWidth, constraints.maxWidth), height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var x = 0
            words.placeRelative(x, base - words.baseline())
            x += letters
            brackets?.let {
                x += space
                it.placeRelative(x, base - it.baseline())
                x += it.width
            }
            by?.let {
                x += apart
                it.placeRelative(x, base - it.baseline())
                x += it.width
            }
            mark?.placeRelative(x + beforeMark, markTop)
        }
    }
}

/** How much of a [SongLine] its name, its brackets and its maker get, in pixels; no room, and the brackets are left out. Pure, so it's tested without a screen. */
internal class LineShares(val name: Int, val aside: Int, val maker: Int) {
    companion object {
        /**
         * How a [line] is shared by a name [name] wide, its brackets and whoever made it: they're owed a share of
         * it before the brackets have any, and a smaller one before the name has it all. [space] is before the
         * brackets, [apart] before the maker.
         */
        fun of(line: Int, name: Int, aside: Int, maker: Int, space: Int, apart: Int, leastAside: Int): LineShares {
            val kept = if (maker == 0) 0 else apart + minOf(maker, (line * MakersLeast).roundToInt())
            val words = minOf(name, (line - kept).coerceAtLeast(0))
            var left = line - words
            val owed = if (maker == 0) 0 else apart + minOf(maker, (line * MakersShare).roundToInt())
            val asideRoom = left - space - owed
            val brackets = if (aside > 0 && asideRoom >= minOf(aside, leastAside)) minOf(aside, asideRoom) else 0
            if (brackets > 0) left -= space + brackets
            return LineShares(words, brackets, if (maker > 0) minOf(maker, (left - apart).coerceAtLeast(0)) else 0)
        }
    }
}

private fun androidx.compose.ui.layout.Placeable.baseline(): Int = this[FirstBaseline].takeIf { it != AlignmentLine.Unspecified } ?: height

/** The word space between a name and its brackets, and what stands between a song and who made it. */
private val NameToAside = 4.dp
private val NameToMaker = 10.dp

/** The share of the line kept for who made it while the brackets still have any, and the least they have beside the longest name. */
private const val MakersShare = 0.34f
private const val MakersLeast = 0.26f

/** Less room than this and the brackets aren't worth starting. */
private val LeastAside = 40.dp
