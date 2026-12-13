package app.aether.player.automix

import app.aether.automix.TrackAnalysis

/**
 * The analyses [TrackAnalyzer] holds in memory. BitChord's held every one it made or restored for as long
 * as the app ran, some 50 KB each (curves, beat grids, the voice's windows), so a long listen with the queue
 * running on by itself only ever grew. AETHER's keeps the [keep] usable ones asked for most recently and lets
 * the rest go: they're on disk ([AnalysisStore]), and one asked for again is read back from there once
 * ([forgotten] says which, so it can be). The songs a mix can need, the one playing and the next, are asked
 * for every tick, so they're always among those kept.
 *
 * Every failure is kept: a few bytes each, they're nowhere else, and they're what stops a song that can't be
 * measured being decoded again every time it comes round.
 */
internal class RecentAnalyses(private val keep: Int, private val forgotten: (String) -> Unit) {
    /** Usable analyses, the least recently asked for first. */
    private val usable = LinkedHashMap<String, TrackAnalysis>(16, 0.75f, true)
    private val failed = HashMap<String, TrackAnalysis>()

    @Synchronized
    operator fun get(trackId: String): TrackAnalysis? = usable[trackId] ?: failed[trackId]

    @Synchronized
    fun containsKey(trackId: String): Boolean = usable.containsKey(trackId) || failed.containsKey(trackId)

    @Synchronized
    operator fun set(trackId: String, analysis: TrackAnalysis) = put(trackId, analysis)

    /** Puts [analysis] if [trackId] has none; returns what it had. */
    @Synchronized
    fun putIfAbsent(trackId: String, analysis: TrackAnalysis): TrackAnalysis? {
        val had = usable[trackId] ?: failed[trackId]
        if (had == null) put(trackId, analysis)
        return had
    }

    /** How many usable analyses are held. */
    @get:Synchronized
    val usableCount: Int get() = usable.size

    private fun put(trackId: String, analysis: TrackAnalysis) {
        if (analysis.isUsable) {
            failed.remove(trackId)
            usable[trackId] = analysis
            while (usable.size > keep) {
                val eldest = usable.keys.first()
                usable.remove(eldest)
                forgotten(eldest)
            }
        } else {
            usable.remove(trackId)
            failed[trackId] = analysis
        }
    }
}
