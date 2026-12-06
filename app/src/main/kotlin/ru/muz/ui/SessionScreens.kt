package ru.muz.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val ESCAPE_DELAY_MS = 8_000L

/** Shown while a saved session is being restored or removed. */
@Composable
internal fun SessionScreen(
    title: String,
    error: String = "",
    onRetry: (() -> Unit)? = null,
    onLogout: (() -> Unit)? = null,
) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(ESCAPE_DELAY_MS)
        slow = true
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (error.isBlank()) {
            MuzLoadingIndicator(Modifier.size(44.dp))
            Spacer(Modifier.height(18.dp))
            Text(title, color = SoftText, textAlign = TextAlign.Center)
        } else {
            Text(error, textAlign = TextAlign.Center)
            Spacer(Modifier.height(18.dp))
            if (onRetry != null) Button(onClick = onRetry) { Text("Повторить") }
        }
        if (onLogout != null && (slow || error.isNotBlank())) {
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onLogout) { Text("Выйти из аккаунта") }
        }
    }
}
