package app.aether.player.automix

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Mono audio brought from its own rate to [outputRate] a few seconds at a time, as it's decoded, instead of
 * all at once. The whole-track pass used to hold the song at its container's rate to resample it, when all
 * it reads is the copy at the analyzer's low rate: a 4-minute song at 48 kHz is 46 MB of floats (twice
 * that while the decoder's pieces were joined into one array) against 10 MB at 11 kHz, and a 96 kHz file
 * twice as much again. On a phone with a 256 MB heap that ran it out (AETHER 3.1, Galaxy A06).
 *
 * Each block goes to [resample] (the analyzer's polyphase resampler, `native/analyzer/resampler.cpp`) with
 * the audio either side that its filter reaches, starting on a whole step of the two rates' ratio. So every
 * sample out is exactly the one resampling the whole song would give: an output sample reads only the input
 * within its filter's reach, with the same taps and weights wherever its block starts. The song's ends are
 * the blocks' ends too, so they're clamped as the whole song's are.
 *
 * [supported] is false for rates the resampler doesn't take its polyphase path for (no small whole-number
 * ratio to [outputRate]), where that can't be promised: the caller resamples whole there, as before.
 */
internal class BlockResampler(
    private val inputRate: Int,
    private val outputRate: Int,
    expectedSeconds: Double,
    private val resample: (FloatArray, Double, Double) -> FloatArray?,
    blockSeconds: Int = BLOCK_SECONDS,
) {
    private val up: Long
    private val down: Long

    /** Input samples kept either side of a block: the filter's reach, twice over (more never changes a block's middle). */
    private val margin: Long

    private val blockOutputs: Long = max(1L, blockSeconds.toLong() * outputRate)

    /** The input a block holds at most: its own, the filter's reach either side, a step of the ratio and a decoder's piece. */
    private val blockInput: Long get() = blockOutputs * down / max(1L, up) + 2 * margin + down + PIECE_SLACK

    /** Already at [outputRate]: nothing to resample. */
    private val same = inputRate == outputRate

    val supported: Boolean

    init {
        val divisor = if (inputRate > 0 && outputRate > 0) gcd(inputRate.toLong(), outputRate.toLong()) else 1L
        up = outputRate / divisor
        down = max(1L, inputRate / divisor)
        supported = inputRate > 0 && outputRate > 0 && up <= MAX_PHASES
        // The resampler's own filter: a cutoff at the lower Nyquist, ZERO_CROSSINGS of its sinc across.
        val cutoff = 0.5 * min(1.0, up.toDouble() / down)
        val halfWidth = ZERO_CROSSINGS / (2.0 * cutoff)
        margin = 2 * (ceil(halfWidth).toLong() + 1) + 8
    }

    /** The input not yet resampled: [pendingLength] samples from [pendingHead] in the array, global sample [pendingStart] on. */
    private var pending = FloatArray(0)
    private var pendingHead = 0
    private var pendingLength = 0
    private var pendingStart = 0L

    /** How much input this holds at most, which is the point: a block's worth, never the song's. */
    internal val pendingCapacity: Int get() = pending.size

    private var out = FloatArray(
        (ceil(max(0.0, expectedSeconds) * outputRate).toLong() + blockOutputs + 16).coerceAtMost(MAX_ARRAY).toInt(),
    )
    private var outLength = 0

    /** The input taken so far, at its own rate. */
    var inputSamples = 0L
        private set

    /** Takes [count] samples of [samples] from [from]; false if a block couldn't be resampled (the pass fails). */
    fun push(samples: FloatArray, from: Int, count: Int): Boolean {
        if (count <= 0) return true
        inputSamples += count
        if (same) {
            ensureOut(count)
            samples.copyInto(out, outLength, from, from + count)
            outLength += count
            return true
        }
        appendPending(samples, from, count)
        return emit(final = false)
    }

    /** The whole song at [outputRate], or null if a block couldn't be resampled. */
    fun finish(): FloatArray? {
        if (!same && !emit(final = true)) return null
        return out.copyOf(outLength)
    }

    /**
     * Resamples every whole block whose input is all here (at the end, everything left). A block's outputs
     * start where the last one's ended, so they tile the song with nothing missed and nothing twice.
     */
    private fun emit(final: Boolean): Boolean {
        while (true) {
            val inEnd = pendingStart + pendingLength
            val from = outLength.toLong()
            val ready = if (final) {
                // As many as the whole song resampled at once gives.
                inEnd * up / down
            } else {
                // Those whose filter's reach ends before the input does.
                val last = inEnd - 1 - margin
                if (last < 0) 0L else ((last + 1) * up + down - 1) / down
            }
            if (ready <= from) return true
            if (!final && ready - from < blockOutputs) return true
            val until = if (final) ready else from + blockOutputs
            val start = startFor(from)
            val end = if (final) inEnd else min(inEnd, centre(until - 1) + margin + 1)
            val at = pendingHead + (start - pendingStart).toInt()
            val piece = pending.copyOfRange(at, at + (end - start).toInt())
            val local = resample(piece, inputRate.toDouble(), outputRate.toDouble()) ?: return false
            // The piece starts on a whole step of the ratio, so its outputs are the song's from here on.
            val offset = start / down * up
            val a = (from - offset).toInt()
            val b = (until - offset).toInt()
            if (a < 0 || b > local.size) return false
            ensureOut(b - a)
            local.copyInto(out, outLength, a, b)
            outLength += b - a
            drop(startFor(until))
            if (final && outLength.toLong() >= ready) return true
        }
    }

    /** The input sample output [j] is centred on. */
    private fun centre(j: Long): Long = j * down / up

    /** Where the input for a block from output [j] starts: its filter's reach before it, on a whole step of the ratio. */
    private fun startFor(j: Long): Long = max(0L, centre(j) - margin) / down * down

    private fun drop(until: Long) {
        val gone = (until - pendingStart).coerceIn(0L, pendingLength.toLong()).toInt()
        pendingHead += gone
        pendingLength -= gone
        pendingStart += gone
    }

    private fun appendPending(samples: FloatArray, from: Int, count: Int) {
        // Made once, the size a block needs: grown in steps, it overshot by half.
        if (pending.isEmpty()) pending = FloatArray(max(count.toLong(), blockInput).coerceAtMost(MAX_ARRAY).toInt())
        if (pendingHead + pendingLength + count > pending.size) {
            // Gone samples first: kept, the array would grow with the song.
            if (pendingHead > 0) {
                pending.copyInto(pending, 0, pendingHead, pendingHead + pendingLength)
                pendingHead = 0
            }
            // Only a decoder handing over an unusually large piece gets here.
            if (pendingLength + count > pending.size) pending = pending.copyOf(pendingLength + count + count / 4)
        }
        samples.copyInto(pending, pendingHead + pendingLength, from, from + count)
        pendingLength += count
    }

    private fun ensureOut(extra: Int) {
        if (outLength + extra > out.size) out = out.copyOf(max(outLength + extra, out.size + out.size / 2))
    }

    private companion object {
        /** `kResamplerZeroCrossings`, `native/analyzer/resampler.h`. */
        const val ZERO_CROSSINGS = 32

        /** `kMaxPhases`, `native/analyzer/resampler.cpp`: past it the resampler leaves its polyphase path. */
        const val MAX_PHASES = 1024L

        /** A block of output: a few seconds, so a block of input at 192 kHz is still a few megabytes. */
        const val BLOCK_SECONDS = 8

        const val MAX_ARRAY = Int.MAX_VALUE.toLong() - 8

        /** Room for a decoder's output buffer over a block: MediaCodec's are a few thousand frames. */
        const val PIECE_SLACK = 65_536L

        tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
    }
}
