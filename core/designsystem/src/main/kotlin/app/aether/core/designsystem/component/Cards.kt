package app.aether.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.glass.translucent
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.retainedClip
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.Album
import app.aether.core.model.Artist
import app.aether.core.model.MediaKind
import app.aether.core.model.Podcast
import app.aether.core.model.Track
import app.aether.core.model.Artwork
import app.aether.core.model.tailStart
import app.aether.core.model.withoutEmoji
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import app.aether.core.designsystem.art.PrintFilter
import app.aether.core.designsystem.art.arrival
import app.aether.core.designsystem.art.rememberPictureState
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.theme.Motion
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/** A tap with no ink ripple: AETHER answers touch with light where the finger is ([FingertipLight]). */
@Composable
fun Modifier.quietClick(onClick: () -> Unit): Modifier {
    val haptics = LocalHaptics.current
    return this.clickable(interactionSource = remember { MutableInteractionSource() }, indication = FingertipLight) { haptics.select(); onClick() }
}

/**
 * A track as a row: a small picture, the title in the serif, the artist in the grotesk, and its
 * length. [index] numbers album tracks instead of a picture. [playing] lights the title.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
    playing: Boolean = false,
    treatment: ArtTreatment = ArtTreatment.Cover,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val haptics = LocalHaptics.current
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = FingertipLight,
                onLongClick = onLongClick?.let { { haptics.strong(); it() } },
                onClick = { haptics.select(); onClick() },
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Txt(index.toString().padStart(2, '0'), Type.Meta, color = if (playing) Ink.White else Ink.Dim, modifier = Modifier.width(34.dp))
        } else {
            TreatedArtwork(track.artwork, treatment, Modifier.size(46.dp).clip(Corners.Small), sizeHintPx = 160, blank = true)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            CaptionName(track.title, color = if (track.available) Ink.White else Ink.Faint)
            val second = buildList {
                if (track.kind == MediaKind.MUSIC_VIDEO || track.kind == MediaKind.VIDEO) add("Video")
                if (track.artists.isNotEmpty()) add(track.artistLine)
                track.plays?.let { add(it) }
            }.joinToString("  ·  ")
            val quiet = if (!track.available) Ink.Faint else if (playing) Ink.White.copy(alpha = 0.8f) else Ink.Grey
            if (second.isNotEmpty() || track.explicit) MarkedLine(second, track.explicit, Type.Meta, color = quiet, markColor = quiet)
        }
        if (trailing != null) trailing() else track.durationMs?.let { Txt(clock(it), Type.Meta, color = Ink.Dim, modifier = Modifier.padding(start = 12.dp)) }
    }
}

/** How a card's words are set and spaced: on a shelf, and on the small cards that stand in numbers. */
private class Setting(val title: TextStyle, val line: TextStyle, val above: Dp, val between: Dp, val foot: Dp)

private val Full = Setting(Type.TitleSmall, Type.Meta, above = 10.dp, between = 2.dp, foot = 10.dp)
private val Small = Setting(
    Type.TitleSmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
    Type.Meta.copy(fontSize = 13.sp, lineHeight = 17.sp),
    above = 8.dp, between = 1.dp, foot = 8.dp,
)

/** A card on a shelf, and one of the small ones. Every shelf uses these two, so every shelf lines up. */
val CardWidth = 150.dp
val SmallCardWidth = 113.dp

/** The words stand this much in from the cover's edge: under where its rounded corner comes straight. */
private val WordsIn = 2.dp

