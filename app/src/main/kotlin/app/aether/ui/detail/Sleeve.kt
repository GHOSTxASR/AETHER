package app.aether.ui.detail

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.component.FingertipLight
import app.aether.core.designsystem.component.FolderCard
import app.aether.core.designsystem.component.FolderFile
import app.aether.core.designsystem.component.GlassButton
import app.aether.core.designsystem.component.GlassCircle
import app.aether.core.designsystem.component.Glyph
import app.aether.core.designsystem.component.Icon
import app.aether.core.designsystem.component.IconAction
import app.aether.core.designsystem.component.LocalHaptics
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.component.clock
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Sans
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.songCount
import app.aether.core.model.Artwork
import app.aether.core.model.Track
import app.aether.ui.LocalActions
import app.aether.core.designsystem.theme.Serif
import app.aether.core.designsystem.theme.separate
import app.aether.ui.folderHead
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.player.Downloads
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.LocalSongMarks
import app.aether.ui.common.rememberDerived
import app.aether.ui.common.rememberSongMark
import app.aether.core.designsystem.component.SongLine

/*
 * A playlist's page as a record's sleeve: the folder that was touched flies up and stays open and
 * large at the head of the page; the tracklist under it; the label's credit sits at the foot.
 */

/** How wide a folder stands at the head of its page. */
val FolderHeadWidth = 300.dp

/** The keys under a page's head: one size and one distance apart, on every page that has them. */
val HeadKey = 50.dp
val HeadKeysApart = 12.dp

/** The air under those keys, and under the order key when there is one. A tracklist's head keeps half as much again. */
val UnderKeys = 16.dp

/**
 * The folder held open at the head, where a folder that was touched lands, and the page's actions
 * under it. Its [files] are the first songs, or (before the list has loaded) what the folder showed.
 */
@Composable
fun SleeveHead(title: String, detail: String?, artwork: Artwork, files: List<FolderFile>, actions: @Composable () -> Unit) {
    Column(Modifier.separate().fillMaxWidth().padding(top = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FolderCard(
            title = title,
            detail = detail,
            artwork = artwork,
            files = files,
            onOpen = {},
            width = FolderHeadWidth,
            opened = true,
            modifier = Modifier.folderHead(),
        )
        Spacer(Modifier.height(28.dp))
        actions()
        Spacer(Modifier.height(UnderKeys))
    }
}

/**
 * Shuffle, play, keep it in the library (when it can be), and keep its songs on the phone. A playlist
 * or album says which one it is ([follows]): keeping it then keeps what's added to it later as well,
 * and the same key stops that. The keys have their songs from [ask], for an album whose songs are still
 * being found: they wait for them there.
 */
@Composable
fun SleeveActions(tracks: List<Track>, saved: Boolean?, onSave: (() -> Unit)?, follows: String? = null, keepKey: Boolean = true, third: (@Composable () -> Unit)? = null, last: (@Composable () -> Unit)? = null, ask: ((List<Track>) -> Unit) -> Unit = { it(tracks) }) {
    val actions = LocalActions.current
    val container = LocalContainer.current
    val marks = LocalSongMarks.current
    val allKept by rememberDerived(marks, tracks, keepKey) { keepKey && marks.allKept(tracks) }
    val following by container.settings.keptCollections.collectAsStateWithLifecycle()
    val followed = follows != null && follows in following
    val done = allKept || followed
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HeadKeysApart)) {
        GlassCircle(Glyph.Shuffle, "Shuffle", { ask { actions.shuffle(it) } }, size = HeadKey)
        GlassButton("Play", onClick = { ask { actions.play(it, 0) } })
        when {
            third != null -> third()
            saved != null && onSave != null -> GlassCircle(if (saved) Glyph.HeartFilled else Glyph.Heart, if (saved) "Saved" else "Save", onSave, size = HeadKey, lit = saved)
            else -> GlassCircle(Glyph.Plus, "Add to queue", { ask { actions.playback.addToQueue(it) } }, size = HeadKey)
        }
        if (keepKey) GlassCircle(
            if (done) Glyph.Check else Glyph.Download,
            when { followed -> "Keeping new songs. Stop"; allKept -> "Kept on this phone"; else -> "Keep on this phone" },
            {
                when {
                    followed -> {
                        container.keepSync.stop(follows!!)
                        actions.keep.note("New songs won't be kept")
                    }
                    else -> ask { songs ->
                        if (!allKept) container.downloads.keep(songs)
                        if (follows != null && songs.isNotEmpty()) {
                            container.keepSync.follow(follows, songs)
                            actions.keep.note("New songs will be kept on Wi-Fi")
                        }
                    }
                }
            },
            size = HeadKey,
            lit = done,
        )
        last?.invoke()
    }
}

