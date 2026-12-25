package app.aether.ui

import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rooms' rail: a room is made ready while the finger is still on its tab, out of sight, and held
 * from there to its place without a frame's gap (let go for one, all that was made ready is thrown away).
 */
class RoomRailTest {
    private val frame = 11_100_000L

    /** Runs frames until the slide ends, checking [each] of them. */
    private suspend fun BroadcastFrameClock.play(running: () -> Boolean, each: () -> Unit) {
        var at = 0L
        var frames = 0
        while (running()) {
            at += frame
            sendFrame(at)
            yield()
            if (running()) each()
            assertTrue(++frames < 400, "the slide never ends")
        }
    }

    @Test fun `a room under a finger is made ready out of sight`() {
        val rail = RoomRail(Tab.Listen)
        assertFalse(rail.showing(Tab.Library))
        rail.expect(Tab.Library)
        assertTrue(rail.showing(Tab.Library), "in its place, so it's drawn")
        assertTrue(abs(rail.offset(Tab.Library)) >= 1f, "and none of it can be seen")
        assertFalse(rail.showing(Tab.Profile), "only the one under the finger")
    }

    @Test fun `a finger that leaves without choosing lets the room go`() {
        val rail = RoomRail(Tab.Listen)
        rail.expect(Tab.Library)
        rail.expect(null)
        assertFalse(rail.showing(Tab.Library))
        assertTrue(rail.showing(Tab.Listen))
    }

    @Test fun `it's held from the finger to its place without a gap`() {
        val clock = BroadcastFrameClock()
        runBlocking(clock) {
            val rail = RoomRail(Tab.Listen)
            rail.expect(Tab.Library)
            val slide = launch { rail.go(Tab.Library, animate = true) }
            yield()
            // Chosen, and not a frame gone yet: exactly a screen away, which alone is out of sight.
            assertEquals(1f, rail.offset(Tab.Library))
            assertTrue(rail.showing(Tab.Library), "let go between the tap and the slide")
            clock.play({ slide.isActive }) { assertTrue(rail.showing(Tab.Library)) }
            assertEquals(0f, rail.offset(Tab.Library))
            assertNull(rail.expected, "arrived, it's held by being on show")
            assertFalse(rail.showing(Tab.Listen), "the room left behind is let go")
        }
    }

    @Test fun `a room gone to without a finger on it is held the same`() {
        val clock = BroadcastFrameClock()
        runBlocking(clock) {
            val rail = RoomRail(Tab.Library)
            val slide = launch { rail.go(Tab.Listen, animate = true) }
            yield()
            assertEquals(-1f, rail.offset(Tab.Listen))
            assertTrue(rail.showing(Tab.Listen))
            clock.play({ slide.isActive }) { assertTrue(rail.showing(Tab.Listen)) }
            assertNull(rail.expected)
        }
    }

    @Test fun `changing your mind half way holds the room asked for last`() {
        val clock = BroadcastFrameClock()
        runBlocking(clock) {
            val rail = RoomRail(Tab.Listen)
            val first = launch { rail.go(Tab.Library, animate = true) }
            yield()
            repeat(8) { clock.sendFrame((it + 1) * frame); yield() }
            assertTrue(first.isActive, "still on its way")
            // The finger comes down on another room, then lets go: the slide is stopped and a new one starts.
            rail.expect(Tab.Profile)
            first.cancel()
            yield()
            assertEquals(Tab.Profile, rail.expected, "the slide that was stopped let go of the wrong room")
            val second = launch { rail.go(Tab.Profile, animate = true) }
            yield()
            clock.play({ second.isActive }) { assertTrue(rail.showing(Tab.Profile)) }
            assertEquals(0f, rail.offset(Tab.Profile))
            assertFalse(rail.showing(Tab.Library))
            assertFalse(rail.showing(Tab.Listen))
        }
    }

    @Test fun `with motion reduced it's simply there`() = runBlocking {
        val rail = RoomRail(Tab.Listen)
        rail.expect(Tab.Discover)
        rail.go(Tab.Discover, animate = false)
        assertEquals(0f, rail.offset(Tab.Discover))
        assertNull(rail.expected)
        assertFalse(rail.showing(Tab.Listen))
    }
}
