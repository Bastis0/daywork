package de.daywork.app.platform

import androidx.compose.runtime.Composable
import de.daywork.app.format.Language
import java.util.Locale

/** Read before [PlatformLocale] changes the default (AppState asks first). */
private val deviceTag: String = Locale.getDefault().toLanguageTag()

actual fun deviceLanguageTag(): String = deviceTag

@Composable
internal actual fun PlatformLocale(language: Language, content: @Composable () -> Unit) {
    deviceLanguageTag()
    val locale = Locale.forLanguageTag(language.localeTag)
    val current = Locale.getDefault()
    if (current.language != locale.language || (current.country == "QO") != (locale.country == "QO")) Locale.setDefault(locale)
    content()
}
