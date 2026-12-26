package de.daywork.android

import android.content.Context
import android.content.res.Configuration
import de.daywork.app.format.Format
import java.util.Locale

/** Context whose resources use the language chosen in the app. */
fun Context.localized(): Context =
    createConfigurationContext(Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(Format.language.tag)) })