/**
 * A sleeve: a piece of matte board ([Boards]) with a cover set into it and what it is beneath, always on the
 * same lines. The name gets two lines and its artist follows it wherever it ends; the room a short name
 * doesn't need is left at the foot, so cards side by side are one height and their words start level. What's
 * in brackets after a name is grey: the name is read first. A cover throws a little of its light on the
 * board under it, in grey. With no cover there's a blank record, or for an artist, their [initial].
 *
 * It's kept as one picture, board, cover and words, with no layers inside: scrolled, it costs one quad. It
 * gives a little under the finger, and is held for the menu ([onHold]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Sleeve(
    artwork: Artwork,
    px: Int,
    title: String,
    line: String,
    onClick: () -> Unit,
    modifier: Modifier,
    width: Dp,
    setting: Setting = Full,
    ratio: Float = 1f,
    filter: ColorFilter? = null,
    explicit: Boolean = false,
    current: Boolean = false,
    sounding: Boolean = false,
    initial: String? = null,
    onHold: (() -> Unit)? = null,
) {
    val haptics = LocalHaptics.current
    val picture = rememberPictureState(artwork.url(px), px)
    val shown = picture.arrival()
    val light = rememberPictureState(artwork.url(CoverLight.PX), CoverLight.PX, transformation = CoverLight)
    val lit = light.arrival()
    val missing = artwork.isEmpty || picture.missing
    val playing = animateFloatAsState(if (current) 1f else 0f, Motion.fluid(0.5f, 1f), label = "playing")
    val touch = remember { MutableInteractionSource() }
    val give = touch.give()
    Column(
        modifier
            .width(width)
            .retainedClip(Corners.Sleeve) { 1f - Give * give.value }
            .drawWithCache {
                val inset = Corners.SleeveInset.toPx()
                val wide = size.width - inset * 2f
                val place = Rect(inset, inset, inset + wide, inset + wide / ratio)
                val hole = outline(Corners.SleeveArtwork, place)
                val board = Boards.of(this, place)
                val cover = picture.bitmap?.let { filling(it, place) }
                val glow = light.bitmap
                val reach = (wide * LightReach).toInt()
                val glowAt = IntOffset(0, place.bottom.toInt() - reach)
                val glowSize = IntSize(size.width.toInt(), reach * 2)
                val edge = edgeOf(Corners.Sleeve)
                val blank = missing && initial == null
                onDrawBehind {
                    drawRect(Color.Black)
                    drawImage(board, colorFilter = WhiteLight)
                    if (glow != null) {
                        drawImage(glow, IntOffset.Zero, IntSize(glow.width, glow.height), glowAt, glowSize, alpha = LightStrength * lit(), blendMode = BlendMode.Plus, filterQuality = FilterQuality.Low)
                    }
                    val there = if (cover == null) 0f else shown()
                    if (there < 1f) {
                        if (blank) drawBlankRecord(place, hole) else drawPath(hole, Color.Black)
                    }
                    if (cover != null) drawPath(hole, cover, alpha = there, colorFilter = filter)
                    drawLitEdge(edge, playing.value)
                }
            }
            .combinedClickable(
                interactionSource = touch,
                indication = FingertipLight,
                onLongClickLabel = if (onHold != null) "Menu" else null,
                onLongClick = onHold?.let { { haptics.strong(); it() } },
                onClick = { haptics.select(); onClick() },
            )
            .padding(start = Corners.SleeveInset, top = Corners.SleeveInset, end = Corners.SleeveInset, bottom = setting.foot),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio), contentAlignment = Alignment.Center) {
            if (missing && initial != null) Txt(initial, InitialStyle, color = Ink.Dim)
        }
        val room = width - (Corners.SleeveInset + WordsIn) * 2
        // One height whatever the words: two lines of a name and one beneath.
        val tall = setting.words()
        Column(Modifier.padding(start = WordsIn, end = WordsIn, top = setting.above).stands(tall)) {
            CaptionName(title, wordsThatFit(title, setting.title, room), maxLines = 2)
            Spacer(Modifier.height(setting.between))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { MarkedLine(line, explicit, setting.line, color = Ink.Grey, maxLines = 1) }
                if (current) PlayingBars(sounding, Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** The height of a card's words: two lines of a name and one beneath. */
@Composable
private fun Setting.words(): Dp = with(LocalDensity.current) { (title.lineHeight * 2).toDp() + line.lineHeight.toDp() } + between

/** As tall as this whatever its words: some scripts' letters ask for a little more than their line, and one card can't be taller than the next. */
private fun Modifier.stands(tall: Dp) = layout { words, constraints ->
    val set = words.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(set.width, tall.roundToPx()) { set.place(0, 0) }
}

