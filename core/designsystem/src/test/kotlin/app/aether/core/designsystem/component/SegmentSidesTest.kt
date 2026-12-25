package app.aether.core.designsystem.component

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How close the choices of a bar stand, in pixels at the A059's 2.625 a dp: 14 dp at their sides, 10 at the least and 18 at the most. */
class SegmentSidesTest {
    private val library = listOf(168, 81, 262, 111, 136, 131, 141)

    private fun sides(words: List<Int>, room: Int) = segmentSides(words, apart = 5, room = room, edge = room + 11, usual = 37, least = 26, most = 47)

    /** How much of the word cut by the bar's edge is seen. */
    private fun seen(words: List<Int>, room: Int): Float? {
        val sides = sides(words, room)
        var x = 0
        for (word in words) {
            val part = (room + 11 - x - sides).toFloat() / word
            if (part > 0f && part < 1f) return part
            x += word + sides * 2 + 5
        }
        return null
    }

    @Test fun `with room to spare they stand as they always do`() = assertEquals(37, sides(listOf(80, 60), 900))

    @Test fun `a few too many stand closer and are all there`() {
        // Original, Mono, Halftone, ASCII, Dither: 1,040 pixels as they stand, in 950.
        val covers = listOf(168, 105, 173, 89, 113)
        val sides = sides(covers, 950)
        assertTrue(sides in 26..36, "$sides")
        assertTrue(covers.sum() + covers.size * 2 * sides + 5 * 4 <= 950)
    }

    @Test fun `with more than that the word at the edge is cut, on any width of screen`() {
        for (room in 830..1100) assertTrue(seen(library, room).let { it != null && it > 0.3f && it < 0.8f }, "room $room: ${seen(library, room)}")
    }

    @Test fun `no choices, nothing to work out`() = assertEquals(37, sides(emptyList(), 900))
}
