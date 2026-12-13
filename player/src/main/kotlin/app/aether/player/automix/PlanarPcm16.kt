package app.aether.player.automix

import kotlin.math.max

/**
 * A stereo window as the decoder gives it, 16-bit, one array per side, until it's whole; then the float
 * arrays the models read, one side at a time, each side's 16-bit samples let go as soon as it's made.
 *
 * BitChord's kept each decoder buffer as two float arrays and joined them all at the end, holding the window
 * twice over, as floats: 16 bytes a frame at the peak, 46 MB for 30 s of a 96 kHz file. This holds 10 at the
 * peak: the two 16-bit sides, the left floats, then the right floats with the left's samples gone. The floats
 * are the same to the bit: each is the sample over 32768, as before.
 */
internal class PlanarPcm16(expectedFrames: Int) {
    private var left: ShortArray? = ShortArray(max(16, expectedFrames))
    private var right: ShortArray? = ShortArray(max(16, expectedFrames))
    private var frames = 0

    fun add(l: Short, r: Short) {
        var a = left ?: error("already made into floats")
        var b = right ?: error("already made into floats")
        if (frames == a.size) {
            // Only when the decoder gave more than the window it was asked for.
            val grown = a.size + a.size / 2 + 16
            a = a.copyOf(grown).also { left = it }
            b = b.copyOf(grown).also { right = it }
        }
        a[frames] = l
        b[frames] = r
        frames++
    }

    /** The window as floats in [-1, 1), left and right. Once only: the 16-bit samples are let go. */
    fun toFloats(): Pair<FloatArray, FloatArray> {
        val leftFloats = takeSide(left = true)
        // A frame of its own each: ART keeps a local reachable to the end of its method, so the left side's
        // samples would still be held while the right's floats are made.
        val rightFloats = takeSide(left = false)
        return leftFloats to rightFloats
    }

    private fun takeSide(left: Boolean): FloatArray {
        val side = (if (left) this.left else this.right) ?: error("already made into floats")
        if (left) this.left = null else this.right = null
        val out = FloatArray(frames)
        for (i in 0 until frames) out[i] = side[i] / 32768f
        return out
    }
}
