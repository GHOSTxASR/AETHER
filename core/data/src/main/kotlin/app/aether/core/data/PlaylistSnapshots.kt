package app.aether.core.data

import android.content.Context
import app.aether.core.model.MediaId
import app.aether.core.model.Playlist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * Which songs a playlist from the catalogue holds, as last seen online, kept on the phone so that its
 * kept songs can be found without a connection (the songs themselves are with the kept files).
 * [Snapshot.keptFrom] marks a playlist some of whose songs were kept from its page: it belongs in the
 * Library as much as one that was saved.
 *
 * It's read off the main thread as the app starts, and is empty until then.
 */
class PlaylistSnapshots(context: Context) {
    /** [keptAt]: when songs were first kept from it, which is when it came into the library (0 if before that was noted). */
    data class Snapshot(val playlist: Playlist, val songs: List<MediaId>, val keptFrom: Boolean, val keptAt: Long = 0)

    private val file = File(context.filesDir, "playlist-snapshots.json")
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _all = MutableStateFlow<Map<MediaId, Snapshot>>(emptyMap())
    val all: StateFlow<Map<MediaId, Snapshot>> = _all.asStateFlow()

    init {
        io.launch {
            val stored = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
            val before = stored?.let(::snapshotsFrom).orEmpty()
            _all.update { seen -> joined(before, seen) }
            // Nothing is written until what was there has been read. Then each change once it has settled: a
            // page's songs come in several goes, and writing waits until the page has long since landed.
            var written = before.takeUnless { stored != null && isOldForm(stored) }
            _all.collectLatest { now ->
                if (now == written) return@collectLatest
                delay(SETTLES_MS)
                runCatching { write(now) }.onSuccess { written = now }
            }
        }
    }

    /** [playlist] as just loaded: its [songs] so far (a long one adds pages as they come). */
    fun seen(playlist: Playlist, songs: List<MediaId>) = _all.update { all ->
        val before = all[playlist.id]
        if (before != null && before.songs == songs && before.playlist == playlist) all
        else all + (playlist.id to Snapshot(playlist, songs, before?.keptFrom ?: false, before?.keptAt ?: 0))
    }

    /** Songs of [id] were kept from its page. */
    fun keptFrom(id: MediaId) = _all.update { all ->
        val before = all[id]
        if (before == null || before.keptFrom) all
        else all + (id to before.copy(keptFrom = true, keptAt = System.currentTimeMillis()))
    }

    private fun write(all: Map<MediaId, Snapshot>) {
        val part = File(file.parentFile, file.name + ".tmp")
        part.writeText(snapshotsJson(all))
        part.renameTo(file)
    }

    private companion object {
        const val SETTLES_MS = 1_500L
    }
}

/**
 * A snapshot as it's kept. Until 3.1.1 it held every song whole, [tracks], each as JSON of its own: two
 * megabytes for thirty playlists, read before the first screen could show. Its songs' [ids] are all it needs.
 */
@Serializable
private data class SnapshotDto(
    val playlist: String,
    val ids: List<String>? = null,
    val tracks: List<String>? = null,
    val keptFrom: Boolean = false,
    val keptAt: Long = 0,
)

/** A song of the old form, for its id alone. */
@Serializable
private data class IdDto(val id: String)

private val SnapshotList = ListSerializer(SnapshotDto.serializer())

/** What was kept, whichever form it's in; nothing at all if it can't be read. */
internal fun snapshotsFrom(json: String): Map<MediaId, PlaylistSnapshots.Snapshot> =
    runCatching { storeJson.decodeFromString(SnapshotList, json) }.getOrDefault(emptyList()).mapNotNull { d ->
        val playlist = playlistFromJson(d.playlist) ?: return@mapNotNull null
        val songs = d.ids?.map(::MediaId)
            ?: d.tracks.orEmpty().mapNotNull { t -> runCatching { MediaId(storeJson.decodeFromString(IdDto.serializer(), t).id) }.getOrNull() }
        playlist.id to PlaylistSnapshots.Snapshot(playlist, songs, d.keptFrom, d.keptAt)
    }.toMap()

internal fun snapshotsJson(all: Map<MediaId, PlaylistSnapshots.Snapshot>): String =
    storeJson.encodeToString(SnapshotList, all.values.map { s -> SnapshotDto(s.playlist.toSavedJson(), ids = s.songs.map { it.value }, keptFrom = s.keptFrom, keptAt = s.keptAt) })

/** Whether [json] still holds whole songs: it's written again in the new form at once. */
private fun isOldForm(json: String) = json.contains("\"tracks\":[")

/**
 * What was kept from before, and what has been [seen] since the app started (a page opened before the
 * file was read): the newer songs, with neither side's mark of having been kept from lost.
 */
internal fun joined(before: Map<MediaId, PlaylistSnapshots.Snapshot>, seen: Map<MediaId, PlaylistSnapshots.Snapshot>): Map<MediaId, PlaylistSnapshots.Snapshot> =
    if (seen.isEmpty()) before
    else before + seen.mapValues { (id, now) ->
        val was = before[id] ?: return@mapValues now
        now.copy(keptFrom = now.keptFrom || was.keptFrom, keptAt = if (was.keptFrom) was.keptAt else now.keptAt)
    }
