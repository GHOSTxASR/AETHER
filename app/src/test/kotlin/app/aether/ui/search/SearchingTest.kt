package app.aether.ui.search

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Every step of a search, and the way back from each. */
class SearchingTest {
    private val search = Searching()

    @Test
    fun `the field opens on what was looked for before, and closes back to the page`() {
        assertEquals(Face.Front, search.face)
        search.open()
        assertEquals(Face.Recent, search.face)
        assertTrue(search.back())
        assertEquals(Face.Front, search.face)
        assertFalse(search.back(), "from the page itself, back is the app's")
    }

    @Test
    fun `typing after a search shows what the new words could be, not the old results`() {
        search.look("kanye west")
        assertEquals(Face.Results, search.face)
        search.open()
        assertEquals(Face.Results, search.face, "opened, the results stay until something is typed")
        search.type("kanye west g")
        assertEquals(Face.Typing, search.face)
    }

    @Test
    fun `back from new words brings back the search they were typed over, then the page`() {
        search.look("kanye west")
        search.type("sza")
        assertTrue(search.back())
        assertEquals(Face.Results to "kanye west", search.face to search.text)
        assertTrue(search.back())
        assertEquals(Face.Front to "", search.face to search.text)
    }

    @Test
    fun `clearing the field offers earlier searches, and back undoes that too`() {
        search.look("kanye west")
        search.type("")
        assertEquals(Face.Recent, search.face)
        search.back()
        assertEquals(Face.Results to "kanye west", search.face to search.text)
    }

    @Test
    fun `an earlier search touched while the field is open is looked for`() {
        search.open()
        assertTrue(search.look("flashing lights"))
        assertEquals(Face.Results to "flashing lights", search.face to search.looked)
        assertFalse(search.open)
    }

    @Test
    fun `nothing but spaces is nothing to look for, and spaces around words are no part of them`() {
        search.type("   ")
        assertEquals(Face.Recent, search.face)
        assertFalse(search.look())
        assertNull(search.looked)
        search.type(" low  ")
        assertTrue(search.look())
        assertEquals("low", search.looked)
        search.type("low ")
        assertEquals(Face.Results, search.face, "the same words with a space after them are the same search")
    }

    @Test
    fun `letting go of the field closes it only when nothing new is typed`() {
        search.open()
        search.letGo()
        assertEquals(Face.Front, search.face)
        search.type("sza")
        search.letGo()
        assertEquals(Face.Typing to "sza", search.face to search.text, "an album opened among the suggestions, and back")
        search.look()
        search.open()
        search.letGo()
        assertEquals(Face.Results to false, search.face to search.open, "no press of back that does nothing")
        search.type("")
        search.letGo()
        assertEquals(Face.Results to "sza", search.face to search.text)
    }

    @Test
    fun `a filter belongs to its search`() {
        search.look("sza")
        search.choose("Albums")
        assertEquals("Albums", search.filter)
        search.type("sza l")
        search.back()
        assertEquals("Albums", search.filter, "typing and thinking better of it leaves it chosen")
        search.choose("Albums")
        assertNull(search.filter, "chosen again, it's let go")
        search.choose("Albums")
        search.look("low")
        assertNull(search.filter, "another search starts with everything")
    }

    @Test
    fun `where back leads is known before it's taken`() {
        search.open()
        assertTrue(search.backToFront)
        search.look("sza")
        assertTrue(search.backToFront)
        search.open()
        assertFalse(search.backToFront, "the results are under the field")
    }

    @Test
    fun `what's typed is offered at once, before any answer`() {
        assertEquals(listOf(Line("ka", before = false)), lines("ka", emptyList(), emptyList(), most = 6))
        assertEquals(emptyList(), lines("", listOf("kanye west"), listOf("kanye west"), most = 6))
    }

    @Test
    fun `earlier searches lead the catalogue's guesses, each said once`() {
        assertEquals(
            listOf(
                Line("flash", before = false),
                Line("flashing lights", before = true),
                Line("Flashing Lights Kanye West", before = true),
                Line("flashlight", before = false),
                Line("flashback", before = false),
            ),
            lines("flash", listOf("flashing lights", "sza", "Flashing Lights Kanye West", "flash gordon"), listOf("Flashing lights", "flashing lights kanye west", "flash", "flashlight", "flashback", "flash mob"), most = 5),
        )
    }

    @Test
    fun `words looked for before are marked so when they're typed again`() {
        assertEquals(listOf(Line("SZA", before = true)), lines("SZA", listOf("sza"), emptyList(), most = 6))
    }
}
