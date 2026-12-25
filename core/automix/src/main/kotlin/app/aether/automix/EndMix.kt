/*
 * AETHER: times a mix off what was measured at the two ends that meet: the outgoing song's own last
 * minute and the incoming song's own opening.
 *
 * The silence floor ([soundStart], [soundEnd]), the last-quarter rule and the idea of scoring exits
 * against entries are ported from BitChord's planner
 * (shared/src/commonMain/kotlin/com/music/bitchord/playback/smart/MixPlanner.kt,
 * github.com/TeamBitChord/BitChord), with its notice below. The beat lines, the vote for the bar and
 * the costs are AETHER's: BitChord carries one tempo and one downbeat through a whole end, and over
 * real songs that lands beats further apart than fitting them where the mix is.
 *
 * Copyright (C) 2026 Kushagra Singh
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, either version 3 of the License, or (at your option)
 * any later version.
 */

package app.aether.automix

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where one song leaves and the next comes in, chosen by what the listener would lose or hear twice.
 *
 * Every candidate is an exit on the outgoing song's bar line, an entry on the incoming song's, and a
 * whole number of bars. Each is charged, in points of about a second's annoyance, for two voices at
 * once, for singing cut off or skipped, for music thrown away, for a stretch held long and for a jump
 * in loudness; the cheapest wins. Where the tempi can't meet, the same search times a short handover
 * whose bar lines cross at the middle instead.
 *
 * Null whenever an end wasn't measured by the models: the planner's older rules then decide.
 */
internal object EndMix {

    /** One mix. All times are seconds on each song's own timeline. */
    data class Choice(
        val start: Double,
        val seconds: Double,
        val cue: Double,
        /** How fast the incoming song plays: 1 unless [matched]. */
        val rate: Double,
        /** Its length in the outgoing song's beats, or 0 where it has no steady pulse there. */
        val beats: Int,
        /** One beat of the outgoing song, or 0 where it has no steady pulse there. */
        val beat: Double,
        /** Both songs' beats and bar lines run together for the whole mix. */
        val matched: Boolean,
        /** Seconds both are singing at once. */
        val duet: Double,
        /** The beat of the mix the low end changes hands on. */
        val swapBeat: Int,
        val cost: Double,
    ) {
        val end: Double get() = start + seconds
    }

    /** No mix starts before this share of the outgoing song. */
    private const val LAST_PART_SHARE = 0.75

    /** A mix ends this far before the outgoing song's sound does. */
    private const val END_GUARD_SEC = 0.3

    /** Quieter than this under a song's loudest moment is silence. */
    private const val SILENCE_DB = 45.0

    /** How near a song's start or end the models' windows have to reach, and how near each other to be one stretch. */
    private const val EDGE_SEC = 1.0

    /** The bar lengths tried, and how long a mix of them may last. */
    private val BLEND_BARS = intArrayOf(2, 4, 8, 16)
    private const val MIN_BLEND_SEC = 3.6
    private const val MAX_BLEND_SEC = 17.0
    private val RIDE_BARS = intArrayOf(2, 4)
    private const val MIN_RIDE_SEC = 3.0
    private const val MAX_RIDE_SEC = 8.0

    /** What a handover off the beat is charged against a blend on it. */
    private const val UNMATCHED_COST = 14.0

    /**
     * A stretch past the first share is charged by how far, for being heard as a change of speed when the
     * mix is over; past the second, by how long it's held as well.
     */
    private const val FREE_STRETCH = 0.08
    private const val STRETCH_COST = 60.0
    private const val FREE_HELD_STRETCH = 0.04
    private const val HELD_STRETCH_COST = 3.0

    /** Shorter than this a blend is charged for being over before it's felt. */
    private const val GOOD_BLEND_SEC = 12.0
    private const val SHORT_COST = 1.0

    /** The incoming song can't start before it begins: a bar line this little before that is as good as on it. */
    private const val EARLY_SEC = 0.012

    /** Used for a handover with no pulse to count bars on. */
    private const val LOOSE_RIDE_SEC = 5.0
    private const val LOOSE_STEP_SEC = 0.5

    /** Typical distance of the beats from their fitted line: closer is steady, past [LOOSE_SEC] there is no line. */
    private const val STEADY_SEC = 0.022
    private const val LOOSE_SEC = 0.040

