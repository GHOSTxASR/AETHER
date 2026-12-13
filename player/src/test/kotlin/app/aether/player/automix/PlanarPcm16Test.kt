package app.aether.player.automix

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/**
 * The stereo window the models read, kept as the decoder's own 16-bit samples until it's whole: the floats it
 * gives must be exactly those the decoder's samples were turned into one buffer at a time before.
 */
class PlanarPcm16Test {
    @Test
    fun theFloats_areExactlyThoseMadeBufferByBuffer() {
        val random = Random(3)
        val pcm = PlanarPcm16(expectedFrames = 1_000)
        val left = ArrayList<Float>()
        val right = ArrayList<Float>()
        // More than expected, so it has to grow, and every value a 16-bit sample can take at the edges.
        val samples = listOf<Short>(Short.MIN_VALUE, -1, 0, 1, Short.MAX_VALUE) + List(5_000) { random.nextInt(-32_768, 32_768).toShort() }
        for (i in 0 until samples.size - 1 step 2) {
            pcm.add(samples[i], samples[i + 1])
            // As `toStereo` made them.
            left += samples[i] / 32768f
            right += samples[i + 1] / 32768f
        }
        val (l, r) = pcm.toFloats()
        assertArrayEquals(left.toFloatArray(), l, 0f)
        assertArrayEquals(right.toFloatArray(), r, 0f)
    }

    @Test
    fun exactlyAsManyFramesAsCame_whateverWasExpected() {
        val pcm = PlanarPcm16(expectedFrames = 10_000)
        repeat(37) { pcm.add(it.toShort(), (-it).toShort()) }
        val (l, r) = pcm.toFloats()
        assertEquals(37, l.size)
        assertEquals(37, r.size)
        assertEquals(36 / 32768f, l[36], 0f)
        assertEquals(-36 / 32768f, r[36], 0f)
    }

    @Test
    fun nothingDecoded_isEmpty() {
        val (l, r) = PlanarPcm16(expectedFrames = 0).toFloats()
        assertEquals(0, l.size)
        assertEquals(0, r.size)
    }
}
