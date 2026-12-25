package app.aether.ytmusic

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.util.zip.GZIPInputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Signed in, YouTube Music leaves songs out of a search, and often the very one that was asked for
 * (measured 2026-12-22: "not like us", "blinding lights", "sicko mode" and "heartless kanye west" came
 * back without theirs, and a guest was given each of them first). So a search is a guest's, whoever is
 * signed in; it doesn't go into the account's search history either.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchAsGuestTest {
    private fun bytes(name: String) =
        GZIPInputStream(checkNotNull(javaClass.getResourceAsStream("/fixtures/$name.json.gz"))).use { it.readBytes() }

    /**
     * The service, keeping what each request came with. When [guestsTurnedAway], a guest gets what Google
     * showed the phone on 2026-12-22, after a hundred or so searches within the hour: a page of its own, not
     * the service's, with a 403.
     */
    private class Service(val search: ByteArray, val queue: ByteArray) : HttpTransport {
        val asked = mutableListOf<Triple<String, Map<String, String>, String>>()
        var guestsTurnedAway = false
        var everyoneTurnedAway = false
        var guestsHeldBackMs = 0L

        override suspend fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpResponse {
            if (method == "GET") return HttpResponse(200, """{"INNERTUBE_CLIENT_VERSION":"1.20261111.01.00","INNERTUBE_CONTEXT_GL":"US"}""".toByteArray())
            asked += Triple(url.substringAfter("/v1/").substringBefore('?'), headers, body!!.toString(Charsets.UTF_8))
            if ("Cookie" !in headers) delay(guestsHeldBackMs)
            if (everyoneTurnedAway || guestsTurnedAway && "Cookie" !in headers) return HttpResponse(403, Sorry)
            return when {
                "/music/get_queue" in url -> HttpResponse(200, queue)
                "/search" in url -> HttpResponse(200, search)
                else -> HttpResponse(200, "{}".toByteArray())
            }
        }
    }

    private val service = Service(bytes("search_mixed_espresso"), bytes("queue_espresso"))
    private var session = WebSession.parse("SID=a; HSID=b; SSID=c; APISID=d; SAPISID=e; __Secure-3PAPISID=e; LOGIN_INFO=f")
    private var clock = 1_000_000_000L
    private val yt = YouTubeMusic(language = { "en" }, region = { "US" }, session = { session }, onBehalfOf = { "page" }, transport = service, now = { clock })

    private fun personal(headers: Map<String, String>, body: String) =
        "Cookie" in headers || "Authorization" in headers || "X-Goog-AuthUser" in headers || "onBehalfOfUser" in body

    @Test
    fun `whoever is signed in, a search goes out as a guest's`() = runBlocking {
        assertNotNull(yt.search("espresso").getOrNull())
        assertNotNull(yt.searchSongs("espresso").getOrNull())
        yt.searchSongsMore("espresso", Continuation("more", inBody = true))
        yt.searchMore("espresso", Continuation("more", inBody = false))
        yt.suggestions("espr")
        assertEquals(setOf("search", "music/get_queue", "music/get_search_suggestions"), service.asked.map { it.first }.toSet())
        for ((endpoint, headers, body) in service.asked) assertTrue(!personal(headers, body), "$endpoint went out as the listener")
    }

    @Test
    fun `their own pages are still asked for as the listener`() = runBlocking {
        yt.home()
        val (_, headers, body) = service.asked.single()
        assertTrue(personal(headers, body))
        assertTrue("onBehalfOfUser" in body)
    }

    private fun whoAsked() = service.asked.filter { it.first == "search" }.map { (_, headers, _) -> if ("Cookie" in headers) "listener" else "guest" }

    @Test
    fun `turned away as a guest, the listener asks, and goes on asking for a while before a guest tries again`() = runBlocking {
        service.guestsTurnedAway = true
        assertNotNull(yt.searchSongs("espresso").getOrNull())
        assertEquals(listOf("guest", "listener"), whoAsked().take(2))
        service.asked.clear()
        // A refusal is held back for seconds: the next searches don't wait it out again.
        assertNotNull(yt.search("espresso").getOrNull())
        assertEquals(setOf("listener"), whoAsked().toSet())
        service.asked.clear()
        service.guestsTurnedAway = false
        clock += 16 * 60_000L
        assertNotNull(yt.search("espresso").getOrNull())
        assertEquals(setOf("guest"), whoAsked().toSet())
    }

    @Test
    fun `a refusal that's held back isn't waited out`() = runTest {
        service.guestsTurnedAway = true
        service.guestsHeldBackMs = 6_000
        assertNotNull(yt.searchSongs("espresso").getOrNull())
        assertTrue(currentTime in 2_000..3_000, "answered after $currentTime ms")
        service.asked.clear()
        assertNotNull(yt.searchSongs("espresso").getOrNull())
        assertEquals(setOf("listener"), whoAsked().toSet())
    }

    @Test
    fun `a guest answered slowly is still the one listened to when it's first`() = runTest {
        service.guestsHeldBackMs = 1_500
        assertNotNull(yt.searchSongs("espresso").getOrNull())
        assertEquals(setOf("guest"), whoAsked().toSet())
    }

    @Test
    fun `with nobody signed in, being turned away is a wait and not a fault`() = runBlocking {
        service.guestsTurnedAway = true
        session = null
        assertEquals(YtResult.Failure(YtError.RateLimited(null)), yt.search("espresso"))
        assertEquals(setOf("guest"), whoAsked().toSet())
    }

    @Test
    fun `an address turned away isn't a sign-in that has ended`() = runBlocking {
        service.everyoneTurnedAway = true
        assertEquals(YtResult.Failure(YtError.RateLimited(null)), yt.home())
    }

    private companion object {
        val Sorry = "<html><head><meta http-equiv=\"content-type\" content=\"text/html; charset=utf-8\"/><title>Sorry...</title></head><body></body></html>".toByteArray()
    }
}
