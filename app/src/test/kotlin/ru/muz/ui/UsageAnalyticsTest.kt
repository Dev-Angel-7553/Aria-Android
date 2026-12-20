package ru.muz.ui

import android.content.Context
import okhttp3.OkHttpClient
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.muz.settings.AppSettings
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UsageAnalyticsTest {
    @Test fun consentPrivateModeAndRevocation() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("usage_consent", Context.MODE_PRIVATE).edit().clear().commit()
        val events = LinkedBlockingQueue<JSONObject>()
        var created = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = Buffer()
            chain.request().body!!.writeTo(buffer)
            events.add(JSONObject(buffer.readUtf8()))
            throw IOException("Offline test")
        }.build()
        val usage = UsageAnalytics(app, "test") { created++; client }
        fun open(privateMode: Boolean = false) =
            usage.observe(AppSettings(privateSession = privateMode), false, false, false)
        fun next() = requireNotNull(events.poll(5, TimeUnit.SECONDS))
        assertNull(usage.allowed)
        open()
        usage.choose(false)
        open()
        assertEquals(false, UsageAnalytics(app).allowed)
        usage.choose(true)
        open(true)
        assertEquals(0, created)
        open()
        val first = next()
        assertEquals("app_started", first.getString("eventName"))
        assertEquals(setOf("manufacturer", "language", "theme", "style"), first.getJSONObject("props").keys().asSequence().toSet())
        open()
        usage.observe(AppSettings(), false, false, true)
        assertEquals("settings_opened", next().getString("eventName"))
        usage.choose(false)
        open()
        usage.choose(true)
        open()
        assertNotEquals(first.getString("sessionId"), next().getString("sessionId"))
        client.dispatcher.executorService.shutdown()
    }
}
