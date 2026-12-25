package app.aether.sources.youtube

import app.aether.core.model.Outcome
import app.aether.core.model.VideoStream
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.system.exitProcess

/**
 * How fast a music video's pictures come, live, against how fast they're needed
 * (`./gradlew :sources:youtube:videoCheck -Pids=ZbZSe6N_BXs`): asked for as one long request, as a player
 * asks by itself, and in bounded ranges, as AETHER reads every stream; from the start, and from the middle,
 * as after a jump. googlevideo paces the first way down.
 */
fun main(args: Array<String>) = runBlocking {
    val options = args.associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val seconds = options["seconds"]?.toIntOrNull() ?: 12
    val tall = options["height"]?.toIntOrNull() ?: 720
    val http = OkHttpClient()
    val resolver = YouTubeStreamResolver(http, region = { options["region"]?.ifBlank { null } ?: "US" })
    var failed = 0
    for (id in options["ids"].orEmpty().ifBlank { "ZbZSe6N_BXs" }.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
        val video = when (val r = resolver.video(id, tall)) {
            is Outcome.Ok -> r.value
            is Outcome.Err -> { failed++; println("✗ $id: ${r.error}"); continue }
        }
        val size = video.url.number("clen") ?: 0
        val lasts = video.url.number("dur") ?: 0
        val needs = if (lasts > 0) size / lasts / 1000 else 0
        println("$id: ${video.width}x${video.height} ${video.codec}, ${size / 1_000_000} MB for $lasts s: it needs $needs kB/s (client ${video.url.text("c")})")
        for ((from, name) in listOf(0L to "from the start", size / 2 to "from the middle")) {
            println("  $name, one long request: ${read(http, video, from, size, Long.MAX_VALUE, seconds)}")
            println("  $name, 1 MB ranges:      ${read(http, video, from, size, 1L shl 20, seconds)}")
        }
    }
    if (failed > 0) exitProcess(1)
}

/** Reads from [from] for [seconds] at most, [range] bytes a request: what came each second, in kB. */
private fun read(http: OkHttpClient, video: VideoStream, from: Long, size: Long, range: Long, seconds: Int): String {
    val each = LongArray(seconds)
    val begun = System.nanoTime()
    fun at() = ((System.nanoTime() - begun) / 1_000_000_000).toInt()
    var first = -1L
    var place = from
    val buffer = ByteArray(64 * 1024)
    while (place < size && at() < seconds) {
        val end = if (range == Long.MAX_VALUE) "" else "${minOf(size, place + range) - 1}"
        val request = Request.Builder().url(video.url).apply { video.headers.forEach { (k, v) -> header(k, v) } }.header("Range", "bytes=$place-$end").build()
        val got = http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) return "refused (${r.code})"
            val body = r.body?.byteStream() ?: return "nothing"
            var n = 0L
            while (at() < seconds) {
                val k = body.read(buffer)
                if (k < 0) break
                if (first < 0) first = (System.nanoTime() - begun) / 1_000_000
                each[at().coerceAtMost(seconds - 1)] += k.toLong()
                n += k
            }
            n
        }
        if (got == 0L) break
        place += got
        if (range == Long.MAX_VALUE) break
    }
    return "first byte $first ms, kB each second ${each.map { it / 1000 }.joinToString(" ")}  (${(place - from) / 1000} kB in all)"
}

private fun String.text(name: String): String? = Regex("[?&]$name=([^&]*)").find(this)?.groupValues?.get(1)
private fun String.number(name: String): Long? = text(name)?.substringBefore('.')?.toLongOrNull()
