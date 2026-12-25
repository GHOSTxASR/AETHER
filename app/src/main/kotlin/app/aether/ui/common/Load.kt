package app.aether.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.aether.Container
import app.aether.core.model.Outcome
import app.aether.core.model.SourceError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

val LocalContainer = staticCompositionLocalOf<Container> { error("No container") }

/** A screen's data: on its way, there, or not coming (with why, and what to do). */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Failed(val title: String, val body: String) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

fun SourceError.explain(): Load.Failed = when (this) {
    SourceError.Offline -> Load.Failed("You're offline", "Connect to the internet, then try again. Your library still plays what's on this phone.")
    SourceError.Network -> Load.Failed("The connection dropped", "Check your network and try again.")
    is SourceError.RateLimited -> Load.Failed("The music service is busy", "Give it a moment, then try again.")
    SourceError.AuthRequired -> Load.Failed("Sign in to see this", "This needs a YouTube Music account.")
    // The session was refused: it ended (signed out elsewhere, or a password changed), not the page.
    SourceError.AuthExpired -> Load.Failed("Your sign-in has ended", "In Settings, sign out of YouTube Music and sign in again.")
    is SourceError.NotFound -> Load.Failed("This isn't here any more", "It may have been removed by the music service.")
    is SourceError.NotPlayable -> Load.Failed("This can't play right now", reason ?: "Try again later.")
    SourceError.Unsupported -> Load.Failed("Not available", "This source doesn't offer it.")
    is SourceError.Server -> Load.Failed("The music service didn't answer", "Try again in a moment.")
}

/**
 * Answers kept for a while, so going back to a page shows it at once instead of loading it again.
 * Keys are the request; a failure is never kept.
 */
class Catalog(private val ttlMs: Long = 15 * 60 * 1000L, private val capacity: Int = 200) {
    private class Entry(val at: Long, val value: Any?)
    private val map = object : LinkedHashMap<String, Entry>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > capacity
    }

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun <T> peek(key: String): T? = map[key]?.takeIf { System.currentTimeMillis() - it.at < ttlMs }?.value as T?

    @Synchronized
    fun put(key: String, value: Any?) { map[key] = Entry(System.currentTimeMillis(), value) }

    @Synchronized
    fun forget(key: String) { map.remove(key) }

    /** Everything: after signing in or out, every page is the account's (or the guest's) afresh. */
    @Synchronized
    fun clear() {
        map.clear()
        ahead.clear()
    }

    private val ahead = HashMap<String, Deferred<Outcome<Any?>>>()

    /**
     * Asks for a page's data before the page is there: Home's, while the opening film has the screen.
     * [rememberLoad] takes that answer over, or waits for it, instead of asking a second time.
     */
    @Synchronized
    fun <T> askAhead(key: String, scope: CoroutineScope, load: suspend () -> Outcome<T>) {
        if (peek<T>(key) == null && key !in ahead) ahead[key] = scope.async { load() }
    }

    /** The answer to what was asked ahead for [key], once; null where nothing was. */
    @Suppress("UNCHECKED_CAST")
    internal suspend fun <T> answerAhead(key: String): Outcome<T>? = synchronized(this) { ahead.remove(key) }?.await() as Outcome<T>?
}

/** What Home's own page, unfiltered, is known by in the [Catalog]. */
const val HomeKey = "home:"

/**
 * Whether asking again could do any good by itself: there was no connection, or the service had a bad
 * moment. What it refused for a reason, it would refuse again; and one that's busy is left alone.
 */
internal val SourceError.passes: Boolean
    get() = this == SourceError.Offline || this == SourceError.Network || this is SourceError.Server

/** How long a page that failed waits before asking again by itself. Three times; then only for something to change. */
private val AskAgainMs = longArrayOf(4_000, 15_000, 60_000)

/**
 * Waits until a page that failed is worth asking for again. [ready] is whether there's a connection and
 * AETHER is on screen: with it, after [afterMs]; without it, or once it's gone, as soon as it's back.
 */
internal suspend fun untilWorthAsking(ready: Flow<Boolean>, afterMs: Long?) {
    val now = ready.distinctUntilChanged()
    val gone = if (afterMs == null) now.first { !it } else withTimeoutOrNull(afterMs) { now.first { !it } }
    if (gone != null) now.first { it }
}

/** Whether there's a connection and AETHER is on screen, followed: when a page may ask for things by itself. */
@Composable
internal fun rememberReady(): Flow<Boolean> {
    val online = LocalContainer.current.online.now
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return remember(online, lifecycle) { combine(online, lifecycle.currentStateFlow) { up, at -> up && at.isAtLeast(Lifecycle.State.STARTED) } }
}

/**
 * Asks until there's an answer, or a refusal that would only be repeated. A page whose first request met
 * a connection still waking up had stayed empty until it was touched (Home, for a whole session); now it
 * says what's wrong and mends itself, the notice staying up until there's something to show instead.
 */
internal suspend fun <T> askUntilAnswered(ready: Flow<Boolean>, ask: suspend () -> Outcome<T>, show: (Load<T>) -> Unit) {
    var asked = 0
    while (true) {
        when (val answer = ask()) {
            is Outcome.Ok -> return show(Load.Ready(answer.value))
            is Outcome.Err -> {
                show(answer.error.explain())
                if (!answer.error.passes) return
            }
        }
        untilWorthAsking(ready, AskAgainMs.getOrNull(asked++))
    }
}

/**
 * Loads [key]'s data once (or takes it from the catalog), and offers a retry; a failure that may pass is
 * tried again by itself ([askUntilAnswered]). The state survives recomposition; leaving and coming back
 * reads the catalog. Not [enabled], nothing is asked for (what's already in the catalog still shows).
 */
@Composable
fun <T> rememberLoad(key: String, enabled: Boolean = true, load: suspend () -> Outcome<T>): Pair<Load<T>, () -> Unit> {
    val catalog = LocalContainer.current.catalog
    val ready = rememberReady()
    val attempt = remember(key) { mutableIntStateOf(0) }
    val state: MutableState<Load<T>> = remember(key) {
        mutableStateOf(catalog.peek<T>(key)?.let { Load.Ready(it) } ?: Load.Loading)
    }
    LaunchedEffect(key, attempt.intValue, enabled) {
        if (!enabled) return@LaunchedEffect
        if (state.value is Load.Ready && attempt.intValue == 0) return@LaunchedEffect
        state.value = Load.Loading
        askUntilAnswered(ready, { catalog.answerAhead<T>(key) ?: load() }) {
            if (it is Load.Ready) catalog.put(key, it.value)
            state.value = it
        }
    }
    return state.value to { attempt.intValue++ }
}
