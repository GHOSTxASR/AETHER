package app.aether.ui.search

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.art.edgeRefraction
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.model.Artwork
import app.aether.ui.LocalRoomsHidden
import kotlinx.coroutines.flow.first

/**
 * The background while the field is empty (the glass carousel recording): new covers drift past on
 * the inside of a curve, bending light as they reach the edges. Untouchable, dimmed under the
 * heading, so it never competes with the words. It belongs to the top of the page: as the page
 * scrolls ([away] 0 to 1) it rises a little slower than the page, goes out of focus and sinks into
 * the black under the status bar's frost, and once gone it stops drifting.
 */
@Composable
internal fun DriftingCovers(covers: List<Artwork>, away: () -> Float, modifier: Modifier = Modifier) {
    val state = rememberLazyListState()
    val reduce = LocalReduceMotion.current
    val density = LocalDensity.current
    val roomsHidden = LocalRoomsHidden.current
    // As the mood ribbon does: between the list's own occasional steps it slides as one picture, by
    // fractions of a pixel, which the list alone can't (it can only stand on whole ones).
    val slide = remember { mutableFloatStateOf(0f) }
    val slack = with(density) { 96.dp.toPx() }
    if (!reduce) LaunchedEffect(covers.size) {
        // The covers drift for as long as they can be seen; scrolled away, or with the room out of
        // sight, they ask for no frames at all.
        while (true) {
            snapshotFlow { away() < 1f && !roomsHidden() }.first { it }
            var pace = 0f
            var then = withFrameNanos { it }
            while (away() < 1f && !roomsHidden()) {
                val now = withFrameNanos { it }
                val dt = ((now - then) / 1e9f).coerceIn(0f, 0.05f)
                then = now
                pace += (1f - pace) * (1f - kotlin.math.exp(-dt / 0.6f))
                slide.floatValue += 0.55f * 60f * dt * pace
                if (slide.floatValue >= slack) {
                    val whole = slide.floatValue.toInt()
                    state.dispatchRawDelta(whole.toFloat())
                    slide.floatValue -= whole
                }
            }
        }
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(430.dp)
            .graphicsLayer {
                val a = away()
                alpha = 1f - a
                translationY = -a * with(density) { 120.dp.toPx() }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && a > 0.01f) {
                    val r = a * with(density) { 26.dp.toPx() }
                    renderEffect = BlurEffect(r, r, TileMode.Decal)
                }
            },
    ) {
        LazyRow(
            state = state,
            userScrollEnabled = false,
            // As tall as a cover grows at the very edge (4.8 to 202.8 dp down it) and no taller: the row
            // stood half empty, and all of it was bent again on every frame the covers drift.
            modifier = Modifier.fillMaxWidth().padding(top = 70.dp).height(204.dp)
                .edgeRefraction(edgeFraction = 0.3f, pull = 0.7f, liftFraction = 0.32f, chromaDp = 6f, smearDp = 10f, centreDp = 150f, overhang = false)
                .layout { measurable, constraints ->
                    val wide = constraints.maxWidth + slack.toInt() + 1
                    val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
                    layout(constraints.maxWidth, placeable.height) {
                        placeable.placeWithLayer(0, 0) { translationX = -slide.floatValue }
                    }
                },
            contentPadding = PaddingValues(top = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(Int.MAX_VALUE / 2) { i ->
                val art = covers[i % covers.size]
                TreatedArtwork(art, ArtTreatment.Print, Modifier.width(150.dp).aspectRatio(1f).clip(RoundedCornerShape(3.dp)), sizeHintPx = 300)
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black,
                    0.3f to Color.Black.copy(alpha = 0.28f),
                    0.55f to Color.Black.copy(alpha = 0.82f),
                    0.72f to Color.Black.copy(alpha = 0.7f),
                    1f to Color.Black,
                ),
            ),
        )
    }
}
