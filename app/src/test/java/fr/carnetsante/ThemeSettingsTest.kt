package fr.carnetsante

import fr.carnetsante.ui.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeSettingsTest {
    @Test fun aStoredChoiceIsReadBack() {
        ThemeMode.entries.forEach { assertEquals(it, ThemeSettings.parse(it.name)) }
    }

    @Test fun nothingStoredOrUnknownFollowsThePhone() {
        assertEquals(ThemeMode.SYSTEM, ThemeSettings.parse(null))
        assertEquals(ThemeMode.SYSTEM, ThemeSettings.parse("SEPIA"))
    }

    @Test fun theChoicesReadClairSombreSysteme() {
        assertEquals(listOf("Clair", "Sombre", "Système"), listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM).map { it.label })
    }
}
