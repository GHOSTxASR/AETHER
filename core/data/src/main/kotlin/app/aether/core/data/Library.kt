package app.aether.core.data

import java.util.concurrent.ConcurrentHashMap

import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers

import app.aether.core.data.db.AetherDatabase
import app.aether.core.data.db.FolderRow
import app.aether.core.data.db.HistoryRow
import app.aether.core.data.db.LibraryDao
import app.aether.core.data.db.LikedRow
import app.aether.core.data.db.PlaylistDao
import app.aether.core.data.db.PlaylistEntryRow
import app.aether.core.data.db.PlaylistRow
import app.aether.core.data.db.PlaylistSummary
import app.aether.core.data.db.QueueDao
import app.aether.core.data.db.QueueItemRow
import app.aether.core.data.db.QueueStateRow
import app.aether.core.data.db.SavedRow
import app.aether.core.data.db.SearchRow
import app.aether.core.data.db.TrackRow
import app.aether.core.model.Album
import app.aether.core.model.Artist
import app.aether.core.model.MediaId
import app.aether.core.model.PlayRecorder
import app.aether.core.model.Playlist
import app.aether.core.model.QueueStore
import app.aether.core.model.RepeatMode
import app.aether.core.model.SavedQueue
import app.aether.core.model.Track
import androidx.room3.withWriteTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A playlist the listener made, as the library shows it. */
data class LocalPlaylist(
    val id: Long,
    val title: String,
    val description: String?,
    val artworkUri: String?,
    val folderId: Long?,
    val count: Int,
    /** When its songs, name or picture last changed. */
    val updatedAt: Long,
    /** When it was made. */
    val createdAt: Long,
    /** The first few songs, for the folder's face and its peeking files. */
    val preview: List<Track>,
)

data class PlaylistEntry(val entryId: Long, val track: Track)

data class Folder(val id: Long, val name: String)

data class Played(val at: Long, val track: Track)

/**
 * Everything the listener keeps: liked songs, saved albums and artists, their playlists and
 * folders, what they've played and searched. Every write is local first; nothing here talks to a
 * source.
 *
 * The database asks every question about songs over again each time any song is written, whatever the
 * answer. So what's read here is compared before it's unpacked (an answer that came out the same goes no
 * further), it's unpacked off the main thread, and a song is only written when something about it is new.
 */
