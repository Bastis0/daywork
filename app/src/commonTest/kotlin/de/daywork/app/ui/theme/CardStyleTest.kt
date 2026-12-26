package de.daywork.app.ui.theme

import de.daywork.app.settings.Appearance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardStyleTest {
    @Test fun ruhigIsFlatterAndSquarer() {
        assertTrue(cardRadiusDp(Appearance.RUHIG) < cardRadiusDp(Appearance.WEICH))
        assertEquals(0, cardElevationDp(Appearance.RUHIG))
        assertTrue(cardHairline(Appearance.RUHIG))
        assertEquals(false, cardHairline(Appearance.WEICH))
    }
}
