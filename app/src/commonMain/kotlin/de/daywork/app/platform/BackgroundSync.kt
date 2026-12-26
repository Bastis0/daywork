package de.daywork.app.platform

import de.daywork.app.settings.SyncInterval
import de.daywork.app.settings.minutesOrNull

/** Android background sync period; WorkManager allows at least 15 min. null = no background sync. */
fun backgroundPeriodMinutes(interval: SyncInterval, configured: Boolean): Int? {
    if (!configured) return null
    return interval.minutesOrNull?.coerceAtLeast(MIN_BACKGROUND_MINUTES)
}

const val MIN_BACKGROUND_MINUTES = 15
