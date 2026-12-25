package app.aether.player

import app.aether.core.model.Outcome
import app.aether.core.model.SourceError
import app.aether.core.model.Stream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** No media was opened. Keep this distinct from a failure while reading a chosen stream. */
internal class StreamLookupFailure(val error: SourceError) : IOException(
    when (error) {
        SourceError.Offline -> "You're offline"
        SourceError.Network -> "The connection dropped"
        is SourceError.RateLimited -> "The music service is busy"
        is SourceError.NotFound -> "This song is no longer available"
        is SourceError.NotPlayable -> "This song can't play right now"
        is SourceError.Server -> "The music service didn't respond correctly"
        else -> "This song couldn't be loaded"
    },
)

/** Keep the original item buffering while retrying. Cancelling the source also cancels the wait. */
internal suspend fun lookupForPlayback(
    wait: suspend (Long) -> Unit = { delay(it) },
    lookup: suspend () -> Outcome<Stream>,
): Stream {
    var attempts = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        when (val result = lookup()) {
            is Outcome.Ok -> return result.value
            is Outcome.Err -> {
                val transient = when (val error = result.error) {
                    SourceError.Network -> true
                    is SourceError.Server -> error.code?.let { it in 500..599 } ?: true
                    is SourceError.NotPlayable -> error.retryable
                    else -> false
                }
                if (!transient || attempts >= 2) throw StreamLookupFailure(result.error)
                wait(if (attempts++ == 0) 750L else 2_500L)
            }
        }
    }
}

/** A stalled connection cannot earn a new retry budget just by waiting. */
internal class PlaybackRecovery {
    private var attempts = 0
    private var lastPosition = 0L
    private var played = 0L

    fun reset() {
        attempts = 0
        played = 0L
    }

    fun progress(position: Long) {
        if (attempts == 0) return
        // Bound each sample so a seek doesn't count as a minute of listening.
        played += (position - lastPosition).coerceIn(0L, 4_000L)
        lastPosition = position
        if (played >= 60_000L) reset()
    }

    fun failed(position: Long): Int? {
        if (attempts >= 2) return null
        lastPosition = position
        played = 0L
        return ++attempts
    }
}