/** How tall a card stands on a shelf, to the pixel; [wide], a video's. */
@Composable
fun cardHeight(wide: Boolean = false): Dp {
    val words = Full.words()
    return with(LocalDensity.current) {
        val cover = (if (wide) CardWidth * 1.45f else CardWidth).roundToPx() - Corners.SleeveInset.roundToPx() * 2
        (Corners.SleeveInset.roundToPx() + (cover / if (wide) 16f / 9f else 1f).roundToInt() + Full.above.roundToPx() + words.roundToPx() + Full.foot.roundToPx()).toDp()
    }
}

/** How much smaller a card is with a finger on it, how far a cover's light reaches as a part of its width, and how strong it is. */
private const val Give = 0.028f
private const val LightReach = 0.46f
private const val LightStrength = 0.17f

/** The board is kept as light alone: this is what it's drawn in. */
private val WhiteLight = ColorFilter.tint(Color.White)

private val InitialStyle = Type.Display.copy(fontSize = 58.sp, lineHeight = 64.sp)

/** A name on a card: in white, with what's said of it in brackets at its end in grey. */
@Composable
fun CaptionName(name: String, style: TextStyle = Type.TitleSmall, modifier: Modifier = Modifier, maxLines: Int = 1, color: Color = Ink.White) {
    val words = remember(name) {
        val shown = name.withoutEmoji()
        val at = shown.tailStart()
        buildAnnotatedString {
            append(shown.substring(0, at).uppercase())
            if (at < shown.length) withStyle(TailStyle) { append(shown.substring(at).uppercase()) }
        }
    }
    BasicText(words, style = remember(style) { style.copy(textAlign = TextAlign.Start) }.copy(color = color), modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

private val TailStyle = SpanStyle(color = Ink.Grey, fontWeight = FontWeight.W500)

/**
 * [style], or a little smaller when [name] has a word too wide for [room]: a name is broken between its
 * words and never inside one. Only the words that are seen count: one past the second line, cut off with
 * the rest, doesn't make the name small. Measured only when it could be (no capital is wider than its size
 * and a fifth).
 */
@Composable
internal fun wordsThatFit(name: String, style: TextStyle, room: Dp): TextStyle {
    val density = LocalDensity.current
    val roomPx = with(density) { room.toPx() }
    val longest = remember(name) { name.split(' ').maxOf { it.length } }
    if (longest * with(density) { style.fontSize.toPx() } * 1.2f <= roomPx) return style
    val measurer = rememberTextMeasurer(1)
    return remember(name, style, roomPx) {
        val all = name.withoutEmoji().uppercase()
        val set = measurer.measure(all, style, constraints = Constraints(maxWidth = roomPx.toInt().coerceAtLeast(1)))
        val seen = if (set.lineCount <= 2) all else {
            val end = set.getLineEnd(1)
            if (all[end - 1].isWhitespace()) all.substring(0, end) else all.indexOf(' ', end).let { if (it < 0) all else all.substring(0, it) }
        }
        val least = measurer.measure(seen, style).multiParagraph.minIntrinsicWidth
        if (least <= roomPx) style
        else {
            val k = (roomPx / least * 0.985f).coerceAtLeast(0.74f)
            style.copy(fontSize = style.fontSize * k)
        }
    }
}

/** The mark of the card that's on: three bars, standing while it sounds and down while it's paused. */
@Composable
private fun PlayingBars(sounding: Boolean, modifier: Modifier = Modifier) {
    val up = animateFloatAsState(if (sounding) 1f else 0f, Motion.bouncy(), label = "bars")
    Canvas(modifier.size(10.dp).semantics { contentDescription = if (sounding) "Playing" else "Paused" }) {
        val thick = 2.dp.toPx()
        val gap = (size.width - thick * 3f) / 2f
        BarHeights.forEachIndexed { i, tall ->
            val h = size.height * (0.22f + (tall - 0.22f) * up.value).coerceIn(0.1f, 1f)
            drawRoundRect(Color.White, Offset(i * (thick + gap), size.height - h), Size(thick, h), CornerRadius(thick / 2f))
        }
    }
}

private val BarHeights = floatArrayOf(0.55f, 1f, 0.72f)

/**
 * How far something has given under a finger, 0 to 1, on springs: in quickly, and out with a little life. A
 * touch too short to be seen still goes in before it comes back, as its light does ([FingertipLight]).
 */
@Composable
fun InteractionSource.give(): State<Float> {
    val given = remember(this) { Animatable(0f) }
    if (!LocalReduceMotion.current) LaunchedEffect(this) {
        interactions.collectLatest { touch ->
            when (touch) {
                is PressInteraction.Press -> given.animateTo(1f, Motion.fluid(0.26f, 1f))
                is PressInteraction.Release -> {
                    if (given.value < 0.7f) given.animateTo(0.7f, Motion.fluid(0.16f, 1f))
                    given.animateTo(0f, Motion.fluid(0.42f, 0.7f))
                }
                is PressInteraction.Cancel -> given.animateTo(0f, Motion.fluid(0.42f, 1f))
            }
        }
    }
    return given.asState()
}

/** An album as a card. */
@Composable
fun AlbumCard(album: Album, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = CardWidth, onHold: (() -> Unit)? = null) =
    Sleeve(album.artwork, 450, album.title, album.subtitle?.replace(" • ", "  ·  ") ?: album.artists.joinToString { it.name }, onClick, modifier, width, explicit = album.explicit, onHold = onHold)

@Composable
fun PodcastCard(podcast: Podcast, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = CardWidth) =
    Sleeve(podcast.artwork, 450, podcast.title, podcast.author.orEmpty(), onClick, modifier, width)

/**
 * A track as a card: square for songs, 16:9 and half as wide again for videos and episodes ([wide]), and
 * [small] where many stand together. [current] when it's the one that's on, [sounding] while it plays.
 */
@Composable
fun TrackCard(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    wide: Boolean = false,
    small: Boolean = false,
    current: Boolean = false,
    sounding: Boolean = false,
    onHold: (() -> Unit)? = null,
) = Sleeve(
    track.artwork, 480, track.title, track.artistLine, onClick, modifier,
    width = width ?: if (small) SmallCardWidth else if (wide) CardWidth * 1.45f else CardWidth,
    setting = if (small) Small else Full,
    ratio = if (wide) 16f / 9f else 1f,
    explicit = track.explicit,
    current = current,
    sounding = sounding,
    onHold = onHold,
)

/** An artist as a card: their portrait as a print, or their initial, and their name beneath. */
@Composable
fun ArtistCard(artist: Artist, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = CardWidth) =
    Sleeve(
        artist.artwork, 400, artist.name, artist.subtitle.orEmpty(), onClick, modifier, width,
        filter = PrintFilter,
        initial = remember(artist.name) { artist.name.withoutEmoji().firstOrNull(Char::isLetterOrDigit)?.uppercase() ?: "" },
    )

/**
 * A mood, a genre, a way in: its name on the same board as the cards, with a photograph, without colour,
 * coming up out of the board at the right. Its edge is lit as theirs are, so the name inside it stands in
 * from an edge that can be seen, and the tile itself is on the page's line.
 */
@Composable
fun LinkTile(title: String, picture: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val photo = rememberPictureState(picture, TilePicturePx)
    val shown = photo.arrival()
    val touch = remember { MutableInteractionSource() }
    val give = touch.give()
    val haptics = LocalHaptics.current
    Box(
        modifier
            .aspectRatio(1.16f)
            .retainedClip(Corners.Sleeve) { 1f - Give * give.value }
            .drawWithCache {
                val board = Boards.of(this, null, edge = false)
                // The picture stands at the right, all of the tile's height, and fades into the board on the left and at the foot.
                val place = Rect(size.width * 0.2f, 0f, size.width, size.height)
                val print = photo.bitmap?.let { filling(it, place) }
                val fromLeft = Brush.horizontalGradient(*TileFade, startX = place.left, endX = place.right)
                val fromFoot = Brush.verticalGradient(0.5f to Color.Black, 1f to Color.Black.copy(alpha = 0.25f))
                val edge = edgeOf(Corners.Sleeve)
                onDrawBehind {
                    if (print != null) {
                        drawRect(print, place.topLeft, place.size, alpha = shown())
                        // Taken out of the picture itself, before there's anything behind it.
                        drawRect(fromLeft, blendMode = BlendMode.DstIn)
                        drawRect(fromFoot, blendMode = BlendMode.DstIn)
                    }
                    drawImage(board, colorFilter = WhiteLight, blendMode = BlendMode.DstOver)
                    drawRect(Color.Black, blendMode = BlendMode.DstOver)
                    drawPath(edge, TileEdge, style = Stroke(1.dp.toPx()))
                }
            }
            .combinedClickable(interactionSource = touch, indication = FingertipLight, onClick = { haptics.select(); onClick() }),
    ) {
        Txt(title, Type.TitleSmall, maxLines = 3, modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(0.84f).padding(start = 14.dp, bottom = 13.dp))
    }
}

/** What a tile's picture is asked for at: the same picture everywhere, kept in memory once. */
private const val TilePicturePx = 420

/** How much of the picture there is, from its left edge to its right. */
private val TileFade = arrayOf(
    0f to Color.Transparent,
    0.14f to Color.Black.copy(alpha = 0.10f),
    0.32f to Color.Black.copy(alpha = 0.42f),
    0.55f to Color.Black.copy(alpha = 0.76f),
    0.85f to Color.Black.copy(alpha = 0.96f),
    1f to Color.Black,
)

private val TileEdge = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.24f), 0.35f to Color.White.copy(alpha = 0.09f), 1f to Color.White.copy(alpha = 0.05f))

