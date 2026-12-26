package de.daywork.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import de.daywork.app.settings.ThemeMode
import de.daywork.app.state.AppState
import de.daywork.app.ui.AppShell
import de.daywork.app.ui.theme.DayWorkTheme

@Composable
fun App(state: AppState, dataPath: String = "", desktop: de.daywork.app.platform.DesktopOptions? = null, keys: de.daywork.app.ui.ShellKeys? = null, files: de.daywork.app.platform.FilePort? = null, phone: de.daywork.app.platform.PhoneOptions? = null) {
    val ui by state.ui.collectAsState()
    val dark = when (ui.settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val scaled = androidx.compose.ui.unit.Density(density.density * ui.settings.uiScale, density.fontScale)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides scaled) {
        de.daywork.app.platform.ProvideLanguage(de.daywork.app.format.Format.language) {
            DayWorkTheme(dark = dark, appearance = ui.settings.appearance, reduceMotion = ui.settings.reduceMotion) {
                androidx.compose.runtime.CompositionLocalProvider(de.daywork.app.platform.LocalPhone provides phone) { AppShell(state, dataPath, desktop, keys, files = files) }
            }
        }
    }
}
