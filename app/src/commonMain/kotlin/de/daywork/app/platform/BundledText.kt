package de.daywork.app.platform

import androidx.compose.runtime.Composable

/**
 * A text file bundled at build time (LICENSE.txt, THIRD-PARTY-NOTICES.txt; see the handbuch task in app/build.gradle.kts):
 * desktop reads it from the classpath, Android from the APK's assets. Null while loading or when it is missing.
 */
@Composable
expect fun rememberBundledText(name: String): String?
