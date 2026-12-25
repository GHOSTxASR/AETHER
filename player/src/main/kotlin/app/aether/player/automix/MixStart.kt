package app.aether.player.automix

import kotlin.math.ceil

/**
 * Where a player's song is being heard, written by its sink each time the renderer asks it (the playback
 * thread) and read by whoever times a mix (the main thread).
 *
 * ExoPlayer's own position only moves when its playback loop wakes, up to about a quarter of a second
 * apart. This is the same position with the moment it was read, so it can be carried forward exactly.
 */
class HeardClock {
    private class Reading(val us: Long, val nanos: Long)

    // One object, so a reader never pairs one reading's position with another's moment.
    @Volatile private var last: Reading? = null

    /**
     * Where the audio the sink was given really begins, µs into the song, or null before any. A seek
     * lands on whole packets, so this is up to a packet (some 20 ms) after the position asked for.
     */
    @Volatile var firstUs: Long? = null

    fun read(us: Long, nanos: Long) {
        last = Reading(us, nanos)
    }

    fun clear() {
        last = null
        firstUs = null
    }

    /** Milliseconds into the song at [nowNanos], or null before the first reading. */
    fun ms(nowNanos: Long, playing: Boolean, speed: Float): Double? {
        val at = last ?: return null
        val since = if (playing) (nowNanos - at.nanos) / 1e6 * speed else 0.0
        return at.us / 1000.0 + since
    }
}

/**
 * How long after it's started a song is really heard, on each kind of output.
 *
 * A player told to play isn't heard at once, and nothing says beforehand how long it will take. But once
 * both songs of a mix are playing, their positions show it; the next mix on that output starts its song
 * that much early. The middle of the last few, so one bad reading moves nothing.
 */
class StartLag(
    private val load: (output: String) -> Double? = { null },
    private val save: (output: String, ms: Double) -> Unit = { _, _ -> },
) {
    private val recent = HashMap<String, ArrayDeque<Double>>()

    /** Real milliseconds to start early on [output]; 0 until one mix there has been timed. */
    fun on(output: String): Double = median(readings(output)) ?: 0.0

    /** A song started on [output] was heard [ms] after it was told to play. */
    fun heard(output: String, ms: Double) {
        if (!ms.isFinite() || ms !in SHORTEST_MS..LONGEST_MS) return
        val kept = readings(output)
        kept += ms
        while (kept.size > KEPT) kept.removeFirst()
        save(output, median(kept) ?: return)
    }

    private fun readings(output: String): ArrayDeque<Double> = recent.getOrPut(output) {
        ArrayDeque<Double>().apply { load(output)?.takeIf { it in SHORTEST_MS..LONGEST_MS }?.let(::add) }
    }

    private fun median(of: Collection<Double>): Double? = if (of.isEmpty()) null else of.sorted()[of.size / 2]

    private companion object {
        const val KEPT = 5
        const val SHORTEST_MS = -20.0
        const val LONGEST_MS = 500.0
    }
}

/** When to start the incoming song, so that the mix opens where it was planned. */
object MixStart {
    /** Later than this, a song waits for the next beat rather than coming in between two. */
    const val LATE_MS = 25.0

    /**
     * Real milliseconds until the incoming player has to be told to play.
     *
     * @param startMs where in the outgoing song the mix opens, and [heardMs] where it is now
     * @param cueMs where in the incoming song it opens, and [firstMs] where that player's audio really begins
     * @param lagMs how long after being told to play it's heard
     */
    fun dueInMs(startMs: Double, heardMs: Double, outSpeed: Float, cueMs: Double, firstMs: Double?, inSpeed: Float, lagMs: Double): Double {
        val into = firstMs?.minus(cueMs)?.takeIf { it in 0.0..MAX_PACKET_MS } ?: 0.0
        return (startMs - heardMs) / outSpeed + into / inSpeed - lagMs
    }

    /** How much later, in the outgoing song's ms, a mix already [lateMs] of it late has to open to be on a beat again. */
    fun toNextBeat(lateMs: Double, beatMs: Double): Double = ceil(lateMs / beatMs) * beatMs

    /**
     * How long after being told to play the incoming song was heard: what the outgoing one has played since
     * then, less what the incoming one has, both in real time.
     */
    fun lagMs(outPlayedMs: Double, outSpeed: Float, inPlayedMs: Double, inSpeed: Float): Double =
        outPlayedMs / outSpeed - inPlayedMs / inSpeed

    private const val MAX_PACKET_MS = 120.0
}
