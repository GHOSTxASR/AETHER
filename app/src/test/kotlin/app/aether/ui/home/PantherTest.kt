package app.aether.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When the cub on Listen moves, and when it doesn't. */
@OptIn(ExperimentalCoroutinesApi::class)
class PantherTest {

    private class FakeReel : Reel {
        override var framed by mutableStateOf(false)
        override var over by mutableStateOf(false)
        override var failed by mutableStateOf(false)
        var rolling = false
        var again = 0

        override fun roll(on: Boolean) {
            rolling = on
        }

        override fun rewind() {
            over = false
            again++
        }
    }

    private val reel = FakeReel()
    private var seen by mutableStateOf(true)
    private var touched by mutableStateOf(false)

    private fun TestScope.now(change: () -> Unit) {
        change()
        Snapshot.sendApplyNotifications()
        runCurrent()
    }

    private fun TestScope.after(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    /** The loop as Listen runs it: true once it has been let go, false if the film can't be played. */
    private fun TestScope.show() = backgroundScope.async { untilGone({ seen }) { showPanther(reel, { seen }, { seen && !touched }) {} } }

    @Test fun `it plays once, rests ten seconds where it stopped, and plays again`() = runTest {
        show()
        runCurrent()
        assertFalse(reel.rolling, "nothing moves before its first frame is on the screen")
        now { reel.framed = true }
        assertTrue(reel.rolling)
        repeat(3) { round ->
            now { reel.over = true }
            after(PantherRestMs - 1)
            assertEquals(round, reel.again, "still at rest")
            after(1)
            assertEquals(round + 1, reel.again)
            assertTrue(reel.rolling)
        }
    }

    @Test fun `out of sight for a moment, it waits and goes on from there`() = runTest {
        val shown = show()
        now { reel.framed = true }
        now { seen = false }
        assertFalse(reel.rolling)
        after(PantherLetGoMs - 1)
        now { seen = true }
        assertTrue(reel.rolling)
        assertEquals(0, reel.again)
        after(60_000)
        assertFalse(shown.isCompleted)
    }

    @Test fun `it doesn't stir under a finger`() = runTest {
        show()
        now { reel.framed = true }
        now { reel.over = true }
        after(5_000)
        now { touched = true }
        after(30_000)
        assertEquals(0, reel.again)
        now { touched = false }
        after(PantherStillMs)
        assertEquals(1, reel.again)
    }

    @Test fun `out of sight for long, playing or at rest, it's let go`() = runTest {
        for (resting in listOf(false, true)) {
            now { seen = true }
            val shown = show()
            now { reel.framed = true }
            now { reel.over = resting }
            now { seen = false }
            after(PantherLetGoMs)
            assertTrue(shown.isCompleted, "resting: $resting")
            assertTrue(shown.await())
        }
    }

    @Test fun `a phone that can't play it is left with the still`() = runTest {
        val never = show()
        now { reel.failed = true }
        assertFalse(never.await())
        now { reel.failed = false }
        val partWay = show()
        now { reel.framed = true }
        now { reel.failed = true }
        assertFalse(partWay.await())
    }
}