private val CreditStyle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.W600, fontSize = 17.sp, lineHeight = 21.sp)
private val RowStyle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.W500, fontSize = 13.5.sp, lineHeight = 18.sp)
private val ByStyle = TextStyle(fontFamily = Serif, fontWeight = FontWeight.W400, fontSize = 14.5.sp, lineHeight = 18.sp)

/** How far the three dots' key reaches past the dots themselves: it's the dots that line up with the edge. */
private val DotsReach = 16.dp

/**
 * The tracklist: a head (Length, Tracklist), then each song with its length, a mark (pause on the one
 * that's playing), its name and who it's by, and a line between one song and the next. Touch to play
 * from there; hold, or touch the three dots, for the song's menu.
 *
 * Each song is its own piece of the page, made as it comes into view. [count] is how many may be made so
 * far, for a page that arrives with its list still being made. Give it an [onPlay] made outside the list:
 * one made inside is a new one each time the list grows, and every row already there is made again for it.
 * [head] off, the columns go unnamed, under a heading that already says what they are; [each] is put on every piece.
 * [lengths] is whether there's a column for them: a page with several lists says it once for all of them, so
 * that its songs' names all start on one edge. [fixed], the songs never change places, and each piece is
 * known by its place whatever song turns out to be there; [onMenu] is for a page with its own way to a song's menu.
 */
fun LazyListScope.sleeveTracks(
    tracks: List<Track>,
    keyPrefix: String,
    count: Int = tracks.size,
    artists: Boolean = true,
    head: Boolean = true,
    each: Modifier = Modifier,
    lengths: Boolean = tracks.any { it.durationMs != null },
    fixed: Boolean = false,
    onMenu: ((Int) -> Unit)? = null,
    onPlay: (Int) -> Unit,
) {
    if (tracks.isEmpty()) return
    if (head && lengths) item(key = "$keyPrefix:head", contentType = "tracklist") { Box(each) { SleeveHeader(Modifier.padding(top = UnderKeys / 2)) } }
    items(minOf(count, tracks.size), key = { i -> if (fixed) "$keyPrefix:$i" else "$keyPrefix:$i:${tracks[i].id}" }, contentType = { "song" }) { i ->
        Box(each) { SleeveRow(track = tracks[i], first = i == 0, lengths = lengths, artists = artists, onMenu = onMenu?.let { open -> { open(i) } }, onClick = { onPlay(i) }) }
    }
}

/** The tracklist's head, naming its two columns: Length, Tracklist. A source that gives no lengths has one, which says what it is by itself. */
@Composable
private fun SleeveHeader(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(bottom = 4.dp)) {
        Txt("Length", Type.Label, color = Ink.Dim, upper = true, modifier = Modifier.width(78.dp))
        Txt("Tracklist", Type.Label, color = Ink.Dim, upper = true)
    }
}

/**
 * A tracklist drawn whole, for the few songs that sit among a page's other things (an artist's best, the
 * last songs liked). A list that can be long is [sleeveTracks]: drawn whole, hundreds of songs were made in
 * the one frame it was opened on. Touch to play from there; hold for the menu.
 */
