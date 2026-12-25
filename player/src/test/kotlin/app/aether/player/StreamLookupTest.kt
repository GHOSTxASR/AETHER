package app.aether.player

import app.aether.core.model.Outcome
import app.aether.core.model.SourceError
import app.aether.core.model.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class StreamLookupTest {
    @Test fun transientFailuresRecover() = runBlocking {
        val waits = mutableListOf<Long>()
        val stream = Stream("https://example.test/audio", cacheKey = "audio")
        val result = lookupForPlayback({ waits.add(it) }) {
            when (waits.size) {
                0 -> Outcome.Err(SourceError.NotPlayable("refused", retryable = true))
                1 -> Outcome.Err(SourceError.Network)
                else -> Outcome.Ok(stream)
            }
        }
        assertSame(stream, result)
        assertEquals(listOf(750L, 2500L), waits)
    }

    @Test fun stopsAfterThreeLookups() = runBlocking {
        var calls = 0
        assertFailsWith<StreamLookupFailure> {
            lookupForPlayback({}) {
                calls++
                Outcome.Err(SourceError.Server(503))
            }
        }
        assertEquals(3, calls)
    }

    @Test fun noRetryFromReasonTextOrPermanentFailure() = runBlocking {
        for (cause in listOf(SourceError.NotPlayable("refused"), SourceError.Offline, SourceError.Server(400))) {
            val failure = assertFailsWith<StreamLookupFailure> {
                lookupForPlayback({ error("unexpected retry") }) { Outcome.Err(cause) }
            }
            assertSame(cause, failure.error)
        }
    }

    @Test fun cancellationStopsRetry() = runBlocking {
        var calls = 0
        assertFailsWith<CancellationException> {
            lookupForPlayback({ throw CancellationException() }) {
                calls++
                Outcome.Err(SourceError.Network)
            }
        }
        assertEquals(1, calls)
    }

    @Test fun stallsAndSeeksDoNotRestoreBudget() {
        val recovery = PlaybackRecovery()
        assertEquals(1, recovery.failed(0))
        assertEquals(2, recovery.failed(0))
        repeat(90) { recovery.progress(0) }
        recovery.progress(90_000)
        assertNull(recovery.failed(90_000))
        repeat(60) { recovery.progress(91_000L + it * 1000L) }
        assertEquals(1, recovery.failed(150_000))
    }
}
