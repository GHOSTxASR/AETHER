package app.aether.sources.youtube

import app.aether.core.model.MediaEntity
import app.aether.core.model.Outcome
import app.aether.core.model.Track
import app.aether.ytmusic.YouTubeMusic
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient

/**
 * What a search answers live, both halves of it as Discover asks for them (the mixed results, and the
 * songs alone), and what's suggested as it's typed, with how long each took:
 * `./gradlew :sources:youtube:searchCheck -Pq="flashing lights kanye west" -Pregion=IN`.
 *
 * With `-Pguests=20` it asks the first search as that many different guests instead, and says what each was
 * told: some are refused whatever they ask for.
 */
fun main(args: Array<String>): Unit = runBlocking {
    val options = args.associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val region = options["region"]?.ifBlank { null } ?: "IN"
    fun source() = YouTubeSource(YouTubeMusic(language = { "en" }, region = { region }), YouTubeStreamResolver(OkHttpClient(), region = { region }))
    val asked = options["q"].orEmpty().split('|').map { it.trim() }.filter { it.isNotEmpty() }
    options["guests"]?.toIntOrNull()?.let { guests ->
        val told = (1..guests).chunked(4).flatMap { few ->
            few.map { async { source().let { s -> List(2) { timed { s.search(asked.first(), null) } } } } }.map { it.await() }
        }
        told.forEachIndexed { i, answers ->
            println("guest ${i + 1}: " + answers.joinToString("; then ") { (ms, r) -> if (r is Outcome.Ok) "${r.value.items.size} results, $ms ms" else "${(r as Outcome.Err).error}, $ms ms" })
        }
        kotlin.system.exitProcess(0)
    }
    val source = source()
    for (q in asked) {
        println("== $q ($region)")
        val mixed = async { timed { source.search(q, null) } }
        val songs = async { timed { source.searchSongs(q) } }
        val typed = async { timed { source.suggestions(q) } }
        mixed.await().let { (ms, r) ->
            println("mixed, $ms ms" + if (r is Outcome.Err) ": ${r.error}" else "")
            (r as? Outcome.Ok)?.value?.let { found ->
                println("  filters: ${found.filters.joinToString { it.label }}")
                found.items.take(14).forEach { println("  ${line(it)}") }
            }
        }
        songs.await().let { (ms, r) ->
            println("songs, $ms ms" + if (r is Outcome.Err) ": ${r.error}" else "")
            (r as? Outcome.Ok)?.value?.items?.take(8)?.forEach { println("  ${line(it)}") }
        }
        typed.await().let { (ms, r) ->
            println("suggested, $ms ms" + if (r is Outcome.Err) ": ${r.error}" else "")
            (r as? Outcome.Ok)?.value?.let { s ->
                s.queries.forEach { println("  \"$it\"") }
                s.items.forEach { println("  ${line(it)}") }
            }
        }
    }
    kotlin.system.exitProcess(0)
}

private suspend fun <T> timed(ask: suspend () -> T): Pair<Long, T> {
    val from = System.nanoTime()
    val answer = ask()
    return (System.nanoTime() - from) / 1_000_000 to answer
}

private fun line(e: MediaEntity): String =
    if (e is Track) "${e.kind} ${e.title} - ${e.artists.joinToString { it.name }} [${e.album?.title}] ${e.durationMs?.div(1000)}s ${e.id.key}"
    else "${e::class.simpleName} ${e.title} - ${e.subtitle}"