/** A block standing in for content that is still loading: black, with a hairline. */
@Composable
fun Skeleton(modifier: Modifier) {
    Box(modifier.translucent(Corners.Medium))
}

/**
 * A section's name, on the page's line, and the way to all of it. The key stands with the name's last line,
 * whatever is above it and however many lines it takes; the name wraps before it.
 */
@Composable
fun SectionHeading(title: String, modifier: Modifier = Modifier, strapline: String? = null, onMore: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = Space.edge)) {
        if (!strapline.isNullOrBlank()) {
            Txt(strapline, Type.Label, color = Ink.Grey, upper = true)
            Spacer(Modifier.height(6.dp))
        }
        Row(Modifier.fillMaxWidth()) {
            Txt(title, Type.Display, maxLines = 2, modifier = Modifier.weight(1f).alignBy(LastBaseline).semantics { heading() })
            if (onMore != null) {
                Spacer(Modifier.width(12.dp))
                val middle = with(LocalDensity.current) { HeadingMiddle.roundToPx() }
                // Its middle on the middle of the name's small letters and capitals, not on its line's box.
                GlassPill("See all", Modifier.alignBy { it.measuredHeight / 2 + middle }, trailingIcon = Glyph.Forward, onClick = onMore, small = true)
            }
        }
    }
}

/** How far above a heading's baseline the middle of its letters is. */
private val HeadingMiddle = 8.dp

/** A message where content would be: why, and what to do. */
@Composable
fun Notice(title: String, body: String?, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Txt(title, Type.Display, align = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(10.dp))
            Txt(body, Type.Body, color = Ink.Grey, align = TextAlign.Center)
        }
        if (action != null && onAction != null) {
            Spacer(Modifier.height(22.dp))
            GlassPill(action, onClick = onAction)
        }
    }
}

/** Full-width centre for a loader. */
@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { GridDots() }
}

/** The room's darkness rising from below, so text over a picture always reads. */
fun Modifier.fadeToBlack(from: Float = 0.45f): Modifier = this.background(
    Brush.verticalGradient(from to Color.Transparent, 1f to Color.Black),
)

@Composable
fun FillBlack(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize().background(Ink.Black))
