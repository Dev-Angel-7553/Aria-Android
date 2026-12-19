package ru.muz.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.InsertLink
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.imageLoader
import androidx.compose.animation.animateColorAsState
import android.graphics.drawable.BitmapDrawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import ru.muz.lyrics.Lyrics
import ru.muz.lyrics.LyricsScreen
import ru.muz.lyrics.LyricsSettings
import ru.muz.player.PlayerState
import ru.muz.player.RepeatMode as PlayerRepeatMode
import ru.muz.player.formatDuration
import ru.muz.settings.AppSettings
import ru.muz.settings.LyricsAlignment
import ru.muz.settings.PlayerLayout
import ru.muz.yandex.YandexClient
import ru.muz.settings.PlayerAction
import androidx.compose.material3.LocalContentColor
import ru.muz.theme.ColorMath
import androidx.compose.ui.graphics.toArgb

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FullPlayerScreen(
    state: PlayerState,
    lyrics: Lyrics,
    lyricsLoading: Boolean,
    lyricsStatus: String,
    lyricsError: String,
    showLyrics: Boolean,
    settings: AppSettings,
    liked: Boolean,
    onBack: () -> Unit,
    onToggleView: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onLike: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onRetryLyrics: () -> Unit,
    queue: List<YandexClient.Track>,
    onRemoveQueueTrack: (Int) -> Unit,
    onMoveQueueTrack: (Int, Int) -> Unit,
    transferBusy: Boolean,
    transferMessage: String,
    onCopyTransferLog: () -> Unit = {},
    onQueueTrack: (Int) -> Unit,
    momentTrack: YandexClient.Track? = null,
    playMoment: (Moment) -> Unit = {},
    onDownload: () -> Unit,
    onDownloadCover: () -> Unit,
    onOpenCover: () -> Unit,
    onShareLink: () -> Unit,
    onShareFile: () -> Unit,
    onArtist: () -> Unit,
    onCopyArtist: () -> Unit,
    tools: PlayerTools = PlayerTools(),
) {
    val position by rememberPlaybackPosition(state)
    var moments by remember { mutableStateOf(false) }
    var loop by remember(state.mediaId) { mutableStateOf<Pair<Long, Long?>?>(null) }
    var editTrack by remember { mutableStateOf(false) }
    val extras = rememberTrackExtras(state.mediaId, editTrack) { editTrack = false }
    val playerTools = tools.copy(onMoments = { moments = true }, onExtras = { editTrack = true })
    val end = loop?.second
    if (end != null && state.isPlaying) {
        LaunchedEffect(end, state.mediaId, loop?.first) {
            androidx.compose.runtime.snapshotFlow { position >= end }.collect { reached ->
                if (reached) loop?.first?.let(onSeek)
            }
        }
    }
    if (moments) MomentsSheet(momentTrack, { position }, loop, { loop = it }, {
        loop = null
        moments = false
        playMoment(it)
    }) { moments = false }
    var quoteStart by remember(state.mediaId) { mutableStateOf<Int?>(null) }
    var pendingQuote by remember(state.mediaId) { mutableStateOf(false) }
    LaunchedEffect(pendingQuote, lyrics) {
        if (pendingQuote && lyrics.lines.isNotEmpty()) {
            pendingQuote = false
            quoteStart = lyrics.activeIndexAt(position).coerceAtLeast(0)
        }
    }
    val onQuote = {
        if (lyrics.lines.isNotEmpty()) {
            quoteStart = lyrics.activeIndexAt(position).coerceAtLeast(0)
        } else {
            pendingQuote = true
            if (!showLyrics) onToggleView()
        }
    }
    val reduceMotion = LocalReduceMotion.current || settings.nightPlayer || !settings.animatePlayerTransitions
    var showQueue by remember { mutableStateOf(false) }
    var playerDrag by remember(state.mediaId) { mutableFloatStateOf(0f) }
    val dragDp = with(androidx.compose.ui.platform.LocalDensity.current) { playerDrag.toDp().value }
    val playerOffset by animateDpAsState(
        targetValue = (if (reduceMotion) 0f else dragDp * 0.42f).coerceIn(-34f, 34f).dp,
        animationSpec = followFinger(playerDrag != 0f),
        label = "full-player-swipe",
    )
    val playerSwipeModifier = if (settings.fullPlayerSwipe && !showLyrics) {
        Modifier.pointerInput(state.mediaId, showLyrics) {
            val velocity = androidx.compose.ui.input.pointer.util.VelocityTracker()
            val threshold = 52.dp.toPx()
            val flick = 650.dp.toPx()
            detectHorizontalDragGestures(
                onDragStart = { velocity.resetTracking(); playerDrag = 0f },
                onHorizontalDrag = { change, amount ->
                    velocity.addPosition(change.uptimeMillis, change.position)
                    change.consume()
                    playerDrag += amount
                },
                onDragEnd = {
                    val speed = velocity.calculateVelocity().x
                    when {
                        playerDrag < -threshold || (playerDrag < -threshold / 3 && speed < -flick) -> onNext()
                        playerDrag > threshold || (playerDrag > threshold / 3 && speed > flick) -> onPrevious()
                    }
                    playerDrag = 0f
                },
                onDragCancel = { playerDrag = 0f },
            )
        }
    } else Modifier
    val context = LocalContext.current
    val searchLyricsOnline = {
        val query = "${state.artist} ${state.title} текст песни lyrics"
        val uri = android.net.Uri.parse("https://www.google.com/search").buildUpon().appendQueryParameter("q", query).build()
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
        Unit
    }
    var coverTint by remember(state.coverUrl) { mutableStateOf(fallbackCoverTint(state.coverUrl)) }
    LaunchedEffect(state.coverUrl) {
        val url = state.coverUrl ?: return@LaunchedEffect
        coverTint = coverTintOf(context, url)
    }
    val animatedTint by animateColorAsState(coverTint, tween(playerTransitionDuration(400)), label = "cover-tint")
    val backdrop = if (LocalHighContrast.current) Modifier.background(AppBackground) else if (settings.coverColorBackground || settings.playerBlurBackground) {
        Modifier.background(
            Brush.verticalGradient(
                listOf(
                    animatedTint.copy(alpha = if (settings.coverColorBackground) 0.28f else 0.13f),
                    AppBackground,
                    AppBackground,
                ),
            ),
        )
    } else Modifier.background(AppBackground)

    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val like = {
        if (settings.haptics) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        onLike()
    }
    val modern = settings.lyricsModern
    var touches by remember { mutableStateOf(0) }
    var dockVisible by remember { mutableStateOf(true) }
    LaunchedEffect(touches, state.isPlaying, showLyrics, settings.lyricsAutoHide, modern) {
        dockVisible = true
        if (showLyrics && modern && settings.lyricsAutoHide && state.isPlaying) {
            kotlinx.coroutines.delay(3_500)
            dockVisible = false
        }
    }
    var lyricsMenu by remember { mutableStateOf(false) }
    var menuSleep by remember { mutableStateOf(false) }
    var menuSpeed by remember { mutableStateOf(false) }
    var menuSound by remember { mutableStateOf(false) }
    val sleepLabel = rememberSleepLabel(tools.sleepEndsAt)
    val glassStyle = !settings.nightPlayer && LocalAppStyle.current == ru.muz.settings.AppStyle.GLASS
    val playerGlass = rememberGlassBackdrop()
    val glassDock = if (glassStyle && modern) playerGlass else null
    var dockHeightPx by remember { mutableStateOf(0) }
    val dockHeight = with(androidx.compose.ui.platform.LocalDensity.current) { dockHeightPx.toDp() }
    val minimal = settings.appStyle == ru.muz.settings.AppStyle.MINIMAL
    val oled = settings.nightPlayer || settings.themeMode == ru.muz.settings.ThemeMode.AMOLED
    val lyricsInset by animateDpAsState(
        if (showLyrics && dockVisible) dockHeight else 0.dp,
        tween(playerTransitionDuration(250)), label = "lyrics-dock-space",
    )
    val coverBackground = !LocalHighContrast.current && settings.coverColorBackground && !minimal && !oled
    val useCoverPalette = !minimal && settings.coverAccent && state.coverUrl != null && !LocalHighContrast.current
    val baseScheme = MaterialTheme.colorScheme
    val playerScheme = remember(animatedTint, baseScheme, useCoverPalette, settings.nightPlayer, oled) {
        if (settings.nightPlayer) return@remember androidx.compose.material3.darkColorScheme(
            background = Color.Black, surface = Color.Black, primary = Color(0xFFFFBD88),
            onPrimary = Color(0xFF371D09), surfaceContainerHigh = Color(0xFF141110),
            surfaceContainerHighest = Color(0xFF1E1916),
        )
        if (useCoverPalette) {
            val palette = staticScheme(animatedTint.toArgb(), androidx.core.graphics.ColorUtils.calculateLuminance(baseScheme.background.toArgb()) < 0.5)
            if (oled) baseScheme.copy(primary = palette.primary, onPrimary = palette.onPrimary) else palette
        }
        else baseScheme
    }
    MaterialTheme(colorScheme = playerScheme) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalClip provides if (reduceMotion || showLyrics || !settings.animatePlayerTransitions) null else extras.clip,
        LocalReduceMotion provides (LocalReduceMotion.current || settings.nightPlayer),
        LocalPlayerTransitions provides (LocalPlayerTransitions.current && !settings.nightPlayer),
        LocalPlayerAccent provides if (useCoverPalette) playerScheme.primary else null,
        LocalOnPlayerAccent provides if (useCoverPalette) playerScheme.onPrimary else null,
    ) {
      Box(Modifier.fillMaxSize()) {
      Box(Modifier.fillMaxSize().glassSource(glassDock)
          .then(if (coverBackground) Modifier else if (oled || minimal) Modifier.background(playerScheme.background) else backdrop)) {
        if (settings.deck == ru.muz.settings.Deck.IMMERSIVE && !settings.nightPlayer && !LocalHighContrast.current) {
            Artwork(state.coverUrl, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.35f; scaleY = 1.35f }, 0.dp)
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(playerScheme.background.copy(alpha = 0.63f), playerScheme.background.copy(alpha = if (showLyrics) 0.88f else 0.46f), playerScheme.background))))
        } else if (coverBackground) {
            MovingCoverBackground(
                animatedTint,
                playing = state.isPlaying,
                strength = when { glassStyle -> 0.72f; settings.appStyle == ru.muz.settings.AppStyle.MATERIAL_YOU -> 0.42f; else -> 0.62f },
                pulse = if (settings.pulseBackground && state.isPlaying) settings.pulseStrength / 100f else 0f,
            )
        }
      }
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .offset(x = playerOffset).graphicsLayer {
                alpha = if (reduceMotion) 1f else 1f - (abs(dragDp) / 620f).coerceIn(0f, 0.14f)
            }.then(playerSwipeModifier)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Press) touches++
                    }
                }
            },
        ) {
            val lyricsPages: @Composable (Modifier) -> Unit = { pageModifier ->
                val lyricsPage = when {
                    lyricsLoading -> 0
                    lyricsError.isNotBlank() -> 1
                    lyrics.lines.isEmpty() -> 2
                    else -> 3
                }
                Column(pageModifier) {
                    if (extras.translation != null || extras.backing != null) {
                        ExtraVocals(extras, (position + settings.lyricsOffsetMs).coerceAtLeast(0))
                    }
                    PlayerCrossfade(lyricsPage, Modifier.weight(1f)) { page ->
                        Column(Modifier.fillMaxSize()) {
                            when {
                                page == 0 -> LyricsLoading(lyricsStatus, Modifier.weight(1f))
                                page == 1 -> LyricsError(lyricsError, onRetryLyrics, onToggleView, searchLyricsOnline, Modifier.weight(1f))
                                page == 2 -> LyricsEmpty(
                                    onRetry = onRetryLyrics,
                                    onOpenPlayer = onToggleView,
                                    onSearchOnline = searchLyricsOnline,
                                    modifier = Modifier.weight(1f),
                                )
                                else -> LyricsScreen(
                                    lyrics = lyrics,
                                    positionMs = (position + settings.lyricsOffsetMs).coerceAtLeast(0),
                                    discontinuity = state.discontinuity,
                                    onSeek = { onSeek((it - settings.lyricsOffsetMs).coerceAtLeast(0)) },
                                    onLongPressLine = { quoteStart = it },
                                    settings = lyricsSettingsFor(settings),
                                    modifier = Modifier.weight(1f),
                                    background = Color.Transparent,
                                )
                            }
                        }
                    }
                }
            }
            if (modern) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !showLyrics || dockVisible, enter = revealIn(), exit = revealOut(),
                ) {
                    UnifiedPlayerHeader(
                        lyrics = showLyrics,
                        sleepLabel = sleepLabel,
                        onBack = onBack,
                        onMore = { lyricsMenu = true },
                        onCancelSleep = { tools.onSleep(0) },
                    )
                }
                PlayerPage(showLyrics, Modifier.weight(1f)) { lyricsVisible ->
                    if (lyricsVisible) {
                        Column(Modifier.fillMaxSize()) {
                            androidx.compose.animation.AnimatedVisibility(dockVisible, enter = revealIn(), exit = revealOut()) {
                                LyricsTrackStrip(state, liked, onCover = onToggleView, onArtist = onArtist, onLike = like)
                            }
                            lyricsPages(Modifier.weight(1f).fillMaxWidth().padding(bottom = lyricsInset))
                        }
                    } else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = dockHeight + 8.dp)) {
                        val scrollable = maxHeight < 360.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
                        Column(
                            Modifier.fillMaxSize().then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                                .padding(horizontal = 20.dp),
                        ) {
                            if (settings.privateSession) {
                                Text(
                                    "Приватный режим: прослушивания не отправляются в музыкальные профили",
                                    color = SoftText,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                                )
                            }
                            val details: @Composable () -> Unit = {
                                PlayerDetails(
                                    state, liked, onPlayPause, onPrevious, onNext, onSeek, like, onShuffle, onRepeat,
                                    { showQueue = true }, transferBusy, transferMessage, onCopyTransferLog, onDownload, onDownloadCover, onOpenCover,
                                    onShareLink, onShareFile, onArtist, onCopyArtist, playerTools, onQuote,
                                    compact = true,
                                )
                            }
                            if (settings.playerLayout == PlayerLayout.CONTROLS_FIRST) details()
                            PlayerArtwork(
                                settingsSwipe = settings.fullPlayerSwipe,
                                state = state, artworkPercent = settings.playerArtworkPercent,
                                onSwipeUp = { showQueue = true }, onSwipeDown = onBack,
                                modifier = if (scrollable) Modifier.height(180.dp) else Modifier.weight(1f),
                                onDoubleTap = if (settings.doubleTapLike) ({
                                    when (settings.doubleTapAction) {
                                        ru.muz.settings.DoubleTapAction.LIKE -> if (!liked) like()
                                        ru.muz.settings.DoubleTapAction.PLAY_PAUSE -> onPlayPause()
                                        ru.muz.settings.DoubleTapAction.NEXT -> onNext()
                                    }
                                }) else null,
                                showHeart = settings.doubleTapAction == ru.muz.settings.DoubleTapAction.LIKE,
                            )
                            if (settings.playerLayout == PlayerLayout.COVER_FIRST) details()
                        }
                    }
                }
            } else {
                PlayerHeader(showLyrics, state, onBack, onToggleView, onArtist, sleepLabel) { tools.onSleep(0) }
                PlayerPage(showLyrics, Modifier.weight(1f)) { lyricsVisible ->
                    Column(Modifier.fillMaxSize()) {
                        if (lyricsVisible) {
                            lyricsPages(Modifier.weight(1f).fillMaxWidth())
                            LyricsDock(
                                state = state,
                                liked = liked,
                                swipeEnabled = settings.swipeMiniPlayer,
                                onPlayPause = onPlayPause,
                                onPrevious = onPrevious,
                                onNext = onNext,
                                onSeek = onSeek,
                                onLike = like,
                                onQueue = { showQueue = true },
                                onDismiss = onBack,
                            )
                        } else {
                            StandardPlayer(
                                state, liked, onPlayPause, onPrevious, onNext, onSeek, like, onShuffle, onRepeat,
                                onQueue = { showQueue = true },
                                transferBusy = transferBusy,
                                transferMessage = transferMessage,
                                onCopyTransferLog = onCopyTransferLog,
                                onDownload = onDownload,
                                onDownloadCover = onDownloadCover,
                                onOpenCover = onOpenCover,
                                onShareLink = onShareLink,
                                onShareFile = onShareFile,
                                onArtist = onArtist,
                                onCopyArtist = onCopyArtist,
                                tools = playerTools,
                                onQuote = onQuote,
                                artworkPercent = settings.playerArtworkPercent,
                                layout = settings.playerLayout,
                                onDismiss = onBack,
                                gesturesEnabled = settings.fullPlayerSwipe,
                                doubleTapLike = settings.doubleTapLike,
                                doubleTapAction = settings.doubleTapAction,
                                privateLabel = if (settings.privateSession) "Приватно" else "",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
        if (modern) {
            DockOverlay(
                visible = !showLyrics || dockVisible,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Press) touches++
                        }
                    }
                },
                onShow = { touches++ },
                scrim = glassStyle && showLyrics,
            ) {
                Box(Modifier.onSizeChanged { if (it.height > 0) dockHeightPx = it.height }) {
                    ModernLyricsDock(
                        state = state,
                        label = if (settings.privateSession) "Приватно" else "",
                        onPlayPause = onPlayPause,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onSeek = onSeek,
                        lyricsActive = showLyrics,
                        onLyrics = { if (!showLyrics) onToggleView() },
                        onCover = { if (showLyrics) onToggleView() },
                        onQueue = { showQueue = true },
                        onShuffle = onShuffle,
                        onRepeat = onRepeat,
                        accentControls = settings.accentControls,
                        backdrop = if (glassStyle) playerGlass else null,
                    )
                }
            }
        }
      }
    }
    if (lyricsMenu) {
        AriaSheet(onDismissRequest = { lyricsMenu = false }) {
          Column(Modifier.verticalScroll(rememberScrollState())) {
            PlayerSheetAction(Icons.Rounded.Image, "Обложка и управление") { lyricsMenu = false; onToggleView() }
            PlayerSheetAction(PlayerAction.EXTRAS.icon(), "Оформление трека") { lyricsMenu = false; editTrack = true }
            PlayerSheetAction(PlayerAction.MOMENTS.icon(), "Моменты") { lyricsMenu = false; moments = true }
            PlayerSheetAction(Icons.Rounded.QueueMusic, "Очередь") { lyricsMenu = false; showQueue = true }
            PlayerSheetAction(Icons.Rounded.FormatQuote, "Карточка с цитатой") { lyricsMenu = false; onQuote() }
            PlayerSheetAction(Icons.Rounded.Bedtime, if (sleepLabel != null) "Таймер сна: $sleepLabel" else "Таймер сна") { lyricsMenu = false; menuSleep = true }
            PlayerSheetAction(Icons.Rounded.Speed, "Скорость") { lyricsMenu = false; menuSpeed = true }
            PlayerSheetAction(PlayerAction.SOUND.icon(), "Звук и эквалайзер") { lyricsMenu = false; menuSound = true }
            PlayerSheetAction(PlayerAction.DOWNLOAD.icon(), "Скачать трек") { lyricsMenu = false; onDownload() }
            PlayerSheetAction(PlayerAction.SAVE_COVER.icon(), "Сохранить обложку") { lyricsMenu = false; onDownloadCover() }
            PlayerSheetAction(PlayerAction.OPEN_COVER.icon(), "Открыть обложку") { lyricsMenu = false; onOpenCover() }
            PlayerSheetAction(PlayerAction.SHARE_FILE.icon(), "Отправить аудиофайл") { lyricsMenu = false; onShareFile() }
            PlayerSheetAction(PlayerAction.COPY_ARTIST.icon(), "Копировать исполнителей") { lyricsMenu = false; onCopyArtist() }
            PlayerSheetAction(Icons.Rounded.InsertLink, "Поделиться ссылкой") { lyricsMenu = false; onShareLink() }
            PlayerSheetAction(PlayerAction.TRACK_WAVE.icon(), "Волна по треку") { lyricsMenu = false; tools.onTrackWave() }
            PlayerSheetAction(PlayerAction.DISLIKE.icon(), "Не рекомендовать") { lyricsMenu = false; tools.onDislike() }
            PlayerSheetAction(PlayerAction.PRIVATE.icon(), if (tools.privateSession) "Выключить приватный режим" else "Приватный режим") { lyricsMenu = false; tools.onPrivate(!tools.privateSession) }
            PlayerSheetAction(Icons.Rounded.Person, "К исполнителю") { lyricsMenu = false; onArtist() }
            androidx.compose.foundation.layout.Spacer(Modifier.height(24.dp))
          }
        }
    }
    if (menuSleep) SleepTimerSheet(tools.sleepEndsAt, tools.onSleep) { menuSleep = false }
    if (menuSound && tools.sound != null) SoundSheet(tools.sound, tools.onSound) { menuSound = false }
    if (menuSpeed) SpeedSheet(state.playbackSpeed, tools.skipSilence, tools.onSpeed, tools.onSkipSilence, tools.speedChangesPitch, tools.onSpeedChangesPitch) { menuSpeed = false }
    quoteStart?.let { start ->
        QuoteEditor(
            lines = lyrics.lines,
            initial = start,
            title = state.title,
            artist = state.artist,
            coverUrl = state.coverUrl,
            music = QuoteMusic(
                link = tools.trackLink,
                resolveAudio = tools.resolveAudio,
                durationMs = state.durationMs,
                positionMs = state.positionMs,
                offsetMs = settings.lyricsOffsetMs,
                synced = lyrics.synced,
            ),
            onDismiss = { quoteStart = null },
        )
    }
    if (showQueue) {
        AriaSheet(onDismissRequest = { showQueue = false }) {
            Text(
                "Очередь · ${queue.size}",
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            val currentIndex = state.queueIndex.coerceAtLeast(0)
            val queueState = androidx.compose.foundation.lazy.rememberLazyListState(
                initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0),
            )
            var queryText by remember { mutableStateOf("") }
            var queueSort by remember { mutableStateOf(QueueSort.ORDER) }
            val entries = remember(queue, queryText, queueSort) { queueView(queue, queryText, queueSort) }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.OutlinedTextField(
                    value = queryText,
                    onValueChange = { queryText = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Поиск по очереди", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    shape = RoundedCornerShape(28.dp),
                )
                androidx.compose.material3.TextButton(onClick = { queueSort = queueSort.next() }) { Text(queueSort.label) }
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), state = queueState) {
                itemsIndexed(entries, key = { _, entry -> "${entry.index}:${entry.track.id}" }) { _, entry ->
                    val index = entry.index
                    val track = entry.track
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (index == state.queueIndex) Accent.copy(alpha = 0.13f) else Color.Transparent)
                            .clickable {
                            onQueueTrack(index)
                            showQueue = false
                        }.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(track.coverUrl, Modifier.size(48.dp), 9.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(
                                track.title,
                                color = if (index == state.queueIndex) Accent else MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(track.artist, color = SoftText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (index == state.queueIndex) {
                            NowPlayingBars(state.isPlaying, Modifier.size(width = 18.dp, height = 16.dp))
                        } else {
                            Text(formatDuration(track.durationMs), color = SoftText, fontSize = 12.sp, maxLines = 1)
                        }
                        var actions by remember(index, track.id) { mutableStateOf(false) }
                        Box {
                            androidx.compose.material3.IconButton(onClick = { actions = true }) {
                                Icon(Icons.Rounded.MoreHoriz, "Действия с треком")
                            }
                            androidx.compose.material3.DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Выше в очереди") }, enabled = index > 0,
                                    onClick = { actions = false; onMoveQueueTrack(index, index - 1) },
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Ниже в очереди") }, enabled = index < queue.lastIndex,
                                    onClick = { actions = false; onMoveQueueTrack(index, index + 1) },
                                )
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Удалить из очереди") },
                                    onClick = { actions = false; onRemoveQueueTrack(index) })
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun PlayerHeader(
    showLyrics: Boolean,
    state: PlayerState,
    onBack: () -> Unit,
    onToggleView: () -> Unit,
    onArtist: () -> Unit,
    sleepLabel: String?,
    onCancelSleep: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Свернуть") }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (showLyrics) "Текст песни" else "Сейчас играет", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sleepLabel != null) {
                SleepBadge(sleepLabel, onCancelSleep)
            } else if (showLyrics) {
                Text(
                    listOf(state.artist, state.title).filter { it.isNotBlank() }.joinToString(" — "),
                    color = SoftText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onArtist),
                )
            }
        }
        IconButton(onClick = onToggleView) {
            Icon(
                if (showLyrics) Icons.Rounded.Headphones else Icons.Rounded.Lyrics,
                if (showLyrics) "Показать плеер" else "Показать текст песни",
            )
        }
    }
}