    /**
     * Beats a line needs under it, and the share of those expected there that must have been found: under
     * a half, because the model counts some passages at half time, and every beat it does find is on the line.
     */
    private const val MIN_LINE_BEATS = 9
    private const val MIN_LINE_COVER = 0.45

    /**
     * Share of the downbeats around a beat that must agree a bar starts on it; or, where the model marks
     * every other beat, that a half bar does, which still puts kick on kick.
     */
    private const val MIN_BAR_VOTE = 0.6
    private const val MIN_HALF_BAR_VOTE = 0.75
    private const val VOTE_BEATS = 32
    private const val HALF_BAR_COST = 0.8

    /** After the playhead has passed the best exit, the next one is at least this far ahead of it. */
    private const val LATE_LEAD_SEC = 3.0

    /** A passed exit is still this plan's for so long: the mix is starting on it. */
    private const val STARTING_SEC = 1.0

    /** The vocal and level strips' resolution. */
    private const val CELL = 0.1

    /** Quieter than this (20 dB) under a song's loud passages isn't music worth counting as lost. */
    private const val HEARD_BELOW = 20.0 / 60

    // ---- Asking for one ----------------------------------------------------------------------

    private class Pair(val out: TrackAnalysis, val outLength: Double, val into: TrackAnalysis, val inLength: Double, val byExit: List<Choice>)

    /** The last pairs searched. The planner asks four times a second; the answer changes only with an analysis. */
    @Volatile private var searched: List<Pair> = emptyList()

    private fun known(out: TrackAnalysis, outLength: Double, into: TrackAnalysis, inLength: Double): Pair? =
        searched.firstOrNull { it.out === out && it.into === into && it.outLength == outLength && it.inLength == inLength }

    /** Whether [plan] would answer at once: this pair has been searched, or there's nothing to search. */
    fun ready(out: TrackAnalysis, outLength: Double, into: TrackAnalysis, inLength: Double): Boolean =
        out.tailBeats == null || into.headBeats == null || known(out, outLength, into, inLength) != null

    /** The best mix of [out] into [into] with the playhead at [now], or null when their ends don't say enough. */
    fun plan(out: TrackAnalysis, outLength: Double, into: TrackAnalysis, inLength: Double, now: Double): Choice? {
        val known = known(out, outLength, into, inLength)
            // A search that trips over a strange analysis has found nothing: the rules that were here before decide.
            ?: Pair(out, outLength, into, inLength, runCatching { search(out, outLength, into, inLength) }.getOrDefault(emptyList())).also {
                searched = (listOf(it) + searched).take(2)
            }
        val best = known.byExit.minByOrNull { it.cost } ?: return null
        if (now <= best.start + STARTING_SEC) return best
        return known.byExit.filter { it.start >= now + LATE_LEAD_SEC }.minByOrNull { it.cost }
    }

    // ---- The search --------------------------------------------------------------------------

    /** The cheapest mix from each exit worth trying, earliest first. */
    private fun search(out: TrackAnalysis, outLength: Double, into: TrackAnalysis, inLength: Double): List<Choice> {
        val tail = out.tailBeats ?: return emptyList()
        val head = into.headBeats ?: return emptyList()
        if (outLength <= 0 || inLength <= 0) return emptyList()
        val soundEnd = soundEnd(out, outLength) ?: return emptyList()
        val soundStart = soundStart(into) ?: return emptyList()
        val leaving = Strip(out, measuredFrom(out, outLength) ?: return emptyList(), soundEnd)
        val coming = Strip(into, 0.0, min(inLength, measuredTo(into) ?: return emptyList()))
        if (!leaving.measured || !coming.measured) return emptyList()

        val exits = Exits(leaving, Pulse(tail), min(soundEnd, outLength) - END_GUARD_SEC, max(LAST_PART_SHARE * outLength, leaving.from))
        val entries = Entries(coming, Pulse(head), soundStart, min(latestIncomingCue(inLength), inLength * 0.4))
        val swap = LowEnd(out, into)

        val blends = blends(exits, entries, swap)
        val cheapest = blends.minOfOrNull { it.cost } ?: Double.POSITIVE_INFINITY
        // Two songs off each other's beat cost something themselves, so a handover has to save more than that.
        val rides = if (cheapest > UNMATCHED_COST) rides(exits, entries, swap).filter { it.cost + UNMATCHED_COST < cheapest } else emptyList()
        return (rides.ifEmpty { blends })
            .groupBy { it.start }
            .map { (_, at) -> at.minByOrNull { it.cost }!! }
            .sortedBy { it.start }
    }

