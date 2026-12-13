package app.aether.player.automix

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The block resampler must give exactly what resampling the whole track at once gives: the analysis reads
 * those samples, and Automix's numbers must not move because the decode stopped holding the whole song.
 * Checked against a Kotlin copy of the native polyphase resampler (`native/analyzer/resampler.cpp`), the
 * same arithmetic in the same order, so the comparison can be exact.
 */
class BlockResamplerTest {

    @Test
    fun blocks_matchTheWholeTrack_exactly_atTheCommonRates() {
        for (rate in listOf(44_100, 48_000, 96_000, 22_050, 32_000, 8_000, 88_200, 192_000)) {
            val song = music(rate, seconds = 23.3)
            val whole = Polyphase.resample(song, rate.toDouble(), 11_025.0)!!
            val blocks = streamed(song, rate, chunk = { 1_152 + it % 3 * 500 }, blockSeconds = 4)
            assertArrayEquals("at $rate Hz", whole, blocks, 0f)
        }
    }

    @Test
    fun chunkSizes_doNotMatter() {
        val rate = 48_000
        val song = music(rate, seconds = 21.0)
        val whole = Polyphase.resample(song, rate.toDouble(), 11_025.0)!!
        val random = Random(7)
        for (pattern in listOf<(Int) -> Int>({ 1 }, { 97 }, { 4_096 }, { 1 + random.nextInt(20_000) }, { 2_000_000 })) {
            assertArrayEquals(whole, streamed(song, rate, chunk = pattern, blockSeconds = 2), 0f)
        }
    }

    @Test
    fun aSongShorterThanOneBlock_andOneEndingOnABlock_areWhole() {
        val rate = 44_100
        for (seconds in listOf(0.01, 0.5, 3.0, 4.0, 8.0)) {
            val song = music(rate, seconds)
            val whole = Polyphase.resample(song, rate.toDouble(), 11_025.0) ?: FloatArray(0)
            assertArrayEquals("$seconds s", whole, streamed(song, rate, chunk = { 1_024 }, blockSeconds = 4), 0f)
        }
    }

    @Test
    fun theSameRate_passesStraightThrough() {
        val song = music(11_025, seconds = 5.0)
        assertArrayEquals(song, streamed(song, 11_025, chunk = { 333 }, blockSeconds = 1), 0f)
    }

    @Test
    fun itHoldsOnlyABlockOfTheSongAtItsOwnRate() {
        // The point of it: 96 kHz is where the whole-track decode was heaviest.
        val rate = 96_000
        val resampler = BlockResampler(rate, 11_025, expectedSeconds = 240.0, resample = Polyphase::resample, blockSeconds = 8)
        assertTrue(resampler.supported)
        val chunk = FloatArray(4_096) { sin(it * 0.01f) }
        var held = 0
        repeat((240 * rate) / chunk.size) {
            assertTrue(resampler.push(chunk, 0, chunk.size))
            held = max(held, resampler.pendingCapacity)
        }
        // Eight seconds and the filter's reach either side, not the four minutes pushed.
        assertTrue("held $held samples", held < 10 * rate)
        // And the song at 11 kHz is all there.
        assertEquals(240L * rate / chunk.size * chunk.size * 147 / 1_280, resampler.finish()!!.size.toLong())
    }

    @Test
    fun ratesTheBlocksCannotMatch_areRefused_soTheCallerResamplesWhole() {
        // 44,101 Hz has no small whole-number ratio to 11,025: the resampler leaves its polyphase path.
        assertFalse(BlockResampler(44_101, 11_025, 10.0, Polyphase::resample).supported)
        assertTrue(BlockResampler(48_000, 11_025, 10.0, Polyphase::resample).supported)
    }

    @Test
    fun aFailedResample_failsThePass() {
        val resampler = BlockResampler(48_000, 11_025, 10.0, resample = { _, _, _ -> null }, blockSeconds = 1)
        val chunk = FloatArray(48_000 * 3)
        assertFalse(resampler.push(chunk, 0, chunk.size) && resampler.finish() != null)
    }

    @Test
    fun countsWhatWasDecoded() {
        val resampler = BlockResampler(48_000, 11_025, 1.0, Polyphase::resample)
        resampler.push(FloatArray(1_000), 0, 1_000)
        resampler.push(FloatArray(500), 100, 400)
        assertEquals(1_400L, resampler.inputSamples)
    }

