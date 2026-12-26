package de.daywork.app.platform

/** Minimum period of automatic sync in the background on this platform (Android: 15 min), null = none. */
expect val backgroundSyncMinimumMinutes: Int?

/** Operated by touch (phone, tablet): double tap has a meaning there. */
expect val touchPlatform: Boolean

val LocalTouch: androidx.compose.runtime.ProvidableCompositionLocal<Boolean> = androidx.compose.runtime.staticCompositionLocalOf { touchPlatform }
