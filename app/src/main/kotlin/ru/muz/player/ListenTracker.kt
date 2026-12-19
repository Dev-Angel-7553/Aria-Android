package ru.muz.player

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import ru.muz.auth.TokenStore
import ru.muz.settings.AppPreferences
import ru.muz.stats.ListeningStats
import ru.muz.yandex.ListenEvent
import ru.muz.yandex.ListenSession
import ru.muz.yandex.YandexClient

internal class ListenTracker(context: Context, private val player: Player) : Player.Listener {
    private val app = context.applicationContext
    private val session = ListenSession()
    private val stats = ListeningStats.shared(app)
    private val scrobbleSession = ru.muz.scrobble.ScrobbleSession()
    private var scrobbleDestinations = emptyList<Pair<ru.muz.scrobble.ScrobbleService, String>>()
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var scrobbles: ru.muz.scrobble.ScrobbleManager? = null
    private val scrobbleReady = io.async {
        runCatching { ru.muz.scrobble.ScrobbleManager.shared(app) }.getOrNull().also { scrobbles = it }
    }
    private var ticker: Job? = null
    private var heardMs = 0L
    private var trackDuration = 0L
    private var currentId = ""
    private var title = ""
    private var artist = ""
    private var station = ru.muz.yandex.PlaySource.WAVE_STATION
    private var client: YandexClient? = null
    private var clientToken: String? = null

    fun start() {
        player.addListener(this)
        open(player.currentMediaItem, force = true)
        updateTicker()
    }

    fun release() {
        ticker?.cancel()
        player.removeListener(this)
        send(session.finish())
        stats.flush()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (currentId.isNotBlank() && !AppPreferences(app).load().privateSession) {
            val complete = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            if (complete && trackDuration > 0 && heardMs >= trackDuration * 0.8) stats.recordOutcome(currentId, true)
            else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && heardMs in 1000L..14999L && trackDuration > 30000L)
                stats.recordOutcome(currentId, false)
        }
        open(mediaItem, force = reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        updateTicker()
        if (!isPlaying) stats.flush()
    }

    private fun open(item: MediaItem?, force: Boolean) {
        val id = item?.let(MediaExtras::trackId).orEmpty()
        if (id == currentId && !force) return
        scrobbles?.stopNowPlaying()
        currentId = id
        heardMs = 0L
        scrobbleDestinations = emptyList()
        scrobbleSession.start(null)
        if (id.isBlank() || item == null) {
            send(session.finish())
            return
        }
        val metadata = item.mediaMetadata
        val extras = metadata.extras
        title = metadata.title?.toString().orEmpty()
        artist = metadata.artist?.toString().orEmpty()
        val duration = extras?.getLong(MediaExtras.DURATION, 0L)?.takeIf { it > 0 }
            ?: player.duration.takeIf { it > 0 } ?: 0L
        trackDuration = duration
        val credits = ArtistMetadata.decode(extras?.getString(MediaExtras.ARTISTS).orEmpty()).map { it.name }
        scrobbleSession.start(ru.muz.scrobble.ScrobbleTrack(id, title, credits.firstOrNull() ?: artist, duration,
            metadata.albumTitle?.toString().orEmpty(), credits))
        val source = MediaExtras.source(extras)
        send(
            session.start(
                trackId = id,
                albumId = extras?.getString(MediaExtras.ALBUM_ID).orEmpty(),
                durationMs = duration,
                source = source,
            ),
        )
        station = source.station
        stats.recordStart(id, title, artist, metadata.artworkUri?.toString())
    }

    private fun updateTicker() {
        ticker?.cancel()
        if (!player.isPlaying) return
        ticker = main.launch {
            var last = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(1_000)
                scrobbleReady.await()
                val now = SystemClock.elapsedRealtime()
                val delta = (now - last).coerceIn(0, 5_000)
                last = now
                if (currentId.isBlank()) continue
                heardMs += delta
                stats.addListening(delta, currentId, title, artist)
                send(session.tick(delta, player.currentPosition, player.duration.coerceAtLeast(0)))
                val privateSession = AppPreferences(app).load().privateSession
                if (privateSession) scrobbles?.stopNowPlaying()
                scrobbleDestinations = scrobbles?.activeDestinations(scrobbleDestinations).orEmpty()
                for (event in scrobbleSession.tick(delta, player.duration.coerceAtLeast(0), System.currentTimeMillis() / 1000, privateSession)) {
                    when (event) {
                        is ru.muz.scrobble.ScrobbleEvent.NowPlaying -> scrobbleDestinations = scrobbles?.nowPlaying(event.play).orEmpty()
                        is ru.muz.scrobble.ScrobbleEvent.Submit -> scrobbles?.submit(event.play, scrobbleDestinations)
                    }
                }
            }
        }
    }

    private fun send(events: List<ListenEvent>) {
        if (events.isEmpty()) return
        val prefs = AppPreferences(app).load()
        if (!prefs.reportListening || prefs.privateSession) return
        val stationNow = station
        val token = TokenStore(app).token ?: return
        val api = client?.takeIf { clientToken == token } ?: YandexClient(token).also {
            client = it
            clientToken = token
        }
        io.launch {
            events.forEach { event ->
                when (event) {
                    is ListenEvent.PlayAudio -> api.reportPlay(event)
                    else -> api.waveFeedback(event, stationNow)
                }
            }
        }
    }
}
