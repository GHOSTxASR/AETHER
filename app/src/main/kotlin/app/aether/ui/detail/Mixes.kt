package app.aether.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.core.designsystem.component.Notice
import app.aether.core.designsystem.component.SectionHeading
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.theme.Space
import app.aether.core.designsystem.theme.Type
import app.aether.core.model.Capability
import app.aether.core.model.FeedSection
import app.aether.core.model.MediaId
import app.aether.core.model.MediaKind
import app.aether.core.model.Playlist
import app.aether.core.model.Track
import app.aether.ui.LocalActions
import app.aether.ui.Route
import app.aether.ui.common.LinkGrid
import app.aether.ui.common.Load
import app.aether.ui.common.LocalContainer
import app.aether.ui.common.SectionBlock
import app.aether.ui.common.pageLoading
import app.aether.ui.common.rememberLoad
import app.aether.ui.common.rememberPageListState
import app.aether.ui.rememberStagedRows
import app.aether.ui.shelvesOf
import app.aether.ui.common.SongCard
import app.aether.ui.common.ShelfRow
import app.aether.ui.common.ShelfSpace
import app.aether.ui.common.Colophon
import app.aether.core.model.Link

@Composable
fun MixesShelf(recent: List<Track>) {
    val actions = LocalActions.current
    val seeds = stationSeeds(recent).take(4)
    Column(Modifier.padding(top = ShelfSpace.Above)) {
        // As their page calls them: the catalogue has a "Mixed for you" of its own further down.
        SectionHeading("Your stations", onMore = { actions.go(Route.Mixes) })
        if (seeds.isNotEmpty()) StationCards(seeds)
    }
}

@Composable
fun HomeMoods() {
    MoodShelf("Find your mood")
}

@Composable
fun MixesScreen() {
    val container = LocalContainer.current
    val source = container.sources.primary
    val recent by remember(container) { container.library.recent(16) }
        .collectAsStateWithLifecycle(emptyList())
    val seeds = stationSeeds(recent)
    val (load, retry) = rememberLoad("home:") { source.home() }
    val collections = remember(load) {
        val seen = mutableSetOf<MediaId>()
        (load as? Load.Ready)?.value?.sections.orEmpty().mapNotNull { section ->
            val playlists = section.items.filterIsInstance<Playlist>().filter { seen.add(it.id) }
            if (playlists.isEmpty()) null else FeedSection(section.title, playlists, strapline = section.strapline)
        }
    }
    val staged = rememberStagedRows(load is Load.Ready)

    LazyColumn(
        Modifier.fillMaxSize(),
        state = rememberPageListState(),
        contentPadding = PaddingValues(bottom = 0.dp),
    ) {
        item { BackLine() }
        item {
            Txt(
                "Mixes",
                Type.name("Mixes"),
                align = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.edge, vertical = 12.dp),
            )
        }
        if (seeds.isNotEmpty()) {
            item(key = "stations") {
                Column(Modifier.padding(top = ShelfSpace.Above)) {
                    SectionHeading("Your stations")
                    StationCards(seeds)
                }
            }
        }
        when (load) {
            Load.Loading -> pageLoading()
            is Load.Failed -> item { Notice(load.title, load.body, action = "Try again", onAction = retry) }
            is Load.Ready -> {
                val n = staged.value
                collections.take(shelvesOf(n)).forEachIndexed { index, section ->
                    item(key = "collection:$index") { SectionBlock(section) }
                }
                if (collections.isEmpty() && seeds.isEmpty()) {
                    item {
                        Notice(
                            "No mixes available",
                            if (Capability.RADIO in source.capabilities) "Play a song to seed a station." else null,
                        )
                    }
                }
                if (n != Int.MAX_VALUE) return@LazyColumn
            }
        }
        item(key = "moods") { MoodShelf("By mood") }
        item(key = "colophon") { Colophon() }
    }
}

@Composable
private fun stationSeeds(recent: List<Track>): List<Track> {
    val source = LocalContainer.current.sources.primary
    return remember(source, recent) {
        if (Capability.RADIO !in source.capabilities) emptyList()
        else recent.filter {
            it.id.source == source.id && it.available &&
                (it.kind == MediaKind.SONG || it.kind == MediaKind.MUSIC_VIDEO)
        }.distinctBy { it.id }
    }
}

@Composable
private fun StationCards(seeds: List<Track>) {
    val actions = LocalActions.current
    ShelfRow {
        items(seeds, key = { it.id.toString() }) { seed ->
            SongCard(seed, onClick = { actions.playRadio(seed) })
        }
    }
}

/** A few of the catalogue's moods and genres, for a page that offers them; none until they've come. */
@Composable
internal fun rememberMoods(): List<Link> {
    val source = LocalContainer.current.sources.primary
    if (Capability.MOODS !in source.capabilities) return emptyList()
    val (load) = rememberLoad("moods") { source.moods() }
    return remember(load) {
        // Alternate groups so the preview does not consist entirely of one genre or decade.
        val groups = (load as? Load.Ready)?.value.orEmpty().map { it.moods }
        (0 until (groups.maxOfOrNull { it.size } ?: 0)).asSequence()
            .flatMap { i -> groups.asSequence().mapNotNull { it.getOrNull(i) } }
            .distinctBy { it.destination }.take(4).toList()
    }
}

@Composable
internal fun MoodShelf(title: String) {
    val actions = LocalActions.current
    val links = rememberMoods()
    if (links.isEmpty()) return
    Column(
        Modifier.padding(top = ShelfSpace.Above, bottom = ShelfSpace.Under),
        verticalArrangement = Arrangement.spacedBy(ShelfSpace.Heading),
    ) {
        SectionHeading(title, onMore = { actions.go(Route.Moods) })
        LinkGrid(links)
    }
}
