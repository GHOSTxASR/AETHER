package app.aether.automix

import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Mixes timed off the two ends that meet. The songs here are measured the way the phone measures them:
 * beats a few milliseconds off, vocals and loudness only over the opening and the last minute.
 */
class EndMixTest {

    private class Song(val analysis: TrackAnalysis, val beat: Double, val firstBar: Double)

    /**
     * A song at [headBpm] at its start and [tailBpm] at its end, singing in [sung] (seconds from the start)
     * and [sungFromEnd] (seconds before the end).
     */
    private fun song(
        id: String,
        headBpm: Double,
        tailBpm: Double = headBpm,
        duration: Double = 200.0,
        firstBar: Double = 0.4,
        beatsPerBar: Int = 4,
        sung: List<ClosedFloatingPointRange<Double>> = emptyList(),
        sungFromEnd: List<ClosedFloatingPointRange<Double>> = emptyList(),
    ): Song {
        fun side(bpm: Double, first: Double, from: Double, to: Double): BeatSide {
            val beat = 60 / bpm
            val beats = generateSequence(0) { it + 1 }.map { it to first + it * beat }.takeWhile { it.second < to }.filter { it.second >= from }
            // Frames of 20 ms and a wobble: what the model gives.
            fun seen(k: Int, t: Double) = Math.round((t + 0.006 * sin(k * 2.7)) * 50) / 50.0
            return BeatSide(
                beats = beats.map { (k, t) -> seen(k, t) }.toList(),
                downbeats = beats.filter { it.first % beatsPerBar == 0 }.map { (k, t) -> seen(k, t) }.toList(),
                bpm = bpm, confidence = 0.92,
            )
        }
        val tailFrom = duration - 64
        val head = side(headBpm, firstBar, 0.0, 43.0)
        val tail = side(tailBpm, firstBar, tailFrom, duration - 0.5)
        val lines = sung + sungFromEnd.map { duration - it.endInclusive..duration - it.start }
        fun windows(rate: Double, value: (Double) -> Float) = listOf(0.0 to 22.2, 21.2 to 43.4, tailFrom to tailFrom + 22.2, tailFrom + 21.0 to tailFrom + 43.2, tailFrom + 42.0 to duration)
            .map { (a, b) -> CurveWindow(a, rate, FloatArray(((b - a) * rate).toInt()) { value(a + it / rate) }) }
        return Song(
            TrackAnalysis(
                status = TrackAnalysis.STATUS_READY, trackId = id, duration = duration,
                // The phone stores the ending's tempo for the whole song.
                bpm = tailBpm, beatInterval = 60 / tailBpm, beatConfidence = 0.92,
                downbeats = (head.downbeats + tail.downbeats).sorted(), firstBeat = firstBar,
                key = "A minor", keyConfidence = 0.05, audibleStartTime = 0.0, contentEndTime = duration,
                mixInTime = 24.0, energyCurve = (0 until 240).map { EnergySample(it * duration / 240, 1.0) },
                vocalActivityMask = (0 until 240).map { i -> if (lines.any { i * duration / 240 in it }) 0.6 else 0.05 },
                // Every song reads as sung to the whole-song guess.
                vocalProbability = 0.82, headBeats = head, tailBeats = tail,
                vocalWindows = windows(43.0) { t -> if (lines.any { t in it }) 0.6f else 0.05f },
                levelWindows = windows(10.0) { 0.75f },
            ),
            60 / headBpm, firstBar,
        )
    }

    private fun plan(out: Song, into: Song, now: Double = 10.0) = planTransition(
        analysis = out.analysis, nextAnalysis = into.analysis,
        currentTrack = TransitionTrackInfo(out.analysis.trackId, (out.analysis.duration * 1000).toLong()),
        nextTrack = TransitionTrackInfo(into.analysis.trackId, (into.analysis.duration * 1000).toLong()),
        currentTime = now, duration = out.analysis.duration, mode = CrossfadeMode.SMART, advanced = true,
    )

