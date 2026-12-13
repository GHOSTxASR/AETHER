package app.aether.player

import android.content.Context
import app.aether.core.model.MediaId
import app.aether.player.automix.AudioDecoder
import app.aether.player.automix.LocalAudioSource
import app.aether.player.automix.TrackFeatures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Debug builds only: Automix's whole-track pass over a kept song, both ways. Once as it was (the song decoded
 * whole at its own rate, then resampled), once as it is ([AudioDecoder.decodeRegionAt], resampled as it's
 * decoded), with the heap's peak above where it started for each, and how far the two sets of samples are
 * apart (they should be the same, give or take the native resampler's own rounding) and what the analysis
 * makes of each. The 3.1 crash was this pass running a 256 MB heap out.
 */
object AnalysisMemoryCheck {
    suspend fun measure(context: Context, id: MediaId): List<String> = withContext(Dispatchers.IO) {
        val env = context.applicationContext as PlaybackEnvironment
        val uri = env.keptFile(id) ?: return@withContext listOf("FAIL the playing song isn't kept: keep it first")
        val resolver = context.contentResolver
        fun open() = LocalAudioSource.open(resolver, uri)
        val seconds = open()?.use(AudioDecoder::containerDurationSeconds) ?: return@withContext listOf("FAIL no duration for $uri")
        val rate = TrackFeatures.sampleRate
        val out = mutableListOf("song: ${"%.1f".format(Locale.ROOT, seconds)} s, heap limit ${Runtime.getRuntime().maxMemory() / MB} MB")

        val (wasPeak, was) = peakOf {
            val (pcm, _) = open()?.use { AudioDecoder.decodeRegion(it, 0.0, seconds) } ?: return@peakOf null
            out += "its own rate: ${pcm.sampleRate.toInt()} Hz"
            TrackFeatures.resample(pcm.samples, pcm.sampleRate, rate)
        }
        val (isPeak, now) = peakOf { open()?.use { AudioDecoder.decodeRegionAt(it, 0.0, seconds, rate, TrackFeatures::resample) }?.samples }
        out += "as it was: peak ${wasPeak / MB} MB over the heap it started on"
        out += "as it is:  peak ${isPeak / MB} MB"
        if (was == null || now == null) return@withContext out + "FAIL a decode gave nothing (was ${was?.size}, is ${now?.size})"
        var furthest = 0f
        for (i in 0 until minOf(was.size, now.size)) furthest = max(furthest, abs(was[i] - now[i]))
        out += "${if (was.size == now.size && furthest < 1e-4f) "PASS" else "FAIL"} samples: ${was.size} as it was, ${now.size} as it is, furthest apart ${furthest}"
        val a = TrackFeatures.analyze(was, seconds)
        val b = TrackFeatures.analyze(now, seconds)
        out += "${if (a?.bpm == b?.bpm && a?.key == b?.key && a?.contentEndTime == b?.contentEndTime) "PASS" else "FAIL"} analysis: " +
            "bpm ${a?.bpm} / ${b?.bpm}, key ${a?.key} / ${b?.key}, content end ${a?.contentEndTime} / ${b?.contentEndTime}"
        out += "${if (isPeak * 2 < wasPeak) "PASS" else "FAIL"} the pass holds less than half what it did"
        out
    }

    /** What [block] returns, and the most the heap rose above where it began while it ran (sampled every few ms). */
    private fun <T> peakOf(block: () -> T): Pair<Long, T> {
        val runtime = Runtime.getRuntime()
        val used = { runtime.totalMemory() - runtime.freeMemory() }
        repeat(3) { System.gc(); Thread.sleep(100) }
        val base = used()
        val peak = java.util.concurrent.atomic.AtomicLong(base)
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val watcher = Thread {
            while (running.get()) {
                peak.accumulateAndGet(used(), ::max)
                Thread.sleep(3)
            }
        }.apply { isDaemon = true; start() }
        val result = try {
            block()
        } finally {
            peak.accumulateAndGet(used(), ::max)
            running.set(false)
            watcher.join(200)
        }
        return (peak.get() - base) to result
    }

    private const val MB = 1024L * 1024
}
