package ru.muz.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.muz.yandex.YandexClient

@Composable
internal fun ArtistPicker(artists: List<YandexClient.Artist>, onSelect: (YandexClient.Artist) -> Unit, onDismiss: () -> Unit) {
    AriaSheet(onDismissRequest = onDismiss) {
        Text("Выберите исполнителя", style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).semantics { heading() })
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(artists, key = { it.id.ifBlank { it.name } }) { artist ->
                Row(Modifier.fillMaxWidth().clickable { onSelect(artist) }.padding(horizontal = 22.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Artwork(artist.coverUrl, Modifier.size(56.dp).clip(CircleShape), 0.dp)
                    Text(artist.name, modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                        style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Rounded.ChevronRight, null, tint = SoftText)
                }
            }
        }
    }
}
