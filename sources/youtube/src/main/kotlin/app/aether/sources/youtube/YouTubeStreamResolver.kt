package app.aether.sources.youtube

import app.aether.core.model.Outcome
import app.aether.core.model.SourceError
import app.aether.core.model.Stream
import app.aether.core.model.VideoStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * A song's audio, the way PODIUM resolves it (its D-97/D-98 walk): YouTube's own apps are asked in
 * turn for the song, and a stream counts only once both its first and its last bytes have been
 * served — a check of the first bytes alone passes streams that are refused seconds into playback.
 * Measured 2026-11-03: `VISIONOS` plays; `IOS` and `ANDROID_VR` are refused without a PoToken but
 * stay in the walk, after it, for when that changes.
 *
 * Nothing about the listener goes with these requests: a guest visitor per app, no cookies. A guest is
 * kept only while YouTube serves it ([asGuest]).
 */
class YouTubeStreamResolver(
    private val http: OkHttpClient,
    private val region: () -> String = { "US" },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class App(val name: String, val id: Int, val version: String, val userAgent: String, val device: Map<String, Any>)

    private val visitors = ConcurrentHashMap<String, Pair<String, Long>>()
    private val resolved = ConcurrentHashMap<String, Stream>()

    /** Which app and format each resolved stream came from ("VISIONOS:251"). */
    private val servedVia = ConcurrentHashMap<String, String>()

    /** Per song, the app and format that failed it lately, and since when. */
    private val refused = ConcurrentHashMap<String, Pair<Set<String>, Long>>()

    /** The app that served last goes first next time. */
    @Volatile private var lastServed: String? = null

    suspend fun resolve(videoId: String, efficient: Boolean = false): Outcome<Stream> = withContext(Dispatchers.IO) {
        val key = "$videoId|$efficient"
        resolved[key]?.takeIf { (it.expiresAtMs ?: Long.MAX_VALUE) - now() > EXPIRY_MARGIN_MS }?.let { return@withContext Outcome.Ok(it) }
        val order = APPS.sortedBy { if (it.name == lastServed) 0 else 1 }
        var verdict: SourceError = SourceError.NotPlayable(null)
        for (app in order) {
            val outcome = try {
                asGuest(app, leads = app == order.first()) { visitor -> tryApp(app, visitor, videoId, efficient) }
            } catch (e: UnknownHostException) {
                return@withContext Outcome.Err(SourceError.Offline)
            } catch (e: IOException) {
                Outcome.Err(SourceError.Network)
            }
            when (outcome) {
                is Outcome.Ok -> {
                    lastServed = app.name
                    resolved[key] = outcome.value
                    servedVia[key] = "${app.name}:${outcome.value.cacheKey?.substringAfterLast(':')}"
                    return@withContext outcome
                }
                is Outcome.Err -> {
                    // A song gone or private for one app is gone for all; anything else, the next app may serve.
                    if (outcome.error is SourceError.NotFound) return@withContext outcome
                    if (outcome.error is SourceError.RateLimited || outcome.error == SourceError.Offline) return@withContext outcome
                    verdict = strongerFailure(verdict, outcome.error)
                }
            }
        }
        Outcome.Err(verdict)
    }

    /** For the live check: what each app answers for [videoId], in the walk's order. */
    internal suspend fun diagnose(videoId: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        APPS.map { app ->
            app.name to try {
                when (val r = tryApp(app, visitorFor(app)?.first, videoId, efficient = false)) {
                    is Outcome.Ok -> "serves ${r.value.codec} ${r.value.bitrateKbps} kbps"
                    is Outcome.Err -> r.error.toString()
                }
            } catch (e: IOException) {
                "network: ${e.message}"
            }
        }
    }

    /** For the live check: every audio format each app offers for [videoId], and whether each end of it is served. */
    internal suspend fun diagnoseFormats(videoId: String): List<String> = withContext(Dispatchers.IO) {
        APPS.flatMap { app ->
            val json = when (val r = playerOf(app, visitorFor(app)?.first, videoId)) {
                is Outcome.Ok -> r.value
                is Outcome.Err -> return@flatMap listOf("${app.name}: ${r.error}")
            }
            (json.obj("streamingData")?.get("adaptiveFormats") as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
                .filter { it.str("mimeType")?.startsWith("audio/") == true }
                .map { f ->
                    val url = f.str("url")
                    val length = f.long("contentLength") ?: url?.queryLong("clen")
                    val head = url?.let { rangeAnswer(it, app.userAgent, "0-") } ?: "no url (ciphered)"
                    val tail = if (url != null && length != null && length > 2) rangeAnswer(url, app.userAgent, "${length - 2}-${length - 1}") else "-"
                    "${app.name} itag ${f.long("itag")} ${f.str("mimeType")?.substringBefore(';')} ${f.long("bitrate")?.div(1000)} kbps drc=${f.bool("isDrc") == true} len=$length head=$head tail=$tail"
                }
        }
    }

    /** For the live check: the opening [bytes] of [videoId]'s AAC copy (itag 140), to see how its file is laid out. */
    internal suspend fun diagnoseAacHead(videoId: String, bytes: Int = 400_000): ByteArray? = withContext(Dispatchers.IO) {
        for (app in APPS) {
            val json = (playerOf(app, visitorFor(app)?.first, videoId) as? Outcome.Ok)?.value ?: continue
            val aac = (json.obj("streamingData")?.get("adaptiveFormats") as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
                .firstOrNull { it.str("mimeType")?.startsWith("audio/mp4") == true && it.str("url") != null } ?: continue
            val request = Request.Builder().url(aac.str("url")!!).header("User-Agent", app.userAgent).header("Range", "bytes=0-${bytes - 1}").build()
            probe.newCall(request).execute().use { r -> if (r.isSuccessful) return@withContext r.body?.bytes() }
        }
        null
    }

    private fun rangeAnswer(url: String, userAgent: String, range: String): String = try {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).header("Range", "bytes=$range").build()
        probe.newCall(request).execute().use { r -> "${r.code}" }
    } catch (e: IOException) {
        "io: ${e.message}"
    }

    /**
     * Let go of [videoId]'s stream, which the player was refused or couldn't play: the app and format
     * that served it aren't asked for that song again for a while, so the next walk finds another.
     */
    fun forget(videoId: String) {
        val failed = servedVia.filterKeys { it.startsWith("$videoId|") }.values.toSet()
        if (failed.isNotEmpty()) {
            val earlier = refused[videoId]?.takeIf { now() - it.second < REFUSED_MS }?.first.orEmpty()
            refused[videoId] = (earlier + failed) to now()
        }
        servedVia.keys.removeAll { it.startsWith("$videoId|") }
        resolved.keys.removeAll { it.startsWith("$videoId|") }
        pictures.keys.removeAll { it.startsWith("$videoId|") }
    }

    private val pictures = ConcurrentHashMap<String, VideoStream>()

    /**
     * A video's pictures alone, at most [maxHeight] lines, for playing in step with its audio: the
     * tallest the app serves that every phone decodes in hardware (H.264 first, then VP9), at 30
     * frames a second where there's a choice, checked to be served at both ends like the audio.
     */
    suspend fun video(videoId: String, maxHeight: Int): Outcome<VideoStream> = withContext(Dispatchers.IO) {
        val key = "$videoId|$maxHeight"
        pictures[key]?.takeIf { (it.expiresAtMs ?: Long.MAX_VALUE) - now() > EXPIRY_MARGIN_MS }?.let { return@withContext Outcome.Ok(it) }
        val order = APPS.sortedBy { if (it.name == lastServed) 0 else 1 }
        var verdict: SourceError = SourceError.NotPlayable(null)
        for (app in order) {
            val outcome = try {
                asGuest(app, leads = app == order.first()) { visitor -> picturesOf(app, visitor, videoId, maxHeight) }
            } catch (e: UnknownHostException) {
                return@withContext Outcome.Err(SourceError.Offline)
            } catch (e: IOException) {
                Outcome.Err(SourceError.Network)
            }
            when (outcome) {
                is Outcome.Ok -> {
                    pictures[key] = outcome.value
                    return@withContext outcome
                }
                is Outcome.Err -> {
                    if (outcome.error is SourceError.NotFound || outcome.error is SourceError.RateLimited) return@withContext outcome
                    verdict = outcome.error
                }
            }
        }
        Outcome.Err(verdict)
    }

    /** One app's pictures for [videoId], as [visitor]: the first of its best three that's served at both ends. */
    private suspend fun picturesOf(app: App, visitor: String?, videoId: String, maxHeight: Int): Outcome<VideoStream> {
        val json = when (val r = playerOf(app, visitor, videoId)) {
            is Outcome.Ok -> r.value
            is Outcome.Err -> return r
        }
        val formats = (json.obj("streamingData")?.get("adaptiveFormats") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { it.str("mimeType")?.startsWith("video/") == true && it.str("url") != null }
            .filter { (it.long("height") ?: 0) in 1..maxHeight }
            .filter { codecRank(it) > 0 }
        val ranked = formats.sortedWith(
            compareByDescending<JsonObject> { it.long("height") ?: 0 }
                .thenByDescending { codecRank(it) }
                .thenBy { if ((it.long("fps") ?: 30) > 30) 1 else 0 }
                .thenByDescending { it.long("bitrate") ?: 0 },
        )
        for (format in ranked.take(3)) {
            val url = format.str("url")!!
            val length = format.long("contentLength") ?: url.queryLong("clen")
            if (!serves(url, app.userAgent, length)) continue
            val mime = format.str("mimeType")!!
            return Outcome.Ok(
                VideoStream(
                    url = url,
                    headers = mapOf("User-Agent" to app.userAgent),
                    width = (format.long("width") ?: 0).toInt(),
                    height = (format.long("height") ?: 0).toInt(),
                    mimeType = mime.substringBefore(';'),
                    codec = mime.substringAfter("codecs=\"", "").substringBefore('"').ifEmpty { null },
                    expiresAtMs = url.queryLong("expire")?.times(1000),
                ),
            )
        }
        return Outcome.Err(SourceError.NotPlayable(if (formats.isEmpty()) "no video" else "refused"))
    }

    /** H.264 decodes on every phone; VP9 on nearly all; anything else isn't asked for. */
    private fun codecRank(format: JsonObject): Int {
        val mime = format.str("mimeType").orEmpty()
        return when {
            "avc1" in mime -> 2
            "vp9" in mime || "vp09" in mime -> 1
            else -> 0
        }
    }

    /** One app's answer for [videoId], checked to be playable and to be the video asked for. */
    private suspend fun playerOf(app: App, visitor: String?, videoId: String): Outcome<JsonObject> {
        val body = buildJsonObject {
            putJsonObject("context") {
                put("client", clientContext(app, visitor))
                putJsonObject("user") { put("lockedSafetyMode", false) }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") { put("html5Preference", "HTML5_PREF_WANTS") }
            }
        }
        val request = Request.Builder()
            .url("$API/player?prettyPrint=false")
            .headers(appHeaders(app, visitor))
            .post(body.toString().toRequestBody(JSON))
            .build()
        val json = http.newCall(request).execute().use { r ->
            if (r.code == 429) return Outcome.Err(SourceError.RateLimited(r.header("Retry-After")?.toLongOrNull()?.times(1000)))
            if (!r.isSuccessful) return Outcome.Err(SourceError.Server(r.code))
            lenient.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject
        } ?: return Outcome.Err(SourceError.Server(null))
        val playability = json.obj("playabilityStatus")
        when (playability?.str("status")) {
            "OK" -> Unit
            "ERROR" -> return Outcome.Err(SourceError.NotFound("video"))
            else -> return Outcome.Err(SourceError.NotPlayable(playability?.str("reason")))
        }
        json.obj("videoDetails")?.str("videoId")?.let { if (it != videoId) return Outcome.Err(SourceError.NotPlayable("another video")) }
        return Outcome.Ok(json)
    }

    /**
     * [ask] of [app], as the guest YouTube knows it by. YouTube refuses some guests every stream it gives them,
     * whatever the song, for as long as they last: 6 of 26 new ones, measured 2026-12-22. Kept for its six
     * hours, such a guest left nothing playing until AETHER was started again. So a guest that's refused is let
     * go, and the app that [leads] the walk is asked again as a new one, [GUESTS] in all. The other apps are
     * refused whoever asks, so asking them again would only be waiting.
     */
    private suspend fun <T> asGuest(app: App, leads: Boolean, ask: suspend (visitor: String?) -> Outcome<T>): Outcome<T> {
        var asked = 0
        while (true) {
            val guest = try {
                visitorFor(app, stopOnRateLimit = true)
            } catch (e: VisitorRateLimited) {
                return Outcome.Err(e.error)
            }
            val answer = ask(guest?.first)
            val refused = ((answer as? Outcome.Err)?.error as? SourceError.NotPlayable)?.reason == REFUSED
            if (!refused || !leads) return answer
            // Only the one refused: another song's lookup may already have found a better one.
            if (guest != null) visitors.remove(app.name, guest)
            if (++asked == GUESTS) return answer
        }
    }

    private suspend fun tryApp(app: App, visitor: String?, videoId: String, efficient: Boolean): Outcome<Stream> {
        val body = buildJsonObject {
            putJsonObject("context") {
                put("client", clientContext(app, visitor))
                putJsonObject("user") { put("lockedSafetyMode", false) }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") { put("html5Preference", "HTML5_PREF_WANTS") }
            }
        }
        val request = Request.Builder()
            .url("$API/player?prettyPrint=false")
            .headers(appHeaders(app, visitor))
            .post(body.toString().toRequestBody(JSON))
            .build()
        val json = http.newCall(request).execute().use { r ->
            if (r.code == 429) return Outcome.Err(SourceError.RateLimited(retryAfterMs(r)))
            if (!r.isSuccessful) return Outcome.Err(SourceError.Server(r.code))
            lenient.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject
        } ?: return Outcome.Err(SourceError.Server(null))

        val playability = json.obj("playabilityStatus")
        when (playability?.str("status")) {
            "OK" -> Unit
            "ERROR" -> return Outcome.Err(SourceError.NotFound("song"))
            else -> return Outcome.Err(SourceError.NotPlayable(playability?.str("reason")))
        }
        // The song asked for, not a stand-in.
        json.obj("videoDetails")?.str("videoId")?.let { if (it != videoId) return Outcome.Err(SourceError.NotPlayable("another video")) }

        val formats = (json.obj("streamingData")?.get("adaptiveFormats") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { it.str("mimeType")?.startsWith("audio/") == true && it.str("url") != null }
            // Dynamic-range-compressed copies are quieter, flatter versions of the same track.
            .filterNot { it.bool("isDrc") == true || it.str("xtags")?.contains("drc", ignoreCase = true) == true }
        if (formats.isEmpty()) return Outcome.Err(SourceError.NotPlayable("no audio"))
        val ranked = if (efficient) {
            formats.sortedBy { it.long("bitrate") ?: Long.MAX_VALUE }.dropWhile { (it.long("bitrate") ?: 0) < 60_000 }.ifEmpty { formats }
        } else {
            // Opus first, then AAC; higher bitrate first within each.
            formats.sortedWith(compareByDescending<JsonObject> { it.str("mimeType")!!.contains("opus") }.thenByDescending { it.long("bitrate") ?: 0 })
        }
        val failed = refused[videoId]?.takeIf { now() - it.second < REFUSED_MS }?.first.orEmpty()
        val eligible = ranked.filterNot { "${app.name}:${it.long("itag")}" in failed }
        val preferred = eligible.take(3)
        val aac = eligible.firstOrNull { it.str("mimeType")?.substringBefore(';') == "audio/mp4" }
        // Keep the probe budget bounded while reserving a slot for the best eligible AAC.
        val candidates = if (aac != null && aac !in preferred) preferred.take(2) + aac else preferred
        var verdict: SourceError = SourceError.NotPlayable(if (candidates.isEmpty()) "no audio" else "refused", retryable = candidates.isNotEmpty())
        for (format in candidates) {
            val url = format.str("url")!!
            val length = format.long("contentLength") ?: url.queryLong("clen")
            val failure = audioRangeFailure(url, app.userAgent, "0-")
                ?: if (length != null && length > 2) {
                    audioRangeFailure(url, app.userAgent, "${length - 2}-${length - 1}", length)
                } else null
            if (failure is SourceError.RateLimited || failure == SourceError.Offline) return Outcome.Err(failure)
            if (failure == null) {
                val mime = format.str("mimeType")!!
                return Outcome.Ok(
                    Stream(
                        url = url,
                        headers = mapOf("User-Agent" to app.userAgent),
                        mimeType = mime.substringBefore(';'),
                        codec = mime.substringAfter("codecs=\"", "").substringBefore('"').ifEmpty { null },
                        bitrateKbps = format.long("bitrate")?.let { (it / 1000).toInt() },
                        sampleRateHz = format.str("audioSampleRate")?.toIntOrNull(),
                        contentLength = length,
                        expiresAtMs = url.queryLong("expire")?.times(1000),
                        cacheKey = "ytm:$videoId:${format.long("itag")}",
                    ),
                )
            }
            verdict = strongerFailure(verdict, failure)
        }
        return Outcome.Err(verdict)
    }

    private fun strongerFailure(previous: SourceError, next: SourceError): SourceError =
        if (failureRank(previous) > failureRank(next)) previous else next

    private fun failureRank(error: SourceError): Int = when {
        error == SourceError.Network || error is SourceError.Server -> 2
        error == SourceError.NotPlayable("refused", retryable = true) -> 1
        else -> 0
    }

    private fun audioRangeFailure(url: String, userAgent: String, range: String, tailLength: Long? = null): SourceError? = try {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).header("Range", "bytes=$range").build()
        probe.newCall(request).execute().use { response ->
            when {
                response.code == 429 -> SourceError.RateLimited(retryAfterMs(response))
                response.code in 500..599 -> SourceError.Server(response.code)
                !response.isSuccessful -> SourceError.NotPlayable("refused", retryable = true)
                tailLength != null && (response.code != 206 ||
                    response.header("Content-Range") != "bytes $range/$tailLength") -> SourceError.NotPlayable("refused", retryable = true)
                response.body?.source()?.request(2) != true -> SourceError.NotPlayable("refused", retryable = true)
                else -> null
            }
        }
    } catch (_: UnknownHostException) {
        SourceError.Offline
    } catch (_: IOException) {
        SourceError.Network
    } catch (_: IllegalArgumentException) {
        SourceError.NotPlayable("refused", retryable = true)
    }

    private fun retryAfterMs(response: Response): Long? {
        val seconds = response.header("Retry-After")?.trim()?.toLongOrNull()
        if (seconds != null) return seconds.takeIf { it in 0..Long.MAX_VALUE / 1000 }?.times(1000)
        return response.headers.getDate("Retry-After")?.let { (it.time - now()).coerceAtLeast(0) }
    }

    /** Both ends of the stream answer: the open-ended request the player sends, and the last two bytes. */
    private suspend fun serves(url: String, userAgent: String, length: Long?): Boolean = coroutineScope {
        val head = async(Dispatchers.IO) { rangeOk(url, userAgent, "0-") }
        val tail = async(Dispatchers.IO) { if (length != null && length > 2) rangeOk(url, userAgent, "${length - 2}-${length - 1}") else true }
        head.await() && tail.await()
    }

    private fun rangeOk(url: String, userAgent: String, range: String): Boolean = try {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).header("Range", "bytes=$range").build()
        probe.newCall(request).execute().use { r ->
            if (!r.isSuccessful) return false
            r.body?.source()?.request(2)
            true
        }
    } catch (_: IOException) {
        false
    }

    private class VisitorRateLimited(val error: SourceError.RateLimited) : IOException()

    /** The guest [app] asks as, and since when: the one it has, or a new one. Null when YouTube gives none. */
    private fun visitorFor(app: App, stopOnRateLimit: Boolean = false): Pair<String, Long>? {
        visitors[app.name]?.takeIf { now() - it.second < VISITOR_TTL_MS }?.let { return it }
        val body = buildJsonObject { putJsonObject("context") { put("client", clientContext(app, null)) } }
        val request = Request.Builder()
            .url("$API/visitor_id?prettyPrint=false")
            .headers(appHeaders(app, null))
            .post(body.toString().toRequestBody(JSON))
            .build()
        val visitor = try {
            http.newCall(request).execute().use { r ->
                if (stopOnRateLimit && r.code == 429) {
                    throw VisitorRateLimited(SourceError.RateLimited(retryAfterMs(r)))
                }
                if (!r.isSuccessful) return null
                ((lenient.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject)?.obj("responseContext"))?.str("visitorData")
            }
        } catch (e: VisitorRateLimited) {
            throw e
        } catch (_: IOException) {
            null
        } ?: return null
        return (visitor to now()).also { visitors[app.name] = it }
    }

    private fun clientContext(app: App, visitor: String?): JsonObject = buildJsonObject {
        put("clientName", app.name)
        put("clientVersion", app.version)
        app.device.forEach { (k, v) -> if (v is Number) put(k, v) else put(k, v.toString()) }
        put("hl", "en")
        put("gl", region().takeIf { it.length == 2 }?.uppercase() ?: "US")
        visitor?.let { put("visitorData", it) }
    }

    private fun appHeaders(app: App, visitor: String?) = okhttp3.Headers.Builder().apply {
        add("Content-Type", "application/json")
        add("User-Agent", app.userAgent)
        add("X-Youtube-Client-Name", app.id.toString())
        add("X-Youtube-Client-Version", app.version)
        visitor?.let { add("X-Goog-Visitor-Id", it) }
    }.build()

    private val probe = http.newBuilder().readTimeout(6, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).build()

    private companion object {
        const val API = "https://www.youtube.com/youtubei/v1"
        const val VISITOR_TTL_MS = 6 * 60 * 60 * 1000L
        const val EXPIRY_MARGIN_MS = 60_000L
        const val REFUSED_MS = 10 * 60_000L

        /** What a stream that isn't served is reported as. */
        const val REFUSED = "refused"

        /** How many guests the leading app is asked as in one walk before the others are. */
        const val GUESTS = 3
        val JSON = "application/json".toMediaType()
        val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

        // PODIUM's identities (PlayerIdentities.kt), in the order measured to serve.
        val APPS = listOf(
            App(
                "VISIONOS", 101, "1.02",
                "com.google.visionos.youtube/1.02(RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X; US)",
                mapOf("deviceMake" to "Apple", "deviceModel" to "RealityDevice14,1", "osName" to "visionOS", "osVersion" to "25.6.0.23O471"),
            ),
            App(
                "IOS", 5, "21.03.2",
                "com.google.ios.youtube/21.03.2(iPhone16,2; U; CPU iOS 18_7_2 like Mac OS X; US)",
                mapOf("deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.7.2.22H124"),
            ),
            App(
                "ANDROID_VR", 28, "1.65.10",
                "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32, "osName" to "Android", "osVersion" to "12L"),
            ),
        )
    }
}

private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
private fun String.queryLong(name: String): Long? =
    substringAfter('?', "").split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.toLongOrNull()
