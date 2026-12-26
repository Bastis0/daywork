package de.daywork.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
actual fun rememberBundledText(name: String): String? {
    val context = LocalContext.current
    return produceState<String?>(null, name) {
        value = withContext(Dispatchers.IO) { runCatching { context.assets.open(name).bufferedReader().use { it.readText() } }.getOrNull() }
    }.value
}
