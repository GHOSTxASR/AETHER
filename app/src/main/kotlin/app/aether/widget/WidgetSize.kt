package app.aether.widget

import kotlin.math.roundToInt

/**
 * The size a widget is drawn at, and where its parts go. The picture's numbers are in its own pixels, fewer than
 * the screen's on a very large widget (the launcher stretches it back); the words' room is in the screen's.
 */
internal class WidgetSize(
    /** The cover beside the words and keys (the 4×2), or over them (the 2×2). */
    val wide: Boolean,
    val widthPx: Int,
    val heightPx: Int,
    /** How much of the picture's width is the cover's: all of it on the 2×2. */
    val coverPx: Int,
    /** How many pixels a dp is in the picture (the screen's, scaled down with a very large widget). */
    val dp: Float,
    val cornerPx: Float,
    /** The 4×2's words and keys, on the screen: from where the cover ends, and this far off the other edges. */
    val panelStartPx: Int,
    val panelEdgePx: Int,
) {
    /** Which layout, at which size: a widget sent at another size is sent whole again. */
    val key: String get() = "${if (wide) "w" else "s"}${widthPx}x$heightPx"

    companion object {
        /** What the 4×2's words and keys keep between them and the cover, and between them and the edges. */
        const val PANEL_GAP_DP = 6
        const val PANEL_EDGE_DP = 12

        /** The 4×2's three keys in their row (res/values/dimens.xml: 36 + 12 + 42 + 12 + 36). */
        const val KEYS_DP = 138

        /**
         * The least of a widget's height its cover is wide, beside the keys: any slimmer it's a strip of a cover, and
         * the 2×2's layout, with the whole width for it, shows it better.
         */
        private const val COVER_MIN_SHARE = 0.65f

        private const val MAX_BITMAP_PX = 1_200f

        /**
         * What a widget of [widthDp] × [heightDp] draws on a screen of [density]. The 4×2's cover is a square as tall
         * as the widget, or as much of one as leaves the keys their room: launchers' cells are taller or narrower than
         * one another, and any widget can be dragged out to any number of them.
         */
        fun of(widthDp: Int, heightDp: Int, density: Float, cornerPx: Float): WidgetSize {
            val beside = minOf(heightDp, widthDp - PANEL_GAP_DP - KEYS_DP - PANEL_EDGE_DP)
            val wide = widthDp >= MediaWidget.WIDE_LAYOUT_MIN_DP && beside >= heightDp * COVER_MIN_SHARE
            val coverDp = if (wide) beside else widthDp
            // Every update hands the picture to the launcher, which keeps it while it's on screen: bounded, so a
            // tablet's widget, or a very dense screen's, can't hand over something absurd.
            val longest = maxOf(widthDp, heightDp) * density
            val scale = if (longest > MAX_BITMAP_PX) MAX_BITMAP_PX / longest else 1f
            val dp = density * scale
            return WidgetSize(
                wide = wide,
                widthPx = (widthDp * dp).roundToInt().coerceAtLeast(1),
                heightPx = (heightDp * dp).roundToInt().coerceAtLeast(1),
                coverPx = (coverDp * dp).roundToInt().coerceAtLeast(1),
                dp = dp,
                cornerPx = cornerPx * scale,
                panelStartPx = ((coverDp + PANEL_GAP_DP) * density).roundToInt(),
                panelEdgePx = (PANEL_EDGE_DP * density).roundToInt(),
            )
        }
    }
}