    private class Exits(val strip: Strip, val pulse: Pulse, val latestEnd: Double, val earliest: Double)

    private class Entries(val strip: Strip, val pulse: Pulse, val soundStart: Double, val latest: Double)

    /** A bar line to leave or enter on, with the line its song's beats follow from there. */
    private class Edge(val time: Double, val index: Int, val line: Line, val sure: Boolean)

    /** Mixes with both songs on one beat: every exit, entry and length whose tempi can meet. */
    private fun blends(exits: Exits, entries: Entries, low: LowEnd): List<Choice> {
        if (exits.pulse.beatsPerBar != 4 || entries.pulse.beatsPerBar != 4) return emptyList()
        val found = ArrayList<Choice>()
        for (bars in BLEND_BARS) {
            val outs = exits.pulse.edges(bars * 4, exits.earliest, exits.latestEnd)
            if (outs.isEmpty()) continue
            val roughly = bars * 4 * exits.pulse.beat
            if (roughly < MIN_BLEND_SEC * 0.9 || roughly > MAX_BLEND_SEC * 1.1) continue
            // Counted in the outgoing song's beats; a song at half or double its tempo covers as many of its own.
            val fold = foldOf(exits.pulse.beat, entries.pulse.beat) ?: continue
            val ins = entries.pulse.edges((bars * 4 / fold).roundToInt(), entries.soundStart - 4 * entries.pulse.beat, Double.POSITIVE_INFINITY)
                .filter { it.time <= entries.latest }
            val first = ins.firstOrNull { it.time >= entries.soundStart - 0.15 }?.index ?: 0
            for (x in outs) {
                val whole = bars * 4 * x.line.beat
                if (whole !in MIN_BLEND_SEC..MAX_BLEND_SEC || x.time + whole > exits.latestEnd) continue
                if (exits.strip.heardAfter(x.time + whole) > MAX_DISCARDED_MUSIC_SECONDS) continue
                for (y in ins) {
                    val rate = y.line.beat * fold / x.line.beat
                    if (rate < MIN_INCOMING_RATE || rate > MAX_INCOMING_RATE) continue
                    if (y.time + whole * rate > entries.strip.to) continue
                    val wander = max(x.line.wander, y.line.wander)
                    if (wander > STEADY_SEC && bars > 4) continue
                    // A bar that starts before the song does is joined on its first beat inside it.
                    val late = if (y.time >= -EARLY_SEC) 0 else ceil((-EARLY_SEC - y.time) / (x.line.beat * rate)).toInt()
                    if (late > 3) continue
                    val start = x.time + late * x.line.beat
                    val cue = max(0.0, y.time + late * x.line.beat * rate)
                    val seconds = whole - late * x.line.beat
                    val heard = listen(exits.strip, entries.strip, start, cue, seconds, rate)
                    val off = abs(rate - 1)
                    val stretch = STRETCH_COST * max(0.0, off - FREE_STRETCH) + HELD_STRETCH_COST * seconds * max(0.0, off - FREE_HELD_STRETCH)
                    val phrase = when {
                        (y.index - first) % 32 == 0 -> 0.0
                        (y.index - first) % 16 == 0 -> 0.4
                        (y.index - first) % 8 == 0 -> 0.8
                        else -> 1.5
                    }
                    val unsure = (if (x.sure) 0.0 else HALF_BAR_COST) + (if (y.sure) 0.0 else HALF_BAR_COST)
                    val cost = heard.cost + stretch + phrase + unsure + wander * 40 + SHORT_COST * max(0.0, GOOD_BLEND_SEC - seconds)
                    found += Choice(
                        start = start, seconds = seconds, cue = cue, rate = rate, beats = bars * 4 - late,
                        beat = x.line.beat, matched = true, duet = heard.duet,
                        swapBeat = low.swapBar(x.time, y.time, x.line.beat * 4, rate, bars) * 4 - late, cost = cost,
                    )
                }
            }
        }
        return found
    }

