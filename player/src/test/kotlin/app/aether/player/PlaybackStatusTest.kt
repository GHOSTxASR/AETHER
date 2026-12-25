package app.aether.player

import androidx.media3.common.Player
import app.aether.core.model.PlaybackState
import app.aether.core.model.PlaybackStatus
import app.aether.core.model.PlaybackStatus.*
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the play key says, from what the player says. */
class PlaybackStatusTest {
    private fun status(
        state: Int,
        wanted: Boolean = true,
        sounding: Boolean = false,
        empty: Boolean = false,
        failed: Boolean = false,
        seeking: Boolean = false,
        heardBefore: Boolean = false,
    ) = statusOf(state, wanted, sounding, empty, failed, seeking, heardBefore)

    private fun saysPause(status: PlaybackStatus, wanted: Boolean) = PlaybackState(status = status, wanted = wanted).pausable

    @Test fun `the queue put back at launch is paused, though it's being fetched`() {
        val restored = status(Player.STATE_BUFFERING, wanted = false)
        assertEquals(PAUSED, restored)
        assertFalse(saysPause(restored, wanted = false))
    }

    @Test fun `a song refused as it was put back at launch says nothing until it's asked for`() {
        assertEquals(PAUSED, status(Player.STATE_IDLE, wanted = false, failed = true))
        assertEquals(ERROR, status(Player.STATE_IDLE, wanted = true, failed = true))
    }

    @Test fun `a song touched is loading, and can be paused before it's heard`() {
        val touched = status(Player.STATE_BUFFERING)
        assertEquals(LOADING, touched)
        assertTrue(saysPause(touched, wanted = true))
    }

    @Test fun `a song that ran out of sound for a moment is buffering, and still says pause`() {
        val stalled = status(Player.STATE_BUFFERING, heardBefore = true)
        assertEquals(BUFFERING, stalled)
        assertTrue(saysPause(stalled, wanted = true))
    }

    @Test fun `a song paused while it stalled is paused`() {
        assertEquals(PAUSED, status(Player.STATE_BUFFERING, wanted = false, heardBefore = true))
    }

    @Test fun `moved along, the key says what it said before`() {
        val along = status(Player.STATE_READY, sounding = true, seeking = true)
        assertEquals(SEEKING, along)
        assertTrue(saysPause(along, wanted = true))
        assertFalse(saysPause(status(Player.STATE_READY, wanted = false, seeking = true), wanted = false))
    }

    @Test fun `quietened by another app, it says play, which brings the sound back`() {
        val quietened = status(Player.STATE_READY, wanted = true, sounding = false)
        assertEquals(PAUSED, quietened)
        assertFalse(saysPause(quietened, wanted = true))
    }

    @Test fun `nothing to pause once it has ended, failed, or there's nothing there`() {
        assertEquals(ENDED, status(Player.STATE_ENDED))
        assertEquals(ERROR, status(Player.STATE_IDLE, failed = true))
        assertEquals(IDLE, status(Player.STATE_IDLE, empty = true))
        listOf(ENDED, ERROR, IDLE, PAUSED).forEach { assertFalse(saysPause(it, wanted = true), "$it") }
    }

    @Test fun `a song sounding is playing`() {
        val on = status(Player.STATE_READY, sounding = true)
        assertEquals(PLAYING, on)
        assertTrue(saysPause(on, wanted = true))
    }
}
