package fr.carnetsante

import fr.carnetsante.ui.ShellTabs
import org.junit.Assert.*
import org.junit.Test

class ShellTabsTest {
    @Test fun backFromATabHomeGoesToAccueilThenLeaves() {
        assertNull(ShellTabs.back(ShellTabs.HOME))
        assertEquals(ShellTabs.HOME, ShellTabs.back(ShellTabs.TRACKING))
        assertEquals(ShellTabs.HOME, ShellTabs.back(ShellTabs.RECORD))
    }

    @Test fun aStoredIndexOutsideTheTabsFallsBackToAccueil() {
        assertEquals(ShellTabs.HOME, ShellTabs.valid(7))
        assertEquals(2, ShellTabs.valid(2))
    }

    @Test fun theTabsAreAccueilSuiviCarnet() {
        assertEquals(listOf("Accueil", "Suivi", "Carnet"), ShellTabs.titles)
    }
}
