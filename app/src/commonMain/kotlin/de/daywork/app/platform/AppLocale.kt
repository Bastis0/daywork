package de.daywork.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import de.daywork.app.format.Language

/** Language tag of the device, unaffected by the language chosen in the app. */
expect fun deviceLanguageTag(): String

/** Makes [language] the process locale (string resources look it up there) and provides it where the platform needs it. */
@Composable
internal expect fun PlatformLocale(language: Language, content: @Composable () -> Unit)

/** Static: a change recomposes everything below (stringResource calls included) and keeps remembered state. */
val LocalLanguage: ProvidableCompositionLocal<Language> = staticCompositionLocalOf { Language.DE }

@Composable
fun ProvideLanguage(language: Language, content: @Composable () -> Unit) {
    PlatformLocale(language) { CompositionLocalProvider(LocalLanguage provides language, content = content) }
}