@Composable
private fun LyricsLoading(status: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MuzLoadingIndicator(Modifier.size(52.dp))
            Text(
                status.ifBlank { "Проверяем Яндекс Музыку…" },
                color = SoftText,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 18.dp, start = 30.dp, end = 30.dp),
            )
        }
    }
}

@Composable
private fun LyricsError(
    message: String,
    onRetry: () -> Unit,
    onOpenPlayer: () -> Unit,
    onSearchOnline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(horizontal = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(message, color = SoftText, textAlign = TextAlign.Center)
            LyricsFallbackActions(onRetry, onOpenPlayer, onSearchOnline, Modifier.padding(top = 18.dp))
        }
    }
}

@Composable
private fun LyricsEmpty(onRetry: () -> Unit, onOpenPlayer: () -> Unit, onSearchOnline: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            NoLyricsArt()
            Text("Текст не найден", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(top = 12.dp))
            Text(
                "В доступных источниках текст не найден. Можно повторить поиск или открыть результаты в браузере.",
                color = SoftText,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
            LyricsFallbackActions(onRetry, onOpenPlayer, onSearchOnline, Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
private fun LyricsDock(
    state: PlayerState,
    liked: Boolean,
    swipeEnabled: Boolean,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onLike: () -> Unit,
    onQueue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    var drag by remember(state.mediaId) { mutableFloatStateOf(0f) }
    var verticalDrag by remember(state.mediaId) { mutableFloatStateOf(0f) }
    val dockOffset by animateDpAsState(
        targetValue = (if (reduceMotion) 0f else drag / 5f).coerceIn(-30f, 30f).dp,
        animationSpec = followFinger(drag != 0f),
        label = "lyrics-dock-swipe",
    )
    val dockVerticalOffset by animateDpAsState(
        targetValue = (if (reduceMotion) 0f else verticalDrag / 5f).coerceIn(-26f, 26f).dp,
        animationSpec = followFinger(verticalDrag != 0f),
        label = "lyrics-dock-vertical-swipe",
    )
    val swipe = if (swipeEnabled) {
        Modifier.pointerInput(state.mediaId) {
            detectDragGestures(
                onDragStart = { drag = 0f; verticalDrag = 0f },
                onDrag = { change, amount ->
                    change.consume()
                    drag += amount.x
                    verticalDrag += amount.y
                },
                onDragEnd = {
                    if (abs(drag) >= abs(verticalDrag)) {
                        when {
                            drag < -72f -> onNext()
                            drag > 72f -> onPrevious()
                        }
                    } else {
                        when {
                            verticalDrag < -90f -> onQueue()
                            verticalDrag > 90f -> onDismiss()
                        }
                    }
                    drag = 0f
                    verticalDrag = 0f
                },
                onDragCancel = { drag = 0f; verticalDrag = 0f },
            )
        }
    } else Modifier
    Column(
        Modifier.fillMaxWidth().offset(x = dockOffset, y = dockVerticalOffset).graphicsLayer {
            alpha = if (reduceMotion) 1f else 1f - (maxOf(abs(drag), abs(verticalDrag)) / 700f).coerceIn(0f, 0.16f)
            scaleX = if (reduceMotion) 1f else 1f - (maxOf(abs(drag), abs(verticalDrag)) / 7000f).coerceIn(0f, 0.035f)
            scaleY = scaleX
        }.then(swipe)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PlayerCrossfade(state.coverUrl, Modifier.size(50.dp)) { url -> Artwork(url, Modifier.fillMaxSize(), 9.dp) }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(state.title, modifier = Modifier.trackMarquee(), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(state.artist, color = SoftText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onLike) {
                Icon(
                    if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    "Нравится",
                    tint = if (liked) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Accent).clickable(onClick = onPlayPause),
                contentAlignment = Alignment.Center,
            ) {
                PlaybackIcon(state, Modifier.size(26.dp), MaterialTheme.colorScheme.onPrimary)
            }
        }
        PlaybackTimeline(state, onSeek)
    }
}

@Composable
private fun StandardPlayer(
    state: PlayerState,
    liked: Boolean,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onLike: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onQueue: () -> Unit,
    transferBusy: Boolean,
    transferMessage: String,
    onCopyTransferLog: () -> Unit,
    onDownload: () -> Unit,
    onDownloadCover: () -> Unit,
    onOpenCover: () -> Unit,
    onShareLink: () -> Unit,
    onShareFile: () -> Unit,
    onArtist: () -> Unit,
    onCopyArtist: () -> Unit,
    tools: PlayerTools,
    onQuote: () -> Unit,
    artworkPercent: Int,
    layout: PlayerLayout,
    onDismiss: () -> Unit,
    gesturesEnabled: Boolean,
    doubleTapLike: Boolean = true,
    doubleTapAction: ru.muz.settings.DoubleTapAction = ru.muz.settings.DoubleTapAction.LIKE,
    privateLabel: String = "",
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val scrollable = maxHeight < 500.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
        Column(Modifier.fillMaxSize().then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 20.dp)) {
            val artworkModifier = if (scrollable) Modifier.height(160.dp) else Modifier.weight(1f)
            if (privateLabel.isNotBlank()) {
                Text(
                    "Приватный режим: прослушивания не отправляются в музыкальные профили",
                    color = SoftText,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                )
            }
            if (layout == PlayerLayout.COVER_FIRST) {
                PlayerArtwork(
                    settingsSwipe = gesturesEnabled,
                    state = state, artworkPercent = artworkPercent,
                    onSwipeUp = onQueue, onSwipeDown = onDismiss, modifier = artworkModifier,
                    onDoubleTap = if (doubleTapLike) ({
                        when (doubleTapAction) {
                            ru.muz.settings.DoubleTapAction.LIKE -> if (!liked) onLike()
                            ru.muz.settings.DoubleTapAction.PLAY_PAUSE -> onPlayPause()
                            ru.muz.settings.DoubleTapAction.NEXT -> onNext()
                        }
                    }) else null,
                    showHeart = doubleTapAction == ru.muz.settings.DoubleTapAction.LIKE,
                )
            }
                PlayerDetails(
                state, liked, onPlayPause, onPrevious, onNext, onSeek, onLike, onShuffle, onRepeat,
                onQueue, transferBusy, transferMessage, onCopyTransferLog, onDownload, onDownloadCover, onOpenCover, onShareLink, onShareFile, onArtist, onCopyArtist,
                tools, onQuote,
            )
            if (layout == PlayerLayout.CONTROLS_FIRST) {
                PlayerArtwork(
                    settingsSwipe = gesturesEnabled,
                    state = state, artworkPercent = artworkPercent,
                    onSwipeUp = onQueue, onSwipeDown = onDismiss, modifier = artworkModifier,
                    onDoubleTap = if (doubleTapLike) ({
                        when (doubleTapAction) {
                            ru.muz.settings.DoubleTapAction.LIKE -> if (!liked) onLike()
                            ru.muz.settings.DoubleTapAction.PLAY_PAUSE -> onPlayPause()
                            ru.muz.settings.DoubleTapAction.NEXT -> onNext()
                        }
                    }) else null,
                    showHeart = doubleTapAction == ru.muz.settings.DoubleTapAction.LIKE,
                )
            }
        }
    }
}


@Composable
private fun PlayerArtwork(
    state: PlayerState,
    artworkPercent: Int,
    settingsSwipe: Boolean,
    onSwipeUp: () -> Unit,
    onSwipeDown: () -> Unit,
    modifier: Modifier = Modifier,
    onDoubleTap: (() -> Unit)? = null,
    showHeart: Boolean = true,
) {
    val reduceMotion = LocalReduceMotion.current
    val artworkScale by androidx.compose.animation.core.animateFloatAsState(
        if (state.isPlaying || state.playWhenReady) 1f else 0.955f,
        tween(playerTransitionDuration(420), easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "artwork-playback-scale",
    )
    var verticalDrag by remember(state.mediaId) { mutableFloatStateOf(0f) }
    var hearts by remember { mutableStateOf(0) }
    val heart = remember { androidx.compose.animation.core.Animatable(0f) }
    val heartDuration = playerTransitionDuration(700)
    LaunchedEffect(hearts) {
        if (hearts == 0) return@LaunchedEffect
        heart.snapTo(0f)
        heart.animateTo(1f, tween(heartDuration))
    }
    val doubleTap = if (onDoubleTap != null) {
        Modifier.pointerInput(state.mediaId) {
            detectTapGestures(onDoubleTap = {
                if (showHeart) hearts++
                onDoubleTap()
            })
        }
    } else Modifier
    val artworkOffset by animateDpAsState(
        targetValue = (if (reduceMotion) 0f else verticalDrag / 5f).coerceIn(-34f, 34f).dp,
        animationSpec = followFinger(verticalDrag != 0f),
        label = "artwork-vertical-swipe",
    )
    val gesture = if (settingsSwipe) {
        Modifier.pointerInput(state.mediaId) {
            detectVerticalDragGestures(
                onDragStart = { verticalDrag = 0f },
                onVerticalDrag = { change, amount -> change.consume(); verticalDrag += amount },
                onDragEnd = {
                    when {
                        verticalDrag < -48.dp.toPx() -> onSwipeUp()
                        verticalDrag > 48.dp.toPx() -> onSwipeDown()
                    }
                    verticalDrag = 0f
                },
                onDragCancel = { verticalDrag = 0f },
            )
        }
    } else Modifier
    val radius = when (LocalAppStyle.current) {
        ru.muz.settings.AppStyle.GLASS -> 32.dp
        ru.muz.settings.AppStyle.MATERIAL_YOU -> 44.dp
        ru.muz.settings.AppStyle.MINIMAL -> 6.dp
        else -> 26.dp
    }
    val drift = LocalPlayerDesign.current.driftArtwork && state.isPlaying && !reduceMotion && LocalPlayerTransitions.current
    val zoom = if (drift) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "artwork-drift")
        transition.animateFloat(1f, 1.075f, androidx.compose.animation.core.infiniteRepeatable(
            tween(animationDuration(9000)), androidx.compose.animation.core.RepeatMode.Reverse), label = "artwork-zoom")
    } else null
    val corner = radius * LocalArtworkCornerScale.current * LocalCornerRadiusScale.current
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.fillMaxWidth().offset(y = artworkOffset).graphicsLayer {
            alpha = if (reduceMotion) 1f else 1f - (abs(verticalDrag) / 850f).coerceIn(0f, 0.16f)
            scaleX = if (reduceMotion) 1f else 1f - (abs(verticalDrag) / 6000f).coerceIn(0f, 0.035f)
            scaleY = scaleX
        }.then(gesture),
        contentAlignment = Alignment.Center,
    ) {
        val wanted = maxWidth * (artworkPercent / 110f).coerceIn(0.63f, 1f)
        val side = if (maxHeight.value.isFinite() && maxHeight > 0.dp) minOf(wanted, maxHeight - 12.dp).coerceAtLeast(96.dp) else wanted
        PlayerCrossfade(state.coverUrl,
            Modifier.size(side).playerArtworkTransition(state.mediaId, state.coverUrl).then(doubleTap),
        ) { url ->
          val deck = LocalPlayerDesign.current.deck
          if (deck == ru.muz.settings.Deck.VINYL || deck == ru.muz.settings.Deck.TAPE) {
              RecordDeck(deck, state, url)
          } else Box(Modifier.fillMaxSize().graphicsLayer {
            scaleX = artworkScale; scaleY = artworkScale
            shadowElevation = 18.dp.toPx()
            shape = RoundedCornerShape(corner)
            clip = true
        }) {
            Artwork(url, Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom?.value ?: 1f
                scaleY = scaleX
            }, 0.dp)
            LocalClip.current?.let { clip ->
                if (url == state.coverUrl) androidx.compose.runtime.key(clip, state.mediaId) {
                    CoverLoop(clip, state.isPlaying)
                }
            }
        } }
        if (heart.value in 0.001f..0.999f) {
            val k = heart.value
            androidx.compose.foundation.Canvas(Modifier.size(176.dp)) {
                repeat(10) { i ->
                    val angle = i * kotlin.math.PI / 5
                    val distance = size.minDimension * (0.23f + 0.25f * k)
                    drawCircle(Color.White.copy(alpha = 1f - k), (2f + i % 3).dp.toPx() * (1f - k),
                        center + androidx.compose.ui.geometry.Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat()) * distance)
                }
            }
            Icon(
                Icons.Rounded.Favorite,
                null,
                tint = Color.White.copy(alpha = (1f - k) * 0.95f),
                modifier = Modifier.size(110.dp).graphicsLayer {
                    val sc = 0.6f + 0.6f * kotlin.math.sin(k * kotlin.math.PI.toFloat() * 0.6f)
                    scaleX = sc
                    scaleY = sc
                },
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = state.isBuffering,
            enter = androidx.compose.animation.fadeIn(tween(playerTransitionDuration(180))),
            exit = androidx.compose.animation.fadeOut(tween(playerTransitionDuration(180))),
        ) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)), contentAlignment = Alignment.Center) {
                MorphLoading(Modifier.size(40.dp), PlayerAccent)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerDetails(
    state: PlayerState,
    liked: Boolean,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onLike: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onQueue: () -> Unit,
    transferBusy: Boolean,
    transferMessage: String,
    onCopyTransferLog: () -> Unit,
    onDownload: () -> Unit,
    onDownloadCover: () -> Unit,
    onOpenCover: () -> Unit,
    onShareLink: () -> Unit,
    onShareFile: () -> Unit,
    onArtist: () -> Unit,
    onCopyArtist: () -> Unit,
    tools: PlayerTools,
    onQuote: () -> Unit,
    compact: Boolean = false,
) {
    Column {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                PlayerCrossfade(state.title) { title ->
                    Text(title, fontSize = 24.sp, lineHeight = 29.sp, letterSpacing = (-0.4).sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                ArtistCreditLine(state.artist, onArtist, onCopyArtist)
            }
            IconButton(onClick = onLike) {
                Icon(
                    if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    "Нравится",
                    tint = if (liked) PlayerAccent else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        PlaybackErrorBanner(state.error)
        if (!compact) {
            TransportLayout(
                { PlaybackTimeline(state, onSeek) },
                { PlayerTransport(state, onPlayPause, onPrevious, onNext, onShuffle, onRepeat) },
            )
        }
        if (transferBusy) MuzWavyProgress(Modifier.fillMaxWidth().padding(top = 6.dp))
        if (transferMessage.isNotBlank()) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(transferMessage, color = SoftText, fontSize = 12.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                if (!transferBusy && transferMessage.contains("Не удалось", ignoreCase = true)) {
                    IconButton(onClick = onCopyTransferLog, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.ContentCopy, "Скопировать диагностический лог", tint = SoftText, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        var moreActions by remember { mutableStateOf(false) }
        var showSleep by remember { mutableStateOf(false) }
        var showSpeed by remember { mutableStateOf(false) }
        var showSound by remember { mutableStateOf(false) }
        fun enabled(action: PlayerAction) = when (action) {
            PlayerAction.DOWNLOAD, PlayerAction.SHARE_FILE, PlayerAction.SAVE_COVER -> !transferBusy
            else -> true
        }
        fun run(action: PlayerAction) {
            when (action) {
                PlayerAction.QUEUE -> onQueue()
                PlayerAction.DOWNLOAD -> onDownload()
                PlayerAction.LINK -> onShareLink()
                PlayerAction.SHARE_FILE -> onShareFile()
                PlayerAction.SAVE_COVER -> onDownloadCover()
                PlayerAction.OPEN_COVER -> onOpenCover()
                PlayerAction.SLEEP -> showSleep = true
                PlayerAction.SPEED -> showSpeed = true
                PlayerAction.SOUND -> showSound = true
                PlayerAction.QUOTE -> onQuote()
                PlayerAction.COPY_ARTIST -> onCopyArtist()
                PlayerAction.TRACK_WAVE -> tools.onTrackWave()
                PlayerAction.DISLIKE -> tools.onDislike()
                PlayerAction.EXTRAS -> tools.onExtras()
                PlayerAction.MOMENTS -> tools.onMoments()
                PlayerAction.PRIVATE -> tools.onPrivate(!tools.privateSession)
            }
        }
        val inRow = tools.actions.take(5)
        Row(
            Modifier.fillMaxWidth().height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            inRow.forEach { action ->
                val active = (action == PlayerAction.SLEEP && tools.sleepEndsAt != 0L) ||
                    (action == PlayerAction.PRIVATE && tools.privateSession) ||
                    (action == PlayerAction.SPEED && kotlin.math.abs(state.playbackSpeed - 1f) > 0.01f) ||
                    (action == PlayerAction.SOUND && tools.sound != null && tools.sound.eqBands.any { it != 0 })
                PlayerToolButton(action.icon(), action.title(), active, enabled(action), Modifier.weight(1f)) { run(action) }
            }
            PlayerToolButton(Icons.Rounded.MoreHoriz, "Ещё", false, true, Modifier.weight(1f)) { moreActions = true }
        }
        if (moreActions) {
            AriaSheet(onDismissRequest = { moreActions = false }) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SheetHeader(state.title, state.artist, state.coverUrl)
                    PlayerAction.entries.filter { it !in inRow }.forEach { action ->
                        SheetAction(action.icon(), action.title(), { moreActions = false; run(action) }, enabled(action))
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.height(24.dp))
                }
            }
        }
        if (showSleep) SleepTimerSheet(tools.sleepEndsAt, tools.onSleep) { showSleep = false }
        if (showSound && tools.sound != null) {
            SoundSheet(tools.sound, tools.onSound) { showSound = false }
        }
        if (showSpeed) {
            SpeedSheet(state.playbackSpeed, tools.skipSilence, tools.onSpeed, tools.onSkipSilence, tools.speedChangesPitch, tools.onSpeedChangesPitch) { showSpeed = false }
        }
    }
}

@Composable
private fun PlayerSheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    SheetAction(icon, title, onClick, enabled)
}

@Composable
private fun PlayerToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    active: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed && !LocalReduceMotion.current) 0.86f else 1f,
        PressSpring,
        label = "tool-press",
    )
    val background by animateColorAsState(
        if (active) PlayerAccent.copy(alpha = 0.16f) else Color.Transparent,
        tween(animationDuration(200)),
        label = "tool-active",
    )
    Box(modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(44.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(CircleShape)
                .background(background)
                .clickable(
                    interactionSource = interaction,
                    indication = androidx.compose.material3.ripple(bounded = true),
                    enabled = enabled,
                    role = androidx.compose.ui.semantics.Role.Button,
                    onClickLabel = tr(title),
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                title,
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    active -> PlayerAccent
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f)
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun LyricsFallbackActions(
    onRetry: () -> Unit,
    onOpenPlayer: () -> Unit,
    onSearchOnline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Button(onClick = onRetry) { Text("Искать ещё раз", maxLines = 1) }
        androidx.compose.material3.OutlinedButton(onClick = onSearchOnline) { Text("Поиск в браузере", maxLines = 1) }
        androidx.compose.material3.TextButton(onClick = onOpenPlayer) { Text("Открыть плеер", maxLines = 1) }
    }
}