    /** How far the incoming song's beats fall from the outgoing one's through the mix, at worst. */
    private fun beatsApart(out: Song, outBpm: Double, into: Song, inBpm: Double, plan: TransitionPlan): Double {
        val outBeat = 60 / outBpm
        val inBeat = 60 / inBpm
        return (0..(plan.fadeSeconds / outBeat).toInt()).maxOf { k ->
            val t = plan.transitionStart + k * outBeat
            val onOut = (t - out.firstBar) / outBeat
            val onIn = (plan.incomingCueTime + (t - plan.transitionStart) * plan.incomingPlaybackRate - into.firstBar) / inBeat
            abs((onOut - Math.round(onOut)) * outBeat - (onIn - Math.round(onIn)) * inBeat / plan.incomingPlaybackRate)
        }
    }

    @Test
    fun theTwoBeatsRunTogetherForTheWholeMix() {
        val out = song("a", 118.0, firstBar = 0.73)
        val into = song("b", 121.0, firstBar = 1.17)
        val plan = plan(out, into)
        assertEquals(TransitionStyle.DJ_BLEND, plan.transitionStyle)
        val apart = beatsApart(out, 118.0, into, 121.0, plan)
        assertTrue(apart < 0.008, "beats ${(apart * 1000).toInt()} ms apart")
        // And bar line on bar line.
        val outBar = (plan.transitionStart - out.firstBar) / (4 * 60 / 118.0)
        val inBar = (plan.incomingCueTime - into.firstBar) / (4 * 60 / 121.0)
        assertEquals(0.0, outBar - Math.round(outBar), 0.01)
        assertEquals(0.0, inBar - Math.round(inBar), 0.01)
    }

    @Test
    fun theIncomingSongIsMatchedOnItsOpeningNotItsEnding() {
        // It opens at 120 and ends at 96: only the opening is ever heard in this mix.
        val out = song("a", 120.0)
        val into = song("b", headBpm = 120.0, tailBpm = 96.0)
        val plan = plan(out, into)
        assertEquals(TransitionStyle.DJ_BLEND, plan.transitionStyle)
        assertEquals(1.0, plan.incomingPlaybackRate, 0.002)
        assertTrue(beatsApart(out, 120.0, into, 120.0, plan) < 0.008)
    }

    @Test
    fun aSongCountedAtHalfTimeStillMeetsTheBeat() {
        val out = song("a", 128.0)
        val into = song("b", 65.0, firstBar = 0.9)
        val plan = plan(out, into)
        assertEquals(TransitionStyle.DJ_BLEND, plan.transitionStyle)
        assertEquals(128.0 / 130.0, plan.incomingPlaybackRate, 0.002)
    }

    @Test
    fun theFirstLineIsNotSkipped() {
        // It sings from ten seconds in; the old plan came in on the drop at 24 s, past the first verse.
        val into = song("b", 120.0, sung = listOf(10.0..40.0))
        val plan = plan(song("a", 120.0, sungFromEnd = listOf(12.0..60.0)), into)
        assertTrue(plan.incomingCueTime < 10.0, "came in at ${plan.incomingCueTime} s")
        assertEquals(TransitionStyle.DJ_BLEND, plan.transitionStyle)
    }

    @Test
    fun twoVoicesAreKeptApartWhereTheSongsAllowIt() {
        // The outgoing song stops singing 14 s before its end, the next one starts 12 s in.
        val out = song("a", 120.0, sungFromEnd = listOf(14.0..60.0))
        val into = song("b", 120.0, sung = listOf(12.0..40.0))
        val plan = plan(out, into)
        val both = generateSequence(0.0) { it + 0.1 }.takeWhile { it < plan.fadeSeconds }.count { t ->
            val inAt = plan.incomingCueTime + t * plan.incomingPlaybackRate
            plan.transitionStart + t < 186.0 && inAt >= 12.0
        } * 0.1
        assertTrue(both < 0.5, "both sing for $both s")
        assertTrue(plan.fadeSeconds >= 7.5, "and it is still a real blend: ${plan.fadeSeconds} s")
    }

