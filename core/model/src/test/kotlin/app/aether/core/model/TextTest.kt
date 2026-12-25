package app.aether.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TextTest {
    @Test
    fun `what's in brackets at the end of a name is told from the name`() {
        assertEquals("Touch the Sky", "Touch the Sky (feat. Lupe Fiasco)".withoutTail())
        assertEquals("Impulsive", "Impulsive [Remix] (feat. Jordan Adetunji)".withoutTail())
        assertEquals("Flower In A Hurricane", "Flower In A Hurricane [From GTAVI: Original Score] (feat. SZA) ".withoutTail())
        assertEquals("Low", "Low (Live (Again))".withoutTail())
    }

    @Test
    fun `brackets that are the name, or stand inside it, stay`() {
        for (name in listOf("Low", "", "(What's the Story) Morning Glory?", "(Interlude)", "[untitled]", "1999 (Edit) Again", "Smile :)", "a)", ")")) {
            assertEquals(name, name.withoutTail())
        }
    }
}
