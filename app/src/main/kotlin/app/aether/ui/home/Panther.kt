package app.aether.ui.home

import android.content.Context
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.aether.R
import app.aether.core.designsystem.art.Picture
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.theme.Motion
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/** The film's own shape, and its still's. */
internal const val PantherAspect = 1080f / 1056f

/** How long the cub rests between one time through its film and the next. */
internal const val PantherRestMs = 10_000L

/** How long Listen must have been still before the cub moves. */
internal const val PantherStillMs = 1_200L

/** Out of sight this long, the film is let go, and the phone has its decoder back. */
internal const val PantherLetGoMs = 4_000L

/**
 * The cub at the head of Listen: a baby panther as a jeweller makes one, in diamonds and onyx, at rest on
 * black glass. It looks round, blinks, settles, and is still for [PantherRestMs] before it moves again. Black and
 * white but for its emerald eyes, the one colour on the page that isn't a cover's.
 *
 * The film ends on the very frame it begins with (`res/raw/listen_panther.mp4`), so where it stops is where
 * it starts, and that frame is also the still beneath it: what shows before the film is ready, with reduced
 * motion, and on a phone that can't play it. The film has no sound and never touches the music. It's made
 * only once Listen is [still], pauses while it can't be [seen], and is let go when that goes on or the app is left.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun Panther(seen: () -> Boolean, still: () -> Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val reduce = LocalReduceMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var film by remember { mutableStateOf<PantherFilm?>(null) }
    if (!reduce) LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var plays = true
            while (plays) {
                stillFor(PantherStillMs, still)
                val made = PantherFilm(context)
                film = made
                try {
                    plays = untilGone(seen) {
                        showPanther(made, seen, still) { made.shown.animateTo(1f, Motion.fluid(0.5f, 1f)) }
                    }
                } finally {
                    film = null
                    made.player.release()
                }
            }
        }
    }
    Box(modifier) {
        Picture("android.resource://${context.packageName}/${R.drawable.art_panther}", 1080, Modifier.fillMaxSize())
        film?.let { showing ->
            key(showing) {
                AndroidView(
                    factory = { c -> TextureView(c).also { showing.player.setVideoTextureView(it) } },
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = showing.shown.value },
                )
            }
        }
    }
}

/** A film as its loop sees it. */
internal interface Reel {
    /** Its first frame is on the screen. */
    val framed: Boolean

    /** It has come to its end. */
    val over: Boolean

    /** This phone can't play it. */
    val failed: Boolean

    fun roll(on: Boolean)

    fun rewind()
}

/**
 * [reel] through once and then at rest, over and over; [reveal] brings it up over its still the first time.
 * Out of sight it waits where it is. Returns only if it can't be played.
 */
internal suspend fun showPanther(reel: Reel, seen: () -> Boolean, still: () -> Boolean, reveal: suspend () -> Unit) {
    snapshotFlow { reel.framed || reel.failed }.first { it }
    if (reel.failed) return
    reveal()
    while (true) {
        coroutineScope {
            val waits = launch { snapshotFlow { seen() }.collect { reel.roll(it) } }
            snapshotFlow { reel.over || reel.failed }.first { it }
            waits.cancel()
        }
        if (reel.failed) return
        // At rest, in the pose it began in. Come back to after a time away, it moves again without the wait.
        withTimeoutOrNull(PantherRestMs - PantherStillMs) { snapshotFlow { seen() }.first { !it } }
        stillFor(PantherStillMs, still)
        reel.rewind()
    }
}

/** Runs [show] until it has been out of sight for [PantherLetGoMs]: true. False if it ended by itself. */
internal suspend fun untilGone(seen: () -> Boolean, show: suspend () -> Unit): Boolean = coroutineScope {
    val gone = async { stillFor(PantherLetGoMs) { !seen() } }
    val ended = async { show() }
    val wasGone = select {
        gone.onAwait { true }
        ended.onAwait { false }
    }
    coroutineContext.cancelChildren()
    wasGone
}

/** Returns once [still] has held, without a break, for [ms]; a break starts the wait again. */
internal suspend fun stillFor(ms: Long, still: () -> Boolean) {
    while (true) {
        snapshotFlow { still() }.first { it }
        val broken = withTimeoutOrNull(ms) { snapshotFlow { still() }.first { !it } }
        if (broken == null) return
    }
}

/** The cub's film on a player of its own, silent, standing on its first frame until it's told to [roll]. */
private class PantherFilm(context: Context) : Reel, Player.Listener {
    override var framed by mutableStateOf(false)
        private set
    override var over by mutableStateOf(false)
        private set
    override var failed by mutableStateOf(false)
        private set

    /** How far the film has come up over its still. */
    val shown = Animatable(0f)

    val player: ExoPlayer = ExoPlayer.Builder(context).build().also {
        it.setMediaItem(MediaItem.fromUri("android.resource://${context.packageName}/${R.raw.listen_panther}"))
        it.volume = 0f
        it.addListener(this)
        it.prepare()
    }

    override fun roll(on: Boolean) {
        player.playWhenReady = on
    }

    override fun rewind() {
        over = false
        player.seekTo(0)
    }

    override fun onRenderedFirstFrame() {
        framed = true
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        over = playbackState == Player.STATE_ENDED
    }

    override fun onPlayerError(error: PlaybackException) {
        failed = true
    }
}
