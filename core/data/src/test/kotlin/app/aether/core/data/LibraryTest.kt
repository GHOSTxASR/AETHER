package app.aether.core.data

import app.aether.core.data.db.LibraryDao
import app.aether.core.data.db.PlaylistDao
import app.aether.core.data.db.PlaylistRow
import app.aether.core.data.db.QueueDao
import app.aether.core.data.db.QueueItemRow
import app.aether.core.data.db.QueueStateRow
import app.aether.core.data.db.SavedRow
import app.aether.core.data.db.TrackRow
import app.aether.core.model.Artist
import app.aether.core.model.ArtistRef
import app.aether.core.model.Artwork
import app.aether.core.model.MediaId
import app.aether.core.model.Playlist
import app.aether.core.model.RepeatMode
import app.aether.core.model.SavedQueue
import app.aether.core.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.lang.reflect.Proxy
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A stand-in for a DAO: what's watched has nothing to say, and anything else a test gives no answer to mustn't be asked. */
private inline fun <reified T : Any> unasked(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
    if (method.returnType == Flow::class.java) emptyFlow<Any>() else error("${method.name} wasn't expected")
} as T

private fun song(n: Int, title: String = "Song $n") = Track(MediaId("ytm:$n"), title, listOf(ArtistRef("Someone")), artwork = Artwork.single("https://art/$n.jpg", 544, 544))

private class Songs : LibraryDao by unasked() {
    val kept = HashMap<String, TrackRow>()
    val writes = ArrayList<List<TrackRow>>()
    val asked = ArrayList<Int>()
    val saved = LinkedHashMap<String, SavedRow>()
    var savedWrites = 0

    override suspend fun tracks(ids: List<String>): List<TrackRow> = ids.mapNotNull(kept::get).also { asked += ids.size }
    override suspend fun upsertTracks(rows: List<TrackRow>) {
        writes += rows
        rows.forEach { kept[it.id] = it }
    }

    override suspend fun savedRows(ids: List<String>): List<SavedRow> = ids.mapNotNull(saved::get)
    override suspend fun save(row: SavedRow) { savedWrites++; saved[row.id] = row }
    override suspend fun resave(id: String, json: String) { savedWrites++; saved[id] = saved.getValue(id).copy(json = json) }
}

class LibraryTest {
    private val songs = Songs()
    private var time = 1_000L
    private var transactions = 0
    private val library = Library(songs, unasked<PlaylistDao>(), { work -> transactions++; work() }, { time })

    @Test fun `a list played again writes nothing`() = runBlocking {
        val list = (1..300).map { song(it) }
        library.remember(list)
        assertEquals(listOf(300), songs.writes.map { it.size })
        library.remember(list)
        assertEquals(1, songs.writes.size)
    }

    @Test fun `only the songs that changed are written`() = runBlocking {
        library.remember((1..10).map { song(it) })
        library.remember((1..12).map { if (it == 4) song(it, "Renamed") else song(it) })
        assertEquals(listOf("ytm:4", "ytm:11", "ytm:12"), songs.writes.last().map { it.id })
        assertEquals("Renamed", trackFromJson(songs.kept.getValue("ytm:4").json)?.title)
    }

    @Test fun `a song listed twice is written once, and a long list is asked about in parts`() = runBlocking {
        library.remember((1..1_201).map { song(it) } + song(1))
        assertEquals(1_201, songs.writes.single().size)
        assertTrue(songs.asked.all { it <= 500 }, "asked for ${songs.asked}")
    }

    @Test fun `an account's playlists come in its own order and stay where they are after that`() = runBlocking {
        fun list(n: Int, title: String = "List $n") = Playlist(MediaId("ytm:PL$n"), title, trackCount = n)
        library.savePlaylists(listOf(list(1), list(2), list(3)))
        val shelf = { songs.saved.values.sortedByDescending { it.savedAt }.map { it.id } }
        assertEquals(listOf("ytm:PL1", "ytm:PL2", "ytm:PL3"), shelf())

        // Something of the listener's own is saved, then the app is opened again another day.
        time = 5_000
        library.save(list(9), keep = true)
        time = 9_000
        songs.savedWrites = 0
        transactions = 0
        library.savePlaylists(listOf(list(1), list(2), list(3)))
        assertEquals(0, songs.savedWrites)
        assertEquals(0, transactions)
        assertEquals("ytm:PL9", shelf().first())

        // One renamed there: its name changes here, its place doesn't.
        library.savePlaylists(listOf(list(1), list(2, "Renamed"), list(3)))
        assertEquals(1, songs.savedWrites)
        assertEquals("Renamed", playlistFromJson(songs.saved.getValue("ytm:PL2").json)?.title)
        assertEquals(listOf("ytm:PL9", "ytm:PL1", "ytm:PL2", "ytm:PL3"), shelf())
    }

