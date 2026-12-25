package app.aether.ui.home

import app.aether.core.data.Library
import app.aether.core.data.Played
import app.aether.core.model.FeedSection
import app.aether.core.model.Track
import app.aether.core.model.withoutTail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/** Use only on-device plays. No recommendation request is sent on behalf of a listener. */
internal fun historySections(plays: List<Played>, recent: List<Track>, now: Long): Map<HomeShelf, FeedSection> {
    val exclude = recent.mapTo(mutableSetOf()) { it.id }
    val groups = plays.filter { it.track.id !in exclude && it.track.available }.groupBy { it.track.id }
    val result = mutableMapOf<HomeShelf, FeedSection>()
    val old = groups.values.filter { group ->
        group.size >= 2 && group.all { it.at < now - 14L * 86_400_000L }
    }.sortedByDescending { it.size }.take(10).map { it.first().track }
    if (old.isNotEmpty()) {
        result[HomeShelf.Favourites] = FeedSection("Rediscover", old)
        old.forEach { exclude.add(it.id) }
    }
    for (seed in recent.take(4)) {
        val artists = seed.artists.mapNotNull { it.id }.toSet()
        if (artists.isEmpty()) continue
        val matches = groups.values.asSequence().map { it.first().track }
            .filter { it.id !in exclude && it.artists.any { a -> a.id in artists } }
            .take(10).toList()
        if (matches.size >= 2) {
            result[HomeShelf.Related] = FeedSection(seed.title.withoutTail(), matches, strapline = "Because you played")
            break
        }
    }
    return result
}

/**
 * The shelves made from what's been played, worked out together and once for each change to it. (Each
 * shelf read the whole history for itself, and again whenever the songs last played were read.)
 */
internal fun Library.historyShelves(lastPlayed: Int): Flow<Map<HomeShelf, FeedSection>> =
    combine(history(), recent(lastPlayed)) { plays, last -> historySections(plays, last, System.currentTimeMillis()) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
