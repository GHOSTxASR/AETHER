package app.aether.player.automix

import app.aether.automix.TrackAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentAnalysesTest {
    private fun usable(id: String) = TrackAnalysis(status = TrackAnalysis.STATUS_READY, trackId = id, bpm = 120.0)
    private fun failed(id: String) = TrackAnalysis(status = TrackAnalysis.STATUS_READY, trackId = id)

    @Test
    fun aLongListen_holdsOnlyTheMostRecent() {
        val forgotten = mutableListOf<String>()
        val held = RecentAnalyses(keep = 3, forgotten = { forgotten += it })
        for (n in 1..10) held["song$n"] = usable("song$n")
        assertEquals(3, held.usableCount)
        assertEquals(listOf("song1", "song2", "song3", "song4", "song5", "song6", "song7"), forgotten)
        assertNull(held["song7"])
        assertNotNull(held["song10"])
    }

    @Test
    fun theSongsAskedForEveryTick_areNeverTheOnesLetGo() {
        val forgotten = mutableListOf<String>()
        val held = RecentAnalyses(keep = 2, forgotten = { forgotten += it })
        held["playing"] = usable("playing")
        held["next"] = usable("next")
        // The playing song is asked about while a new one arrives: the next goes, not it.
        held["playing"]
        held["another"] = usable("another")
        assertEquals(listOf("next"), forgotten)
        assertTrue(held.containsKey("playing"))
    }

    @Test
    fun failuresAreAlwaysKept_andDontPushOutUsableOnes() {
        val forgotten = mutableListOf<String>()
        val held = RecentAnalyses(keep = 1, forgotten = { forgotten += it })
        held["good"] = usable("good")
        repeat(50) { held["bad$it"] = failed("bad$it") }
        assertTrue(forgotten.isEmpty())
        assertTrue(held.containsKey("bad0"))
        assertNotNull(held["good"])
    }

    @Test
    fun aFailureThatLaterMeasures_becomesUsable() {
        val held = RecentAnalyses(keep = 4, forgotten = {})
        held["song"] = failed("song")
        held["song"] = usable("song")
        assertTrue(held["song"]!!.isUsable)
        assertEquals(1, held.usableCount)
    }

    @Test
    fun putIfAbsent_leavesWhatsThere() {
        val held = RecentAnalyses(keep = 4, forgotten = {})
        assertNull(held.putIfAbsent("song", usable("song")))
        val first = held["song"]
        assertEquals(first, held.putIfAbsent("song", failed("song")))
        assertTrue(held["song"]!!.isUsable)
        assertFalse(held.containsKey("other"))
    }
}
