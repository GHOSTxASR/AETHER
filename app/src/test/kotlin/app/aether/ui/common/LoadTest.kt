package app.aether.ui.common

import app.aether.core.model.Outcome
import app.aether.core.model.SourceError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A page that failed for a reason that passes asks again by itself, and never pesters a service that refused. */
@OptIn(ExperimentalCoroutinesApi::class)
class LoadTest {
    /** A page asking a service that fails [failures] in turn, then answers. */
    private class Asking(private val failures: List<SourceError>) {
        val ready = MutableStateFlow(true)
        val shown = ArrayList<Load<String>>()
        var times = 0

        suspend fun run() = askUntilAnswered(ready, { failures.getOrNull(times++)?.let { Outcome.Err(it) } ?: Outcome.Ok("songs") }) { shown += it }
    }

    private fun TestScope.asking(vararg failures: SourceError) = Asking(failures.toList()).also { a -> backgroundScope.launch { a.run() }; runCurrent() }

    @Test fun `a page whose first request fails fills itself`() = runTest {
        val page = asking(SourceError.Network)
        assertIs<Load.Failed>(page.shown.single())
        advanceTimeBy(4_001)
        assertEquals(Load.Ready("songs"), page.shown.last())
        assertEquals(2, page.times)
    }

    @Test fun `the notice stays up until there's an answer`() = runTest {
        val page = asking(SourceError.Server(500), SourceError.Server(502))
        advanceTimeBy(20_000)
        assertFalse(page.shown.any { it is Load.Loading }, "it went back to loading by itself")
        assertEquals(Load.Ready("songs"), page.shown.last())
    }

    @Test fun `without a connection it waits for one, however long, and asks at once when it's back`() = runTest {
        val page = Asking(listOf(SourceError.Offline))
        page.ready.value = false
        backgroundScope.launch { page.run() }
        advanceTimeBy(3_600_000)
        assertEquals(1, page.times, "it asked with no connection")
        page.ready.value = true
        runCurrent()
        assertEquals(2, page.times)
        assertEquals(Load.Ready("songs"), page.shown.last())
    }

    @Test fun `a connection lost while it waits is waited for`() = runTest {
        val page = asking(SourceError.Network)
        advanceTimeBy(2_000)
        page.ready.value = false
        advanceTimeBy(60_000)
        assertEquals(1, page.times)
        page.ready.value = true
        runCurrent()
        assertEquals(2, page.times)
    }

    @Test fun `it tries three times by itself, then only when something changes`() = runTest {
        val page = asking(*Array(9) { SourceError.Server(503) })
        advanceTimeBy(24 * 3_600_000L)
        assertEquals(4, page.times, "the first, and three more")
        page.ready.value = false
        runCurrent()
        page.ready.value = true
        runCurrent()
        assertEquals(5, page.times, "back on screen, or connected again, it's worth another try")
    }

    @Test fun `what was refused for a reason isn't asked for again`() = runTest {
        for (refusal in listOf(SourceError.RateLimited(null), SourceError.AuthRequired, SourceError.AuthExpired, SourceError.NotFound("album"), SourceError.Unsupported)) {
            val page = asking(refusal)
            advanceTimeBy(600_000)
            page.ready.value = false
            runCurrent()
            page.ready.value = true
            runCurrent()
            assertEquals(1, page.times, "$refusal")
        }
    }

    @Test fun `an answer is asked for once`() = runTest {
        val page = asking()
        advanceTimeBy(600_000)
        assertEquals(1, page.times)
        assertEquals(listOf<Load<String>>(Load.Ready("songs")), page.shown)
        assertTrue(currentTime >= 600_000)
    }
}