    @Test fun `an answer the database gives again goes no further`() = runBlocking {
        val rows = listOf(song(1).toJson(), song(2).toJson())
        val dao = object : LibraryDao by unasked() {
            override fun liked(): Flow<List<String>> = flowOf(rows, rows.toList(), rows + song(3).toJson(), rows + song(3).toJson())
            override fun likedIds(): Flow<List<String>> = flowOf(listOf("a"), listOf("a"))
            override fun recent(limit: Int): Flow<List<String>> = flowOf(rows, rows.toList())
            override fun saved(kind: String): Flow<List<String>> = Artist(MediaId("ytm:UC1"), "Someone").toSavedJson().let { flowOf(listOf(it), listOf(it)) }
            override fun savedTimes(kind: String): Flow<List<app.aether.core.data.db.SavedTime>> = flowOf(emptyList(), emptyList())
        }
        val read = Library(dao, unasked<PlaylistDao>(), { it() }, { 0 })
        assertEquals(listOf(2, 3), read.liked.toList().map { it.size })
        assertEquals(1, read.likedIds.toList().size)
        assertEquals(1, read.recent(5).toList().size)
        assertEquals(1, read.artists.toList().size)
    }

    @Test fun `a playlist's head reads its first songs and no others`() = runBlocking {
        val row = PlaylistRow(id = 7, title = "Mine", description = null, artworkUri = null, folderId = null, position = 1, createdAt = 1, updatedAt = 2)
        val lists = object : PlaylistDao by unasked() {
            override fun playlist(id: Long): Flow<PlaylistRow?> = flowOf(row, row)
            override suspend fun count(id: Long) = 240
            override suspend fun first(id: Long, limit: Int): List<String> = (1..240).map { song(it).toJson() }.take(limit)
        }
        val read = Library(unasked<LibraryDao>(), lists, { it() }, { 0 })
        val shown = read.playlist(7).toList().single()!!
        assertEquals(240, shown.count)
        assertEquals(listOf("Song 1", "Song 2", "Song 3"), shown.preview.map { it.title })
        assertEquals(shown, read.playlistNow(7))
    }
}

class DatabaseQueueStoreTest {
    private class Rows : QueueDao by unasked() {
        var items = emptyList<QueueItemRow>()
        var state: QueueStateRow? = null
        var listWrites = 0
        override suspend fun clearItems() { items = emptyList() }
        override suspend fun insertItems(items: List<QueueItemRow>) { listWrites++; this.items = items }
        override suspend fun upsertState(state: QueueStateRow) { this.state = state }
        override suspend fun clearState() { state = null }
    }

    private val rows = Rows()
    private var failing = false
    private val store = DatabaseQueueStore(rows) { work -> if (failing) error("no room") else work() }
    private fun queue(n: Int, index: Int = 0, at: Long = 0) = SavedQueue((1..n).map { song(it) }, index, at, shuffle = false, repeat = RepeatMode.OFF)

    @Test fun `while a song plays only its place is written`() = runBlocking {
        store.save(queue(257))
        store.save(queue(257, at = 10_000))
        store.save(queue(257, index = 3, at = 20_000))
        assertEquals(1, rows.listWrites)
        assertEquals(20_000, rows.state?.positionMs)
        assertEquals(3, rows.state?.currentIndex)
    }

    @Test fun `a queue that changed is written whole`() = runBlocking {
        store.save(queue(3))
        store.save(queue(4))
        assertEquals(2, rows.listWrites)
        assertEquals(4, rows.items.size)
    }

    @Test fun `a queue emptied is cleared, and one after it written`() = runBlocking {
        store.save(queue(3))
        store.save(queue(0))
        assertEquals(0, rows.items.size)
        assertEquals(null, rows.state)
        store.save(queue(3))
        assertEquals(3, rows.items.size)
        assertEquals(0L, rows.state?.positionMs)
    }

    @Test fun `a save that failed is made whole by the next`() = runBlocking {
        store.save(queue(3))
        failing = true
        assertFailsWith<IllegalStateException> { store.save(queue(5)) }
        failing = false
        store.save(queue(3))
        assertEquals(2, rows.listWrites)
    }
}