    /**
     * Mixes whose tempi can't meet: short, at each song's own speed, one bar line of each crossing in
     * the middle, where the ear moves from one song to the other. A song that starts on its first beat
     * has nothing before it to fade in under, so that beat may land on the exit itself instead.
     */
    private fun rides(exits: Exits, entries: Entries, low: LowEnd): List<Choice> {
        val found = ArrayList<Choice>()
        val start = max(0.0, entries.soundStart - 0.05)
        val bar = exits.pulse.beatsPerBar
        class Leave(val time: Double, val seconds: Double, val beats: Int, val beat: Double)
        val leaves = ArrayList<Leave>()
        for (bars in RIDE_BARS) for (x in exits.pulse.edges(bars * bar, exits.earliest, exits.latestEnd)) {
            val seconds = bars * bar * x.line.beat
            if (seconds !in MIN_RIDE_SEC..MAX_RIDE_SEC || x.time + seconds > exits.latestEnd) continue
            if (exits.strip.heardAfter(x.time + seconds) <= MAX_DISCARDED_MUSIC_SECONDS) leaves += Leave(x.time, seconds, bars * bar, x.line.beat)
        }
        // No bar to leave on near enough to the end (a long ending without a beat): any moment of it will do.
        if (leaves.isEmpty()) {
            var t = ceil(exits.earliest / LOOSE_STEP_SEC) * LOOSE_STEP_SEC
            while (t + LOOSE_RIDE_SEC <= exits.latestEnd) {
                if (exits.strip.heardAfter(t + LOOSE_RIDE_SEC) <= MAX_DISCARDED_MUSIC_SECONDS) leaves += Leave(t, LOOSE_RIDE_SEC, 0, 0.0)
                t += LOOSE_STEP_SEC
            }
        }
        val ins = entries.pulse.edges(8, start, Double.POSITIVE_INFINITY).filter { it.time <= entries.latest + MAX_RIDE_SEC / 2 }
        for (x in leaves) {
            val cues = ArrayList<kotlin.Pair<Double, Double>>() // where to come in, and what the join costs
            cues += start to 1.0
            for (y in ins) {
                if (y.time <= entries.latest) cues += y.time to 0.5
                val crossing = y.time - x.seconds / 2
                if (crossing >= start - 0.3 && crossing in 0.0..entries.latest) cues += crossing to 0.0
            }
            for ((cue, join) in cues) {
                val heard = listen(exits.strip, entries.strip, x.time, cue, x.seconds, 1.0)
                found += Choice(
                    start = x.time, seconds = x.seconds, cue = cue, rate = 1.0, beats = x.beats, beat = x.beat, matched = false,
                    duet = heard.duet, swapBeat = x.beats / 2, cost = heard.cost + (if (x.beat > 0) join else 0.0) + 0.3 * max(0.0, 5 - x.seconds),
                )
            }
        }
        return found
    }

    private class Heard(val cost: Double, val duet: Double)

    /** What a listener loses, and hears twice, in the mix from [x] and [y] over [seconds]. */
    private fun listen(out: Strip, into: Strip, x: Double, y: Double, seconds: Double, rate: Double): Heard {
        var duet = 0.0
        var clash = 0.0
        var buried = 0.0
        val steps = (seconds / CELL).toInt()
        for (i in 0 until steps) {
            val t = (i + 0.5) * CELL
            val inSung = into.sungAt(y + t * rate)
            if (!inSung) continue
            val through = t / seconds
            if (through < 0.35) buried += CELL
            if (!out.sungAt(x + t)) continue
            duet += CELL
            // Under a fader that is nearly down a second voice is hardly heard.
            clash += CELL * min(1.0, 4 * min(through, 1 - through))
        }
        val end = x + seconds
        val sungLost = out.sungAfter(end)
        val sungSkipped = into.sungBefore(y)
        val lost = 0.8 * sungLost + 0.12 * max(0.0, out.heardAfter(end) - sungLost)
        val skipped = 1.0 * sungSkipped + 0.12 * max(0.0, into.heardBefore(y) - sungSkipped)
        val cutMidLine = if (out.sungAt(end - 0.1) && out.sungAt(end + 0.2)) 0.6 else 0.0
        // The incoming song alone, just after, against the outgoing one alone, just before.
        val before = out.loudness(x - 4, x)
        val after = into.loudness(y + seconds * rate, y + seconds * rate + 4)
        val jump = if (before != null && after != null) 10 * max(0.0, abs(before - after) - 0.05) else 0.0
        return Heard(1.5 * clash + 0.35 * buried + lost + skipped + cutMidLine + jump, duet)
    }

