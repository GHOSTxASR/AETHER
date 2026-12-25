package app.aether.core.designsystem.component

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A song on one line, 300 wide: what gives way first when it doesn't all fit. */
class LineSharesTest {
    private fun shares(name: Int, aside: Int = 0, maker: Int = 0, line: Int = 300) =
        LineShares.of(line, name, aside, maker, space = 4, apart = 10, leastAside = 40)

    /** The name's part, the brackets' and the maker's. */
    private fun share(name: Int, aside: Int = 0, maker: Int = 0) = shares(name, aside, maker).let { Triple(it.name, it.aside, it.maker) }

    @Test fun `with room for everything, everything is whole`() = assertEquals(Triple(100, 80, 90), share(name = 100, aside = 80, maker = 90))

    @Test fun `the brackets give way first, and the maker stays whole`() = assertEquals(Triple(100, 96, 90), share(name = 100, aside = 180, maker = 90))

    @Test fun `a long maker keeps a third of the line before the brackets have any`() = assertEquals(Triple(100, 84, 102), share(name = 100, aside = 180, maker = 260))

    @Test fun `a few letters of the brackets aren't worth starting, and the maker has their room`() = assertEquals(Triple(170, 0, 90), share(name = 170, aside = 180, maker = 90))

    @Test fun `short brackets that fit are shown however short they are`() = assertEquals(Triple(170, 24, 90), share(name = 170, aside = 24, maker = 90))

    @Test fun `the maker is cut only once the brackets are gone, down to a quarter of the line`() = assertEquals(Triple(205, 0, 85), share(name = 205, aside = 60, maker = 90))

    @Test fun `a name that would fill the line leaves who made it their quarter`() = assertEquals(Triple(212, 0, 78), share(name = 300, aside = 60, maker = 90))

    @Test fun `a maker shorter than that is whole beside the longest name`() = assertEquals(Triple(250, 0, 40), share(name = 900, maker = 40))

    @Test fun `with nobody named, the name has the line and the brackets what's left`() {
        assertEquals(Triple(300, 0, 0), share(name = 900, aside = 60))
        assertEquals(Triple(100, 196, 0), share(name = 100, aside = 400))
    }

    @Test fun `it never asks for more than there is, and nobody made who's named goes unsaid`() {
        for (line in 120..320 step 20) for (name in 20..900 step 35) for (aside in listOf(0, 30, 200)) for (maker in listOf(0, 12, 80, 500)) {
            val s = shares(name, aside, maker, line)
            val whole = s.name + (if (s.aside > 0) 4 + s.aside else 0) + (if (s.maker > 0) 10 + s.maker else 0)
            assertTrue(whole <= line, "$whole of $line for $name, $aside, $maker")
            assertTrue((s.maker > 0) == (maker > 0), "$name, $aside, $maker on $line: ${s.maker}")
        }
    }
}
