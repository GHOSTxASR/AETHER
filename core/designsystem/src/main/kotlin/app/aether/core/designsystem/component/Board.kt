package app.aether.core.designsystem.component

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.theme.Corners
import coil3.transform.Transformation
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * The board every card is cut from: matte, almost black, with a light above it and to the left. It's
 * worked out a pixel at a time, once for each size of card, and kept: the light falling off across it, its
 * tooth (which is also what keeps so dark and slow a fade from showing as bands), its edge catching the
 * light along the top, and the opening its cover is set into, with a dark line round it and a lip under it.
 * Drawing a card's board is then one small picture, whatever it's made of.
 *
 * It's kept as light alone, a byte a pixel, and drawn white over black ([drawBoard]).
 */
internal object Boards {
    private data class Cut(val width: Int, val height: Int, val opening: Int, val edge: Boolean, val density: Float)

    private val cut = object : LinkedHashMap<Cut, ImageBitmap>(Kept, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Cut, ImageBitmap>): Boolean = size > Kept
    }

    /** The board for a card of this size, with an [opening] for its cover; [edge] off where a picture runs over it. */
    fun of(scope: CacheDrawScope, opening: Rect?, edge: Boolean = true): ImageBitmap {
        val w = scope.size.width.toInt().coerceAtLeast(1)
        val h = scope.size.height.toInt().coerceAtLeast(1)
        return cut.getOrPut(Cut(w, h, opening?.height?.toInt() ?: 0, edge, scope.density)) { make(scope, w, h, opening, edge) }
    }

    private fun make(scope: CacheDrawScope, w: Int, h: Int, opening: Rect?, edge: Boolean): ImageBitmap {
        val board = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val line = board.rowBytes
        val bytes = ByteArray(line * h)
        // How far each column is from the light, squared, as a part of its reach; a row adds its own.
        val across = FloatArray(w) { x -> ((x + 0.5f - w * LightX) / (w * LightWide)).let { it * it } }
        for (y in 0 until h) {
            val down = ((y + 0.5f - h * LightY) / (h * LightTall)).let { it * it }
            val base = Top + (Foot - Top) * min(1f, y / (h * 0.86f))
            val tooth = (y and Tile - 1) * Tile
            for (x in 0 until w) {
                val far = across[x] + down
                val lit = if (far < 1f) falloff[(far * falloff.lastIndex).toInt()] else 0f
                bytes[y * line + x] = (base + Light * lit + grain[tooth + (x and Tile - 1)] + 0.5f).toInt().toByte()
            }
        }
        board.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))

        with(scope) {
            val canvas = android.graphics.Canvas(board)
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = android.graphics.Color.WHITE }
            if (opening != null) {
                val hole = outline(Corners.SleeveArtwork, opening).asAndroidPath()
                // The lip under the opening, where the board's cut edge faces the light; then the cut itself.
                pen.strokeWidth = 1.dp.toPx()
                pen.alpha = 28
                canvas.save()
                canvas.translate(0f, 0.7f * density)
                canvas.drawPath(hole, pen)
                canvas.restore()
                pen.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                pen.strokeWidth = 0.7f * density
                pen.alpha = 190
                canvas.drawPath(hole, pen)
                pen.style = Paint.Style.FILL
                pen.alpha = 255
                canvas.drawPath(hole, pen)
                pen.style = Paint.Style.STROKE
                pen.xfermode = null
            }
            if (edge) {
                pen.strokeWidth = EdgeWidth.toPx()
                pen.alpha = 255
                pen.shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(0x38FFFFFF, 0x13FFFFFF, 0x0AFFFFFF), floatArrayOf(0f, 0.3f, 1f), Shader.TileMode.CLAMP,
                )
                canvas.drawPath(edgeOf(Corners.Sleeve).asAndroidPath(), pen)
            }
        }
        return board.asImageBitmap()
    }

    private const val Kept = 12

    // Greys, of 255: the board at its head and its foot, and what the light adds where it's nearest.
    private const val Top = 28f
    private const val Foot = 18f
    private const val Light = 21f

    // Where the light stands over the card, and how far it reaches, as parts of its width and height.
    private const val LightX = 0.32f
    private const val LightY = -0.08f
    private const val LightWide = 0.95f
    private const val LightTall = 0.48f

    /** Smooth at both ends, by the square of the distance: no point to the light, and no edge to it either. */
    private val falloff = FloatArray(512) { i ->
        val r = kotlin.math.sqrt(i / 511f)
        1f - r * r * (3f - 2f * r)
    }

    private const val Tile = 128

    /** The board's tooth: noise a step or two of grey deep, most of it near none. */
    private val grain = Random(7).let { r -> FloatArray(Tile * Tile) { (r.nextFloat() + r.nextFloat() - 1f) * 2.3f } }
}

private val EdgeWidth = 1.dp

/** [shape] cut at [place], as a path. */
internal fun CacheDrawScope.outline(shape: Shape, place: Rect): Path = Path().apply {
    addOutline(shape.createOutline(place.size, layoutDirection, this@outline))
    translate(place.topLeft)
}

