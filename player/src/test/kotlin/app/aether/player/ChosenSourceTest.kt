package app.aether.player

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A song's source takes a better-told item in place (new words, the same sound), except while the service is
 * choosing it afresh: then Media3 must make it again, or a copy adopted mid-song is never what plays.
 */
class ChosenSourceTest {
    private fun song(id: String, title: String) =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(MediaMetadata.Builder().setTitle(title).build()).build()

    private val source = ChosenMediaSource(song("yt:abc", "Song"), CoroutineScope(Dispatchers.Unconfined)) { error("never prepared here") }

    @Test
    fun theSameSongToldBetter_isTakenInPlace() {
        assertTrue(source.canUpdateMediaItem(song("yt:abc", "Song (the artist found)")))
        assertFalse(source.canUpdateMediaItem(song("yt:other", "Another song")))
    }

    @Test
    fun choosingAfresh_makesTheSongAgain_andOnlyForThatReplace() {
        val same = song("yt:abc", "Song")
        assertFalse(ChosenSources.chooseAfresh("yt:abc") { source.canUpdateMediaItem(same) })
        // Other songs aren't touched by it.
        val other = ChosenMediaSource(song("yt:xyz", "Other"), CoroutineScope(Dispatchers.Unconfined)) { error("never prepared here") }
        assertTrue(ChosenSources.chooseAfresh("yt:abc") { other.canUpdateMediaItem(song("yt:xyz", "Other")) })
        // Afterwards, a better-told item is taken in place again.
        assertTrue(source.canUpdateMediaItem(same))
    }

    @Test
    fun aFailedReplace_stillEndsTheFreshChoice() {
        runCatching { ChosenSources.chooseAfresh("yt:abc") { error("the player refused") } }
        assertTrue(source.canUpdateMediaItem(song("yt:abc", "Song")))
    }
}
