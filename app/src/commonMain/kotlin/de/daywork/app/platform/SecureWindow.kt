package de.daywork.app.platform

import androidx.compose.runtime.Composable

/** While in the composition, the window it is in is kept out of screenshots and the app switcher (Android only). */
@Composable
expect fun SecureWindow()
