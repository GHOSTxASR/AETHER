package app.aether.core.data

import app.aether.core.data.PlaylistSnapshots.Snapshot
import app.aether.core.model.ArtistRef
import app.aether.core.model.Artwork
import app.aether.core.model.MediaId
import app.aether.core.model.Playlist
import app.aether.core.model.Track
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaylistSnapshotsTest {
    private fun playlist(n: Int) = Playlist(MediaId("ytm:PL$n"), "List \"$n\"", author = "Someone", trackCount = 2)
    private fun ids(vararg n: Int) = n.map { MediaId("ytm:$it") }

    /** The file as 3.1.1 wrote it: org.json, each song whole as JSON inside a string. */
    private fun old(vararg lists: Triple<Int, IntRange, String>): String = lists.joinToString(",", "[", "]") { (n, songs, marks) ->
        val quoted = { s: String -> "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("/", "\\/") + "\"" }
        val tracks = songs.joinToString(",") { quoted(Track(MediaId("ytm:$it"), "Song/$it", listOf(ArtistRef("A \"B\"")), artwork = Artwork.single("https://art/$it.jpg", 544, 544)).toJson()) }
        "{\"playlist\":${quoted(playlist(n).toSavedJson())},\"tracks\":[$tracks],$marks}"
    }

    @Test fun `what the last version wrote is read, by its songs' ids`() {
        val read = snapshotsFrom(old(Triple(1, 1..3, "\"keptFrom\":true,\"keptAt\":77"), Triple(2, 4..4, "\"keptFrom\":false,\"keptAt\":0")))
        assertEquals(
            mapOf(
                MediaId("ytm:PL1") to Snapshot(playlist(1), ids(1, 2, 3), keptFrom = true, keptAt = 77),
                MediaId("ytm:PL2") to Snapshot(playlist(2), ids(4), keptFrom = false),
            ),
            read,
        )
    }

    @Test fun `written and read back it's the same, and a fraction of the size`() {
        val before = old(Triple(1, 1..400, "\"keptFrom\":true,\"keptAt\":77"))
        val all = snapshotsFrom(before)
        val now = snapshotsJson(all)
        assertEquals(all, snapshotsFrom(now))
        assertTrue(now.length * 10 < before.length, "${now.length} against ${before.length}")
    }

    @Test fun `a file that can't be read is an empty one`() {
        assertEquals(emptyMap(), snapshotsFrom("[{\"playlist\":"))
        assertEquals(emptyMap(), snapshotsFrom(""))
    }

    @Test fun `a page opened before the file was read loses neither side`() {
        val a = MediaId("ytm:PL1"); val b = MediaId("ytm:PL2"); val c = MediaId("ytm:PL3")
        val before = mapOf(a to Snapshot(playlist(1), ids(1), keptFrom = true, keptAt = 5), b to Snapshot(playlist(2), ids(2), keptFrom = true, keptAt = 0))
        val seen = mapOf(a to Snapshot(playlist(1), ids(1, 9), keptFrom = false), b to Snapshot(playlist(2), ids(2), keptFrom = true, keptAt = 90), c to Snapshot(playlist(3), ids(3), keptFrom = true, keptAt = 91))
        val both = joined(before, seen)
        assertEquals(Snapshot(playlist(1), ids(1, 9), keptFrom = true, keptAt = 5), both[a])
        // Kept from before that was noted: still so.
        assertEquals(0, both[b]?.keptAt)
        assertEquals(91, both[c]?.keptAt)
        assertEquals(before, joined(before, emptyMap()))
    }
}
