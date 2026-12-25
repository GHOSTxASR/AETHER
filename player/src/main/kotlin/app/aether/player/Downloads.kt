package app.aether.player

import android.app.Notification
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import app.aether.core.model.MediaId
import app.aether.core.model.StreamPurpose
import app.aether.core.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import java.io.File
import java.util.concurrent.Executors

/**
 * Where kept songs live: one store on the phone, its index in a database, nothing ever evicted.
 * A song is kept under its own id (`track:<id>`), never under the stream's address, which changes
 * every few hours; so the player finds a kept song whatever its address is today.
 */
@OptIn(UnstableApi::class)
internal object AudioStore {
    @Volatile private var database: StandaloneDatabaseProvider? = null
    @Volatile private var cache: SimpleCache? = null
    @Volatile private var manager: DownloadManager? = null

    private fun database(context: Context) = database ?: synchronized(this) {
        database ?: StandaloneDatabaseProvider(context.applicationContext).also { database = it }
    }

    fun cache(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(File(context.applicationContext.filesDir, "kept"), NoOpCacheEvictor(), database(context)).also { cache = it }
    }

    /** Opens the store and its index, wherever this is called from: slow the first time, nothing after. */
    fun open(context: Context) {
        runCatching {
            cache(context)
            database(context).readableDatabase
        }
    }

    @Volatile private var automix: SimpleCache? = null

    /**
     * Automix's own audio cache: songs fetched whole for its analysis, the least recently used going
     * first past [AUTOMIX_CACHE_BYTES]. Apart from the keep, which is never evicted.
     */
    fun automixCache(context: Context): SimpleCache = automix ?: synchronized(this) {
        automix ?: SimpleCache(
            File(context.applicationContext.cacheDir, "automix-audio"),
            androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor(AUTOMIX_CACHE_BYTES),
            database(context),
        ).also { automix = it }
    }

    private const val AUTOMIX_CACHE_BYTES = 256L * 1024 * 1024

    /** Whether the whole of [id]'s audio is kept in the store (a song kept before kept songs went to Music). */
    fun kept(context: Context, id: MediaId): Boolean = runCatching {
        val key = "track:${id.value}"
        val store = cache(context)
        val length = androidx.media3.datasource.cache.ContentMetadata.getContentLength(store.getContentMetadata(key))
        length > 0 && store.isCached(key, 0, length)
    }.getOrDefault(false)

    /** The key a song's audio is kept under. */
    fun keyOf(spec: DataSpec): String = spec.uri.trackId()?.let { "track:${it.value}" } ?: spec.key ?: spec.uri.toString()

    /**
     * Streams as the player gets them: resolved from the song's id as they're read. The app's HTTP
     * client is asked for only when a request is made, so this can be built while the app still is.
     */
    fun upstream(context: Context, purpose: StreamPurpose): DataSource.Factory {
        val env = context.applicationContext as PlaybackEnvironment
        // In bounded ranges (BitChord's [ChunkedDataSource]): asked for whole, googlevideo sends a song at
        // about playback speed, so keeping one took minutes.
        return ResolvingDataSource.Factory(ChunkedDataSource.Factory(DefaultDataSource.Factory(context.applicationContext, http(env))), Resolver(env, purpose))
    }

    /**
     * Streams as the player hears them: resolved as they're read, and taken from Automix's cache
     * where its analysis already fetched that very stream (the next song, studied while this one
     * played), so it isn't downloaded a second time. Nothing is written there by listening.
     */
    fun listening(context: Context): DataSource.Factory {
        val env = context.applicationContext as PlaybackEnvironment
        // In bounded ranges, so the song being heard buffers ahead at the line's speed, not the song's.
        val network = ChunkedDataSource.Factory(DefaultDataSource.Factory(context.applicationContext, http(env)))
        val fetchedAhead = CacheDataSource.Factory()
            .setCache(automixCache(context))
            .setUpstreamDataSourceFactory(network)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return ResolvingDataSource.Factory(fetchedAhead, Resolver(env, StreamPurpose.LISTEN))
    }

    /** The app's own HTTP client, asked for only when a request is made. */
    fun http(env: PlaybackEnvironment): OkHttpDataSource.Factory = OkHttpDataSource.Factory(Call.Factory { request -> env.http.newCall(request) })

