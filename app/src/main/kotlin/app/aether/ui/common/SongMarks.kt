package app.aether.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.Container
import app.aether.core.model.MediaId
import app.aether.core.model.PlaybackState
import app.aether.core.model.Track
import app.aether.player.Downloads

/** What a row says of its song besides its name: whether it's the one on, whether it's sounding, and whether it's on the phone. */
@Immutable
data class SongMark(val current: Boolean, val sounding: Boolean, val kept: Downloads.Status?)

/**
 * What's playing and what's kept, for the rows that mark it. A row asks for its own song's mark alone
 * ([rememberSongMark]), so it's made again only when there's something new to say about that song. Read by
 * the pages for their rows, a song starting, or each second of a download, made every page and every row
 * on it over again, in all four rooms, seen or not.
 */
@Stable
class SongMarks(private val playback: State<PlaybackState>, private val downloads: State<Map<MediaId, Downloads.Entry>>) {
    fun of(id: MediaId): SongMark {
        val on = playback.value
        val current = on.current?.id == id
        return SongMark(current, current && on.isPlaying, downloads.value[id]?.status)
    }

    /** Whether every one of [tracks] is whole on the phone. */
    fun allKept(tracks: List<Track>): Boolean = tracks.isNotEmpty() && downloads.value.let { all -> tracks.all { all[it.id]?.status == Downloads.Status.Kept } }
}

val LocalSongMarks = staticCompositionLocalOf<SongMarks> { error("No song marks") }

@Composable
fun rememberSongMarks(container: Container): SongMarks {
    val playback = container.playback.state.collectAsStateWithLifecycle()
    val downloads = container.downloads.entries.collectAsStateWithLifecycle()
    return remember(playback, downloads) { SongMarks(playback, downloads) }
}

/** [id]'s mark, for the row that calls it. */
@Composable
fun rememberSongMark(id: MediaId): SongMark {
    val marks = LocalSongMarks.current
    return remember(marks, id) { derivedStateOf { marks.of(id) } }.value
}

/**
 * Worked out from other state when it's read, and only new when it comes out different: a list made from
 * the downloads, say, that's the same list while they're only getting further along.
 */
@Composable
fun <T> rememberDerived(vararg keys: Any?, work: () -> T): State<T> = remember(*keys) { derivedStateOf(structuralEqualityPolicy(), work) }
