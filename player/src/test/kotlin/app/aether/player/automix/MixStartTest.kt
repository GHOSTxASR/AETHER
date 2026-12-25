package app.aether.player.automix

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Starting the incoming song on the beat: the clock it's timed by, and how early it's told to play. */
class MixStartTest {

    @Test
    fun aReadingIsCarriedForwardAtTheSongsSpeed() {
        val clock = HeardClock()
        assertNull(clock.ms(0, playing = true, speed = 1f))
        clock.read(us = 10_000_000, nanos = 1_000_000_000)
        // A quarter of a second after the player last said where it was.
        assertEquals(10_250.0, clock.ms(1_250_000_000, playing = true, speed = 1f)!!, 1e-6)
        assertEquals(10_300.0, clock.ms(1_250_000_000, playing = true, speed = 1.2f)!!, 1e-3)
        assertEquals(10_000.0, clock.ms(1_250_000_000, playing = false, speed = 1f)!!, 1e-6)
        clock.clear()
        assertNull(clock.ms(1_250_000_000, playing = true, speed = 1f))
    }

    /**
     * The whole of it, played out: a song told to play at the moment [MixStart.dueInMs] names, on an output
     * that sounds it 137 ms later, from a packet that begins 14 ms after the cue.
     */
    @Test
    fun theIncomingSongIsHeardWhereItWasPlanned() {
        val outSpeed = 1.1f
        val inSpeed = 1.1f * 1.043f
        val outputLag = 137.0
        val startMs = 180_000.0
        val cueMs = 1_200.0
        val firstMs = 1_214.0
        val now = 178_800.0
        val due = MixStart.dueInMs(startMs, now, outSpeed, cueMs, firstMs, inSpeed, outputLag)
        // Told to play then; its first packet is heard outputLag later. Where is the outgoing song by that time?
        val outAt = now + (due + outputLag) * outSpeed
        val planned = startMs + (firstMs - cueMs) / inSpeed * outSpeed
        assertEquals(planned, outAt, 1e-6)
    }

    @Test
    fun theLagIsWhatTheTwoSongsPlayedApart() {
        // 1.5 s after the start, a song heard 90 ms late has played 1.41 s, at its own speed.
        assertEquals(90.0, MixStart.lagMs(1_500 * 1.0, 1f, 1_410 * 1.08, 1.08f), 1e-3)
    }

    @Test
    fun aLateStartWaitsForTheNextBeat() {
        assertEquals(500.0, MixStart.toNextBeat(lateMs = 30.0, beatMs = 500.0))
        assertEquals(1_000.0, MixStart.toNextBeat(lateMs = 510.0, beatMs = 500.0))
    }

    @Test
    fun aFarAwayFirstPacketIsNotBelieved() {
        val due = { first: Double? -> MixStart.dueInMs(1_000.0, 0.0, 1f, 5_000.0, first, 1f, 0.0) }
        assertEquals(1_000.0, due(null))
        assertEquals(1_000.0, due(0.0))
        assertEquals(1_000.0, due(9_000.0))
        assertEquals(1_020.0, due(5_020.0))
    }

    @Test
    fun eachOutputKeepsItsOwnLagAndOneBadReadingMovesNothing() {
        val kept = HashMap<String, Double>()
        val lag = StartLag(load = { kept[it] }, save = { output, ms -> kept[output] = ms })
        assertEquals(0.0, lag.on("PHONE"))
        listOf(62.0, 58.0, 60.0).forEach { lag.heard("PHONE", it) }
        lag.heard("PHONE", 340.0)
        lag.heard("PHONE", Double.NaN)
        lag.heard("PHONE", 9_000.0)
        assertTrue(lag.on("PHONE") in 58.0..62.0, "${lag.on("PHONE")}")
        assertEquals(0.0, lag.on("BLUETOOTH"))
        // And it's remembered the next time the app starts.
        assertEquals(kept["PHONE"], StartLag(load = { kept[it] }).on("PHONE"))
    }
}