    // ---- Beats ---------------------------------------------------------------------------------

    /** The straight line a run of beats follows: beat k at [origin] + k * [beat], give or take [wander]. */
    private class Line(val origin: Double, val beat: Double, val wander: Double) {
        fun at(k: Int): Double = origin + k * beat
    }

    /** One end's beats, numbered so that a missed one leaves its number out. */
    private class Pulse(side: BeatSide) {
        val beat: Double
        private val number: IntArray
        private val time: DoubleArray
        private val bars: IntArray
        val beatsPerBar: Int

        init {
            val beats = side.beats.filter { it.isFinite() }.sorted()
            val gaps = beats.zipWithNext { a, b -> b - a }.filter { it > 0.2 }.sorted()
            beat = if (gaps.isEmpty()) 0.0 else gaps[gaps.size / 2]
            val numbers = ArrayList<Int>()
            val times = ArrayList<Double>()
            if (beat > 0) for (t in beats) {
                if (times.isEmpty()) {
                    numbers += 0
                    times += t
                    continue
                }
                val steps = ((t - times.last()) / beat).roundToInt()
                if (steps < 1) continue
                numbers += numbers.last() + steps
                times += t
            }
            number = numbers.toIntArray()
            time = times.toDoubleArray()
            bars = side.downbeats.mapNotNull { d ->
                val i = time.indices.minByOrNull { abs(time[it] - d) } ?: return@mapNotNull null
                number[i].takeIf { abs(time[i] - d) < 0.3 * beat }
            }.distinct().sorted().toIntArray()
            val threes = (0 until 3).maxOf { p -> bars.count { it % 3 == p } }
            val fours = (0 until 4).maxOf { p -> bars.count { it % 4 == p } }
            beatsPerBar = if (threes > 0.8 * bars.size && threes > fours) 3 else 4
        }

        /**
         * Every bar line from [from] with [beats] beats after it before [until], each on the line fitted
         * through the beats it spans. A line is only taken where the beats really follow it, and a bar
         * only where most of the downbeats around it agree.
         */
        fun edges(beats: Int, from: Double, until: Double): List<Edge> {
            if (beat <= 0 || number.size < MIN_LINE_BEATS || bars.isEmpty()) return emptyList()
            val found = ArrayList<Edge>()
            for (k in number.first() - beatsPerBar..number.last()) {
                val roughly = roughTime(k)
                if (roughly < from - beat || roughly + beats * beat > until + beat) continue
                val sure = barVote(k, beatsPerBar) >= MIN_BAR_VOTE
                if (!sure) {
                    // Half a bar only where no beat nearby can be called the first of one.
                    if (beatsPerBar != 4 || (1..3).any { barVote(k + it, 4) >= MIN_BAR_VOTE }) continue
                    if (barVote(k, 2) < MIN_HALF_BAR_VOTE) continue
                }
                val line = line(k - 4, k + beats + 4) ?: continue
                val t = line.at(k)
                if (t >= from && t + beats * line.beat <= until) found += Edge(t, k, line, sure)
            }
            return found
        }

        private fun roughTime(k: Int): Double {
            val i = number.indices.minByOrNull { abs(number[it] - k) }!!
            return time[i] + (k - number[i]) * beat
        }

        /** Share of the downbeats near beat [k] that fall a whole number of [unit]s from it. */
        private fun barVote(k: Int, unit: Int): Double {
            var agree = 0
            var near = 0
            for (b in bars) if (abs(b - k) <= VOTE_BEATS) {
                near++
                if ((b - k) % unit == 0) agree++
            }
            return if (near >= 3) agree.toDouble() / near else 0.0
        }

