package ru.muz.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

object NetworkMonitor {
    enum class Status {
        ONLINE,
        LIMITED,
        OFFLINE,
    }

    private const val PROBE_TIMEOUT_MS = 2_500
    private const val PROBE_COOLDOWN_MS = 10_000L

    private val state = MutableStateFlow(true)
    private val statusState = MutableStateFlow(Status.ONLINE)
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var manager: ConnectivityManager? = null
    private var probeJob: Job? = null
    private var probeGeneration = 0L
    private var lastProbeAt = 0L
    private var lastProbedNetwork: Network? = null

    fun online(context: Context): StateFlow<Boolean> {
        start(context.applicationContext)
        return state
    }

    fun status(context: Context): StateFlow<Status> {
        start(context.applicationContext)
        return statusState
    }

    fun recheck(context: Context) {
        start(context.applicationContext)
        synchronized(lock) { lastProbeAt = 0L }
        check()
    }

    private fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        manager = cm
        check()
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = check()
                override fun onLost(network: Network) = check()
                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = check()
            })
        }
    }

    private fun check() {
        val cm = manager ?: return
        val active = cm.activeNetwork
        val caps = active?.let(cm::getNetworkCapabilities)
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

        synchronized(lock) {
            when {
                active == null || !hasInternet -> {
                    probeGeneration++
                    probeJob?.cancel()
                    lastProbedNetwork = null
                    statusState.value = Status.OFFLINE
                    state.value = false
                }
                validated -> {
                    probeGeneration++
                    probeJob?.cancel()
                    lastProbedNetwork = null
                    statusState.value = Status.ONLINE
                    state.value = true
                }
                else -> {
                    val now = System.currentTimeMillis()
                    if (active == lastProbedNetwork && (probeJob?.isActive == true || now - lastProbeAt < PROBE_COOLDOWN_MS)) {
                        return
                    }
                    lastProbedNetwork = active
                    lastProbeAt = now
                    val gen = ++probeGeneration
                    probeJob?.cancel()
                    probeJob = scope.launch {
                        val yandexOk = probeYandex(active)
                        synchronized(lock) {
                            if (gen != probeGeneration) return@launch
                            if (yandexOk) {
                                statusState.value = Status.LIMITED
                                state.value = true
                            } else {
                                statusState.value = Status.OFFLINE
                                state.value = false
                            }
                        }
                    }
                }
            }
        }
    }

    private fun probeYandex(network: Network): Boolean = runCatching {
        val url = URL("https://api.music.yandex.net/")
        val conn = (runCatching { network.openConnection(url) }.getOrElse { url.openConnection() } as HttpURLConnection).apply {
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            connectTimeout = PROBE_TIMEOUT_MS
            readTimeout = PROBE_TIMEOUT_MS
        }
        try {
            conn.responseCode in 200..499
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(false)
}