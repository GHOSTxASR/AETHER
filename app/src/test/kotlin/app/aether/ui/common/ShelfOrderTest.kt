package app.aether.ui.common

import app.aether.core.model.Artist
import app.aether.core.model.MediaEntity
import app.aether.core.model.MediaId
import app.aether.core.model.Playlist
import org.junit.Test
import kotlin.test.assertEquals

/** What a shelf of folders and sleeves starts with. */
class ShelfOrderTest {
    private fun folder(name: String): MediaEntity = Playlist(MediaId.of("ytm", name), name)
    private fun sleeve(name: String): MediaEntity = Artist(MediaId.of("ytm", name), name)

    @Test fun `folders first, the first sleeve comes to the head and the rest keep their order`() {
        val (a, b, c, d, e) = listOf(folder("a"), folder("b"), sleeve("c"), folder("d"), sleeve("e"))
        assertEquals(listOf(c, a, b, d, e), listOf(a, b, c, d, e).sleeveFirst())
    }

    @Test fun `a shelf of one kind, or with a sleeve at its head, is as it came`() {
        val folders = listOf(folder("a"), folder("b"))
        assertEquals(folders, folders.sleeveFirst())
        val mixed = listOf(sleeve("a"), folder("b"), sleeve("c"))
        assertEquals(mixed, mixed.sleeveFirst())
        assertEquals(emptyList(), emptyList<MediaEntity>().sleeveFirst())
    }
}