        /** Least squares through beats [from]..[to], once more without the ones that stray. */
        private fun line(from: Int, to: Int): Line? {
            val at = number.indices.filter { number[it] in from..to }
            val expected = min(to, number.last()) - max(from, number.first()) + 1
            if (at.size < MIN_LINE_BEATS || at.size < MIN_LINE_COVER * expected) return null
            // Beats beyond the last one found are the line carried on: fine for a few, not for most of a mix.
            if (expected < 0.75 * (to - from + 1)) return null
            val rough = fit(at) ?: return null
            val kept = at.filter { abs(time[it] - rough.at(number[it])) <= max(0.03, 2.5 * rough.wander) }
            if (kept.size < max(MIN_LINE_BEATS, (0.75 * at.size).toInt())) return null
            return fit(kept)?.takeIf { it.wander <= LOOSE_SEC }
        }

        private fun fit(at: List<Int>): Line? {
            val n = at.size
            var sumK = 0.0
            var sumT = 0.0
            for (i in at) {
                sumK += number[i]
                sumT += time[i]
            }
            val meanK = sumK / n
            val meanT = sumT / n
            var kt = 0.0
            var kk = 0.0
            for (i in at) {
                kt += (number[i] - meanK) * (time[i] - meanT)
                kk += (number[i] - meanK) * (number[i] - meanK)
            }
            if (kk <= 0) return null
            val slope = kt / kk
            val origin = meanT - slope * meanK
            val off = at.map { abs(time[it] - (origin + slope * number[it])) }.sorted()
            return Line(origin, slope, off[off.size / 2])
        }
    }

    /** How many incoming beats go to one outgoing beat: 1, or 2 or a half where one was counted at double time. */
    private fun foldOf(outBeat: Double, inBeat: Double): Double? {
        if (outBeat <= 0 || inBeat <= 0) return null
        return doubleArrayOf(1.0, 2.0, 0.5)
            .filter { val rate = inBeat * it / outBeat; rate >= MIN_INCOMING_RATE - 0.02 && rate <= MAX_INCOMING_RATE + 0.02 }
            .minByOrNull { abs(inBeat * it / outBeat - 1) }
    }

    // ---- Voices and loudness ---------------------------------------------------------------------

    /** One end of a song in tenths of a second: whether it's sung, and how loud it is. */
    private class Strip(a: TrackAnalysis, val from: Double, val to: Double) {
        private val cells = max(0, ceil((to - from) / CELL).toInt())
        private val sung = BooleanArray(cells)
        private val level = FloatArray(cells) { Float.NaN }
        private val sungTo = IntArray(cells + 1)
        private val heardTo = IntArray(cells + 1)
        val measured: Boolean

        init {
            val total = FloatArray(cells)
            val count = IntArray(cells)
            for (w in a.vocalWindows) for (i in w.values.indices) {
                val c = cell(w.startTime + i / w.frameRate)
                if (c in 0 until cells) {
                    total[c] += w.values[i]
                    count[c]++
                }
            }
            for (w in a.levelWindows) for (i in w.values.indices) {
                val c = cell(w.startTime + (i + 0.5) / w.frameRate)
                if (c in 0 until cells) level[c] = if (level[c].isNaN()) w.values[i] else max(level[c], w.values[i])
            }
            val loud = level.filter { !it.isNaN() }.sorted().let { if (it.isEmpty()) 0f else it[(it.size * 0.85).toInt().coerceAtMost(it.size - 1)] }
            for (c in 0 until cells) {
                val heard = level[c] >= loud - HEARD_BELOW
                // The vocal model answers for silence too; nobody is singing there.
                sung[c] = heard && count[c] > 0 && total[c] / count[c] > VOCAL_ACTIVE_THRESHOLD
                sungTo[c + 1] = sungTo[c] + if (sung[c]) 1 else 0
                heardTo[c + 1] = heardTo[c] + if (heard) 1 else 0
                if (!level[c].isNaN()) level[c] -= loud
            }
            measured = cells > 0 && count.count { it > 0 } >= 0.8 * cells && level.count { !it.isNaN() } >= 0.8 * cells
        }

        private fun cell(t: Double): Int = floor((t - from) / CELL).toInt()

        fun sungAt(t: Double): Boolean = cell(t).let { it in 0 until cells && sung[it] }

        fun sungAfter(t: Double): Double = (sungTo[cells] - sungTo[cell(t).coerceIn(0, cells)]) * CELL

        fun sungBefore(t: Double): Double = sungTo[cell(t).coerceIn(0, cells)] * CELL

