package app.aether.widget

import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a widget is drawn as at any size a launcher can make it. */
class WidgetSizeTest {

    private fun size(width: Int, height: Int, density: Float = 2.625f) = WidgetSize.of(width, height, density, 22 * density)

    @Test
    fun theTestPhonesTwoWidgetsAreAsTheyWere() {
        val wide = size(352, 164)
        assertTrue(wide.wide)
        assertEquals(wide.heightPx, wide.coverPx, "a square cover, as tall as the widget")
        assertEquals(((164 + 6) * 2.625f).toInt(), wide.panelStartPx, 1)
        val square = size(164, 164)
        assertFalse(square.wide)
        assertEquals(square.widthPx, square.coverPx)
    }

    /** The panel used to start at the widget's height, so a taller one pushed its keys off the edge. */
    @Test
    fun theKeysAreOnTheWidgetAtEverySize() {
        for (density in listOf(2f, 2.625f, 3f, 3.5f, 4f)) for (width in 110..700 step 7) for (height in 90..520 step 7) {
            val size = size(width, height, density)
            if (!size.wide) continue
            val room = width * density - size.panelStartPx - size.panelEdgePx
            assertTrue(room >= WidgetSize.KEYS_DP * density - 2, "$width×$height at $density: ${room / density} dp for the keys")
        }
    }

    /** On a very dense screen the picture is drawn smaller and stretched; the words' place is the screen's. */
    @Test
    fun theWordsStartPastTheCoverHoweverDenseTheScreen() {
        for (density in listOf(2f, 2.625f, 3.5f, 4f)) for ((width, height) in listOf(352 to 164, 412 to 190, 700 to 300, 600 to 420)) {
            val size = size(width, height, density)
            if (!size.wide) continue
            val coverOnScreen = size.coverPx / size.dp * density
            assertTrue(size.panelStartPx >= coverOnScreen, "$width×$height at $density: words at ${size.panelStartPx}, cover to $coverOnScreen")
        }
    }

    @Test
    fun aTallWidgetIsStacked() {
        for ((width, height) in listOf(258 to 258, 258 to 352, 352 to 352)) assertFalse(size(width, height).wide, "$width×$height")
    }

    @Test
    fun thePictureIsBounded() {
        val huge = size(1_200, 800, 4f)
        assertTrue(maxOf(huge.widthPx, huge.heightPx) <= 1_200)
    }

    /** [WidgetSize.KEYS_DP] is worked out from the layout's own dimensions. */
    @Test
    fun theKeysAreAsWideAsTheLayoutMakesThem() {
        val dimens = File("src/main/res/values/dimens.xml").readText()
        fun dp(name: String) = Regex("name=\"$name\">(\\d+)dp<").find(dimens)!!.groupValues[1].toInt()
        assertEquals(WidgetSize.KEYS_DP, 2 * dp("widget_key_wide") + dp("widget_key_wide_play") + 2 * dp("widget_key_wide_gap"))
    }

    private fun assertEquals(expected: Int, actual: Int, within: Int) =
        assertTrue(kotlin.math.abs(expected - actual) <= within, "expected $expected, was $actual")
}
