package ru.muz.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import ru.muz.BuildConfig
import ru.muz.settings.AppSettings
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

internal const val analyticsExplanation = "Aptabase (Германия) получает модель и производителя телефона, версии Android и Aria, язык, тему, стиль, запуски и открытия плеера, текста и настроек. Сервис видит IP при подключении. Без аккаунта, истории музыки и постоянного ID. Приватный режим приостанавливает отправку. Выбор можно изменить в разделе «О приложении»."

internal class UsageAnalytics(
    context: Context,
    private val key: String = BuildConfig.APTABASE_KEY,
    private val clientFactory: () -> OkHttpClient = {
        OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false).retryOnConnectionFailure(false).build()
    },
) {
    private val prefs = context.getSharedPreferences("usage_consent", Context.MODE_PRIVATE)
    var allowed by mutableStateOf(if (prefs.contains("enabled")) prefs.getBoolean("enabled", false) else null)
        private set
    private var session: String? = null
    private var last = 0L
    private val seen = mutableSetOf<String>()
    private var client: OkHttpClient? = null

    fun choose(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        allowed = value
        if (!value) stop()
    }

    fun stop() {
        client?.dispatcher?.cancelAll()
        session = null
        seen.clear()
    }

    fun observe(settings: AppSettings, player: Boolean, lyrics: Boolean, options: Boolean) {
        if (allowed != true || settings.privateSession || key.isBlank()) return stop()
        val now = SystemClock.elapsedRealtime()
        if (session == null || now - last >= 1_800_000L) {
            session = UUID.randomUUID().toString()
            seen.clear()
        }
        last = now
        sendOnce("app_started", settings)
        if (options) sendOnce("settings_opened", settings)
        else if (player) {
            sendOnce("player_opened", settings)
            if (lyrics) sendOnce("lyrics_opened", settings)
        }
    }

    // Only fixed event names and display preferences. Never share the music client's headers.
    private fun sendOnce(name: String, settings: AppSettings) {
        if (!seen.add(name)) return
        runCatching {
            val http = client ?: clientFactory().also { client = it }
            val system = JSONObject()
                .put("isDebug", BuildConfig.DEBUG).put("osName", "Android")
                .put("osVersion", Build.VERSION.RELEASE).put("deviceModel", Build.MODEL)
                .put("appVersion", BuildConfig.VERSION_NAME).put("appBuildNumber", BuildConfig.VERSION_CODE.toString())
                .put("sdkVersion", "aria-android@1.0.0")
            val props = JSONObject()
            if (name == "app_started") {
                val language = if (settings.language == "system") java.util.Locale.getDefault().language else settings.language
                props.put("manufacturer", Build.MANUFACTURER)
                    .put("language", language.takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "other")
                    .put("theme", settings.themeMode.name).put("style", settings.appStyle.name)
            }
            val body = JSONObject().put("timestamp", Instant.now().toString()).put("sessionId", session)
                .put("eventName", name).put("systemProps", system).put("props", props)
            val request = Request.Builder().url("https://eu.aptabase.com/api/v0/event")
                .header("App-Key", key).post(body.toString().toRequestBody("application/json".toMediaType())).build()
            http.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = Unit
                override fun onResponse(call: Call, response: Response) = response.close()
            })
        }
    }
}

private var shared: UsageAnalytics? = null

@Composable
internal fun rememberAnalytics(): UsageAnalytics {
    val context = LocalContext.current.applicationContext
    return remember(context) { shared ?: UsageAnalytics(context).also { shared = it } }
}

@Composable
internal fun AnalyticsConsent(settings: AppSettings, prompt: Boolean, player: Boolean, lyrics: Boolean, options: Boolean) {
    if (BuildConfig.APTABASE_KEY.isBlank()) return
    val usage = rememberAnalytics()
    val allowed = usage.allowed
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(allowed, settings.privateSession, resumed, player, lyrics, options) {
        if (settings.privateSession || allowed != true) usage.stop()
        else if (resumed) usage.observe(settings, player, lyrics, options)
    }
    if (prompt && allowed == null && !settings.privateSession) {
        AriaDialog(
            onDismissRequest = { usage.choose(false) },
            title = { Text("Делиться статистикой использования?") },
            text = { Text(analyticsExplanation) },
            confirmButton = { TextButton(onClick = { usage.choose(true) }) { Text("Разрешить") } },
            dismissButton = { TextButton(onClick = { usage.choose(false) }) { Text("Отказаться") } },
        )
    }
}