        fun heardAfter(t: Double): Double = (heardTo[cells] - heardTo[cell(t).coerceIn(0, cells)]) * CELL

        fun heardBefore(t: Double): Double = heardTo[cell(t).coerceIn(0, cells)] * CELL

        /** Mean level against the song's own loud passages (0; 6 dB down is -0.1), or null where unmeasured. */
        fun loudness(a: Double, b: Double): Double? {
            var sum = 0.0
            var n = 0
            for (c in cell(a).coerceAtLeast(0) until min(cells, cell(b))) if (!level[c].isNaN()) {
                sum += level[c]
                n++
            }
            return if (n > 0) sum / n else null
        }
    }

    /** Where the low end changes hands: on a bar line, and not before the incoming song has one to give. */
    private class LowEnd(private val out: TrackAnalysis, private val into: TrackAnalysis) {
        private val reference = into.lowEnergyCurve.map { it.energy }.filter { it.isFinite() && it >= 0 }.sorted()
            .let { if (it.isEmpty()) 0.0 else it[((it.size - 1) * 0.85).toInt()] }

        fun swapBar(x: Double, y: Double, bar: Double, rate: Double, bars: Int): Int {
            val middle = max(1, bars / 2)
            if (reference <= 0 || out.lowEnergyCurve.isEmpty()) return middle
            for (k in middle..max(middle, bars * 3 / 4)) {
                val from = y + k * bar * rate
                val near = into.lowEnergyCurve.filter { it.time >= from - 0.5 && it.time < from + max(1.5, bar * rate) }
                if (near.isNotEmpty() && near.sumOf { it.energy } / near.size >= 0.5 * reference) return k
            }
            return max(middle, bars * 3 / 4)
        }
    }

    // ---- What was measured, and silence ----------------------------------------------------------

    /** Where the unbroken stretch the models measured at a song's opening ends, or null where there is none. */
    private fun measuredTo(a: TrackAnalysis): Double? {
        val windows = a.levelWindows.sortedBy { it.startTime }
        var to = windows.firstOrNull()?.takeIf { it.startTime <= EDGE_SEC }?.endTime ?: return null
        for (w in windows) if (w.startTime <= to + EDGE_SEC) to = max(to, w.endTime)
        return to
    }

    /** Where the unbroken stretch measured at its end begins. */
    private fun measuredFrom(a: TrackAnalysis, length: Double): Double? {
        val windows = a.levelWindows.sortedByDescending { it.endTime }
        var from = windows.firstOrNull()?.takeIf { it.endTime >= length - EDGE_SEC }?.startTime ?: return null
        for (w in windows) if (w.endTime >= from - EDGE_SEC) from = min(from, w.startTime)
        return from
    }

    /**
     * Where a song's sound really starts: its first moment within [SILENCE_DB] of its loudest. Only real
     * silence is skipped; a soft intro is part of the song. Null when the opening wasn't measured.
     */
    fun soundStart(a: TrackAnalysis): Double? {
        val floor = silenceFloor(a) ?: return null
        val to = measuredTo(a) ?: return null
        return a.levelWindows.filter { it.endTime <= to }.sortedBy { it.startTime }.firstNotNullOfOrNull { w ->
            w.values.indexOfFirst { it > 0f && it >= floor }.takeIf { it >= 0 }?.let { w.startTime + it / w.frameRate }
        }
    }

    /** Where a song's sound really ends: its last moment within [SILENCE_DB] of its loudest. */
    fun soundEnd(a: TrackAnalysis, length: Double): Double? {
        val floor = silenceFloor(a) ?: return null
        val from = measuredFrom(a, length) ?: return null
        return a.levelWindows.filter { it.startTime >= from }.sortedByDescending { it.endTime }.firstNotNullOfOrNull { w ->
            w.values.indexOfLast { it > 0f && it >= floor }.takeIf { it >= 0 }?.let { min(length, w.startTime + (it + 1) / w.frameRate) }
        }
    }

    private fun silenceFloor(a: TrackAnalysis): Double? {
        val peak = a.levelWindows.maxOfOrNull { w -> w.values.maxOrNull()?.toDouble() ?: 0.0 } ?: return null
        return if (peak <= 0) null else peak - SILENCE_DB / 60.0
    }
}