    /** The one download manager, shared by the screens and the service. Main thread only. */
    fun manager(context: Context): DownloadManager = manager ?: synchronized(this) {
        manager ?: DownloadManager(
            context.applicationContext,
            database(context),
            cache(context),
            CacheDataSource.Factory().setCache(cache(context)).setCacheKeyFactory(::keyOf).setUpstreamDataSourceFactory(upstream(context, StreamPurpose.KEEP)),
            Executors.newFixedThreadPool(2),
        ).apply { maxParallelDownloads = 2 }.also { manager = it }
    }
}

/**
 * Songs kept on the phone to play without a connection (PODIUM's offline listening, on Media3's
 * downloads). Each keeps its whole track with it, so what's kept can be listed and played with no
 * network at all. Keeping runs in [KeepService], in the background, with its progress shown.
 */
@OptIn(UnstableApi::class)
class Downloads(
    private val context: Context,
    private val scope: CoroutineScope,
    /** A song's words as LRC, for its file's tags, when they're known; null otherwise. */
    private val lyricsOf: suspend (Track) -> String? = { null },
    /** A song's cover as a JPEG, for its file's tags; null when it can't be had. */
    private val coverOf: suspend (Track) -> ByteArray? = { null },
) {
    enum class Status { Queued, Keeping, Kept, Failed }

    /** A song being kept or kept: the track, how it stands, and how far along (0..1). */
    data class Entry(val track: Track, val status: Status, val progress: Float)

    private val manager by lazy { AudioStore.manager(context) }
    private val _entries = MutableStateFlow<Map<MediaId, Entry>>(emptyMap())
    val entries: StateFlow<Map<MediaId, Entry>> = _entries.asStateFlow()
    private var ticker: Job? = null

    /** Kept songs as files in the listener's Music folder. */
    val files = KeptFiles(context)

    /** From the manager: what's being kept, and what's whole in the app's store. */
    private var downloading: Map<MediaId, Entry> = emptyMap()

    /** Songs being written out to the Music folder now, and those that couldn't be this session. */
    private val writing = java.util.Collections.synchronizedSet(HashSet<MediaId>())
    private val couldNot = java.util.Collections.synchronizedSet(HashSet<MediaId>())
    private var exporter: Job? = null

    /** Where [id]'s file is in the Music folder, when it's been kept there. */
    fun keptFile(id: MediaId): android.net.Uri? = files.uriOf(id)

    /** Asked to look at the store again. However many ask while it's being read, one more look answers them all. */
    private val asks = Channel<Unit>(Channel.CONFLATED)

    /** Starts listening once the app has finished starting (the manager needs the app whole). */
    fun start() {
        scope.launch {
            // Opened off the main thread: on it, it held the first screen back by some four frames.
            withContext(Dispatchers.IO) {
                AudioStore.open(context)
                files.entries
            }
            publish()
            manager.addListener(object : DownloadManager.Listener {
                override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) { asks.trySend(Unit) }
                override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) { asks.trySend(Unit) }
                override fun onInitialized(downloadManager: DownloadManager) { asks.trySend(Unit) }
            })
            launch {
                files.prune()
                files.entries.collect { publish() }
            }
            asks.trySend(Unit)
            for (ask in asks) {
                refresh()
                known.complete(Unit)
            }
        }
    }

    /** Done once what's kept has been read for the first time, a moment after the app starts. */
    private val known = CompletableDeferred<Unit>()

    /** What's kept and being kept, waited for if the app has only just started: before that, [entries] has nothing in it. */
    suspend fun kept(): Map<MediaId, Entry> {
        known.await()
        return _entries.value
    }

    /** Asks for [tracks] to be kept, off the main thread: a long playlist is hundreds of requests to the service. */
    fun keep(tracks: List<Track>) {
        scope.launch {
            val here = kept()
            val wanted = tracks.filter { it.id !in here }
            if (wanted.isEmpty()) return@launch
            withContext(Dispatchers.IO) {
                wanted.forEach { t ->
                    val request = DownloadRequest.Builder(t.id.value, trackUri(t.id)).setCustomCacheKey("track:${t.id.value}").setData(t.toBytes()).build()
                    DownloadService.sendAddDownload(context, KeepService::class.java, request, false)
                }
            }
        }
    }

    fun forget(id: MediaId) {
        DownloadService.sendRemoveDownload(context, KeepService::class.java, id.value, false)
        scope.launch { files.forget(id) }
    }

    /** What the store has now, read off the main thread, then shown. */
    private suspend fun refresh() {
        val manager = manager
        // An index that can't be read just now leaves what's known as it is.
        val map = withContext(Dispatchers.IO) { runCatching { readIndex(manager) }.getOrNull() } ?: return
        downloading = map
        publish()
        exportWhole()
        // The manager says when a song starts and ends, not how far it's got: while any is under way, look again each second.
        val busy = map.values.any { it.status == Status.Keeping || it.status == Status.Queued }
        if (busy && ticker?.isActive != true) ticker = scope.launch {
            while (isActive) {
                delay(1000)
                val inFlight = manager.currentDownloads.associateBy { it.request.id }
                if (inFlight.isEmpty()) { asks.trySend(Unit); break }
                downloading = downloading.mapValues { (id, e) ->
                    val d = inFlight[id.value] ?: return@mapValues e
                    e.copy(status = statusOf(d) ?: e.status, progress = d.along())
                }
                publish()
            }
        }
    }

    /** Songs already read out of the index, with what each was read from. Touched by [readIndex] alone, one at a time. */
    private val read = HashMap<String, Pair<ByteArray, Track>>()

    private fun readIndex(manager: DownloadManager): Map<MediaId, Entry> {
        val all = ArrayList<Download>()
        manager.downloadIndex.getDownloads().use { cursor -> while (cursor.moveToNext()) all += cursor.download }
        // The last asked for first.
        all.sortByDescending { it.startTimeMs }
        read.keys.retainAll(all.mapTo(HashSet()) { it.request.id })
        val map = LinkedHashMap<MediaId, Entry>()
        for (d in all) {
            val status = statusOf(d) ?: continue
            val data = d.request.data
            val track = read[d.request.id]?.takeIf { it.first.contentEquals(data) }?.second
                ?: trackFromBytes(data)?.also { read[d.request.id] = data to it }
                ?: continue
            map[track.id] = Entry(track, status, if (status == Status.Kept) 1f else d.along())
        }
        return map
    }

    /** How a song stands; null for one being let go. */
    private fun statusOf(d: Download): Status? = when (d.state) {
        Download.STATE_COMPLETED -> Status.Kept
        Download.STATE_DOWNLOADING -> Status.Keeping
        Download.STATE_FAILED -> Status.Failed
        Download.STATE_REMOVING -> null
        else -> Status.Queued
    }

    /** How far along it is, 0..1; nothing yet while that isn't known. */
    private fun Download.along(): Float = (percentDownloaded.takeIf { it >= 0f } ?: 0f) / 100f

    /**
     * What the screens see: a song is kept once it's whole on the phone, in the Music folder or still
     * in the app's store while it's being written out there (it plays from either); writing it out is
     * the app's own business, and shows nowhere. The last kept first: what's being kept, or was a moment
     * ago, then the Music folder's from the newest (a song kept now used to go to the foot of the list).
     */
    private fun publish() {
        val out = LinkedHashMap<MediaId, Entry>()
        val written = files.entries.value
        downloading.forEach { (id, e) -> if (id !in written) out[id] = e }
        written.entries.reversed().forEach { (id, f) -> if (id !in out) out[id] = Entry(f.track, Status.Kept, 1f) }
        _entries.value = out
    }

    /**
     * Each song whole in the app's store, written out to the Music folder one at a time, then let go
     * of in the store, so a kept song takes its room once. One that can't be written out stays in the
     * store, kept and playing, and isn't tried again this session.
     */
    private fun exportWhole() {
        if (exporter?.isActive == true) return
        exporter = scope.launch {
            while (isActive) {
                val next = downloading.values.firstOrNull { it.status == Status.Kept && it.track.id !in files.entries.value && it.track.id !in couldNot && it.track.id !in writing } ?: break
                val id = next.track.id
                writing += id
                val lyrics = runCatching { lyricsOf(next.track) }.getOrNull()
                val cover = runCatching { coverOf(next.track) }.getOrNull()
                val written = files.export(next.track, lyrics, cover)
                writing -= id
                if (written != null) {
                    // In the Music folder now: the store's copy goes, and the manager forgets it.
                    DownloadService.sendRemoveDownload(context, KeepService::class.java, id.value, false)
                } else {
                    couldNot += id
                }
                publish()
            }
        }
    }
}

/** Keeps songs in the background, with their progress in a notification. */
@OptIn(UnstableApi::class)
class KeepService : DownloadService(
    NOTIFICATION,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL,
    R.string.keep_channel,
    R.string.keep_channel_about,
) {
    override fun getDownloadManager(): DownloadManager = AudioStore.manager(this)

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        DownloadNotificationHelper(this, CHANNEL).buildProgressNotification(this, R.drawable.aether_keep, null, null, downloads, notMetRequirements)

    private companion object {
        const val NOTIFICATION = 7101
        const val CHANNEL = "keep"
    }
}
