package ru.muz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.muz.yandex.YandexClient
import ru.muz.yandex.YandexClient.*

internal class ArtistVisit(val artist: Artist) {
    var page by mutableStateOf<ArtistPage?>(null)
    var album by mutableStateOf<Album?>(null)
    val scroll = LazyListState()
    var discography by mutableStateOf(false)
    var expanded by mutableStateOf(false)
}

@Composable
internal fun ArtistProfile(
    visit: ArtistVisit, client: YandexClient, local: List<Track>, hideExplicit: Boolean,
    back: () -> Unit, play: (List<Track>, Int) -> Unit, more: (Track) -> Unit,
    related: (Artist) -> Unit, radio: (Artist) -> Unit, mini: @Composable () -> Unit,
) {
    val album = visit.album
    var retry by remember(visit, album) { mutableIntStateOf(0) }
    var loading by remember(visit, album) { mutableStateOf(true) }
    var failed by remember(visit, album) { mutableStateOf(false) }
    var songs by remember(visit, album) { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(visit, album, retry) {
        loading = true
        failed = false
        try {
            if (album != null) songs = client.albumTracks(album).getOrThrow()
            else if (visit.page == null || retry > 0) visit.page = client.artistPage(visit.artist)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    val page = visit.page
    val artist = page?.artist ?: visit.artist
    val tracks = remember(page, album, songs, local, artist, hideExplicit) {
        val list = if (album != null) songs.ifEmpty { local.filter { it.albumId == album.id } }
        else page?.tracks.orEmpty().ifEmpty {
            local.filter { t -> if (artist.id.isBlank()) t.artist.equals(artist.name, true)
                else t.artistId == artist.id || t.artists.any { it.id == artist.id } }
        }
        list.distinctBy { it.id.substringBefore(':') }.filterNot { hideExplicit && it.explicit }
    }
    val title = album?.title ?: artist.name
    val cover = album?.coverUrl ?: artist.coverUrl ?: tracks.firstOrNull()?.coverUrl
    val scroll = if (album == null) visit.scroll else key(album.id) { rememberLazyListState() }
    val glass = LocalAppStyle.current == ru.muz.settings.AppStyle.GLASS
    GlassScaffold(bottomBar = { mini() }, topBar = {
        Row(Modifier.fillMaxWidth().background(AppBackground.copy(alpha = 0.94f)).statusBarsPadding()
            .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.Rounded.ArrowBack, "Назад") }
            Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = padding) {
            item {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
                    Accent.copy(alpha = if (glass) 0.23f else 0.14f), Accent.copy(alpha = 0f))))
                    .padding(horizontal = 20.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Artwork(cover, Modifier.size(if (album == null) 158.dp else 190.dp)
                        .clip(RoundedCornerShape(if (album == null) 50 else 12)), 0.dp)
                    Text(title, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Black,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
                    val subtitle = if (album != null) listOfNotNull(album.artist.ifBlank { artist.name }, album.year?.toString()).joinToString(" · ")
                        else page?.listeners?.let { "${java.text.NumberFormat.getIntegerInstance().format(it)} слушателей за месяц" }
                    if (subtitle != null) Text(subtitle, color = SoftText)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = tracks.isNotEmpty(), onClick = { play(tracks, 0) }) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Text("Слушать")
                        }
                        if (album == null && artist.id.isNotBlank()) OutlinedButton(onClick = { radio(artist) }) {
                            Text("Волна")
                        }
                    }
                    if (album == null && !page?.releases.isNullOrEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.FilterChip(selected = !visit.discography,
                                onClick = { visit.discography = false }, label = { Text("Обзор") })
                            androidx.compose.material3.FilterChip(selected = visit.discography,
                                onClick = { visit.discography = true }, label = { Text("Дискография") })
                        }
                    }
                    if (loading) MuzWavyProgress(Modifier.fillMaxWidth().padding(top = 12.dp))
                    if (failed) TextButton(onClick = { retry++ }) { Text("Не удалось загрузить. Повторить") }
                }
            }
            if (album == null && visit.discography && page != null) {
                val releases = page.releases.sortedByDescending { it.year }
                items(releases, key = { "release:${it.id}" }) { release ->
                    Row(Modifier.fillMaxWidth().clickable { visit.album = release }
                        .padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Artwork(release.coverUrl, Modifier.size(66.dp), if (glass) 16.dp else 8.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(release.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                            val type = when (release.type.lowercase()) {
                                "single" -> "Сингл"
                                "ep" -> "EP"
                                "compilation" -> "Сборник"
                                else -> "Альбом"
                            }
                            Text(listOfNotNull(type, release.year?.toString(),
                                release.trackCount.takeIf { it > 0 }?.let { ru.muz.text.tracksLabel(it) }).joinToString(" · "), color = SoftText)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = SoftText)
                    }
                }
            } else if (tracks.isNotEmpty()) {
                item { ProfileHeading(if (album == null) "Популярные треки" else "Треки") }
                val shown = if (album == null && !visit.expanded) tracks.take(5) else tracks
                itemsIndexed(shown, key = { _, t -> "song:${t.id}" }) { index, track ->
                    TrackRow(track, compact = true, onMore = more) { play(tracks, index) }
                }
                if (album == null && tracks.size > 5) item {
                    TextButton({ visit.expanded = !visit.expanded }, Modifier.padding(horizontal = 12.dp)) {
                        Text(if (visit.expanded) "Свернуть" else "Ещё треки")
                    }
                }
            } else if (!loading && !failed) item { ProfileHeading("Нет доступных треков") }
            if (page != null && album == null && !visit.discography) {
                val groups = page.releases.partition { it.type.equals("single", true) || it.type.equals("ep", true) }
                releaseShelf("Альбомы", groups.second) { visit.album = it }
                releaseShelf("Синглы и EP", groups.first) { visit.album = it }
                if (page.similar.isNotEmpty()) item {
                    ProfileHeading("Похожие исполнители")
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(page.similar, key = { it.id }) { person ->
                            Column(Modifier.width(108.dp).clickable { related(person) }) {
                                Artwork(person.coverUrl, Modifier.size(108.dp).clip(RoundedCornerShape(50)), 0.dp)
                                Text(person.name, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
                if (page.bio.isNotBlank()) item {
                    ProfileHeading("Об исполнителе")
                    Text(page.bio, color = SoftText, modifier = Modifier.padding(horizontal = 20.dp))
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ProfileHeading(name: String) {
    Text(name, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(20.dp, 12.dp))
}

private fun LazyListScope.releaseShelf(label: String, albums: List<Album>, select: (Album) -> Unit) {
    if (albums.isEmpty()) return
    item {
        ProfileHeading(label)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
            items(albums.sortedByDescending { it.year }, key = { it.id }) { album ->
                Column(Modifier.width(146.dp).clickable { select(album) }) {
                    Artwork(album.coverUrl, Modifier.size(146.dp), 16.dp)
                    Text(album.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp))
                    Text(listOfNotNull(album.year?.toString(), album.trackCount.takeIf { it > 0 }?.let { ru.muz.text.tracksLabel(it) })
                        .joinToString(" · "), fontSize = 13.sp, color = SoftText)
                }
            }
        }
    }
}
