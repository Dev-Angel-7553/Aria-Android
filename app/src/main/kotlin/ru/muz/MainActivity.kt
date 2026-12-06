package ru.muz

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ru.muz.auth.AccountWipe
import ru.muz.player.PlaybackController
import ru.muz.ui.AppBackground
import ru.muz.ui.SessionScreen
import ru.muz.settings.AppPreferences
import ru.muz.ui.MuzTheme
import ru.muz.ui.MusicApp
import ru.muz.yandex.LibrarySyncScheduler

class MainActivity : ComponentActivity() {
    private lateinit var playback: PlaybackController
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        playback = PlaybackController(this)
        val startPrefs = AppPreferences(this).load()
        ru.muz.scrobble.ScrobbleWorker.schedule(this)
        ru.muz.i18n.I18n.loadSync(this, startPrefs.language)
        LibrarySyncScheduler.schedule(this, startPrefs.syncIntervalMinutes)
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

        setContent {
            val preferences = remember { AppPreferences(this) }
            var settings by remember { mutableStateOf(preferences.load()) }
            var scheduledSync by remember { mutableStateOf(settings.syncIntervalMinutes) }
            LaunchedEffect(settings) {
                delay(400)
                preferences.save(settings)
                if (!settings.privateSession) ru.muz.scrobble.ScrobbleWorker.schedule(this@MainActivity)
                if (settings.syncIntervalMinutes != scheduledSync) {
                    scheduledSync = settings.syncIntervalMinutes
                    LibrarySyncScheduler.schedule(this@MainActivity, settings.syncIntervalMinutes)
                }
            }
            LaunchedEffect(settings.language) {
                ru.muz.i18n.I18n.select(this@MainActivity, settings.language)
                ru.muz.i18n.I18n.refresh(this@MainActivity, settings.language)
            }
            val latest by rememberUpdatedState(settings)
            DisposableEffect(Unit) { onDispose { preferences.save(latest) } }
            var signingOut by remember { mutableStateOf(AccountWipe.isPending(this)) }
            var farewell by remember { mutableStateOf("") }
            MuzTheme(settings) {
                if (signingOut) {
                    // MusicApp leaves the composition: its state and coroutines die before the data is removed.
                    Surface(Modifier.fillMaxSize(), color = AppBackground) {
                        SessionScreen(title = "Выходим из аккаунта…")
                    }
                    LaunchedEffect(Unit) {
                        val clean = AccountWipe.run(applicationContext, playback)
                        farewell = if (clean) "Вы вышли. Данные аккаунта удалены с этого телефона"
                        else "Вы вышли, но часть данных удалить не удалось. Их можно очистить в настройках Android"
                        signingOut = false
                    }
                } else {
                    MusicApp(
                        playback = playback,
                        settings = settings,
                        onSettingsChange = { value -> settings = value },
                        initialMessage = farewell,
                        onLogout = { signingOut = true },
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        playback.release()
        super.onDestroy()
    }
}
