package ru.muz.stats

import android.content.Context
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONArray
import org.json.JSONObject

const val NO_STATS_ARTIST = "Пока нет данных"

data class ArtistStat(val name: String, val listenedMs: Long, val starts: Int)

data class TrackStat(
    val id: String,
    val title: String,
    val artist: String,
    val listenedMs: Long,
    val starts: Int,
    val coverUrl: String? = null,
)

data class DayStat(val epochDay: Long, val listenedMs: Long, val starts: Int)

data class ListeningStatsSnapshot(
    val listenedMs: Long = 0,
    val trackStarts: Int = 0,
    val topArtist: String = NO_STATS_ARTIST,
    val uniqueArtists: Int = 0,
    val uniqueTracks: Int = 0,
    val activeDays: Int = 0,
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val todayMs: Long = 0,
    val weekMs: Long = 0,
    val monthMs: Long = 0,
    val averageActiveDayMs: Long = 0,
    val longestDay: DayStat? = null,
    val topArtists: List<ArtistStat> = emptyList(),
    val topTracks: List<TrackStat> = emptyList(),
    val recentDays: List<DayStat> = emptyList(),
    val hourHistogram: List<Long> = List(24) { 0L },
) {
    val hasData: Boolean get() = listenedMs > 0 || trackStarts > 0
}
interface StatsStore {
    fun read(): String?
    fun write(value: String)
}

interface StatsClock {
    fun epochDay(): Long
    fun hour(): Int
}

internal object SystemStatsClock : StatsClock {
    override fun epochDay(): Long = LocalDate.now().toEpochDay()
    override fun hour(): Int = LocalTime.now().hour
}

private class TrackAcc(var title: String, var artist: String, var ms: Long, var starts: Int, var cover: String? = null,
    var skips: Int = 0, var completions: Int = 0, val dayParts: IntArray = IntArray(4))

data class ListeningMonth(val month: java.time.YearMonth, val daily: List<Long>, val artist: String?, val track: TrackStat?)

enum class StatsPeriod(val days: Int) { WEEK(7), MONTH(30), YEAR(365), ALL(0) }

data class StatsBar(val label: String, val listenedMs: Long, val current: Boolean = false)

data class ArtistShare(val name: String, val listenedMs: Long, val coverUrl: String?)

data class PeriodStats(
    val period: StatsPeriod,
    val listenedMs: Long = 0,
    val previousMs: Long? = null,
    val starts: Int = 0,
    val activeDays: Int = 0,
    val uniqueTracks: Int = 0,
    val uniqueArtists: Int = 0,
    val topTracks: List<TrackStat> = emptyList(),
    val topArtists: List<ArtistShare> = emptyList(),
    val bars: List<StatsBar> = emptyList(),
    val hours: List<Long> = List(24) { 0L },
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val bestDay: DayStat? = null,
) {
    val hasData: Boolean get() = listenedMs > 0 || starts > 0
    val change: Int? get() = previousMs?.takeIf { it > 0 }?.let { (((listenedMs - it) * 100) / it).toInt() }
    val averageDayMs: Long get() = if (activeDays > 0) listenedMs / activeDays else 0L
}

