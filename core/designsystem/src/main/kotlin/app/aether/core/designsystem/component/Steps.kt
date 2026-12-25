package app.aether.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.theme.Motion
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import app.aether.core.designsystem.theme.FluidSpring
import app.aether.core.designsystem.theme.Glide
import kotlinx.coroutines.launch

/**
 * The steps inside a sheet, moving as AETHER's pages do: a deeper one ([depth]) comes in from the right
 * while the one before drifts left and goes, and going back it's the other way. They stand on glass, with
 * nothing of their own behind them, so the one leaving is gone before the one coming is over it.
 *
 * [onBack] is the way back from the step that's open, null on the first: Android's back gesture draws the
 * step after the thumb as it does a page, and let go early it settles where it was.
 */
@Composable
fun <T> Steps(step: T, depth: (T) -> Int, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null, content: @Composable (T) -> Unit) {
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val drawn = remember { Glide(0f) }
    PredictiveBackHandler(enabled = onBack != null) { progress ->
        try {
            progress.collect { if (!reduce) drawn.follow(FluidSpring.rubberBand(it.progress, 1f, 0.35f)) }
            onBack?.invoke()
        } finally {
            // Gone back from, it goes on from under the thumb; taken back, it settles.
            scope.launch { drawn.to(0f, Settles) }
        }
    }
    AnimatedContent(
        targetState = step,
        modifier = modifier.graphicsLayer { translationX = drawn.value * size.width * DrawnFar },
        transitionSpec = {
            val comes = fadeIn(Motion.fluid(0.42f, 1f))
            val goes = fadeOut(Motion.fluid(0.2f, 1f))
            if (reduce) (comes togetherWith goes) using null
            else {
                val deeper = depth(targetState) > depth(initialState)
                val slide = Motion.fluid(0.4f, 1f, IntOffset(1, 1))
                ((slideInHorizontally(slide) { if (deeper) it else -it / 3 } + comes) togetherWith (slideOutHorizontally(slide) { if (deeper) -it / 3 else it } + goes)) using null
            }
        },
        label = "steps",
    ) { content(it) }
}

private val Settles = FluidSpring(0.4f, 1f)

/** How much of its width a step gives to a back gesture drawn all the way; the rubber band leaves about a quarter of that. */
private const val DrawnFar = 0.6f

/**
 * What scrolls under a sheet's head goes into the glass, not off a hard edge: over its first [over] it
 * fades, as far as it has been scrolled, so at the top nothing is dimmed.
 */
fun Modifier.fadesUnderHead(state: ScrollState, over: Dp = 28.dp): Modifier = fadesUnderHead(over) { state.value.toFloat() }

fun Modifier.fadesUnderHead(state: LazyListState, over: Dp = 28.dp): Modifier =
    fadesUnderHead(over) { if (state.firstVisibleItemIndex > 0) Float.MAX_VALUE else state.firstVisibleItemScrollOffset.toFloat() }

private fun Modifier.fadesUnderHead(over: Dp, scrolled: () -> Float): Modifier = this
    .graphicsLayer { compositingStrategy = if (scrolled() > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithCache {
        val tall = over.toPx()
        val fade = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = tall)
        onDrawWithContent {
            drawContent()
            val by = (scrolled() / tall).coerceIn(0f, 1f)
            // Less of it while it has only begun to scroll: the fade comes in with the first of the scroll.
            if (by > 0f) drawRect(fade, size = Size(size.width, tall * by), blendMode = BlendMode.DstIn)
        }
    }
