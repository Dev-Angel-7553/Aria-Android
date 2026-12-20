package ru.muz.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import ru.muz.export.PlaylistCsv
import ru.muz.export.PlaylistImport
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import ru.muz.player.AudioCache
import ru.muz.player.MediaExtras
import ru.muz.update.AppRelease
import ru.muz.update.AppUpdate
import ru.muz.update.UpdateInstaller
import ru.muz.yandex.PlaySource
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import android.content.ClipboardManager
import android.content.ClipData
import ru.muz.auth.TokenStore
import ru.muz.yandex.isTokenRejected
import ru.muz.lyrics.Lyrics
import ru.muz.lyrics.LyricsRepository
import ru.muz.player.PlaybackController
import ru.muz.player.RepeatMode
import ru.muz.settings.AppSettings
import ru.muz.yandex.YandexClient
import ru.muz.yandex.LibrarySnapshotStore
import ru.muz.download.TrackTransfer
import ru.muz.stats.ListeningStats
import ru.muz.stats.ListeningStatsSnapshot

internal enum class MainTab(val title: String) {
    HOME("Главная"),
    LIBRARY("Коллекция"),
    SEARCH("Поиск"),
    STATS("Статистика"),
    ARIA_WAVE("Волна Aria"),
}

@Composable
fun MusicApp(
    playback: PlaybackController,
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    initialMessage: String = "",
    onLogout: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokenStore = remember { TokenStore(context) }
    val librarySnapshotStore = remember { ru.muz.yandex.LibrarySnapshotStore(context) }
    val listeningStats = remember { ListeningStats.shared(context) }
    val accountCache = remember { ru.muz.yandex.AccountCache(context) }
    val online by ru.muz.net.NetworkMonitor.online(context).collectAsState()
    val networkStatus by ru.muz.net.NetworkMonitor.status(context).collectAsState() 
    var offlineStart by remember { mutableStateOf(false) }
    var plusNotice by remember { mutableStateOf(false) }
    var plusNoticeShown by remember { mutableStateOf(false) }
    var cacheRevision by remember { mutableStateOf(0) }
    var cachedIds by remember { mutableStateOf<Set<String>?>(null) }
    val screenStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val navMemory = remember { NavMemory() }
    val player by playback.state.collectAsState()
    LaunchedEffect(settings.eqBands, settings.crossfadeSeconds, settings.stereoWidth, settings.peakQ) {
        ru.muz.player.AudioEffects.apply(settings.eqBands, settings.crossfadeSeconds, settings.stereoWidth, settings.peakQ)
    }
    LaunchedEffect(player.coverUrl, settings.trackColors) {
        if (!settings.trackColors) {
            TrackColors.cover = null
            return@LaunchedEffect
        }
        val url = player.coverUrl
        TrackColors.cover = if (url == null) null else coverTintOf(context, url)
    }
    val sleepEndsAt by playback.sleepEndsAt.collectAsState()

    var api by remember { mutableStateOf<YandexClient?>(null) }
    // A saved token means we are signed in until Yandex says otherwise: show loading, not the login form.
    var restoring by remember { mutableStateOf(tokenStore.hasToken) }
    var restoreError by remember { mutableStateOf("") }
    var connectJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val lyricsRepository = remember(api) { api?.let { LyricsRepository(it, java.io.File(context.cacheDir, "lyrics")) } }
    var lyricsTrackId by remember { mutableStateOf("") }
    var lyricsGeneration by remember { mutableStateOf(0) }
    var account by remember { mutableStateOf<YandexClient.Account?>(null) }
    var liked by remember { mutableStateOf<List<YandexClient.Track>>(emptyList()) }
    var likedAlbums by remember { mutableStateOf<List<YandexClient.Album>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<YandexClient.Playlist>>(emptyList()) }
    var wave by remember { mutableStateOf<List<YandexClient.Track>>(emptyList()) }
    var chart by remember { mutableStateOf<List<YandexClient.Track>>(emptyList()) }
    var searchResults by remember { mutableStateOf(YandexClient.SearchResults()) }
    var selectedPlaylist by remember { mutableStateOf<YandexClient.Playlist?>(null) }
    var selectedCollectionTitle by remember { mutableStateOf<String?>(null) }
    var selectedTracks by remember { mutableStateOf<List<YandexClient.Track>>(emptyList()) }
    var artistChoices by remember { mutableStateOf<List<YandexClient.Artist>>(emptyList()) }
    var queue by remember { mutableStateOf<List<YandexClient.Track>>(emptyList()) }
    var lyrics by remember { mutableStateOf(Lyrics.EMPTY) }
    var lyricsLoading by remember { mutableStateOf(false) }
    var lyricsStatus by remember { mutableStateOf("") }
    var lyricsError by remember { mutableStateOf("") }
    var lyricsRequestKey by remember { mutableStateOf(0) }
    var lyricsHandledKey by remember { mutableStateOf(0) }
    var likedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val visibleTabs = remember(settings.tabs) {
        settings.tabs.mapNotNull { appTab -> MainTab.entries.firstOrNull { it.name == appTab.name } }.ifEmpty { listOf(MainTab.HOME) }
    }
    var tab by remember {
        mutableStateOf(MainTab.entries.firstOrNull { it.name == settings.startTab.name }?.takeIf { it in visibleTabs } ?: visibleTabs.first())
    }
    LaunchedEffect(visibleTabs) { if (tab !in visibleTabs) tab = visibleTabs.first() }
    var showPlayer by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var librarySyncing by remember { mutableStateOf(false) }
    var libraryLoadedCount by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf(initialMessage) }
    var collectionMessage by remember { mutableStateOf("") }
    var transferMessage by remember { mutableStateOf("") }
    var transferDiagnostic by remember { mutableStateOf("") }
    var transferBusy by remember { mutableStateOf(false) }
    var statsSnapshot by remember { mutableStateOf(ListeningStatsSnapshot()) }
    var actionTrack by remember { mutableStateOf<YandexClient.Track?>(null) }
    var showWaveSettings by remember { mutableStateOf(false) }
    var ariaWaveMode by remember { mutableStateOf(AriaWaveMode.MIX) }
    var ariaWaveTracks by remember { mutableStateOf<List<YandexClient.Track>>(emptyList()) }
    var ariaWaveLoading by remember { mutableStateOf(false) }
    var ariaWaveReady by remember { mutableStateOf(false) }
    val waveHistory = remember(context) { context.getSharedPreferences("aria_wave_history", android.content.Context.MODE_PRIVATE) }
    var actionPlaylist by remember { mutableStateOf<YandexClient.Playlist?>(null) }
    var creditJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var artistVisits by remember(account?.uid) { mutableStateOf(emptyList<ArtistVisit>()) }
    var waveSession by remember { mutableStateOf(false) }
    var waveLoadingMore by remember { mutableStateOf(false) }
    var lastWaveContinuation by remember { mutableStateOf("") }
    var exportBusy by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    var playSource by remember { mutableStateOf(PlaySource.other()) }
    var offlineBusy by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppRelease?>(null) }
    var updateProgress by remember { mutableStateOf<Float?>(null) }
    var updateJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var updateControl by remember { mutableStateOf<ru.muz.net.TransferControl?>(null) }
    var pendingUpdate by remember { mutableStateOf<AppRelease?>(null) }
    var transferJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var transferControl by remember { mutableStateOf<ru.muz.net.TransferControl?>(null) }
    var transferProgress by remember { mutableStateOf<Float?>(null) }
    var offlineJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var offlineProgress by remember { mutableStateOf<Float?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    var cacheUsedBytes by remember { mutableStateOf(0L) }
    val updatePrefs = remember { context.getSharedPreferences("updates", android.content.Context.MODE_PRIVATE) }
    val appVersion = remember { UpdateInstaller.currentVersion(context) }
    var importState by remember { mutableStateOf<ImportState?>(null) }
    var importJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    val background = AppBackground
    val currentTrack = remember(player.mediaId, player.title, player.artist, player.durationMs, queue, liked, selectedTracks, searchResults) {
        (queue + selectedTracks + liked + searchResults.tracks)
            .firstOrNull { it.id == player.mediaId }
            ?: player.takeIf { it.mediaId.isNotBlank() && it.title.isNotBlank() }?.let {
                YandexClient.Track(it.mediaId, "", it.title, it.artist, "", it.durationMs, it.coverUrl, false, true)
            }
    }

    DisposableEffect(settings.keepScreenOn) {
        val window = (context as? Activity)?.window
        if (settings.keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (settings.keepScreenOn) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
    DisposableEffect(lyricsRepository) {
        onDispose { lyricsRepository?.close() }
    }
    DisposableEffect(listeningStats) {
        onDispose { listeningStats.flush() }
    }

    fun updateSettings(value: AppSettings) {
        onSettingsChange(value)
    }

    fun toast(text: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(tr(text))
        }
    }

    fun changeQueue(label: String, action: () -> Unit) {
        val before = playback.queueSnapshot()
        action()
        val expected = playback.queueSnapshot()?.items
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(tr(label), tr("Отменить"), withDismissAction = true) == androidx.compose.material3.SnackbarResult.ActionPerformed && before != null) {
                if (playback.queueSnapshot()?.items == expected) playback.restoreQueue(before) else toast("Очередь уже изменилась")
            }
        }
    }

    fun copyArtist(value: String) {
        val credit = ru.muz.text.ArtistCredit.copyText(value)
        if (credit.isBlank()) return
        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(tr("Исполнители"), credit))
        if (android.os.Build.VERSION.SDK_INT < 33) {
            android.widget.Toast.makeText(context, tr("Исполнители скопированы"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun playable(track: YandexClient.Track) = MediaExtras.track(track, track.id in likedIds)

    fun checkUpdates(manual: Boolean) {
        if (updateChecking) return
        updateChecking = true
        scope.launch {
            UpdateInstaller.latest().fold(
                onSuccess = { release ->
                    updatePrefs.edit().putLong("checked_at", System.currentTimeMillis()).apply()
                    val newer = release?.takeIf { AppUpdate.isNewer(it.version, appVersion) }
                    availableUpdate = newer
                    if (manual) toast(if (newer != null) "Доступна Aria ${newer.version}" else "У вас последняя версия")
                },
                onFailure = { if (manual) toast("Не удалось проверить обновления") },
            )
            updateChecking = false
        }
    }

    fun installUpdate(release: AppRelease) {
        if (updateJob?.isActive == true) return
        if (!UpdateInstaller.canInstall(context)) {
            pendingUpdate = release
            UpdateInstaller.openInstallPermission(context)
            return
        }
        pendingUpdate = null
        val control = ru.muz.net.TransferControl()
        updateControl = control
        updateProgress = 0f
        updateJob = scope.launch {
            try {
                val apk = UpdateInstaller.download(context, release, control) { updateProgress = it }.getOrThrow()
                UpdateInstaller.install(context, apk)
            } catch (error: kotlinx.coroutines.CancellationException) {
                toast("Загрузка обновления отменена")
            } catch (error: Exception) {
                toast(error.message ?: "Не удалось скачать обновление")
            } finally {
                updateProgress = null
                updateControl = null
            }
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                pendingUpdate?.let { release ->
                    if (UpdateInstaller.canInstall(context)) installUpdate(release)
                    else { pendingUpdate = null; toast("Для обновления нужно разрешить установку приложений") }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            updateControl?.cancel()
            transferControl?.cancel()
        }
    }

    fun dismissUpdate(release: AppRelease) {
        updatePrefs.edit().putString("dismissed", release.version).apply()
        availableUpdate = null
    }

    fun applyLibrarySnapshot(snapshot: ru.muz.yandex.LibrarySnapshot) {
        liked = snapshot.liked
        likedIds = snapshot.liked.mapTo(mutableSetOf()) { it.id }
        likedAlbums = snapshot.albums
        playlists = snapshot.playlists
        wave = snapshot.wave
        chart = snapshot.chart
    }

    suspend fun loadHomeData(
        client: YandexClient,
        owner: YandexClient.Account? = account,
    ): Unit = coroutineScope {
        // The library keeps loading after [busy] is released, so a second sync must not start on top of it.
        if (librarySyncing) {
            busy = false
            return@coroutineScope
        }
        librarySyncing = true
        libraryLoadedCount = 0
        try {
            var likedError: Throwable? = null
            var playlistsError: Throwable? = null
            // On a first launch there is nothing to show yet, so tracks appear batch by batch.
            // A cached library stays as it is until the fresh one is complete.
            val firstLoad = liked.isEmpty()
            val likedJob = launch {
                client.likedTracks(onPartial = { partial ->
                    libraryLoadedCount = partial.size
                    if (firstLoad) {
                        liked = partial
                        likedIds = partial.mapTo(mutableSetOf()) { it.id }
                    }
                }).fold(
                    onSuccess = { value ->
                        liked = value
                        likedIds = value.mapTo(mutableSetOf()) { it.id }
                        val lost = client.lastLikedRequested - client.lastLikedLoaded
                        if (lost > 0) toast("Загружено ${client.lastLikedLoaded} из ${client.lastLikedRequested} лайков: остальные Яндекс не отдал, обычно это удалённые или недоступные в регионе треки")
                    },
                    onFailure = { likedError = it },
                )
            }
            val playlistsJob = launch {
                client.playlists().fold(
                    onSuccess = { playlists = it },
                    onFailure = { playlistsError = it },
                )
            }
            val albumsJob = launch {
                client.likedAlbums().fold(
                    onSuccess = { likedAlbums = it },
                    onFailure = { },
                )
            }
            val waveJob = launch {
                client.myWave().fold(
                    onSuccess = { wave = it },
                    onFailure = { },
                )
            }
            val chartJob = launch {
                client.chart().fold(
                    onSuccess = { chart = it },
                    onFailure = { },
                )
            }
            // Recommendations are two requests; the library can be thousands of tracks. Don't make one wait for the other.
            joinAll(waveJob, chartJob)
            busy = false
            message = ""
            joinAll(likedJob, playlistsJob, albumsJob)
            val albumsFromTracks = liked.mapNotNull { track ->
                if (track.albumId.isBlank() || track.album.isBlank()) null else {
                    YandexClient.Album(
                        id = track.albumId,
                        title = track.album,
                        artist = track.artist,
                        coverUrl = track.coverUrl,
                        trackCount = 0,
                    )
                }
            }
            likedAlbums = (likedAlbums + albumsFromTracks).distinctBy { it.id }
            if (likedError == null && owner != null) {
                librarySnapshotStore.write(owner, liked, likedAlbums, playlists, wave, chart)
            }
            collectionMessage = when {
                likedError != null && liked.isEmpty() && playlistsError != null && playlists.isEmpty() ->
                    "Не удалось загрузить коллекцию"
                likedError != null && liked.isEmpty() -> "Не удалось загрузить любимые треки"
                playlistsError != null && playlists.isEmpty() && liked.isEmpty() -> "Не удалось загрузить плейлисты"
                else -> ""
            }
            message = collectionMessage
        } finally {
            librarySyncing = false
        }
    }

    fun connect(rawToken: String) {
        val clean = ru.muz.auth.TokenInput.extract(rawToken)
        if (clean.isBlank()) {
            message = "Вставьте токен или адрес страницы после входа"
            restoring = false
            return
        }
        if (!ru.muz.auth.TokenInput.looksValid(clean)) {
            message = "Это не похоже на токен. Скопируйте адрес music.yandex.ru/#access_token=… целиком"
            restoring = false
            return
        }
        busy = true
        message = "Подключаем Яндекс Музыку…"
        restoreError = ""
        connectJob?.cancel()
        connectJob = scope.launch {
            val client = YandexClient(clean)
            val info = client.accountInfo().getOrElse { error ->
                // accountInfo() wraps everything in a Result, cancellation included.
                ensureActive()
                val rejected = error.isTokenRejected()
                val saved = accountCache.read()
                val network = !online || error is java.io.IOException || error.cause is java.io.IOException
                if (!rejected && network && saved != null && tokenStore.token == clean) {
                    client.seedAccount(saved)
                    api = client
                    account = saved
                    offlineStart = true
                    librarySnapshotStore.read(saved.uid)?.let { snapshot ->
                        applyLibrarySnapshot(snapshot)
                        client.seedTracks(snapshot.liked)
                    }
                    message = ""
                    busy = false
                    return@launch
                }
                val reason = error.message ?: "Не удалось войти"
                if (restoring && !rejected) {
                    // Still signed in, Yandex is just unreachable: stay here and offer a retry.
                    restoreError = reason
                } else {
                    restoring = false
                    message = reason
                }
                busy = false
                return@launch
            }
            ensureActive()
            val previousUid = accountCache.read()?.uid
            if (previousUid != null && previousUid != info.uid) {
                // A different account signed in over an expired one: its data must not carry over.
                ru.muz.auth.AccountWipe.run(context, playback)
            }
            api = client
            account = info
            offlineStart = false
            accountCache.save(info)
            if (!info.hasPlus && !plusNoticeShown) {
                plusNotice = true
                plusNoticeShown = true
            }
            tokenStore.save(clean)
            restoring = false
            val cached = librarySnapshotStore.read(info.uid)
            cached?.let(::applyLibrarySnapshot)
            cached?.liked?.let(client::seedTracks)
            if (LibrarySnapshotStore.isFresh(cached, settings.syncIntervalMinutes)) {
                message = ""
                busy = false
                return@launch
            }
            message = if (info.serviceAvailable) "Синхронизируем изменения…" else "Аккаунт подключён, но подписка не подтверждена"
            loadHomeData(client, info)
        }
    }

    fun refreshHome() {
        ru.muz.net.NetworkMonitor.recheck(context)
        val client = api ?: return
        if (librarySyncing) return
        busy = true
        message = "Обновляем рекомендации…"
        scope.launch {
            loadHomeData(client, account)
            if (message.isNotBlank() && listOf(liked, playlists, wave, chart).any { it.isNotEmpty() }) {
                message = ""
            }
        }
    }

    fun openPlaylist(value: YandexClient.Playlist) {
        val client = api ?: return
        selectedPlaylist = value
        selectedTracks = value.tracks
        busy = true
        scope.launch {
            client.playlistTracks(value).fold(
                onSuccess = {
                    selectedTracks = it
                    librarySnapshotStore.writePlaylist(value.id, it)
                },
                onFailure = { error ->
                    val cached = librarySnapshotStore.readPlaylist(value.id)
                    if (cached.isNotEmpty()) selectedTracks = cached
                    else toast(if (!online) "Плейлист ещё не открывался с сетью, без неё его треков нет" else error.message ?: "Не удалось открыть плейлист")
                },
            )
            busy = false
        }
    }

    fun likedPlaylist() = YandexClient.Playlist(
        id = "liked",
        ownerUid = account?.uid.orEmpty(),
        kind = "liked",
        uuid = "",
        title = "Мне нравится",
        description = "Любимые треки",
        coverUrl = liked.firstNotNullOfOrNull { it.coverUrl },
        trackCount = liked.size,
        source = "",
        tracks = liked,
    )

    fun openLiked() {
        if (liked.isEmpty()) return
        selectedCollectionTitle = null
        selectedPlaylist = likedPlaylist()
        selectedTracks = liked
        collectionMessage = ""
        busy = false
    }

    fun toggleAlbumLike(value: YandexClient.Playlist) {
        val client = api ?: return
        val albumId = value.id.removePrefix("album:")
        if (albumId == value.id || albumId.isBlank()) return
        val album = YandexClient.Album(
            id = albumId,
            title = value.title,
            artist = value.description,
            coverUrl = value.coverUrl,
            trackCount = value.trackCount.coerceAtLeast(selectedTracks.size),
        )
        val wasLiked = likedAlbums.any { it.id == albumId }
        likedAlbums = if (wasLiked) likedAlbums.filterNot { it.id == albumId }
        else listOf(album) + likedAlbums
        scope.launch {
            client.setLikedAlbum(albumId, !wasLiked).onFailure {
                likedAlbums = if (wasLiked) listOf(album) + likedAlbums
                else likedAlbums.filterNot { it.id == albumId }
                toast("Не удалось изменить любимые альбомы")
            }
        }
    }

    fun playTracksNow(
        tracks: List<YandexClient.Track>,
        index: Int,
        source: PlaySource,
        isWave: Boolean,
        offset: Long = 0L,
    ) {
        if (tracks.isEmpty()) return
        val chosen = tracks.getOrNull(index)
        val list = if (settings.hideExplicit) tracks.filter { !it.explicit || it === chosen } else tracks
        val start = list.indexOfFirst { it === chosen }.coerceAtLeast(0)
        playSource = source
        waveSession = isWave
        lastWaveContinuation = ""
        queue = list
        playback.playQueue(
            list.map(::playable),
            start,
            source,
            offset,
        )
        showLyrics = settings.showLyricsByDefault
        if (settings.openPlayerOnTrack) showPlayer = true
    }

    fun playTracks(
        tracks: List<YandexClient.Track>,
        index: Int,
        source: PlaySource,
        isWave: Boolean = false,
    ) {
        if (tracks.isEmpty()) return
        val restricted = !online || account?.hasPlus == false
        if (restricted) {
            scope.launch {
                val ids = cachedIds ?: withContext(Dispatchers.IO) { AudioCache.cachedTrackIds(context) }.also { cachedIds = it }
                val chosen = tracks.getOrNull(index)
                if (chosen == null || chosen.id.substringBefore(':') !in ids) {
                    if (account?.hasPlus == false) plusNotice = true
                    else toast("Этот трек не сохранён. Без сети играют только сохранённые треки")
                    return@launch
                }
                val saved = tracks.filter { it.id.substringBefore(':') in ids }
                playTracksNow(saved, saved.indexOfFirst { it === chosen }.coerceAtLeast(0), source, false)
            }
            return
        }
        playTracksNow(tracks, index, source, isWave)
    }


    val visibleWave = remember(ariaWaveTracks, settings.hideExplicit) {
        if (settings.hideExplicit) ariaWaveTracks.filterNot { it.explicit } else ariaWaveTracks
    }

    LaunchedEffect(player.mediaId, player.isPlaying, settings.privateSession, account?.uid) {
        val uid = account?.uid ?: return@LaunchedEffect
        if (!player.isPlaying || settings.privateSession || player.mediaId.isBlank()) return@LaunchedEffect
        val key = "$uid/audio/${player.mediaId.substringBefore(':')}"
        kotlinx.coroutines.delay(10500)
        repeat(5) {
            val reading = ru.muz.player.AudioPulse.reading
            if (reading != null && reading.bpm > 0) {
                waveHistory.edit().putInt(key, reading.bpm * 100 + reading.key + 1).apply()
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(2000)
        }
    }

    fun buildAriaWave(mode: AriaWaveMode, novelty: Int) {
        if (ariaWaveLoading) return
        val oldMode = ariaWaveMode
        ariaWaveMode = mode
        ariaWaveLoading = true
        val accountUid = account?.uid
        val favorites = liked
        val libraryPlaylists = playlists
        val restricted = !online || account?.hasPlus == false
        val historyKey = "$accountUid/${mode.name}"
        val hideExplicit = settings.hideExplicit
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val saved = AudioCache.savedTrackIds(context)
                    val available = if (restricted) AudioCache.cachedTrackIds(context) else saved
                    val libraryTracks = libraryPlaylists.filter { it.tracks.isNotEmpty() }.flatMap { it.tracks } +
                        libraryPlaylists.filter { it.tracks.isEmpty() }.shuffled().take(12).flatMap { playlist ->
                            librarySnapshotStore.readPlaylist(playlist.id)
                        }
                    val collection = favorites + libraryTracks
                    val pool = when (mode) {
                        AriaWaveMode.DISCOVERY -> {
                            val ids = collection.mapTo(hashSetOf()) { it.id.substringBefore(':') }
                            (wave + chart).filterNot { it.id.substringBefore(':') in ids }
                        }
                        AriaWaveMode.UNDERGROUND -> {
                            val ids = (collection + chart).mapTo(hashSetOf()) { it.id.substringBefore(':') }
                            wave.filterNot { it.id.substringBefore(':') in ids }
                        }
                        AriaWaveMode.INFINITY -> {
                            val ids = collection.mapTo(hashSetOf()) { it.id.substringBefore(':') }
                            val fresh = (wave + chart).distinctBy { it.id.substringBefore(':') }.filter {
                                it.id.substringBefore(':') !in ids && (!hideExplicit || !it.explicit) &&
                                    (!restricted || it.id.substringBefore(':') in available)
                            }.shuffled()
                            val familiar = collection.distinctBy { it.id.substringBefore(':') }.shuffled()
                            val count = minOf(fresh.size, maxOf(novelty * 30 / 100, 30 - familiar.size))
                            fresh.take(count) + familiar.take(30 - count)
                        }
                        else -> collection
                    }
                    makeAriaWave(
                        tracks = pool,
                        weights = listeningStats.listeningWeights(),
                        analysis = if (mode in listOf(AriaWaveMode.DJ, AriaWaveMode.NIGHT, AriaWaveMode.ENERGY)) {
                            val prefix = "$accountUid/audio/"
                            waveHistory.all.entries.filter { it.key.startsWith(prefix) }.associate {
                                it.key.removePrefix(prefix) to (it.value as? Int ?: 0)
                            }
                        } else emptyMap(),
                        recent = listeningStats.recentlyPlayedTrackIds(7),
                        previous = waveHistory.getStringSet(historyKey, emptySet()).orEmpty().toSet(),
                        saved = saved,
                        available = if (restricted) available else null,
                        hideExplicit = hideExplicit,
                        mode = mode,
                    )
                }
                if (account?.uid == accountUid) {
                    ariaWaveTracks = if (settings.hideExplicit) result.filterNot { it.explicit } else result
                    ariaWaveReady = true
                    if (ariaWaveTracks.isNotEmpty()) {
                        val ids = ariaWaveTracks.mapTo(hashSetOf()) { it.id.substringBefore(':') }
                        waveHistory.edit().putStringSet(historyKey, ids).apply()
                    }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                ariaWaveMode = oldMode
                toast("Не удалось собрать подборку")
            } finally {
                ariaWaveLoading = false
            }
        }
    }

    fun startStation(station: String, title: String) {
        val client = api ?: return
        toast("Запускаем $title…")
        scope.launch {
            client.stationTracks(station).fold(
                onSuccess = { tracks ->
                    val playableTracks = if (settings.hideExplicit) tracks.filterNot { it.explicit } else tracks
                    if (playableTracks.isEmpty()) toast("Для этой волны пока нет треков")
                    else playTracks(playableTracks, 0, PlaySource.station(station), isWave = true)
                },
                onFailure = { toast(it.message ?: "Волна не запустилась") },
            )
        }
    }

    fun trackWave(track: YandexClient.Track) = startStation("track:${track.id.substringBefore(':')}", "волну по треку")

    fun artistWave(track: YandexClient.Track) {
        if (track.artistId.isBlank()) {
            toast("Не знаю исполнителя этого трека")
            return
        }
        startStation("artist:${track.artistId}", "волну по исполнителю")
    }

    fun dislikeTrack(track: YandexClient.Track) {
        val client = api ?: return
        val isCurrent = track.id == player.mediaId
        scope.launch {
            client.setDisliked(track.id, true).fold(
                onSuccess = {
                    toast("Больше не будем это рекомендовать")
                    wave = wave.filterNot { it.id == track.id }
                    if (isCurrent) {
                        if (waveSession && !settings.privateSession && settings.reportListening) {
                            client.stationDislike(playSource.station, track.id, track.albumId, player.positionMs / 1000.0)
                        }
                        playback.skipNext()
                    }
                },
                onFailure = { toast(it.message ?: "Не получилось") },
            )
        }
    }

    fun applyWaveSettings(mood: String, diversity: String, language: String) {
        updateSettings(settings.copy(waveMood = mood, waveDiversity = diversity, waveLanguage = language))
        val client = api ?: return
        scope.launch {
            client.setStationSettings(PlaySource.WAVE_STATION, mood, diversity, language).fold(
                onSuccess = {
                    client.myWave().onSuccess { fresh ->
                        wave = fresh
                        if (waveSession && playSource.station == PlaySource.WAVE_STATION && fresh.isNotEmpty()) {
                            playTracks(fresh, 0, PlaySource.wave(), isWave = true)
                        }
                    }
                    toast("Волна настроена")
                },
                onFailure = { toast(it.message ?: "Не удалось настроить волну") },
            )
        }
    }

    fun downloadTrack(target: YandexClient.Track?, shareFile: Boolean) {
        if (transferBusy) return
        val client = api ?: return
        val track = target ?: return
        val control = ru.muz.net.TransferControl()
        transferControl = control
        transferBusy = true
        transferProgress = null
        transferDiagnostic = ""
        transferMessage = if (shareFile) "Готовим аудиофайл…" else "Скачиваем трек…"
        transferJob = scope.launch {
            try {
                val uri = TrackTransfer.download(context, client, track, shareFile, control) { done, total ->
                    transferProgress = if (total > 0) done.toFloat() / total else null
                }.getOrThrow()
                if (shareFile) TrackTransfer.shareFile(context, uri, track)
                transferMessage = if (shareFile) "Аудиофайл готов" else "Сохранено в Music/Aria"
                toast(transferMessage)
            } catch (error: kotlinx.coroutines.CancellationException) {
                transferMessage = "Загрузка отменена"
            } catch (error: Exception) {
                transferMessage = "Не удалось скачать трек"
                transferDiagnostic = error.stackTraceToString()
                toast(transferMessage)
            } finally {
                transferBusy = false
                transferControl = null
                transferProgress = null
            }
        }
    }

    fun refreshAfterUpload(playlist: YandexClient.Playlist, expected: Int) {
        scope.launch {
            val before = selectedTracks.takeIf { selectedPlaylist?.id == playlist.id }?.size ?: playlist.trackCount
            for (wait in listOf(40_000L, 50_000L, 90_000L, 120_000L)) {
                delay(wait)
                val client = api ?: return@launch
                val tracks = client.playlistTracks(playlist.copy(tracks = emptyList())).getOrNull() ?: continue
                if (selectedPlaylist?.id == playlist.id) selectedTracks = tracks
                librarySnapshotStore.writePlaylist(playlist.id, tracks)
                playlists = playlists.map { if (it.id == playlist.id) it.copy(trackCount = tracks.size, tracks = emptyList()) else it }
                if (tracks.size >= before + expected) return@launch
            }
        }
    }

    fun uploadFiles(playlist: YandexClient.Playlist, uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        if (transferBusy) {
            toast("Дождитесь окончания текущей загрузки")
            return
        }
        val client = api ?: return
        val control = ru.muz.net.TransferControl()
        transferControl = control
        transferBusy = true
        transferProgress = 0f
        transferDiagnostic = ""
        transferMessage = "Загружаем в «${playlist.title}»…"
        transferJob = scope.launch {
            var uploaded = 0
            val failures = mutableListOf<String>()
            try {
                uris.forEachIndexed { index, uri ->
                    ensureActive()
                    val file = withContext(Dispatchers.IO) { runCatching { describeUpload(context, uri) } }.getOrElse { error ->
                        failures += error.message ?: "Не удалось открыть файл"
                        return@forEachIndexed
                    }
                    transferMessage = if (uris.size == 1) "Загружаем «${file.name}»" else "Загружаем ${index + 1} из ${uris.size}"
                    client.uploadTrack(playlist.kind, file, control) { part -> transferProgress = (index + part) / uris.size }
                        .onSuccess { uploaded++ }
                        .onFailure { error ->
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            failures += "${file.name}: ${error.message ?: "ошибка"}"
                            transferDiagnostic = error.stackTraceToString()
                        }
                }
                transferMessage = when {
                    failures.isEmpty() && uploaded == 1 -> "Трек загружен. Через минуту-две он появится в плейлисте"
                    failures.isEmpty() -> "Загружено ${ru.muz.text.tracksLabel(uploaded)}. Через пару минут они появятся в плейлисте"
                    uploaded == 0 -> failures.first()
                    else -> "Загружено $uploaded из ${uris.size}. ${failures.first()}"
                }
                toast(transferMessage)
                if (uploaded > 0) refreshAfterUpload(playlist, uploaded)
            } catch (error: kotlinx.coroutines.CancellationException) {
                transferMessage = "Загрузка отменена"
                if (uploaded > 0) refreshAfterUpload(playlist, uploaded)
            } finally {
                transferBusy = false
                transferControl = null
                transferProgress = null
            }
        }
    }

    fun downloadCover(target: YandexClient.Track?) {
        if (transferBusy) return
        val track = target ?: return
        val control = ru.muz.net.TransferControl()
        transferControl = control
        transferBusy = true
        transferProgress = null
        transferMessage = "Сохраняем обложку…"
        transferJob = scope.launch {
            try {
                TrackTransfer.downloadCover(context, track, control).getOrThrow()
                transferMessage = "Обложка сохранена в Pictures/Aria"
                toast(transferMessage)
            } catch (error: kotlinx.coroutines.CancellationException) {
                transferMessage = "Загрузка отменена"
            } catch (error: Exception) {
                transferMessage = "Не удалось сохранить обложку"
                transferDiagnostic = error.stackTraceToString()
                toast(transferMessage)
            } finally {
                transferBusy = false
                transferControl = null
            }
        }
    }

    fun openArtist(artist: YandexClient.Artist) {
        if (artist.name.isBlank()) return
        showPlayer = false
        val previous = artistVisits.lastOrNull()
        if (previous != null && previous.artist == artist) previous.album = null
        else artistVisits = (artistVisits + ArtistVisit(artist)).takeLast(12)
    }

    fun closeArtist() {
        val current = artistVisits.lastOrNull() ?: return
        if (current.album != null) current.album = null
        else artistVisits = artistVisits.dropLast(1)
    }

    fun chooseArtist(track: YandexClient.Track?) {
        val target = track ?: return
        creditJob?.cancel()
        fun show(list: List<YandexClient.Artist>) {
            val people = list.filter { it.name.isNotBlank() }.distinctBy { it.id.ifBlank { it.name.lowercase() } }
            when (people.size) {
                0 -> toast("Исполнитель не найден")
                1 -> openArtist(people.first())
                else -> artistChoices = people
            }
        }
        val client = api
        val fallback = target.artists.ifEmpty {
            listOf(YandexClient.Artist(target.artistId, target.artist, null, 0))
        }
        if (client == null || !online || target.ugc || target.artists.size > 1 ||
            (target.artists.size == 1 && target.artists.first().name.equals(target.artist, true))) {
            show(fallback)
            return
        }
        creditJob = scope.launch {
            val people = try { client.credits(target) }
                catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_: Exception) { emptyList() }
            if (api === client) show(people.ifEmpty { fallback })
        }
    }

    fun toggleLike(target: YandexClient.Track? = currentTrack) {
        val client = api ?: return
        val track = target ?: return
        val newValue = track.id !in likedIds
        likedIds = if (newValue) likedIds + track.id else likedIds - track.id
        liked = if (newValue) listOf(track) + liked.filterNot { it.id == track.id }
        else liked.filterNot { it.id == track.id }
        if (selectedPlaylist?.id == "liked") {
            selectedTracks = if (newValue) listOf(track) + selectedTracks.filterNot { it.id == track.id }
            else selectedTracks.filterNot { it.id == track.id }
            selectedPlaylist = selectedPlaylist?.copy(trackCount = selectedTracks.size, tracks = selectedTracks)
        }
        playback.setLiked(track.id, newValue)
        scope.launch {
            client.setLiked(track.id, newValue).onFailure {
                playback.setLiked(track.id, !newValue)
                likedIds = if (newValue) likedIds - track.id else likedIds + track.id
                liked = if (newValue) liked.filterNot { it.id == track.id }
                else listOf(track) + liked.filterNot { it.id == track.id }
                if (selectedPlaylist?.id == "liked") {
                    selectedTracks = if (newValue) selectedTracks.filterNot { it.id == track.id }
                    else listOf(track) + selectedTracks.filterNot { it.id == track.id }
                    selectedPlaylist = selectedPlaylist?.copy(trackCount = selectedTracks.size, tracks = selectedTracks)
                }
                toast(it.message ?: "Не удалось изменить лайк")
            }
        }
    }

    fun applyRemoteLike(trackId: String, value: Boolean) {
        val track = (queue + selectedTracks + liked + searchResults.tracks).firstOrNull { it.id == trackId }
            ?: currentTrack?.takeIf { it.id == trackId }
            ?: return
        likedIds = if (value) likedIds + track.id else likedIds - track.id
        liked = if (value) listOf(track) + liked.filterNot { it.id == track.id } else liked.filterNot { it.id == track.id }
        if (selectedPlaylist?.id == "liked") {
            selectedTracks = if (value) listOf(track) + selectedTracks.filterNot { it.id == track.id }
            else selectedTracks.filterNot { it.id == track.id }
            selectedPlaylist = selectedPlaylist?.copy(trackCount = selectedTracks.size, tracks = selectedTracks)
        }
    }

    suspend fun tracksFor(value: YandexClient.Playlist): List<YandexClient.Track> {
        if (value.id == "liked") return liked
        if (selectedPlaylist?.id == value.id && selectedTracks.isNotEmpty()) return selectedTracks
        return api?.playlistTracks(value)?.getOrDefault(value.tracks).orEmpty()
    }

    fun sourceFor(value: YandexClient.Playlist): PlaySource = when {
        value.id == "liked" -> PlaySource.liked()
        value.id.startsWith("album:") -> PlaySource.album()
        value.id.startsWith("artist:") -> PlaySource.artist()
        else -> PlaySource.playlist(value.ownerUid, value.kind)
    }

    fun exportCsv(targets: List<YandexClient.Playlist>, fileTitle: String, share: Boolean) {
        if (exportBusy || targets.isEmpty()) return
        exportBusy = true
        scope.launch {
            try {
                if (targets.size > 1) toast("Собираем ${ru.muz.text.playlistsLabel(targets.size)}…")
                val rows = targets.flatMap { playlist ->
                    val kind = when {
                        playlist.id == "liked" -> PlaylistCsv.Kind.FAVORITE
                        playlist.id.startsWith("album:") -> PlaylistCsv.Kind.ALBUM
                        else -> PlaylistCsv.Kind.PLAYLIST
                    }
                    val title = if (playlist.id == selectedPlaylist?.id) selectedCollectionTitle ?: playlist.title else playlist.title
                    tracksFor(playlist).map { track ->
                        PlaylistCsv.Row(
                            title = track.title,
                            artist = track.artist,
                            album = track.album,
                            playlist = title,
                            kind = kind,
                            durationMs = track.durationMs,
                            trackId = track.id,
                            albumId = track.albumId,
                        )
                    }
                }
                if (rows.isEmpty()) {
                    toast("Нет треков для экспорта")
                    return@launch
                }
                val bytes = withContext(Dispatchers.Default) { PlaylistCsv.encode(rows) }
                val name = PlaylistCsv.fileName(fileTitle)
                if (share) {
                    TrackTransfer.shareExport(context, name, "text/csv", bytes)
                        .onFailure { toast("Не удалось подготовить CSV") }
                } else {
                    TrackTransfer.saveExport(context, name, "text/csv", bytes).fold(
                        onSuccess = { where -> toast("${ru.muz.text.tracksLabel(rows.size)} → $where") },
                        onFailure = { toast("Не удалось сохранить CSV") },
                    )
                }
            } finally {
                exportBusy = false
            }
        }
    }

    fun exportCollection(share: Boolean) {
        val targets = buildList {
            if (liked.isNotEmpty()) add(likedPlaylist())
            addAll(playlists)
        }
        if (targets.isEmpty()) toast("Коллекция пока пуста") else exportCsv(targets, "Коллекция Яндекс Музыки", share)
    }

    fun displayName(uri: android.net.Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.substringBeforeLast('.')

    fun importCsv(uri: android.net.Uri) {
        val client = api ?: return
        if (importJob?.isActive == true) return
        importJob = scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            }
            val entries = text?.let(PlaylistImport::entries).orEmpty().take(3000)
            if (entries.isEmpty()) {
                toast("В файле не нашлось треков")
                return@launch
            }
            val groups = PlaylistImport.groups(entries, displayName(uri)?.takeIf { it.isNotBlank() } ?: "Импорт")
            var done = 0
            var found = 0
            val missing = mutableListOf<String>()
            val created = mutableListOf<String>()
            importState = ImportState(groups.keys.first(), 0, entries.size, 0)
            try {
                for ((name, items) in groups) {
                    val matched = mutableListOf<YandexClient.Track>()
                    for (entry in items) {
                        val best = client.searchTracks(PlaylistImport.query(entry)).getOrNull().orEmpty().take(10)
                            .map { it to PlaylistImport.score(entry, it.title, it.artist) }
                            .maxByOrNull { it.second }
                            ?.takeIf { it.second >= PlaylistImport.MATCH_THRESHOLD }
                            ?.first
                        if (best != null) {
                            matched += best
                            found++
                        } else {
                            missing += listOf(entry.artist, entry.title).filter { it.isNotBlank() }.joinToString(" — ")
                        }
                        done++
                        importState = ImportState(name, done, entries.size, found)
                        delay(120)
                    }
                    val unique = matched.distinctBy { it.id.substringBefore(':') }
                    if (unique.isNotEmpty()) {
                        var playlist = client.createPlaylist(name).getOrThrow()
                        var at = 0
                        unique.chunked(100).forEach { chunk ->
                            playlist = client.appendTracks(playlist, at, chunk).getOrThrow()
                            at += chunk.size
                        }
                        created += name
                    }
                }
                importState = ImportState("", done, entries.size, found, finished = true, created = created, missing = missing)
                refreshHome()
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                importState = null
                throw cancel
            } catch (error: Throwable) {
                importState = ImportState(
                    "", done, entries.size, found, finished = true, created = created, missing = missing,
                    error = error.message ?: "Яндекс не дал создать плейлист",
                )
            }
        }
    }

    fun saveOffline(playlist: YandexClient.Playlist) {
        if (offlineBusy) return
        offlineBusy = true
        offlineProgress = 0f
        offlineJob = scope.launch {
            try {
                val tracks = tracksFor(playlist)
                if (tracks.isEmpty()) {
                    toast("Нет треков для сохранения")
                    return@launch
                }
                toast("Сохраняем ${ru.muz.text.tracksLabel(tracks.size)} для офлайна…")
                val saved = AudioCache.saveOffline(context, tracks.map { it.id }, tracks.map(::playable)) { done, total -> offlineProgress = if (total > 0) done.toFloat() / total else 0f }
                cacheUsedBytes = withContext(Dispatchers.IO) { AudioCache.usedBytes(context) }
                cacheRevision++
                toast(
                    if (saved == tracks.size) "Готово: ${ru.muz.text.tracksLabel(saved)} доступны без сети"
                    else "Сохранено ${saved} из ${tracks.size}, остальные не удалось скачать",
                )
            } finally {
                offlineBusy = false
                offlineProgress = null
                cacheRevision++
            }
        }
    }

    val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::importCsv)
    }
    var uploadKind by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var uploadTitle by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var uploadChooser by remember { mutableStateOf(false) }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val kind = uploadKind ?: return@rememberLauncherForActivityResult
        uploadKind = null
        val uid = account?.uid.orEmpty()
        val target = playlists.firstOrNull { it.kind == kind && it.ownerUid == uid }
            ?: YandexClient.Playlist(
                id = "$uid:$kind:", ownerUid = uid, kind = kind, uuid = "", title = uploadTitle,
                description = "", coverUrl = null, trackCount = 0, source = "",
            )
        uploadFiles(target, uris)
    }

    fun pickAudio(playlist: YandexClient.Playlist) {
        uploadKind = playlist.kind
        uploadTitle = playlist.title
        runCatching { audioPicker.launch(ru.muz.yandex.TrackUpload.MIME_TYPES) }
            .onFailure { uploadKind = null; toast("Не найден файловый менеджер") }
    }

    fun createUploadPlaylist(title: String) {
        val client = api ?: return
        scope.launch {
            client.createPlaylist(title.ifBlank { "Мои загрузки" }).fold(
                onSuccess = { created ->
                    val playlist = YandexClient.Playlist(
                        id = "${created.ownerUid}:${created.kind}:", ownerUid = created.ownerUid, kind = created.kind, uuid = "",
                        title = title.ifBlank { "Мои загрузки" }, description = "", coverUrl = null, trackCount = 0, source = "",
                    )
                    playlists = listOf(playlist) + playlists
                    pickAudio(playlist)
                },
                onFailure = { toast(it.message ?: "Не удалось создать плейлист") },
            )
        }
    }

    fun pickCsv() {
        runCatching {
            csvPicker.launch(arrayOf("text/*", "text/csv", "text/comma-separated-values", "application/csv", "application/vnd.ms-excel", "application/octet-stream"))
        }.onFailure { toast("Не найден файловый менеджер") }
    }
    val settingsExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val json = ru.muz.settings.AppPreferences(context).exportJson()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) } != null
                }.getOrDefault(false)
            }
            toast(if (ok) "Настройки сохранены" else "Не удалось сохранить настройки")
        }
    }
    val settingsImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val preferences = ru.muz.settings.AppPreferences(context)
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            if (bytes.size() + count > 1_048_576) return@use null
                            bytes.write(buffer, 0, count)
                        }
                        bytes.toString("UTF-8")
                    }.orEmpty()
                    preferences.importJson(text)
                }.getOrDefault(false)
            }
            if (ok) {
                updateSettings(preferences.load())
                toast("Настройки применены")
            } else {
                toast("Это не файл настроек Aria")
            }
        }
    }
    LaunchedEffect(Unit) {
        tokenStore.token?.let(::connect)
        statsSnapshot = listeningStats.snapshot()
        cacheUsedBytes = withContext(Dispatchers.IO) { AudioCache.usedBytes(context) }
        val checkedAt = updatePrefs.getLong("checked_at", 0L)
        if (settings.autoCheckUpdates && System.currentTimeMillis() - checkedAt > 6 * 60 * 60 * 1000L) checkUpdates(manual = false)
    }
    LaunchedEffect(availableUpdate) {
        val release = availableUpdate ?: return@LaunchedEffect
        if (updatePrefs.getString("dismissed", null) == release.version) availableUpdate = null
    }
    LaunchedEffect(account?.uid) {
        creditJob?.cancel()
        artistChoices = emptyList()
        ariaWaveTracks = emptyList()
        ariaWaveReady = false
    }
    LaunchedEffect(playback) {
        playback.likeChanges.collect { (trackId, value) -> applyRemoteLike(trackId, value) }
    }
    LaunchedEffect(player.mediaId) {
        transferMessage = ""
        transferDiagnostic = ""
        delay(300)
        statsSnapshot = listeningStats.snapshot()
    }
    LaunchedEffect(playback) {
        playback.queue.collect { tracks ->
            val known = (searchResults.tracks + liked + selectedTracks + queue).associateBy { it.id }
            queue = tracks.map { value ->
                known[value.id]?.let { t ->
                    if (value.artists.size > t.artists.size) t.copy(artists = value.artists, artistId = value.artists.first().id) else t
                } ?: YandexClient.Track(value.id, value.albumId, value.title, value.artist, "", value.durationMs,
                    value.coverUrl, false, true, value.artists.firstOrNull()?.id.orEmpty(), value.loudness, value.artists)
            }
        }
    }
    LaunchedEffect(player.mediaId, queue, settings.preloadArtwork) {
        if (!settings.preloadArtwork || queue.isEmpty()) return@LaunchedEffect
        val current = queue.indexOfFirst { it.id == player.mediaId }
        queue.drop((current + 1).coerceAtLeast(0)).take(3).mapNotNull { it.coverUrl }.forEach { url ->
            context.imageLoader.enqueue(
                ImageRequest.Builder(context).data(url).memoryCacheKey(url).diskCacheKey(url).build(),
            )
        }
    }
    LaunchedEffect(player.isPlaying, player.mediaId) {
        while (player.isPlaying) {
            delay(5_000)
            statsSnapshot = listeningStats.snapshot()
        }
    }
    LaunchedEffect(player.mediaId, currentTrack, lyricsRepository, showPlayer, showLyrics, lyricsRequestKey, settings.romanizeLyrics) {
        val repository = lyricsRepository
        val track = currentTrack
        val generation = ++lyricsGeneration
        if (repository != null && track != null && showPlayer && showLyrics) {
            lyricsTrackId = track.id
            val refresh = lyricsRequestKey != lyricsHandledKey
            lyricsHandledKey = lyricsRequestKey
            lyrics = Lyrics.EMPTY
            lyricsLoading = true
            lyricsStatus = "Ищем текст…"
            lyricsError = ""
            try {
                val result = repository.load(track, refresh) {
                    if (generation == lyricsGeneration) lyricsStatus = it
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                result.fold(
                    onSuccess = { original ->
                        lyrics = if (settings.romanizeLyrics && android.os.Build.VERSION.SDK_INT >= 29)
                            withContext(Dispatchers.Default) { romanized(original) } else original
                    },
                    onFailure = { lyricsError = it.message ?: "Текст для этого трека не найден" },
                )
            } finally {
                if (generation == lyricsGeneration) lyricsLoading = false
            }
        }
    }
    LaunchedEffect(player.mediaId, queue, lyricsRepository, settings.dataSaver) {
        val repository = lyricsRepository ?: return@LaunchedEffect
        if (queue.isEmpty()) return@LaunchedEffect
        val current = queue.indexOfFirst { it.id == player.mediaId }.coerceAtLeast(0)
        repository.prefetch(queue.drop(current).take(if (settings.dataSaver) 1 else 4))
    }
    LaunchedEffect(player.mediaId, settings.preloadNextTracks, queue) {
        if (settings.preloadNextTracks && api != null && queue.isNotEmpty()) {
            val current = queue.indexOfFirst { it.id == player.mediaId }
            val quality = if (settings.dataSaver) {
                YandexClient.AudioQuality.ECONOMY
            } else {
                YandexClient.AudioQuality.HIGH
            }
            queue.drop((current + 1).coerceAtLeast(0)).take(2).forEach { next ->
                launch(Dispatchers.IO) { api?.streamUrl(next.id, quality) }
            }
        }
    }
    LaunchedEffect(api, settings.syncIntervalMinutes) {
        val interval = settings.syncIntervalMinutes
        if (api != null && interval > 0) {
            while (true) {
                kotlinx.coroutines.delay(interval * 60_000L)
                refreshHome()
            }
        }
    }
    LaunchedEffect(player.mediaId, waveSession, queue.size) {
        val client = api
        val currentIndex = queue.indexOfFirst { it.id == player.mediaId }
        val continuation = player.mediaId
        if (
            waveSession && client != null && continuation.isNotBlank() &&
            currentIndex >= 0 && currentIndex >= queue.lastIndex - 2 &&
            !waveLoadingMore && lastWaveContinuation != continuation
        ) {
            lastWaveContinuation = continuation
            waveLoadingMore = true
            val sessionSource = playSource
            client.stationTracks(sessionSource.station, continuation).fold(
                onSuccess = { nextBatch ->
                    if (!waveSession || playSource !== sessionSource) return@fold
                    val existingIds = queue.mapTo(hashSetOf()) { it.id.substringBefore(':') }
                    val fresh = nextBatch.filter { existingIds.add(it.id.substringBefore(':')) && !(settings.hideExplicit && it.explicit) }
                    fresh.forEach { track ->
                        playback.addToQueue(
                            playable(track),
                        )
                    }
                    if (fresh.isNotEmpty()) {
                        wave = (wave + fresh).distinctBy { it.id.substringBefore(':') }
                    }
                },
                onFailure = { },
            )
            waveLoadingMore = false
        }
    }

    BackHandler(enabled = showSettings || showPlayer || artistVisits.isNotEmpty() || selectedPlaylist != null) {
        when {
            showSettings -> showSettings = false
            showPlayer -> showPlayer = false
            artistVisits.isNotEmpty() -> closeArtist()
            selectedPlaylist != null -> {
                selectedPlaylist = null
                selectedCollectionTitle = null
                selectedTracks = emptyList()
            }
        }
    }

    LaunchedEffect(online, offlineStart) {
        if (!online || !offlineStart) return@LaunchedEffect
        val client = api ?: return@LaunchedEffect
        client.accountInfo().onSuccess { info ->
            account = info
            offlineStart = false
            accountCache.save(info)
            loadHomeData(client, info)
        }
    }
    LaunchedEffect(api, networkStatus) {
        if (api != null && networkStatus == ru.muz.net.NetworkMonitor.Status.LIMITED) {
            toast("Ограниченная сеть: внешний интернет недоступен, работаем через Яндекс")
        }
    }
    val restrictedMode = !online || account?.hasPlus == false
    LaunchedEffect(restrictedMode, player.mediaId, cacheRevision) {
        cachedIds = if (restrictedMode) withContext(Dispatchers.IO) { AudioCache.cachedTrackIds(context) } else null
    }
    val hasMini = player.title.isNotBlank() && MiniPlayerState.hiddenId != player.mediaId
    val snackbarBottom = when {
        api == null -> 16.dp
        showPlayer -> 150.dp
        showSettings || selectedPlaylist != null -> if (hasMini) 88.dp else 16.dp
        else -> if (hasMini) 168.dp else 92.dp
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalArtistOpen provides { chooseArtist(it) },
        LocalNowPlaying provides NowPlaying(player.mediaId, player.isPlaying),
        LocalPlayableIds provides cachedIds,
        LocalPlaybackRetry provides playback::retry,
        LocalStorageBusy provides (transferBusy || offlineBusy || updateProgress != null),
    ) {
        Box(Modifier.fillMaxSize()) {
            Surface(Modifier.fillMaxSize(), color = background) {
                PlayerScene(showPlayer && !showSettings && api != null) { playerVisible ->
                    val navKey = when {
                        api == null && restoring -> "restoring"
                        api == null -> "login"
                        showSettings -> "settings"
                        playerVisible -> "player"
                        artistVisits.isNotEmpty() -> "artist"
                        selectedPlaylist != null -> "playlist:${selectedPlaylist!!.id}"
                        else -> "main"
                    }
                    androidx.compose.runtime.SideEffect {
                        navMemory.artist = artistVisits.lastOrNull()
                        selectedPlaylist?.let { current ->
                            navMemory.playlist = current
                            navMemory.title = selectedCollectionTitle
                            navMemory.tracks = selectedTracks
                        }
                    }
                    ScreenTransition(navKey) { key ->
                    when {
                    key == "restoring" -> SessionScreen(
                        title = "Входим в аккаунт…",
                        error = restoreError,
                        onRetry = {
                            ru.muz.net.NetworkMonitor.recheck(context)
                            tokenStore.token?.let(::connect)
                        },
                        onLogout = onLogout,
                    )

                    key == "login" -> LoginScreen(busy, message, ::connect, settings.language) { updateSettings(settings.copy(language = it)) }

                    key == "settings" -> SettingsScreen(
                        settings = settings,
                        account = account,
                        player = player,
                        swipeMiniPlayer = settings.swipeMiniPlayer,
                        showMiniPlayerProgress = settings.showMiniPlayerProgress,
                        onChange = ::updateSettings,
                        onBack = { showSettings = false },
                        onLogout = onLogout,
                        onMiniClick = {
                            showSettings = false
                            showPlayer = true
                        },
                        onPlayPause = playback::togglePlayPause,
                        onNext = playback::skipNext,
                        onPrevious = playback::skipPrevious,
                        onSyncNow = ::refreshHome,
                        syncBusy = busy || librarySyncing,
                        exportBusy = exportBusy,
                        onExportCollection = ::exportCollection,
                        appVersion = appVersion,
                        availableUpdate = availableUpdate,
                        updateChecking = updateChecking,
                        updateProgress = updateProgress,
                        onCheckUpdates = { checkUpdates(manual = true) },
                        onInstallUpdate = ::installUpdate,
                        cacheUsedBytes = cacheUsedBytes,
                        onClearCache = {
                            scope.launch {
                                withContext(Dispatchers.IO) { AudioCache.clear(context) }
                                cacheUsedBytes = withContext(Dispatchers.IO) { AudioCache.usedBytes(context) }
                                cacheRevision++
                                toast("Кэш очищен")
                            }
                        },
                        onImportCsv = ::pickCsv,
                        onExportSettings = { runCatching { settingsExporter.launch("Aria настройки.json") } },
                        onImportSettings = { runCatching { settingsImporter.launch(arrayOf("application/json", "text/*", "application/octet-stream")) } },
                        onRefreshCache = {
                            cacheRevision++
                            scope.launch { cacheUsedBytes = withContext(Dispatchers.IO) { AudioCache.usedBytes(context) } }
                        },
                    )

                    key == "player" -> FullPlayerScreen(
                        state = player,
                        tools = PlayerTools(
                            actions = settings.playerActions,
                            sleepEndsAt = sleepEndsAt,
                            onSleep = playback::setSleepTimer,
                            onSpeed = { speed ->
                                playback.setSpeed(speed, settings.speedChangesPitch)
                                updateSettings(settings.copy(playbackSpeedPercent = (speed * 100).toInt()))
                            },
                            speedChangesPitch = settings.speedChangesPitch,
                            onSpeedChangesPitch = { enabled ->
                                playback.setSpeed(player.playbackSpeed, enabled)
                                updateSettings(settings.copy(speedChangesPitch = enabled))
                            },
                            skipSilence = settings.skipSilence,
                            onSkipSilence = { enabled ->
                                playback.setSkipSilence(enabled)
                                updateSettings(settings.copy(skipSilence = enabled))
                            },
                            trackLink = currentTrack?.let { ru.muz.export.PlaylistCsv.trackUrl(it.id, it.albumId) }?.takeIf { it.isNotBlank() },
                            resolveAudio = api?.let { client ->
                                val id = player.mediaId
                                suspend { client.streamUrl(id) }
                            },
                            onTrackWave = { currentTrack?.let(::trackWave) },
                            onDislike = { currentTrack?.let(::dislikeTrack) },
                            privateSession = settings.privateSession,
                            onPrivate = { value ->
                                updateSettings(settings.copy(privateSession = value))
                                toast(if (value) "Приватный режим: прослушивания не уходят в Яндекс" else "Приватный режим выключен")
                            },
                            sound = settings,
                            onSound = { updateSettings(it) },
                        ),
                        lyrics = if (lyricsTrackId == player.mediaId) lyrics else Lyrics.EMPTY,
                        lyricsLoading = lyricsLoading || (showLyrics && lyricsTrackId != player.mediaId),
                        lyricsStatus = lyricsStatus,
                        lyricsError = if (lyricsTrackId == player.mediaId) lyricsError else "",
                        showLyrics = showLyrics,
                        settings = settings,
                        liked = currentTrack?.id in likedIds,
                        onBack = { showPlayer = false },
                        onToggleView = { showLyrics = !showLyrics },
                        onPlayPause = playback::togglePlayPause,
                        onPrevious = playback::skipPrevious,
                        onNext = playback::skipNext,
                        onSeek = playback::seekTo,
                        onLike = { toggleLike() },
                        onShuffle = { playback.setShuffle(!player.shuffle) },
                        onRepeat = {
                            val next = when (player.repeat) {
                                RepeatMode.OFF -> RepeatMode.ALL
                                RepeatMode.ALL -> RepeatMode.ONE
                                RepeatMode.ONE -> RepeatMode.OFF
                            }
                            playback.setRepeat(next)
                        },
                        onRetryLyrics = { lyricsRequestKey++ },
                        queue = queue,
                        onRemoveQueueTrack = { index -> changeQueue("Трек удалён из очереди") { playback.removeFromQueue(index) } },
                        onMoveQueueTrack = { from, to -> changeQueue("Порядок изменён") { playback.moveInQueue(from, to) } },
                        transferBusy = transferBusy,
                        transferMessage = transferMessage,
                        onCopyTransferLog = {
                            if (transferDiagnostic.isNotBlank()) {
                                (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                                    ?.setPrimaryClip(ClipData.newPlainText("Лог загрузки", transferDiagnostic))
                                transferMessage = "Диагностический лог скопирован"
                            }
                        },
                        onQueueTrack = playback::skipTo,
                        momentTrack = currentTrack,
                        playMoment = { mark ->
                            if (mark.track.id == player.mediaId) playback.seekTo(mark.ms)
                            else {
                                val index = queue.indexOfFirst { it.id == mark.track.id }
                                if (index >= 0) playback.seekInQueue(index, mark.ms)
                                else playTracksNow(listOf(mark.track), 0, PlaySource.other(), false, mark.ms)
                            }
                        },
                        onDownload = { downloadTrack(currentTrack, false) },
                        onShareLink = { currentTrack?.let { TrackTransfer.shareLink(context, it) } },
                        onShareFile = { downloadTrack(currentTrack, true) },
                        onArtist = { chooseArtist(currentTrack) },
                        onDownloadCover = { downloadCover(currentTrack) },
                        onOpenCover = { currentTrack?.let { TrackTransfer.openCover(context, it) } },
                        onCopyArtist = { copyArtist(player.artist) },
                    )

                    key == "artist" -> {
                        val visit = artistVisits.lastOrNull() ?: remember { navMemory.artist }
                        val client = api
                        if (visit != null && client != null) androidx.compose.runtime.key(visit) {
                            ArtistProfile(visit, client, liked, settings.hideExplicit, ::closeArtist,
                                play = { tracks, index -> playTracks(tracks, index, PlaySource.other()) },
                                more = { actionTrack = it }, related = ::openArtist,
                                radio = { startStation("artist:${it.id}", "волну по исполнителю") }) {
                                if (player.title.isNotBlank() && MiniPlayerState.hiddenId != player.mediaId)
                                    CompactPlayer(player, { showPlayer = true }, playback::togglePlayPause,
                                        playback::skipNext, playback::skipPrevious, settings.swipeMiniPlayer, settings.showMiniPlayerProgress)
                            }
                        }
                    }
                    key.startsWith("playlist:") -> {
                      val live = selectedPlaylist?.takeIf { "playlist:${it.id}" == key }
                      val shown = live ?: navMemory.playlist?.takeIf { "playlist:${it.id}" == key }
                      if (shown != null) screenStates.SaveableStateProvider(key) { PlaylistScreen(
                        playlist = shown.copy(title = (if (live != null) selectedCollectionTitle else navMemory.title) ?: shown.title),
                        tracks = if (live != null) selectedTracks else navMemory.tracks,
                        onUpload = if (api?.isOwnPlaylist(shown) == true) ({ pickAudio(shown) }) else null,
                        uploadBusy = transferBusy,
                        busy = busy,
                        compact = settings.compactLists,
                        listScalePercent = settings.listScalePercent,
                        listPageSize = settings.listPageSize,
                        swipeMiniPlayer = settings.swipeMiniPlayer,
                        showMiniPlayerProgress = settings.showMiniPlayerProgress,
                        player = player,
                        onBack = {
                            selectedPlaylist = null
                            selectedCollectionTitle = null
                        },
                        onPlay = { tracks, index -> playTracks(tracks, index, sourceFor(shown)) },
                        onMiniClick = { showPlayer = true },
                        onPlayPause = playback::togglePlayPause,
                        onNext = playback::skipNext,
                        onPrevious = playback::skipPrevious,
                        onTrackMore = { actionTrack = it },
                        onPlaylistMore = { actionPlaylist = it },
                        albumLiked = shown.id.removePrefix("album:") in likedAlbums.map { it.id },
                        onToggleAlbumLike = { toggleAlbumLike(shown) },
                        exportBusy = exportBusy,
                        onExportCsv = { share ->
                            val playlist = shown
                            exportCsv(listOf(playlist), selectedCollectionTitle ?: playlist.title, share)
                        },
                        offlineBusy = offlineBusy,
                        onSaveOffline = { saveOffline(shown) },
                    ) }
                    }

                    else -> screenStates.SaveableStateProvider("main") { MainShell(
                        haptics = settings.haptics,
                        navStyle = settings.navStyle,
                        tabHoldMenu = settings.tabHoldMenu,
                        onNavStyle = { updateSettings(settings.copy(navStyle = it)) },
                        tab = tab,
                        onTab = { tab = it },
                        player = player,
                        liked = liked,
                        likedAlbums = likedAlbums,
                        playlists = playlists,
                        wave = wave,
                        chart = chart,
                        searchResults = searchResults,
                        busy = busy,
                        librarySyncing = librarySyncing,
                        libraryLoadedCount = libraryLoadedCount,
                        message = message,
                        collectionMessage = collectionMessage,
                        compact = settings.compactLists,
                        listScalePercent = settings.listScalePercent,
                        listPageSize = settings.listPageSize,
                        showNavigationLabels = settings.showNavigationLabels,
                        swipeMiniPlayer = settings.swipeMiniPlayer,
                        showMiniPlayerProgress = settings.showMiniPlayerProgress,
                        account = account,
                        stats = statsSnapshot,
                        statsSource = listeningStats,
                        historyClient = api,
                        waveSubtitle = waveSettingsLabel(settings),
                        onWaveSettings = { showWaveSettings = true },
                        ariaWaveMode = ariaWaveMode,
                        ariaWaveTracks = visibleWave,
                        ariaWaveLoading = ariaWaveLoading,
                        ariaWaveReady = ariaWaveReady,
                        onBuildAriaWave = ::buildAriaWave,
                        onPlayAriaWave = { index ->
                            val seed = visibleWave.lastOrNull()?.id?.substringBefore(':')
                            if (ariaWaveMode == AriaWaveMode.INFINITY && online && account?.hasPlus != false && seed != null) {
                                playTracks(visibleWave, index, PlaySource.station("track:$seed"), isWave = true)
                            } else playTracks(visibleWave, index, PlaySource.other())
                        },
                        onPlayStatTracks = { list, index ->
                            playTracks(
                                list.map {
                                    YandexClient.Track(
                                        id = it.id, albumId = it.id.substringAfter(':', ""), title = it.title, artist = it.artist,
                                        album = "", durationMs = 0L, coverUrl = it.coverUrl, explicit = false, lyricsAvailable = false,
                                    )
                                },
                                index,
                                PlaySource.other(),
                            )
                        },
                        tabs = visibleTabs,
                        onImportCsv = ::pickCsv,
                        onUploadMusic = { uploadChooser = true },
                        homeSections = settings.homeSections,
                        update = availableUpdate,
                        updateProgress = updateProgress,
                        onUpdate = { availableUpdate?.let(::installUpdate) },
                        onDismissUpdate = { availableUpdate?.let(::dismissUpdate) },
                        onSettings = { showSettings = true },
                        onPlaylist = ::openPlaylist,
                        onOpenLiked = ::openLiked,
                        onSearch = { query, queryMode ->
                            if (queryMode == QueryMode.MIX) {
                                val prefix = "${account?.uid}/audio/"
                                val songs = liked + playlists.flatMap { it.tracks }
                                val clean = settings.hideExplicit
                                busy = true
                                scope.launch {
                                    try {
                                        val matches = withContext(Dispatchers.IO) {
                                            val analysis = waveHistory.all.entries.filter { it.key.startsWith(prefix) }
                                                .associate { it.key.removePrefix(prefix) to (it.value as? Int ?: 0) }
                                            smartMix(query, songs.filterNot { clean && it.explicit }, listeningStats.recentlyPlayedTrackIds(7),
                                                AudioCache.savedTrackIds(context), listeningStats.listeningWeights(), analysis)
                                        }
                                        searchResults = YandexClient.SearchResults(tracks = matches)
                                        if (matches.isEmpty()) toast("Нет подходящих песен. Попробуйте другой запрос")
                                    } finally { busy = false }
                                }
                                return@MainShell
                            }
                            if (queryMode == QueryMode.LYRICS) {
                                val repo = lyricsRepository ?: return@MainShell
                                busy = true
                                scope.launch {
                                    try {
                                        val known = liked + queue + selectedTracks + wave + chart + playlists.flatMap { it.tracks }
                                        val matches = repo.findLines(query, known).filterNot { settings.hideExplicit && it.explicit }
                                        searchResults = YandexClient.SearchResults(tracks = matches)
                                        if (matches.isEmpty()) toast("В сохранённых текстах совпадений нет")
                                    } finally { busy = false }
                                }
                                return@MainShell
                            }
                            val client = api ?: return@MainShell
                            busy = true
                            scope.launch {
                                client.search(query).fold(
                                    onSuccess = { searchResults = it },
                                    onFailure = { toast(it.message ?: "Поиск не удался") },
                                )
                                busy = false
                            }
                        },
                        onPlayLiked = { playTracks(liked, it, PlaySource.liked()) },
                        onPlayLibrary = { tracks, index -> playTracks(tracks, index, PlaySource.liked()) },
                        onPlayWave = { playTracks(wave, 0, PlaySource.wave(), isWave = true) },
                        onPlayChart = { playTracks(chart, it, PlaySource.chart()) },
                        onRefresh = ::refreshHome,
                        onPlaySearch = { playTracks(searchResults.tracks, it, PlaySource.search()) },
                        keepSearchHistory = settings.keepSearchHistory,
                        onMiniClick = { showPlayer = true },
                        onPlayPause = playback::togglePlayPause,
                        onNext = playback::skipNext,
                        onPrevious = playback::skipPrevious,
                        onTrackMore = { actionTrack = it },
                        onPlaylistMore = { actionPlaylist = it },
                        onAlbum = { album ->
                            selectedCollectionTitle = album.title
                            selectedPlaylist = YandexClient.Playlist(
                                id = "album:${album.id}", ownerUid = "", kind = "", uuid = "",
                                title = album.title, description = album.artist, coverUrl = album.coverUrl,
                                trackCount = album.trackCount, source = "",
                            )
                            selectedTracks = emptyList()
                            busy = true
                            scope.launch {
                                api?.albumTracks(album)?.fold(
                                    onSuccess = { selectedTracks = it },
                                    onFailure = { toast(it.message ?: "Не удалось открыть альбом") },
                                )
                                busy = false
                            }
                        },
                        onArtist = ::openArtist,
                    ) }
                    }
                    }
                }
            }
            importState?.let { state ->
                ImportDialog(
                    state = state,
                    onCancel = { importJob?.cancel(); importState = null },
                    onClose = { importState = null },
                    onCopyMissing = {
                        (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                            ?.setPrimaryClip(ClipData.newPlainText("Не найдено", state.missing.joinToString("\n")))
                        toast("Список скопирован")
                    },
                )
            }
            if (api != null && !showPlayer) {
                StatusBanner(
                    offline = !online,
                    noPlus = account?.hasPlus == false,
                    modifier = Modifier.align(Alignment.TopCenter),
                    onClick = { if (account?.hasPlus == false) plusNotice = true },
                )
            }
            AnalyticsConsent(settings, api != null && !plusNotice && !showSettings, showPlayer, showLyrics, showSettings)
            if (plusNotice) PlusNoticeDialog(
                onOpen = {
                    plusNotice = false
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://plus.yandex.ru")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
                onDismiss = { plusNotice = false },
            )
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = snackbarBottom),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
            ) {
                SnackbarHost(snackbar)
                if (transferBusy) TransferPanel(transferMessage, transferProgress) { transferControl?.cancel(); transferJob?.cancel() }
                if (offlineBusy) TransferPanel("Сохраняем для офлайна…", offlineProgress) { offlineJob?.cancel() }
                if (updateProgress != null) TransferPanel("Скачиваем обновление…", updateProgress) { updateControl?.cancel(); updateJob?.cancel() }
            }
        }
        if (uploadChooser) {
            UploadTargetSheet(
                playlists = playlists.filter { api?.isOwnPlaylist(it) == true },
                onPick = { uploadChooser = false; pickAudio(it) },
                onCreate = { title -> uploadChooser = false; createUploadPlaylist(title) },
                onDismiss = { uploadChooser = false },
            )
        }
        if (showWaveSettings) {
            WaveSettingsSheet(settings, onApply = { mood, diversity, language ->
                showWaveSettings = false
                applyWaveSettings(mood, diversity, language)
            }) { showWaveSettings = false }
        }
        if (artistChoices.isNotEmpty()) ArtistPicker(artistChoices, onSelect = { artist ->
            artistChoices = emptyList()
            openArtist(artist)
        }, onDismiss = { artistChoices = emptyList() })
        actionTrack?.let { track ->
            TrackActionsSheet(
                track = track,
                liked = track.id in likedIds,
                busy = transferBusy,
                onDismiss = { actionTrack = null },
                onPlayNext = {
                    changeQueue("Будет играть следующим") { playback.playNext(playable(track)) }
                    actionTrack = null
                },
                onAddToQueue = {
                    changeQueue("Добавлено в очередь") { playback.addToQueue(playable(track)) }
                    actionTrack = null
                },
                onCopyArtist = { copyArtist(track.artist); actionTrack = null },
                onArtist = { actionTrack = null; chooseArtist(track) },
                onToggleLike = { toggleLike(track); actionTrack = null },
                onDownload = { downloadTrack(track, false); actionTrack = null },
                onShareLink = { TrackTransfer.shareLink(context, track); actionTrack = null },
                    onShareFile = { downloadTrack(track, true); actionTrack = null },
                    onDownloadCover = { downloadCover(track); actionTrack = null },
                    onOpenCover = { TrackTransfer.openCover(context, track); actionTrack = null },
                    onTrackWave = { trackWave(track); actionTrack = null },
                    onArtistWave = if (track.artistId.isNotBlank()) ({ artistWave(track); actionTrack = null }) else null,
                    onDislike = { dislikeTrack(track); actionTrack = null },
            )
        }
        actionPlaylist?.let { playlist ->
            PlaylistActionsSheet(
                playlist = playlist,
                busy = busy || transferBusy,
                onDismiss = { actionPlaylist = null },
                onUpload = if (api?.isOwnPlaylist(playlist) == true) ({ actionPlaylist = null; pickAudio(playlist) }) else null,
                onOpen = {
                    actionPlaylist = null
                    if (selectedPlaylist?.id != playlist.id) openPlaylist(playlist)
                },
                onPlay = {
                    actionPlaylist = null
                    scope.launch {
                        val tracks = tracksFor(playlist)
                        if (tracks.isNotEmpty()) playTracks(tracks, 0, sourceFor(playlist)) else toast("В плейлисте нет доступных треков")
                    }
                },
                onDownload = {
                    actionPlaylist = null
                    if (!transferBusy) {
                        val control = ru.muz.net.TransferControl()
                        transferControl = control
                        transferBusy = true
                        transferProgress = 0f
                        transferMessage = "Скачиваем плейлист…"
                        transferJob = scope.launch {
                            try {
                                val client = api ?: return@launch
                                val tracks = tracksFor(playlist)
                                var saved = 0
                                tracks.forEachIndexed { index, track ->
                                    ensureActive()
                                    transferMessage = "Скачиваем плейлист: ${index + 1} из ${tracks.size}"
                                    TrackTransfer.download(context, client, track, false, control) { done, total ->
                                        transferProgress = (index + if (total > 0) done.toFloat() / total else 0f) / tracks.size.coerceAtLeast(1)
                                    }.onSuccess { saved++ }
                                    ensureActive()
                                }
                                toast("Сохранено ${saved} из ${tracks.size}")
                            } catch (error: kotlinx.coroutines.CancellationException) {
                                transferMessage = "Загрузка отменена"
                            } catch (error: Exception) {
                                toast(error.message ?: "Не удалось скачать плейлист")
                            } finally {
                                transferBusy = false
                                transferControl = null
                                transferProgress = null
                            }
                        }
                    }
                },
                onShare = { TrackTransfer.sharePlaylistLink(context, playlist); actionPlaylist = null },
                exportBusy = exportBusy,
                onExportCsv = { share ->
                    actionPlaylist = null
                    exportCsv(listOf(playlist), playlist.title, share)
                },
                offlineBusy = offlineBusy,
                onSaveOffline = {
                    actionPlaylist = null
                    saveOffline(playlist)
                },
            )
        }
    }
}

private class NavMemory {
    var artist: ArtistVisit? = null
    var playlist: YandexClient.Playlist? = null
    var title: String? = null
    var tracks: List<YandexClient.Track> = emptyList()
}

private fun describeUpload(context: android.content.Context, uri: android.net.Uri): ru.muz.yandex.UploadFile {
    val resolver = context.contentResolver
    var name = "track"
    var size = -1L
    resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
            if (!cursor.isNull(1)) size = cursor.getLong(1)
        }
    }
    val reported = resolver.getType(uri)
    if (!ru.muz.yandex.TrackUpload.accepts(name)) {
        val extension = when (reported?.lowercase()) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/aac" -> "aac"
            "audio/flac", "audio/x-flac" -> "flac"
            else -> null
        }
        if (extension != null) name = "$name.$extension"
    }
    return ru.muz.yandex.UploadFile(name, ru.muz.yandex.TrackUpload.mimeFor(name, reported), size) {
        resolver.openInputStream(uri) ?: error("Не удалось открыть файл")
    }
}

@androidx.annotation.RequiresApi(29)
private fun romanized(original: Lyrics): Lyrics = runCatching {
    val latin = android.icu.text.Transliterator.getInstance("Any-Latin")
    original.copy(lines = original.lines.map { line ->
        val words = line.words.map { word -> word.copy(text = latin.transliterate(word.text)) }
        line.copy(text = latin.transliterate(line.text), words = words)
    })
}.getOrDefault(original)