class ListeningStats(
    private val store: StatsStore,
    private val clock: StatsClock = SystemStatsClock,
) {
    private val artists = HashMap<String, TrackAcc>()
    private val tracks = HashMap<String, TrackAcc>()
    private val days = HashMap<Long, LongArray>()
    private val hours = LongArray(24)
    private val dayTracks = HashMap<Long, HashMap<String, Long>>()
    private val dayArtists = HashMap<Long, HashMap<String, Long>>()
    private val dayHours = HashMap<Long, LongArray>()

    private var carryMs = 0L
    private var carryStarts = 0
    private var legacyDays = 0
    private var loaded = false
    private var dirty = false
    private var unpersistedListeningMs = 0L

    constructor(context: Context) : this(PrefsStatsStore(context))

    fun recordStart() = recordStart("", "", "")

    fun addListening(durationMs: Long, artist: String) = addListening(durationMs, "", "", artist)

    @Synchronized
    fun recordStart(trackId: String, title: String, artist: String) = recordStart(trackId, title, artist, null)

    @Synchronized
    fun recordStart(trackId: String, title: String, artist: String, cover: String?) {
        load()
        val day = days.getOrPut(clock.epochDay()) { LongArray(2) }
        day[1]++
        if (artist.isNotBlank()) artistAcc(artist).also { if (!cover.isNullOrBlank()) it.cover = cover }.starts++
        if (trackId.isNotBlank()) trackAcc(trackId, title, artist).also { if (!cover.isNullOrBlank()) it.cover = cover }.starts++
        dirty = true
        persist()
    }

    @Synchronized
    fun addListening(durationMs: Long, trackId: String, title: String, artist: String) {
        if (durationMs <= 0) return
        load()
        val day = days.getOrPut(clock.epochDay()) { LongArray(2) }
        day[0] += durationMs
        val today = clock.epochDay()
        val hour = clock.hour().coerceIn(0, 23)
        hours[hour] += durationMs
        dayHours.getOrPut(today) { LongArray(24) }[hour] += durationMs
        if (artist.isNotBlank()) dayArtists.getOrPut(today) { HashMap() }.merge(artist, durationMs, Long::plus)
        if (trackId.isNotBlank()) dayTracks.getOrPut(today) { HashMap() }.merge(trackId, durationMs, Long::plus)
        if (artist.isNotBlank()) artistAcc(artist).ms += durationMs
        if (trackId.isNotBlank()) trackAcc(trackId, title, artist).ms += durationMs
        dirty = true
        unpersistedListeningMs += durationMs
        if (unpersistedListeningMs >= PERSIST_INTERVAL_MS) persist()
    }

    @Synchronized
    fun recordOutcome(id: String, completed: Boolean) {
        load()
        val entry = tracks[id] ?: return
        if (completed) {
            entry.completions++
            entry.dayParts[clock.hour().coerceIn(0, 23) / 6]++
        } else entry.skips++
        dirty = true
    }

    @Synchronized
    fun outcomes(): Pair<Int, Int> {
        load()
        return tracks.values.sumOf { it.skips } to tracks.values.sumOf { it.completions }
    }

    @Synchronized
    fun listeningWeights(): Map<String, Int> {
        load()
        val part = clock.hour().coerceIn(0, 23) / 6
        return tracks.entries.associate { (id, acc) ->
            // Aggregate signals only. The history does not keep individual skip timestamps.
            val average = acc.ms / acc.starts.coerceAtLeast(1)
            val base = when {
                acc.starts >= 2 && average < 15000L -> -2
                average >= 45000L -> acc.starts.coerceIn(1, 10)
                else -> 0
            }
            val bonus = acc.dayParts[part].coerceAtMost(3) + acc.completions.coerceAtMost(4)
            id.substringBefore(':') to (base + bonus - acc.skips.coerceAtMost(6) * 2).coerceIn(-4, 12)
        }
    }

    @Synchronized
    fun recentlyPlayedTrackIds(days: Int): Set<String> {
        load()
        val cutoff = clock.epochDay() - days.coerceAtLeast(1) + 1
        return dayTracks.asSequence()
            .filter { (date, _) -> date >= cutoff }
            .flatMap { (_, tracks) -> tracks.keys.asSequence() }
            .toSet()
    }

    @Synchronized
    fun flush() {
        if (loaded && dirty) persist()
    }

    private fun artistAcc(name: String) = artists.getOrPut(name) { TrackAcc(name, name, 0L, 0) }

    private fun trackAcc(id: String, title: String, artist: String) =
        tracks.getOrPut(id) { TrackAcc(title, artist, 0L, 0) }.also {
            if (title.isNotBlank()) it.title = title
            if (artist.isNotBlank()) it.artist = artist
        }

    @Synchronized
    fun snapshot(): ListeningStatsSnapshot {
        load()
        val today = clock.epochDay()
        val totalMs = carryMs + days.values.sumOf { it[0] }
        val totalStarts = carryStarts + days.values.sumOf { it[1].toInt() }
        val activeDays = legacyDays + days.count { it.value[0] > 0 || it.value[1] > 0 }
        val topArtistList = artists.values
            .sortedWith(compareByDescending<TrackAcc> { it.ms }.thenByDescending { it.starts })
            .map { ArtistStat(it.title, it.ms, it.starts) }
        val topTrackList = tracks.entries
            .sortedWith(compareByDescending<Map.Entry<String, TrackAcc>> { it.value.ms }
                .thenByDescending { it.value.starts })
            .map { TrackStat(it.key, it.value.title, it.value.artist, it.value.ms, it.value.starts, it.value.cover) }
        val longest = days.entries
            .filter { it.value[0] > 0 }
            .maxByOrNull { it.value[0] }
            ?.let { DayStat(it.key, it.value[0], it.value[1].toInt()) }
        return ListeningStatsSnapshot(
            listenedMs = totalMs,
            trackStarts = totalStarts,
            topArtist = topArtistList.firstOrNull()?.name ?: NO_STATS_ARTIST,
            uniqueArtists = artists.size,
            uniqueTracks = tracks.size,
            activeDays = activeDays,
            currentStreak = currentStreak(today),
            bestStreak = maxOf(bestStreak(), currentStreak(today)),
            todayMs = days[today]?.get(0) ?: 0L,
            weekMs = rangeMs(today - 6, today),
            monthMs = rangeMs(today - 29, today),
            averageActiveDayMs = if (activeDays > 0) totalMs / activeDays else 0L,
            longestDay = longest,
            topArtists = topArtistList.take(TOP_SHOWN),
            topTracks = topTrackList.take(TOP_SHOWN),
            recentDays = recentDays(today, RECENT_DAYS),
            hourHistogram = hours.toList(),
        )
    }

    @Synchronized
    fun calendar(): List<ListeningMonth> {
        load()
        val current = java.time.YearMonth.from(LocalDate.ofEpochDay(clock.epochDay()))
        return (0L..11L).mapNotNull { offset ->
            val month = current.minusMonths(offset)
            val start = month.atDay(1).toEpochDay()
            val range = start until start + month.lengthOfMonth()
            val daily = range.map { days[it]?.get(0) ?: 0L }
            if (daily.none { it > 0 }) return@mapNotNull null
            fun leader(history: Map<Long, Map<String, Long>>): Map.Entry<String, Long>? {
                val totals = mutableMapOf<String, Long>()
                for (day in range) history[day]?.forEach { (key, ms) -> totals.merge(key, ms, Long::plus) }
                return totals.maxByOrNull { it.value }
            }
            val top = leader(dayTracks)?.let { (id, ms) ->
                tracks[id]?.let { TrackStat(id, it.title, it.artist, ms, 0, it.cover) }
            }
            ListeningMonth(month, daily, leader(dayArtists)?.key, top)
        }
    }

    @Synchronized
    fun period(period: StatsPeriod): PeriodStats {
        load()
        val today = clock.epochDay()
        if (period == StatsPeriod.ALL) {
            val all = snapshot()
            return PeriodStats(
                period = period,
                listenedMs = all.listenedMs,
                starts = all.trackStarts,
                activeDays = all.activeDays,
                uniqueTracks = all.uniqueTracks,
                uniqueArtists = all.uniqueArtists,
                topTracks = all.topTracks,
                topArtists = artists.values.sortedByDescending { it.ms }.take(TOP_SHOWN).map { ArtistShare(it.title, it.ms, it.cover) },
                bars = monthBars(today, 12),
                hours = hours.toList(),
                currentStreak = all.currentStreak,
                bestStreak = all.bestStreak,
                bestDay = all.longestDay,
            )
        }
        val from = today - period.days + 1
        val range = from..today
        val previous = (from - period.days) until from
        val trackMs = HashMap<String, Long>()
        val artistMs = HashMap<String, Long>()
        val hourMs = LongArray(24)
        dayTracks.filterKeys { it in range }.values.forEach { map -> map.forEach { (k, v) -> trackMs.merge(k, v, Long::plus) } }
        dayArtists.filterKeys { it in range }.values.forEach { map -> map.forEach { (k, v) -> artistMs.merge(k, v, Long::plus) } }
        dayHours.filterKeys { it in range }.values.forEach { array -> for (i in 0 until 24) hourMs[i] += array[i] }
        val inRange = days.filterKeys { it in range }
        val best = inRange.entries.filter { it.value[0] > 0 }.maxByOrNull { it.value[0] }?.let { DayStat(it.key, it.value[0], it.value[1].toInt()) }
        val previousMs = days.filterKeys { it in previous }.values.sumOf { it[0] }
        val hasHistory = days.keys.any { it < from }
        return PeriodStats(
            period = period,
            listenedMs = inRange.values.sumOf { it[0] },
            previousMs = if (hasHistory) previousMs else null,
            starts = inRange.values.sumOf { it[1].toInt() },
            activeDays = inRange.count { it.value[0] > 0 || it.value[1] > 0 },
            uniqueTracks = trackMs.size,
            uniqueArtists = artistMs.size,
            topTracks = trackMs.entries.sortedByDescending { it.value }.take(TOP_SHOWN).map { (id, ms) ->
                val meta = tracks[id]
                TrackStat(id, meta?.title.orEmpty(), meta?.artist.orEmpty(), ms, meta?.starts ?: 0, meta?.cover)
            }.filter { it.title.isNotBlank() },
            topArtists = artistMs.entries.sortedByDescending { it.value }.take(TOP_SHOWN).map { (name, ms) ->
                ArtistShare(name, ms, artists[name]?.cover)
            },
            bars = when (period) {
                StatsPeriod.WEEK -> dayBars(today, 7, weekday = true)
                StatsPeriod.MONTH -> dayBars(today, 30, weekday = false)
                else -> monthBars(today, 12)
            },
            hours = hourMs.toList(),
            currentStreak = currentStreak(today),
            bestStreak = maxOf(bestStreak(), currentStreak(today)),
            bestDay = best,
        )
    }

    @Synchronized
    fun reset() {
        load()
        artists.clear()
        tracks.clear()
        days.clear()
        dayTracks.clear()
        dayArtists.clear()
        dayHours.clear()
        hours.fill(0L)
        carryMs = 0L
        carryStarts = 0
        legacyDays = 0
        dirty = true
        persist()
    }

    @Synchronized
    fun exportJson(): String {
        load()
        dirty = true
        persist()
        return store.read().orEmpty()
    }

    private fun dayBars(today: Long, count: Int, weekday: Boolean): List<StatsBar> =
        (today - count + 1..today).map { day ->
            val date = LocalDate.ofEpochDay(day)
            val label = if (weekday) WEEKDAYS[date.dayOfWeek.value - 1] else date.dayOfMonth.toString()
            StatsBar(label, days[day]?.get(0) ?: 0L, day == today)
        }

    private fun monthBars(today: Long, count: Int): List<StatsBar> {
        val now = LocalDate.ofEpochDay(today).withDayOfMonth(1)
        return (count - 1 downTo 0).map { back ->
            val month = now.minusMonths(back.toLong())
            val start = month.toEpochDay()
            val end = month.plusMonths(1).toEpochDay() - 1
            StatsBar(MONTHS[month.monthValue - 1], days.filterKeys { it in start..end }.values.sumOf { it[0] }, back == 0)
        }
    }

    private fun rangeMs(from: Long, to: Long): Long =
        days.entries.filter { it.key in from..to }.sumOf { it.value[0] }

    private fun currentStreak(today: Long): Int {
        val start = when {
            days[today].isActive() -> today
            days[today - 1].isActive() -> today - 1
            else -> return 0
        }
        var streak = 0
        var day = start
        while (days[day].isActive()) {
            streak++
            day--
        }
        return streak
    }

    private fun bestStreak(): Int {
        val active = days.filterValues { it[0] > 0 || it[1] > 0 }.keys.sorted()
        var best = 0
        var run = 0
        var previous: Long? = null
        for (day in active) {
            run = if (previous != null && day == previous + 1) run + 1 else 1
            if (run > best) best = run
            previous = day
        }
        return best
    }

    private fun LongArray?.isActive(): Boolean = this != null && (this[0] > 0 || this[1] > 0)

    private fun recentDays(today: Long, count: Int): List<DayStat> =
        (today - count + 1..today).map { day ->
            val value = days[day]
            DayStat(day, value?.get(0) ?: 0L, value?.get(1)?.toInt() ?: 0)
        }

    private fun load() {
        if (loaded) return
        loaded = true
        val raw = store.read() ?: return
        runCatching {
            val json = JSONObject(raw)
            carryMs = json.optLong("carryMs")
            carryStarts = json.optInt("carryStarts")
            legacyDays = json.optInt("legacyDays")
            json.optJSONObject("days")?.let { obj ->
                obj.keys().forEach { key ->
                    val pair = obj.optJSONArray(key) ?: return@forEach
                    key.toLongOrNull()?.let { days[it] = longArrayOf(pair.optLong(0), pair.optLong(1)) }
                }
            }
            json.optJSONObject("artists")?.let { obj ->
                obj.keys().forEach { key ->
                    val pair = obj.optJSONArray(key) ?: return@forEach
                    artists[key] = TrackAcc(key, key, pair.optLong(0), pair.optInt(1))
                }
            }
            json.optJSONObject("tracks")?.let { obj ->
                obj.keys().forEach { key ->
                    val value = obj.optJSONArray(key) ?: return@forEach
                    tracks[key] = TrackAcc(
                        value.optString(2),
                        value.optString(3),
                        value.optLong(0),
                        value.optInt(1),
                        skips = value.optInt(4), completions = value.optInt(5),
                        dayParts = IntArray(4) { value.optInt(6 + it) },
                    )
                }
            }
            json.optJSONArray("hours")?.let { array ->
                for (i in 0 until minOf(24, array.length())) hours[i] = array.optLong(i)
            }
            json.optJSONObject("covers")?.let { obj ->
                obj.keys().forEach { key -> tracks[key]?.cover = obj.optString(key).takeIf { it.isNotBlank() } }
            }
            json.optJSONObject("artistCovers")?.let { obj ->
                obj.keys().forEach { key -> artists[key]?.cover = obj.optString(key).takeIf { it.isNotBlank() } }
            }
            readNested(json.optJSONObject("dt"), dayTracks)
            readNested(json.optJSONObject("da"), dayArtists)
            json.optJSONObject("dh")?.let { obj ->
                obj.keys().forEach { key ->
                    val array = obj.optJSONArray(key) ?: return@forEach
                    val day = key.toLongOrNull() ?: return@forEach
                    dayHours[day] = LongArray(24) { i -> array.optLong(i) }
                }
            }
        }.onFailure {
        }
    }

    private fun persist() {
        if (!dirty) return
        prune()
        val json = JSONObject()
        json.put("v", 2)
        json.put("carryMs", carryMs)
        json.put("carryStarts", carryStarts)
        json.put("legacyDays", legacyDays)
        json.put("days", JSONObject().apply {
            days.forEach { (day, value) -> put(day.toString(), JSONArray().put(value[0]).put(value[1])) }
        })
        json.put("artists", JSONObject().apply {
            artists.forEach { (name, acc) -> put(name, JSONArray().put(acc.ms).put(acc.starts)) }
        })
        json.put("tracks", JSONObject().apply {
            tracks.forEach { (id, acc) ->
                put(id, JSONArray().put(acc.ms).put(acc.starts).put(acc.title).put(acc.artist)
                    .put(acc.skips).put(acc.completions).apply { acc.dayParts.forEach { put(it) } })
            }
        })
        json.put("hours", JSONArray().apply { hours.forEach { put(it) } })
        json.put("covers", JSONObject().apply { tracks.forEach { (id, acc) -> acc.cover?.let { put(id, it) } } })
        json.put("artistCovers", JSONObject().apply { artists.forEach { (name, acc) -> acc.cover?.let { put(name, it) } } })
        json.put("dt", writeNested(dayTracks))
        json.put("da", writeNested(dayArtists))
        json.put("dh", JSONObject().apply { dayHours.forEach { (day, array) -> put(day.toString(), JSONArray().apply { array.forEach { put(it) } }) } })
        store.write(json.toString())
        dirty = false
        unpersistedListeningMs = 0L
    }

    private fun readNested(obj: JSONObject?, target: HashMap<Long, HashMap<String, Long>>) {
        obj ?: return
        obj.keys().forEach { key ->
            val day = key.toLongOrNull() ?: return@forEach
            val inner = obj.optJSONObject(key) ?: return@forEach
            val map = HashMap<String, Long>()
            inner.keys().forEach { name -> map[name] = inner.optLong(name) }
            target[day] = map
        }
    }

    private fun writeNested(source: HashMap<Long, HashMap<String, Long>>): JSONObject = JSONObject().apply {
        source.forEach { (day, map) -> put(day.toString(), JSONObject().apply { map.forEach { (k, v) -> put(k, v) } }) }
    }

    private fun prune() {
        val today = clock.epochDay()
        val oldest = today - MAX_DAYS
        listOf(dayTracks, dayArtists).forEach { nested ->
            nested.keys.filter { it < oldest }.forEach(nested::remove)
            nested.forEach { (day, map) ->
                val limit = if (nested === dayTracks) DAY_TRACKS else DAY_ARTISTS
                if (day != today && map.size > limit) {
                    map.entries.sortedBy { it.value }.take(map.size - limit).forEach { map.remove(it.key) }
                }
            }
        }
        dayHours.keys.filter { it < oldest }.forEach(dayHours::remove)
        if (days.size > MAX_DAYS) {
            days.keys.sorted().dropLast(MAX_DAYS).forEach { key ->
                val value = days.remove(key) ?: return@forEach
                carryMs += value[0]
                carryStarts += value[1].toInt()
                if (value[0] > 0 || value[1] > 0) legacyDays++
            }
        }
        if (artists.size > MAX_ARTISTS) {
            artists.entries.sortedBy { it.value.ms }.take(artists.size - MAX_ARTISTS)
                .forEach { artists.remove(it.key) }
        }
        if (tracks.size > MAX_TRACKS) {
            tracks.entries.sortedBy { it.value.ms }.take(tracks.size - MAX_TRACKS)
                .forEach { tracks.remove(it.key) }
        }
    }

    companion object {
        const val MAX_DAYS = 400
        const val MAX_ARTISTS = 300
        const val MAX_TRACKS = 1500
        const val DAY_TRACKS = 40
        const val DAY_ARTISTS = 25
        private val WEEKDAYS = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
        private val MONTHS = listOf("янв", "фев", "мар", "апр", "май", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
        const val TOP_SHOWN = 10
        const val RECENT_DAYS = 14
        const val PERSIST_INTERVAL_MS = 30_000L

        @Volatile
        private var shared: ListeningStats? = null

        fun shared(context: Context): ListeningStats =
            shared ?: synchronized(this) {
                shared ?: ListeningStats(context.applicationContext).also { shared = it }
            }
    }
}

internal class PrefsStatsStore(context: Context) : StatsStore {
    private val prefs = context.getSharedPreferences("listening_stats", Context.MODE_PRIVATE)

    override fun read(): String? {
        prefs.getString(KEY_BLOB, null)?.let { return it }
        val time = prefs.getLong(KEY_TIME, 0L)
        val starts = prefs.getInt(KEY_STARTS, 0)
        val days = prefs.getInt(KEY_DAYS, 0)
        val artistsRaw = prefs.getString(KEY_ARTISTS, null)
        if (time == 0L && starts == 0 && days == 0 && artistsRaw.isNullOrBlank()) return null
        val json = JSONObject()
        json.put("v", 2)
        json.put("carryMs", time)
        json.put("carryStarts", starts)
        json.put("legacyDays", days)
        json.put("days", JSONObject())
        json.put("hours", JSONArray().apply { repeat(24) { put(0L) } })
        json.put("tracks", JSONObject())
        val artists = JSONObject()
        if (!artistsRaw.isNullOrBlank()) {
            runCatching {
                val old = JSONObject(artistsRaw)
                old.keys().forEach { name ->
                    artists.put(name, JSONArray().put(old.optLong(name)).put(0))
                }
            }
        }
        json.put("artists", artists)
        val blob = json.toString()
        prefs.edit()
            .putString(KEY_BLOB, blob)
            .remove(KEY_TIME)
            .remove(KEY_STARTS)
            .remove(KEY_ARTISTS)
            .remove(KEY_DAYS)
            .remove(KEY_LAST_DAY)
            .apply()
        return blob
    }

    override fun write(value: String) {
        prefs.edit().putString(KEY_BLOB, value).apply()
    }

    private companion object {
        const val KEY_BLOB = "history_v2"
        const val KEY_TIME = "listened_ms"
        const val KEY_STARTS = "track_starts"
        const val KEY_ARTISTS = "artist_ms"
        const val KEY_DAYS = "active_days"
        const val KEY_LAST_DAY = "last_active_day"
    }
}
