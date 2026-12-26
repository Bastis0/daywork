package de.daywork.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads /daywork/[name] from the classpath; null when the build did not bundle it. */
fun bundledText(name: String): String? =
    BundledTextLoader::class.java.getResourceAsStream("/daywork/$name")?.use { it.readBytes().decodeToString() }

private object BundledTextLoader

@Composable
actual fun rememberBundledText(name: String): String? {
    val state: State<String?> = produceState<String?>(null, name) { value = withContext(Dispatchers.IO) { bundledText(name) } }
    return state.value
}
