package app.aether.sources.youtube

import app.aether.core.model.Outcome
import app.aether.core.model.SourceError
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YouTubeStreamResolverTest {
    /**
     * YouTube as a few canned answers: every app offers the same formats, and [dead] URLs are refused. Its
     * guests are v1, v2 and so on, a new one each time one is asked for, and their streams' addresses say
     * whose they are ("guest=v1").
     */
    private class FakeYouTube(
        private val dead: Set<String> = emptySet(),
        private val rangeAnswer: (Request) -> Pair<Int, String>? = { null },
    ) : Interceptor {
        val asked = mutableListOf<String>()
        private var guests = 0

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val url = request.url.toString()
            val (code, body) = when {
                "visitor_id" in url -> {
                    asked += "visitor ${request.header("X-Youtube-Client-Name")}"
                    200 to """{"responseContext":{"visitorData":"v${++guests}"}}"""
                }
                "/player" in url -> {
                    val app = request.header("X-Youtube-Client-Name")
                    asked += "player $app"
                    200 to player(app.orEmpty() + "&guest=" + request.header("X-Goog-Visitor-Id"))
                }
                else -> {
                    asked += "range ${request.header("Range")} $url"
                    rangeAnswer(request) ?: ((if (dead.any { it in url }) 403 else 206) to "ab")
                }
            }
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("")
                .apply {
                    if (code == 429) header("Retry-After", "17")
                    if (code == 206 && request.header("Range") == "bytes=998-999") {
                        header("Content-Range", "bytes 998-999/1000")
                    }
                }
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }

        private fun player(app: String) = """
            {"playabilityStatus":{"status":"OK"},"videoDetails":{"videoId":"song"},
             "streamingData":{"adaptiveFormats":[
               ${format(app, 251, "audio/webm; codecs=\\\"opus\\\"", 160_000)},
               ${format(app, 250, "audio/webm; codecs=\\\"opus\\\"", 80_000)},
               ${format(app, 249, "audio/webm; codecs=\\\"opus\\\"", 45_000)},
               ${format(app, 141, "audio/mp4", 250_000, drc = true)},
               {"itag":136,"mimeType":"video/mp4; codecs=\"avc1.4d401f\"","bitrate":900000,"width":1280,"height":720,"fps":24,
                "contentLength":"1000","url":"https://rr1.googlevideo.com/videoplayback?app=$app&itag=136&clen=1000&expire=4102444800"},
               ${format(app, 140, "audio/mp4; codecs=\\\"mp4a.40.2\\\"", 130_000)}
             ]}}
        """.trimIndent()

        private fun format(app: String, itag: Int, mime: String, bitrate: Int, drc: Boolean = false) =
            """{"itag":$itag,"mimeType":"$mime","bitrate":$bitrate,"isDrc":$drc,"contentLength":"1000","audioSampleRate":"48000",
               "url":"https://rr1.googlevideo.com/videoplayback?app=$app&itag=$itag&clen=1000&expire=4102444800"}"""
    }

    private fun resolver(fake: FakeYouTube) = YouTubeStreamResolver(OkHttpClient.Builder().addInterceptor(fake).build())

    private fun Outcome<app.aether.core.model.Stream>.itag(): String = (this as Outcome.Ok).value.cacheKey!!.substringAfterLast(':')

    private fun Outcome<app.aether.core.model.Stream>.app(): String = (this as Outcome.Ok).value.url.substringAfter("app=").substringBefore('&')

    @Test
    fun `the best format of the first app that serves it plays`() = runTest {
        val r = resolver(FakeYouTube()).resolve("song")
        assertEquals("251", r.itag())
        assertEquals("101", r.app())
    }

    @Test
    fun `a stream the player couldn't play gives way to another, not the same again`() = runTest {
        val resolver = resolver(FakeYouTube())
        val first = resolver.resolve("song")
        resolver.forget("song")
        val second = resolver.resolve("song")
        assertEquals("101" to "251", first.app() to first.itag())
        // The same app's next format, rather than the address that just failed.
        assertEquals("101" to "250", second.app() to second.itag())
        resolver.forget("song")
        val third = resolver.resolve("song")
        assertEquals("101" to "249", third.app() to third.itag())
        resolver.forget("song")
        val fourth = resolver.resolve("song")
        assertEquals("101" to "140", fourth.app() to fourth.itag())
    }

    @Test
    fun `a song every format of one app fails moves to the next app`() = runTest {
        val fake = FakeYouTube(dead = setOf("app=101"))
        val r = resolver(fake).resolve("song")
        assertTrue(r is Outcome.Ok)
        assertEquals("5", r.app())
    }

    @Test
    fun `AAC gets a slot after two Opus refusals`() = runTest {
        val fake = FakeYouTube(dead = setOf("itag=251", "itag=250"))
        val result = resolver(fake).resolve("song")
        assertEquals("101" to "140", result.app() to result.itag())
        assertEquals(listOf("251", "250", "140"), fake.asked
            .filter { it.startsWith("range bytes=0- ") }
            .map { it.substringAfter("itag=").substringBefore('&') })
    }

    @Test
    fun `efficient mode prefers the lowest bitrate above its floor`() = runTest {
        assertEquals("250", resolver(FakeYouTube()).resolve("song", efficient = true).itag())
    }

    @Test
    fun `short head and tail bodies both disqualify a stream`() = runTest {
        val fake = FakeYouTube(rangeAnswer = { request ->
            when (request.url.queryParameter("itag") to request.header("Range")) {
                "251" to "bytes=0-" -> 206 to ""
                "250" to "bytes=998-999" -> 206 to "a"
                else -> null
            }
        })
        assertEquals("140", resolver(fake).resolve("song").itag())
    }

    @Test
    fun `a full response to a tail request cannot validate the tail`() = runTest {
        val fake = FakeYouTube(rangeAnswer = { request ->
            if (request.url.queryParameter("itag") == "251" &&
                request.header("Range") == "bytes=998-999") 200 to "ab" else null
        })
        assertEquals("250", resolver(fake).resolve("song").itag())
    }

    @Test
    fun `tail rate limiting returns the delay and stops probing`() = runTest {
        val fake = FakeYouTube(rangeAnswer = { request ->
            if (request.header("Range") == "bytes=998-999") 429 to "" else null
        })
        assertEquals(Outcome.Err(SourceError.RateLimited(17_000)), resolver(fake).resolve("song"))
        assertEquals(listOf("player 101"), fake.asked.filter { it.startsWith("player") })
        assertEquals(2, fake.asked.count { it.startsWith("range") })
    }

    @Test
    fun `network and server failures survive later refusals`() = runTest {
        for (error in listOf(SourceError.Network, SourceError.Server(503))) {
            val fake = FakeYouTube(rangeAnswer = { request ->
                if (request.url.queryParameter("app") == "101" &&
                    request.url.queryParameter("itag") == "251") {
                    if (error == SourceError.Network) throw IOException("offline fixture")
                    503 to ""
                } else {
                    403 to ""
                }
            })
            assertEquals(Outcome.Err(error), resolver(fake).resolve("song"))
            assertEquals(listOf("player 101", "player 5", "player 28"), fake.asked.filter { it.startsWith("player") })
        }
    }

    @Test
    fun `a guest refused every stream gives way to a new one, and the new one is kept`() = runTest {
        val fake = FakeYouTube(dead = setOf("guest=v1&"))
        val resolver = resolver(fake)
        val first = resolver.resolve("song")
        // The same app's best, as if the first guest had never been.
        assertEquals("101" to "251", first.app() to first.itag())
        assertEquals("v2", (first as Outcome.Ok).value.url.substringAfter("guest=").substringBefore('&'))
        assertEquals(listOf("visitor 101", "visitor 101"), fake.asked.filter { it.startsWith("visitor") })
        fake.asked.clear()
        val next = resolver.resolve("song", efficient = true)
        assertEquals("v2", (next as Outcome.Ok).value.url.substringAfter("guest=").substringBefore('&'))
        assertEquals(emptyList(), fake.asked.filter { it.startsWith("visitor") })
    }

    @Test
    fun `an app that refuses guest after guest is asked as a few, then the next app is`() = runTest {
        val fake = FakeYouTube(dead = setOf("app=101"))
        assertEquals("5", resolver(fake).resolve("song").app())
        assertEquals(listOf("visitor 101", "visitor 101", "visitor 101", "visitor 5"), fake.asked.filter { it.startsWith("visitor") })
    }

    @Test
    fun `one format refused says nothing about the guest`() = runTest {
        val fake = FakeYouTube(dead = setOf("itag=251"))
        assertEquals("250", resolver(fake).resolve("song").itag())
        assertEquals(1, fake.asked.count { it.startsWith("visitor") })
    }

    @Test
    fun `a video's pictures are asked for as a new guest too`() = runTest {
        val fake = FakeYouTube(dead = setOf("guest=v1&"))
        val pictures = resolver(fake).video("song", 720)
        assertTrue(pictures is Outcome.Ok, "$pictures")
        assertEquals("101", pictures.value.url.substringAfter("app=").substringBefore('&'))
        assertEquals("v2", pictures.value.url.substringAfter("guest=").substringBefore('&'))
    }

    @Test
    fun `all refusals report refused`() = runTest {
        val fake = FakeYouTube(rangeAnswer = { 403 to "" })
        assertEquals(Outcome.Err(SourceError.NotPlayable("refused", retryable = true)), resolver(fake).resolve("song"))
    }
}
