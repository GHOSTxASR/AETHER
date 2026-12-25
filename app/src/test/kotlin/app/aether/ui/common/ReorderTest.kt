package app.aether.ui.common

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A song carried to the edge of its list, a row 60 tall in a view from 100 to 900: how fast the list goes under it. */
class ReorderTest {
    private fun speed(top: Float) = edgeScrollSpeed(top, top + 60f, viewportStart = 100, viewportEnd = 900, zone = 40f, speed = 340f)

    @Test fun `clear of both edges, the list is still`() {
        assertEquals(0f, speed(140f))
        assertEquals(0f, speed(500f))
        assertEquals(0f, speed(800f))
    }

    @Test fun `into an edge it starts at a fifth and is all of it at the edge`() {
        assertTrue(speed(139f) < -68f && speed(139f) > -80f, "towards the start: ${speed(139f)}")
        assertEquals(-340f, speed(100f))
        assertTrue(speed(801f) > 68f && speed(801f) < 80f, "towards the end: ${speed(801f)}")
        assertEquals(340f, speed(840f))
    }

    @Test fun `held past an edge it goes no faster`() {
        assertEquals(-340f, speed(20f))
        assertEquals(340f, speed(1200f))
    }

    @Test fun `a row that reaches both edges scrolls neither way`() =
        assertEquals(0f, edgeScrollSpeed(top = 100f, bottom = 190f, viewportStart = 100, viewportEnd = 190, zone = 40f, speed = 340f))
}
