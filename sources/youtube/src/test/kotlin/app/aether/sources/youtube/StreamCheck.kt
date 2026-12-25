package app.aether.sources.youtube

import app.aether.core.model.Outcome
import app.aether.ytmusic.YouTubeMusic
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import kotlin.system.exitProcess

/**
 * Resolves songs' streams live, as the player will, and says what each stream is
 * (`./gradlew :sources:youtube:streamCheck`): the first quick picks on Home, or the video ids given
 * (`-Pids=dQw4w9WgXcQ,...`), in the region given (`-Pregion=IN`). With `-Pdiagnose=true` it also asks
 * each of YouTube's apps on its own and says what each answers. A song that doesn't resolve fails the run.
 */
fun main(args: Array<String>) = runBlocking {
    val options = args.associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val region = options["region"]?.ifBlank { null } ?: "US"
    val resolver = YouTubeStreamResolver(OkHttpClient(), region = { region })
    val source = YouTubeSource(YouTubeMusic(language = { "en" }), resolver)
    val ids = options["ids"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    val songs: List<Pair<String, String>> = if (ids.isNotEmpty()) {
        ids.map { it to it }
    } else {
        val home = (source.home() as? Outcome.Ok)?.value ?: run { println("✗ home didn't load"); exitProcess(1) }
        home.sections.flatMap { s -> s.items.filterIsInstance<app.aether.core.model.Track>() }
            .take(options["count"]?.toIntOrNull() ?: 4)
            .map { it.id.key to it.title }
    }
    println("Region $region, ${songs.size} songs")
    var failed = 0
    for ((id, title) in songs) {
        val started = System.currentTimeMillis()
        when (val r = resolver.resolve(id)) {
            is Outcome.Ok -> println("✓ $title ($id): ${r.value.mimeType} ${r.value.codec} ${r.value.bitrateKbps} kbps, ${r.value.sampleRateHz} Hz, in ${System.currentTimeMillis() - started} ms")
            is Outcome.Err -> { failed++; println("✗ $title ($id): ${r.error}") }
        }
        if (options["diagnose"] == "true") resolver.diagnose(id).forEach { (app, answer) -> println("    $app: $answer") }
        if (options["diagnose"] == "formats") resolver.diagnoseFormats(id).forEach { println("    $it") }
        // Guest after guest, each new: whether one that's refused stays refused, for this song and for others.
        if (options["diagnose"] == "guests") repeat(options["count"]?.toIntOrNull() ?: 10) { n ->
            val log = java.util.Collections.synchronizedList(mutableListOf<String>())
            val watched = OkHttpClient.Builder().addNetworkInterceptor { chain ->
                val r = chain.proceed(chain.request())
                val url = chain.request().url
                log += (if (url.host.endsWith("googlevideo.com")) "audio" else url.encodedPath.substringAfterLast('/')) + " " + r.code
                r
            }.build()
            val guest = YouTubeStreamResolver(watched, region = { region })
            for (song in listOf(id) + options["others"].orEmpty().split('+').filter { it.isNotBlank() }) {
                log.clear()
                val answer = guest.resolve(song)
                println("    guest ${n + 1}, $song: ${if (answer is Outcome.Ok) "serves" else (answer as Outcome.Err).error.toString()}  [${log.joinToString()}]")
            }
        }
        // Asked for over one internet and fetched over the other, as a phone with both can end up doing.
        if (options["diagnose"] == "internet") for (asked in listOf(4, 6)) for (fetched in listOf(4, 6)) {
            val answer = YouTubeStreamResolver(OkHttpClient.Builder().dns(Split(asked, fetched)).build(), region = { region }).resolve(id)
            println("    asked over IPv$asked, fetched over IPv$fetched: " + if (answer is Outcome.Ok) "serves" else (answer as Outcome.Err).error)
        }
    }
    if (failed > 0) exitProcess(1)
}

/** Names looked up in one internet only: YouTube's own hosts in [asked]'s, the audio's in [fetched]'s. */
private class Split(private val asked: Int, private val fetched: Int) : okhttp3.Dns {
    override fun lookup(hostname: String): List<java.net.InetAddress> {
        val six = (if (hostname.endsWith("googlevideo.com")) fetched else asked) == 6
        return okhttp3.Dns.SYSTEM.lookup(hostname).filter { (it is java.net.Inet6Address) == six }
            .ifEmpty { throw java.net.UnknownHostException("$hostname has no IPv${if (six) 6 else 4}") }
    }
}