    private fun streamed(song: FloatArray, rate: Int, chunk: (Int) -> Int, blockSeconds: Int): FloatArray {
        val resampler = BlockResampler(rate, 11_025, song.size / rate.toDouble(), Polyphase::resample, blockSeconds = blockSeconds)
        assertTrue(resampler.supported)
        var at = 0
        var n = 0
        while (at < song.size) {
            val count = min(chunk(n++), song.size - at)
            assertTrue(resampler.push(song, at, count))
            at += count
        }
        return resampler.finish()!!
    }

    /** Something with high and low content in it, so the filter has work to do at every block's edge. */
    private fun music(rate: Int, seconds: Double): FloatArray {
        val random = Random(rate)
        return FloatArray((rate * seconds).toInt()) { i ->
            val t = i.toDouble() / rate
            (0.4 * sin(2 * PI * 110 * t) + 0.3 * sin(2 * PI * 3_700 * t) + 0.2 * sin(2 * PI * 9_100 * t) + 0.1 * (random.nextDouble() - 0.5)).toFloat()
        }
    }

    /** `native/analyzer/resampler.cpp`'s ResamplePolyphase, line for line. */
    private object Polyphase {
        private const val ZERO_CROSSINGS = 32
        private const val MAX_PHASES = 1024L

        fun resample(input: FloatArray, inputRate: Double, outputRate: Double): FloatArray? {
            if (input.isEmpty()) return null
            if (abs(inputRate - outputRate) < 1e-6) return input.copyOf()
            val inRate = inputRate.toLong()
            val outRate = outputRate.toLong()
            val divisor = gcd(inRate, outRate)
            val up = outRate / divisor
            val down = inRate / divisor
            if (up > MAX_PHASES) return null
            val ratio = up.toDouble() / down.toDouble()
            val cutoff = 0.5 * min(1.0, ratio)
            val halfWidth = ZERO_CROSSINGS / (2.0 * cutoff)
            val outputCount = floor(input.size * ratio).toLong()
            if (outputCount == 0L) return FloatArray(0)
            val reach = ceil(halfWidth).toLong() + 1
            val taps = 2 * reach + 1
            val weights = FloatArray((up * taps).toInt())
            for (phase in 0 until up) {
                val fraction = phase.toDouble() / up.toDouble()
                var sum = 0.0
                val row = DoubleArray(taps.toInt())
                for (k in 0 until taps) {
                    row[k.toInt()] = kernelAt(fraction - (k - reach).toDouble(), cutoff, halfWidth)
                    sum += row[k.toInt()]
                }
                for (k in 0 until taps) weights[(phase * taps + k).toInt()] = (if (sum != 0.0) row[k.toInt()] / sum else 0.0).toFloat()
            }
            val out = FloatArray(outputCount.toInt())
            val size = input.size.toLong()
            for (index in 0 until outputCount) {
                val position = index * down
                val whole = position / up
                val phase = position % up
                val rowAt = (phase * taps).toInt()
                val first = whole - reach
                if (first >= 0 && first + taps <= size) {
                    var sum = 0f
                    for (k in 0 until taps.toInt()) sum += weights[rowAt + k] * input[(first + k).toInt()]
                    out[index.toInt()] = sum
                } else {
                    var sum = 0.0
                    var weightSum = 0.0
                    for (k in 0 until taps.toInt()) {
                        val tap = min(max(first + k, 0L), size - 1)
                        sum += weights[rowAt + k].toDouble() * input[tap.toInt()].toDouble()
                        weightSum += weights[rowAt + k]
                    }
                    out[index.toInt()] = (if (weightSum != 0.0) sum / weightSum else 0.0).toFloat()
                }
            }
            return out
        }

        private fun kernelAt(at: Double, cutoff: Double, halfWidth: Double): Double {
            val offset = abs(at)
            if (offset >= halfWidth) return 0.0
            val position = (offset + halfWidth) / (2.0 * halfWidth)
            val window = 0.42 - 0.5 * cos(2.0 * PI * position) + 0.08 * cos(4.0 * PI * position)
            val x = 2.0 * cutoff * offset
            val sinc = if (abs(x) < 1e-12) 1.0 else sin(PI * x) / (PI * x)
            return 2.0 * cutoff * sinc * window
        }

        private fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
    }
}
