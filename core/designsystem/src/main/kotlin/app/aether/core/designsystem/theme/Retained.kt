package app.aether.core.designsystem.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Keeps this as a picture of itself: Android draws it once into a texture and reuses that until
 * something in it changes. A page scrolled, or the glass over it sampling it again, then costs one
 * quad here instead of every path and shader in it, on every frame. For what's small, costly to draw
 * and rarely changes: a folder's two paintings, a capsule on the moving ribbon, a print. Never for a
 * section or a page: these textures stay in graphics memory, which has a budget (see [separate]).
 *
 * It clips to its own bounds: nothing inside may paint past them. Not for what changes every frame.
 *
 * It keeps best with no other layers inside it. The glass samples the page by reference, so Android
 * meets the page's layers twice a frame, and on the second visit it can't tell what changed: a layer
 * with layers inside is drawn again, though only its own few lines, with those inside still kept.
 */
fun Modifier.retained(): Modifier = this then RetainedLayer

private val RetainedLayer = Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }

/**
 * Cache a static picture, its fade and its lettering as one card. A continuous clip on
 * each draw command uploaded card-sized masks on every scroll frame on A059. Erase the
 * corners once inside the isolated layer, so nothing behind the card is affected.
 * For visual clipping only. The parent still owns the gesture and its hit area. [scale] sizes the
 * whole of it, on the layer it's kept in, so a card that gives under a finger isn't drawn again.
 */
fun Modifier.retainedClip(shape: Shape, scale: (() -> Float)? = null): Modifier = this.then(
    if (scale == null) RetainedLayer else Modifier.graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
        val s = scale()
        scaleX = s
        scaleY = s
    },
).drawWithCache {
    val outside = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(Offset.Zero, size))
        addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache))
    }
    // A single disconnected path still has card-sized bounds. Split the empty
    // corners so the first draw after a tab switch uploads only the actual cuts.
    val cuts = if (shape === Corners.Large || shape === Corners.Medium || shape === Corners.Sleeve) {
        val halfW = size.width / 2f
        val halfH = size.height / 2f
        List(4) { index ->
            val x = (index % 2) * halfW
            val y = (index / 2) * halfH
            val quadrant = Path().apply { addRect(Rect(x, y, x + halfW, y + halfH)) }
            Path().apply { op(outside, quadrant, PathOperation.Intersect) }
        }.takeIf { parts -> parts.none { it.isEmpty } }
    } else null
    onDrawWithContent {
        drawContent()
        if (cuts == null) drawPath(outside, Color.Black, blendMode = BlendMode.DstOut)
        else cuts.forEach { drawPath(it, Color.Black, blendMode = BlendMode.DstOut) }
    }
}

/**
 * Gives this a drawing of its own, with no texture behind it: when something beside it changes, it
 * isn't recorded again, and when it moves, nothing in it is. For whole sections and pages, which are
 * too large to be [retained]: a texture for each of those, in every room, held graphics memory at
 * Android's limit (372 MB on this phone) with little of it free.
 */
fun Modifier.separate(): Modifier = this then SeparateLayer

private val SeparateLayer = Modifier.graphicsLayer { }
