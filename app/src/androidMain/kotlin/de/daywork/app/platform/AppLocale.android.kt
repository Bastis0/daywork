package de.daywork.app.platform

import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import de.daywork.app.format.Language
import java.util.Locale

actual fun deviceLanguageTag(): String = Resources.getSystem().configuration.locales[0].toLanguageTag()

@Composable
internal actual fun PlatformLocale(language: Language, content: @Composable () -> Unit) {
    val locale = Locale.forLanguageTag(language.localeTag)
    // Android resets the default on configuration changes; the activity is recreated then and this runs again.
    val current = LocaleList.getDefault()[0]
    if (current.language != locale.language || (current.country == "QO") != (locale.country == "QO")) LocaleList.setDefault(LocaleList(locale))
    val config = Configuration(LocalConfiguration.current).apply { setLocale(locale) }
    CompositionLocalProvider(LocalConfiguration provides config, content = content)
}
