package de.daywork.app.platform

import androidx.compose.runtime.Composable

/**
 * Shows the user manual (docs/handbuch, bundled at build time as one self-contained HTML file) and calls [onClose] when
 * done: the desktop opens it in the browser, Android in a full-screen view inside the app.
 */
@Composable
expect fun ManualHost(onClose: () -> Unit)
