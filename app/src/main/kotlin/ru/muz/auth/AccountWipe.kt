package ru.muz.auth

import android.content.Context
import androidx.work.WorkManager
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import ru.muz.player.AudioCache
import ru.muz.player.PlaybackController
import ru.muz.player.ResumeStore
import ru.muz.scrobble.ScrobbleService
import ru.muz.scrobble.ScrobbleStore
import ru.muz.scrobble.ScrobbleWorker
import ru.muz.settings.AppPreferences
import ru.muz.stats.ListeningStats
import ru.muz.widget.WidgetUpdater
import ru.muz.yandex.AccountCache
import ru.muz.yandex.LibrarySnapshotStore
import ru.muz.yandex.LibrarySyncScheduler

/**
 * Removes everything that belongs to the signed in account. Appearance and sound settings,
 * translations and files the user saved to shared storage are kept.
 */
internal object AccountWipe {
    private const val PREFS = "aria_session"
    private const val PENDING = "wipe_pending"

    /** True when the process died in the middle of a wipe. */
    fun isPending(context: Context): Boolean = prefs(context).getBoolean(PENDING, false)

    /** Must be called on the main thread. Returns false if some data could not be removed. */
    @OptIn(ExperimentalCoilApi::class)
    suspend fun run(context: Context, playback: PlaybackController): Boolean = withContext(NonCancellable) {
        val app = context.applicationContext
        prefs(app).edit().putBoolean(PENDING, true).commit()
        var clean = true
        fun step(block: () -> Unit) {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                clean = false
            }
        }

        // The token goes first: everything still running stops being able to use it.
        step { TokenStore(app).forget() }
        step { AccountCache(app).clear() }
        step {
            LibrarySyncScheduler.schedule(app, 0)
            ScrobbleWorker.stopRecovery(app)
            WorkManager.getInstance(app).cancelUniqueWork("scrobble-delivery")
        }
        if (!playback.resetSession()) clean = false
        withContext(Dispatchers.IO) {
            step { check(File(app.filesDir, "track_extras").deleteRecursively()) }
            step { LibrarySnapshotStore(app).clear() }
            step { ResumeStore(app).clear() }
            step { check(app.getSharedPreferences("aria_wave_history", Context.MODE_PRIVATE).edit().clear().commit()) }
            step { check(app.getSharedPreferences("aria_moments", Context.MODE_PRIVATE).edit().clear().commit()) }
            step { AudioCache.wipe(app) }
            step { File(app.cacheDir, "lyrics").deleteRecursively() }
            step { File(app.cacheDir, "shared_music").deleteRecursively() }
            step { app.getSharedPreferences("search_history", Context.MODE_PRIVATE).edit().clear().commit() }
            step { ListeningStats.shared(app).reset() }
            step { ScrobbleService.entries.forEach { ScrobbleStore.shared(app).disconnect(it) } }
            step { app.imageLoader.diskCache?.clear() }
        }
        step { app.imageLoader.memoryCache?.clear() }
        step { WidgetUpdater.clear(app) }
        step { LibrarySyncScheduler.schedule(app, AppPreferences(app).load().syncIntervalMinutes) }
        // One full pass only: a step that always fails must not sign the user out on every start.
        prefs(app).edit().putBoolean(PENDING, false).commit()
        clean
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