@Composable
fun SleeveList(tracks: List<Track>, playContext: List<Track> = tracks, alone: Boolean = false, artists: Boolean = true) {
    if (tracks.isEmpty()) return
    val lengths = tracks.any { it.durationMs != null }
    val actions = LocalActions.current
    Column(Modifier.fillMaxWidth()) {
        if (lengths) SleeveHeader()
        tracks.forEachIndexed { i, t ->
            SleeveRow(
                track = t,
                first = i == 0,
                lengths = lengths,
                artists = artists,
                // Alone, a song brings its own radio: what follows it is what's like it, not its neighbours in the list.
                onClick = { if (alone) actions.playRadio(t) else actions.play(playContext, playContext.indexOf(t).coerceAtLeast(0)) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SleeveRow(track: Track, first: Boolean, lengths: Boolean, artists: Boolean = true, onMenu: (() -> Unit)? = null, onClick: () -> Unit) {
    val haptics = LocalHaptics.current
    val actions = LocalActions.current
    val mark = rememberSongMark(track.id)
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = FingertipLight,
                onLongClick = { haptics.strong(); if (onMenu != null) onMenu() else actions.openMenu(track) },
                onClick = { haptics.select(); actions.touch(track, onClick) },
            )
            // Drawn with the row and not a piece of its own: a long list has one of these for every song.
            .drawBehind {
                if (!first) {
                    val inset = Space.edge.toPx()
                    drawLine(RowLine, Offset(inset, 0f), Offset(size.width - inset, 0f), strokeWidth = 0.5.dp.toPx())
                }
            }
            .padding(start = Space.edge, end = Space.edge - DotsReach),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A length nobody gave is a dash: the column holds, and nothing is guessed.
        if (lengths) Txt(track.durationMs?.let { clock(it) } ?: "\u2013", Type.Meta, color = if (track.durationMs != null) Ink.Dim else Ink.Faint, maxLines = 1, modifier = Modifier.width(56.dp))
        Icon(if (mark.sounding) Glyph.Pause else Glyph.Play, size = 10.dp, color = if (mark.current) Ink.White else Ink.Grey)
        Spacer(Modifier.width(12.dp))
        // The song first, and who it's by after it, each in its own voice as everywhere: the name in the
        // grotesk, who in the serif.
        SongLine(
            track.title,
            if (artists) track.artistLine else null,
            track.explicit,
            RowStyle,
            ByStyle,
            Modifier.weight(1f),
            color = if (mark.current) Ink.White else Ink.White.copy(alpha = if (track.available) 0.88f else 0.35f),
            quiet = if (track.available) Ink.Grey else Ink.Faint,
        )
        // Whether it's on the phone: the arrow of keeping, grey when it's kept, dim while it's coming down.
        when (mark.kept) {
            Downloads.Status.Kept -> Icon(Glyph.Download, Modifier.padding(start = 10.dp).semantics { contentDescription = "Kept on this phone" }, size = 12.dp, color = Ink.Grey)
            Downloads.Status.Keeping, Downloads.Status.Queued -> Icon(Glyph.Download, Modifier.padding(start = 10.dp), size = 12.dp, color = Ink.Dim)
            else -> Unit
        }
        IconAction(Glyph.More, "More", { if (onMenu != null) onMenu() else actions.openMenu(track) }, size = 16.dp, tint = Ink.Grey)
    }
}

/** The line between two songs: a little more than a hairline, so it's still there on a dim screen. */
private val RowLine = Ink.White.copy(alpha = 0.16f)

/** The label's credit at the foot of the sleeve: the cover small, the name, who made it, and its count and length. */
@Composable
fun SleeveLabel(artwork: Artwork, title: String, by: String?, tracks: List<Track>) {
    val total = tracks.sumOf { it.durationMs ?: 0L }
    val length = when {
        total <= 0 -> null
        total >= 3_600_000 -> "${total / 3_600_000} hr ${(total % 3_600_000) / 60_000} min"
        else -> "${total / 60_000} min"
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.edge).padding(top = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        TreatedArtwork(artwork, ArtTreatment.Cover, Modifier.size(64.dp).clip(Corners.Small), sizeHintPx = 200, blank = true)
        Spacer(Modifier.width(16.dp))
        Column {
            Txt(title, CreditStyle, maxLines = 2)
            if (!by.isNullOrBlank()) Txt(by, Type.Body, color = Ink.Grey, maxLines = 1)
            Txt(listOfNotNull(songCount(tracks.size), length).joinToString("  ·  "), Type.Label, color = Ink.Dim, upper = true, maxLines = 1)
        }
    }
}