    @Test
    fun temposThatCannotMeetGetAShortHandoverNotABlend() {
        val out = song("a", 120.0)
        val into = song("b", 92.0, firstBar = 4.0)
        val plan = plan(out, into)
        // Nobody sings over the join, so it's a filter ride; the guess used to call every such pair unmixable.
        assertEquals(TransitionStyle.DJ_FILTER, plan.transitionStyle)
        assertEquals(1.0, plan.incomingPlaybackRate)
        assertTrue(plan.fadeSeconds <= 8.0)
        // A bar line of each crosses in the middle.
        val middle = plan.incomingCueTime + plan.fadeSeconds / 2
        val bar = (middle - into.firstBar) / (4 * 60 / 92.0)
        val start = (plan.incomingCueTime - into.firstBar) / (4 * 60 / 92.0)
        assertTrue(abs(bar - Math.round(bar)) < 0.01 || abs(start - Math.round(start)) < 0.01, "bar $bar, start $start")
    }

    @Test
    fun voicesOverAJoinOffTheBeatMakeItAPlainFade() {
        val out = song("a", 120.0, sungFromEnd = listOf(0.0..60.0))
        val into = song("b", 92.0, sung = listOf(0.0..43.0))
        val plan = plan(out, into)
        assertEquals(TransitionStyle.EQUAL_POWER, plan.transitionStyle)
        assertEquals(0.0, plan.filterSweep)
    }

    @Test
    fun threeInABarIsNeverBlendedWithFour() {
        assertNotEquals(TransitionStyle.DJ_BLEND, plan(song("a", 120.0), song("b", 120.0, beatsPerBar = 3)).transitionStyle)
    }

    @Test
    fun aSongThatStartsInsideABarKeepsTheBeat() {
        // Its first bar line is a beat before the file starts.
        val out = song("a", 120.0)
        val into = song("b", 124.0, firstBar = 4 * 60 / 124.0 - 60 / 124.0, sung = listOf(2.0..40.0))
        val plan = plan(out, into)
        assertTrue(plan.incomingCueTime >= 0.0)
        assertEquals(TransitionStyle.DJ_BLEND, plan.transitionStyle)
        assertTrue(beatsApart(out, 120.0, into, 124.0, plan) < 0.010)
    }

    @Test
    fun thePlanHoldsStillUntilItStarts() {
        val out = song("a", 120.0, sungFromEnd = listOf(9.0..60.0))
        val into = song("b", 117.0, sung = listOf(15.0..40.0))
        val first = plan(out, into)
        var now = 0.0
        while (now < first.transitionStart) {
            val then = plan(out, into, now)
            assertEquals(first.transitionStart, then.transitionStart)
            assertEquals(first.incomingCueTime, then.incomingCueTime)
            assertTrue(!then.shouldStart)
            now += 7.3
        }
        assertTrue(plan(out, into, first.transitionStart + 0.1).shouldStart)
    }

    @Test
    fun aSeekPastTheStartFindsALaterOne() {
        val out = song("a", 120.0)
        val into = song("b", 120.0)
        val first = plan(out, into)
        val now = first.transitionStart + 1.5
        val later = plan(out, into, now)
        assertTrue(later.transitionStart > now, "starts at ${later.transitionStart}, already past at $now")
        assertTrue(later.transitionEnd <= 200.0)
    }

    @Test
    fun aPairIsLookedAtOnceAndThenAnsweredAtOnce() {
        val out = song("a", 120.0)
        val into = song("b", 118.0)
        val outInfo = TransitionTrackInfo("a", 200_000)
        val intoInfo = TransitionTrackInfo("b", 200_000)
        assertTrue(!transitionReady(out.analysis, into.analysis, outInfo, intoInfo, 200.0))
        prepareTransition(out.analysis, into.analysis, outInfo, intoInfo, 200.0)
        assertTrue(transitionReady(out.analysis, into.analysis, outInfo, intoInfo, 200.0))
        // A better look at the next song is another pair; a song with no beats has nothing to look for.
        assertTrue(!transitionReady(out.analysis, into.analysis.copy(), outInfo, intoInfo, 200.0))
        assertTrue(transitionReady(out.analysis, into.analysis.copy(headBeats = null), outInfo, intoInfo, 200.0))
    }

    @Test
    fun theOldRulesStillAnswerWhereNothingWasMeasured() {
        val out = song("a", 120.0)
        val into = song("b", 120.0)
        val blind = into.analysis.copy(headBeats = null, vocalWindows = emptyList(), levelWindows = emptyList())
        val plan = plan(out, Song(blind, into.beat, into.firstBar))
        assertTrue(plan.reason.endsWith("smart-duration"), plan.reason)
    }
}