/** The line just inside a card's own outline, where its edge is lit. */
internal fun CacheDrawScope.edgeOf(shape: Shape): Path {
    val half = EdgeWidth.toPx() / 2f
    return outline(shape, Rect(half, half, size.width - half, size.height - half))
}

/** The edge of the card that's playing: lit all the way round, by [amount]. */
internal fun DrawScope.drawLitEdge(edge: Path, amount: Float) {
    if (amount > 0.004f) drawPath(edge, LitEdge, alpha = amount.coerceAtMost(1f), style = Stroke(1.2.dp.toPx()))
}

private val LitEdge = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.8f), 0.45f to Color.White.copy(alpha = 0.3f), 1f to Color.White.copy(alpha = 0.42f))

/** [image] filling [place], cropped about its middle, as paint for whatever is cut there. */
internal fun filling(image: ImageBitmap, place: Rect): Brush {
    val shader = android.graphics.BitmapShader(image.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val scale = max(place.width / image.width, place.height / image.height)
    shader.setLocalMatrix(
        android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate(place.left + (place.width - image.width * scale) / 2f, place.top + (place.height - image.height * scale) / 2f)
        },
    )
    return ShaderBrush(shader)
}

/**
 * The light a cover throws on the board it's set in: the lower half of it, far out of focus and in grey,
 * mirrored about its bottom edge and dying away from there. A few dozen pixels, worked out once and kept
 * with the pictures, and added to the board's own light.
 */
internal object CoverLight : Transformation() {
    /** What the cover is asked for at to make it. */
    const val PX = 32
    private const val WIDE = 20
    private const val TALL = 24

    override val cacheKey: String = "cover-light-1"

    override suspend fun transform(input: Bitmap, size: coil3.size.Size): Bitmap {
        val w = input.width
        val h = input.height
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        var light = FloatArray(WIDE * TALL)
        for (y in 0 until TALL) {
            // From the bottom edge up, whichever side of it this row is on.
            val from = ((1f - abs(y - (TALL - 1) / 2f) / TALL) * (h - 1)).toInt().coerceIn(0, h - 1)
            for (x in 0 until WIDE) {
                val c = px[from * w + (x * (w - 1)) / (WIDE - 1)]
                light[y * WIDE + x] = 0.2126f * ((c shr 16) and 0xFF) + 0.7152f * ((c shr 8) and 0xFF) + 0.0722f * (c and 0xFF)
            }
        }
        repeat(3) { light = soften(soften(light, 1, 0), 0, 1) }
        val out = IntArray(WIDE * TALL)
        for (y in 0 until TALL) {
            val away = abs(y - (TALL - 1) / 2f) / ((TALL - 1) / 2f)
            val left = 1f - away * away * (3f - 2f * away)
            for (x in 0 until WIDE) {
                val v = (light[y * WIDE + x] * left).toInt().coerceIn(0, 255)
                out[y * WIDE + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        return Bitmap.createBitmap(out, WIDE, TALL, Bitmap.Config.ARGB_8888)
    }

    /** Each point as the middle of five along one way, the edges held. */
    private fun soften(from: FloatArray, dx: Int, dy: Int): FloatArray = FloatArray(from.size) { i ->
        val x = i % WIDE
        val y = i / WIDE
        var sum = 0f
        for (k in -2..2) sum += from[(y + k * dy).coerceIn(0, TALL - 1) * WIDE + (x + k * dx).coerceIn(0, WIDE - 1)]
        sum / 5f
    }
}

/**
 * What stands where there's no cover: a blank record, its grooves catching the light. Drawn to fill
 * [place], inside [hole].
 */
internal fun DrawScope.drawBlankRecord(place: Rect, hole: Path) {
    val centre = place.center
    val r = min(place.width, place.height) / 2f
    drawPath(
        hole,
        Brush.sweepGradient(
            0f to Color(0xFF0D0D0D), 0.32f to Color(0xFF0B0B0B), 0.40f to Color(0xFF272727), 0.49f to Color(0xFF0D0D0D),
            0.86f to Color(0xFF0C0C0C), 0.925f to Color(0xFF2B2B2B), 1f to Color(0xFF0D0D0D), center = centre,
        ),
    )
    val fine = Stroke(max(1f, 0.4.dp.toPx()))
    val grooves = if (r > 40.dp.toPx()) 15 else 6
    repeat(grooves) { i -> drawCircle(Color.White.copy(alpha = if (i % 5 == 4) 0.09f else 0.05f), r * (0.42f + 0.48f * i / (grooves - 1)), centre, style = fine) }
    drawCircle(Color.Black, r * 0.37f, centre)
    drawCircle(Color(0xFF1C1C1C), r * 0.345f, centre)
    drawCircle(Color.White.copy(alpha = 0.10f), r * 0.345f, centre, style = fine)
    drawCircle(Color.Black, r * 0.055f, centre)
    drawCircle(Color.White.copy(alpha = 0.2f), r * 0.055f, centre, style = fine)
}

/** The blank record in the whole of what's drawn: a small cover in a row. */
internal fun DrawScope.drawBlankRecord() =
    drawBlankRecord(Rect(Offset.Zero, size), Path().apply { addRect(Rect(Offset.Zero, Size(size.width, size.height))) })
