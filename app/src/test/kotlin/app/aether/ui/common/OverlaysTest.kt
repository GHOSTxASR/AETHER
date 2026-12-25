package app.aether.ui.common

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the pages have over everything: whether something is, and putting it all away. */
class OverlaysTest {
    private val overlays = Overlays()
    private val put = mutableListOf<String>()

    private fun layer(name: String, up: Boolean = true) = Overlays.Layer({ up }, { put += name }, {}).also { overlays.layers += it }

    @Test fun `nothing is over the page while a sheet of its own is down`() {
        layer("sheet", up = false)
        assertFalse(overlays.up)
        layer("question")
        assertTrue(overlays.up)
    }

    @Test fun `a question on its way out is over nothing, and isn't asked to go twice`() {
        val question = layer("question")
        question.open = false
        assertFalse(overlays.up)
        overlays.closeAll()
        assertEquals(emptyList(), put)
    }

    @Test fun `everything is put away together, whatever goes as it's asked to`() {
        val first = Overlays.Layer({ true }, { put += "first"; overlays.layers.clear() }, {})
        overlays.layers += first
        layer("second")
        overlays.closeAll()
        assertEquals(listOf("first", "second"), put)
    }
}