class Library internal constructor(
    private val dao: LibraryDao,
    private val lists: PlaylistDao,
    private val transaction: suspend (suspend () -> Unit) -> Unit,
    private val now: () -> Long,
) : PlayRecorder {
    constructor(db: AetherDatabase, now: () -> Long = System::currentTimeMillis) :
        this(db.library(), db.playlists(), { work -> db.withWriteTransaction { work() } }, now)

    /**
     * Keeps what's known of [tracks], for the lists that hold them. Those already known word for word
     * aren't written again: playing a playlist wrote every song on it, and each write had every list of
     * songs in the app read afresh.
     */
    suspend fun remember(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        withContext(Dispatchers.Default) {
            val at = now()
            val rows = tracks.distinctBy { it.id }.map { TrackRow(it.id.value, it.toJson(), at) }
            val known = HashMap<String, String>(rows.size * 2)
            rows.chunked(IdsAtOnce).forEach { some -> dao.tracks(some.map { it.id }).forEach { known[it.id] = it.json } }
            val fresh = rows.filter { known[it.id] != it.json }
            if (fresh.isNotEmpty()) dao.upsertTracks(fresh)
        }
    }

    /** Songs as the database gives them, once for each time they really change. */
    private fun Flow<List<String>>.songs(): Flow<List<Track>> = distinctUntilChanged().map { rows -> rows.mapNotNull(::trackFromJson) }

    // --- Liked songs ---

    val liked: Flow<List<Track>> = dao.liked().songs().onEach { lastLiked = it }.flowOn(Dispatchers.Default)
    val likedIds: Flow<Set<String>> = dao.likedIds().distinctUntilChanged().map { it.toSet() }.flowOn(Dispatchers.Default)
    fun isLiked(id: MediaId): Flow<Boolean> = dao.isLiked(id.value)

    suspend fun setLiked(track: Track, liked: Boolean) {
        if (liked) {
            remember(listOf(track))
            dao.like(LikedRow(track.id.value, now()))
        } else {
            dao.unlike(track.id.value)
        }
    }

    /**
     * Likes those of [tracks] not liked yet, keeping their order: the first reads as the most recently
     * liked of them, as the liked songs are listed. Each song once; one liked already keeps when it was.
     * Liked one by one, a file's songs would share a moment and come out in no order. Returns how many.
     */
    suspend fun likeAll(tracks: List<Track>): Int {
        val have = dao.likedIds().first().toHashSet()
        val fresh = tracks.distinctBy { it.id }.filter { it.id.value !in have }
        if (fresh.isEmpty()) return 0
        remember(fresh)
        val at = now()
        transaction { fresh.forEachIndexed { i, t -> dao.like(LikedRow(t.id.value, at - i)) } }
        return fresh.size
    }

    // --- History ---

    fun recent(limit: Int = 30): Flow<List<Track>> = dao.recent(limit).songs().flowOn(Dispatchers.Default)
    fun history(limit: Int = 300): Flow<List<Played>> = dao.history(limit).distinctUntilChanged()
        .map { rows -> rows.mapNotNull { r -> trackFromJson(r.json)?.let { Played(r.playedAt, it) } } }
        .flowOn(Dispatchers.Default)
    suspend fun clearHistory() = dao.clearHistory()

    override suspend fun played(track: Track) {
        remember(listOf(track))
        dao.insertHistory(HistoryRow(trackId = track.id.value, playedAt = now()))
    }

    // --- Saved albums, artists, playlists from sources ---

    private fun <T : Any> saved(kind: String, read: (String) -> T?): Flow<List<T>> =
        dao.saved(kind).distinctUntilChanged().map { rows -> rows.mapNotNull(read) }.flowOn(Dispatchers.Default)

    val albums: Flow<List<Album>> = saved(ALBUM, ::albumFromJson)
    val artists: Flow<List<Artist>> = saved(ARTIST, ::artistFromJson)
    val savedPlaylists: Flow<List<Playlist>> = saved(PLAYLIST, ::playlistFromJson)

    /** When each saved playlist was saved, by its id: when it came into the library. */
    val savedPlaylistTimes: Flow<Map<String, Long>> = dao.savedTimes(PLAYLIST).distinctUntilChanged()
        .map { rows -> rows.associate { it.id to it.savedAt } }
        .flowOn(Dispatchers.Default)
    fun isSaved(id: MediaId): Flow<Boolean> = dao.isSaved(id.value)

    suspend fun save(album: Album, keep: Boolean) = if (keep) dao.save(SavedRow(album.id.value, ALBUM, album.toSavedJson(), now())) else dao.unsave(album.id.value)
    suspend fun follow(artist: Artist, keep: Boolean) = if (keep) dao.save(SavedRow(artist.id.value, ARTIST, artist.toSavedJson(), now())) else dao.unsave(artist.id.value)
    suspend fun save(playlist: Playlist, keep: Boolean) = if (keep) dao.save(SavedRow(playlist.id.value, PLAYLIST, playlist.toSavedJson(), now())) else dao.unsave(playlist.id.value)

    /**
     * Brings the saved [playlists] up to date all at once. One that's new is saved now, the first of them
     * reading as the newest, in the order they're given; one already here keeps when it was saved, and is
     * only written if its name, its cover or its length has changed.
     */
    suspend fun savePlaylists(playlists: List<Playlist>) = withContext(Dispatchers.Default) {
        val rows = playlists.distinctBy { it.id }.map { it.id.value to it.toSavedJson() }
        val here = HashMap<String, String>(rows.size * 2)
        rows.chunked(IdsAtOnce).forEach { some -> dao.savedRows(some.map { it.first }).forEach { here[it.id] = it.json } }
        val fresh = rows.filter { it.first !in here }
        val changed = rows.filter { (id, json) -> here[id].let { it != null && it != json } }
        if (fresh.isEmpty() && changed.isEmpty()) return@withContext
        val at = now()
        transaction {
            fresh.forEachIndexed { i, (id, json) -> dao.save(SavedRow(id, PLAYLIST, json, at - i)) }
            changed.forEach { (id, json) -> dao.resave(id, json) }
        }
    }

    // --- The listener's playlists and folders ---

    val folders: Flow<List<Folder>> = lists.folders().map { rows -> rows.map { Folder(it.id, it.name) } }

    val playlists: Flow<List<LocalPlaylist>> = lists.playlists().distinctUntilChanged()
        .map { rows -> rows.map { it.toModel(preview = emptyList()) } }
        .flowOn(Dispatchers.Default)

    /**
     * Playlists with their first songs, for folders on Home and in the library. Every change to a
     * playlist's songs touches its row, so this re-reads exactly when a preview can have changed; and it
     * reads those first songs alone, not the whole of every playlist.
     */
    fun playlistsWithPreview(): Flow<List<LocalPlaylist>> = lists.playlists()
        .map { rows -> rows.map { it.toModel(preview(it.id)) } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    private suspend fun preview(id: Long): List<Track> = lists.first(id, PreviewSongs).mapNotNull(::trackFromJson)

    private fun PlaylistSummary.toModel(preview: List<Track>) =
        LocalPlaylist(id, title, description, artworkUri, folderId, count, updatedAt, createdAt, preview)

    /** A playlist, how many songs it has and the first of them. Its row is touched after every change to its songs. */
    fun playlist(id: Long): Flow<LocalPlaylist?> = lists.playlist(id)
        .map { row -> row?.let { p -> LocalPlaylist(p.id, p.title, p.description, p.artworkUri, p.folderId, lists.count(id), p.updatedAt, p.createdAt, preview(id)) } }
        .distinctUntilChanged()
        .onEach { if (it != null) lastPlaylists[id] = it else lastPlaylists.remove(id) }
        .flowOn(Dispatchers.Default)

    fun entries(id: Long): Flow<List<PlaylistEntry>> = lists.entries(id).distinctUntilChanged()
        .map { rows -> rows.mapNotNull { r -> trackFromJson(r.json)?.let { PlaylistEntry(r.entryId, it) } } }
        .onEach { lastEntries[id] = it }
        .flowOn(Dispatchers.Default)

    /** Which songs a playlist holds, in order, by their ids alone: for who needs to know only that it changed. */
    fun songIds(id: Long): Flow<List<String>> = lists.songs(id).distinctUntilChanged()

    // What the library last said, kept for the app's life: a page opened shows it on its first frame,
    // where it used to show nothing until the database answered (its keys and its songs came in late).
    private val lastEntries = ConcurrentHashMap<Long, List<PlaylistEntry>>()
    private val lastPlaylists = ConcurrentHashMap<Long, LocalPlaylist>()
    @Volatile private var lastLiked: List<Track>? = null

    /** [entries] as last read, or null if it never has been. */
    fun entriesNow(id: Long): List<PlaylistEntry>? = lastEntries[id]

    /** [playlist] as last read, or null if it never has been. */
    fun playlistNow(id: Long): LocalPlaylist? = lastPlaylists[id]

    /** [liked] as last read, or null if it never has been. */
    fun likedNow(): List<Track>? = lastLiked

    /** Reads the liked songs and every playlist's songs once, so even the first page opened has them at once. */
    suspend fun warm() {
        liked.first()
        for (p in lists.playlists().first()) {
            playlist(p.id).first()
            entries(p.id).first()
        }
    }

    suspend fun createPlaylist(title: String, description: String? = null, folderId: Long? = null, tracks: List<Track> = emptyList()): Long {
        val at = now()
        val id = lists.insert(PlaylistRow(title = title.trim().ifEmpty { "Untitled" }, description = description, artworkUri = null, folderId = folderId, position = lists.lastPosition() + 1, createdAt = at, updatedAt = at))
        if (tracks.isNotEmpty()) add(id, tracks)
        return id
    }

    suspend fun editPlaylist(id: Long, title: String, description: String?) = lists.edit(id, title.trim().ifEmpty { "Untitled" }, description?.trim()?.ifEmpty { null }, now())
    suspend fun setPlaylistArtwork(id: Long, uri: String?) = lists.setArtwork(id, uri, now())
    suspend fun moveToFolder(id: Long, folderId: Long?) = lists.setFolder(id, folderId, now())

    suspend fun deletePlaylist(id: Long) = transaction {
        lists.deleteEntries(id)
        lists.delete(id)
    }

    suspend fun add(playlistId: Long, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        remember(tracks)
        transaction {
            var position = lists.lastEntryPosition(playlistId)
            lists.insertEntries(tracks.map { t -> position += 1.0; PlaylistEntryRow(playlistId = playlistId, position = position, trackId = t.id.value, addedAt = now()) })
            lists.touch(playlistId, now())
        }
    }

    suspend fun remove(playlistId: Long, entryId: Long) {
        lists.removeEntry(entryId)
        lists.touch(playlistId, now())
    }

    /** Moves one entry to [toIndex]: halfway between its new neighbours, renumbering only when the gap runs out. */
    suspend fun move(playlistId: Long, entryId: Long, toIndex: Int) = transaction {
        val others = lists.entryPositions(playlistId).filter { it.entryId != entryId }
        val index = toIndex.coerceIn(0, others.size)
        val before = others.getOrNull(index - 1)?.position
        val after = others.getOrNull(index)?.position
        val position = when {
            before != null && after != null && after - before < 1e-6 -> {
                others.forEachIndexed { i, e -> lists.setEntryPosition(e.entryId, (i + 1).toDouble()) }
                index + 0.5
            }
            before != null && after != null -> (before + after) / 2
            before != null -> before + 1.0
            after != null -> after - 1.0
            else -> 1.0
        }
        lists.setEntryPosition(entryId, position)
        lists.touch(playlistId, now())
    }

    suspend fun createFolder(name: String): Long = lists.insertFolder(FolderRow(name = name.trim().ifEmpty { "Folder" }, position = 0, createdAt = now()))
    suspend fun renameFolder(id: Long, name: String) = lists.renameFolder(id, name.trim().ifEmpty { "Folder" })
    suspend fun deleteFolder(id: Long) = transaction {
        lists.emptyFolder(id)
        lists.deleteFolder(id)
    }

    // --- Searches ---

    fun searches(limit: Int = 10): Flow<List<String>> = dao.searches(limit)
    suspend fun searched(query: String) { if (query.isNotBlank()) dao.searched(SearchRow(query.trim(), now())) }
    suspend fun forgetSearch(query: String) = dao.forgetSearch(query)
    suspend fun clearSearches() = dao.clearSearches()

    private companion object {
        const val ALBUM = "album"
        const val ARTIST = "artist"
        const val PLAYLIST = "playlist"

        /** How many songs a playlist's folder shows. */
        const val PreviewSongs = 3

        /** How many ids are asked for in one question (SQLite takes only so many). */
        const val IdsAtOnce = 500
    }
}

/**
 * The queue between runs, in the database. It's saved every few seconds while music plays, for where the
 * song has got to: its songs are written only when they're not the ones written last.
 */
class DatabaseQueueStore internal constructor(private val dao: QueueDao, private val transaction: suspend (suspend () -> Unit) -> Unit) : QueueStore {
    constructor(db: AetherDatabase) : this(db.queue(), { work -> db.withWriteTransaction { work() } })

    private val saving = Mutex()

    /** The songs the database holds now; null while that isn't known. */
    private var written: List<Track>? = null

    override suspend fun save(queue: SavedQueue) = saving.withLock {
        val state = QueueStateRow(currentIndex = queue.index, positionMs = queue.positionMs, shuffle = queue.shuffle, repeat = queue.repeat.ordinal)
        if (queue.tracks.isNotEmpty() && queue.tracks == written) {
            dao.upsertState(state)
            return@withLock
        }
        val items = queue.tracks.mapIndexed { i, t -> QueueItemRow(i, t.toJson()) }
        // Not known again until it's all there: a save cut short is made whole by the next.
        written = null
        transaction {
            dao.clearItems()
            if (items.isEmpty()) dao.clearState()
            else {
                dao.insertItems(items)
                dao.upsertState(state)
            }
        }
        written = queue.tracks
    }

    override suspend fun load(): SavedQueue? {
        val state = dao.state() ?: return null
        val tracks = dao.items().mapNotNull { trackFromJson(it.trackJson) }
        if (tracks.isEmpty()) return null
        return SavedQueue(tracks, state.currentIndex.coerceIn(0, tracks.lastIndex), state.positionMs, state.shuffle, RepeatMode.entries.getOrElse(state.repeat) { RepeatMode.OFF })
    }
}
