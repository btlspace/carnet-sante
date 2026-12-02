package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.health.HealthChoices
import org.junit.Assert.*
import org.junit.Test

class HealthChoicesTest {
    @Test fun allTypesAreTheTenMeasures() { assertEquals(10, HealthChoices.allTypes.size); assertTrue("SleepSession" in HealthChoices.allTypes) }
    @Test fun everythingReadsAndWritesEveryType() {
        val c = HealthChoices.everything(SyncConfig(), "p1", history = true)
        assertEquals("p1", c.profileId); assertEquals(HealthChoices.allTypes, c.readTypes); assertEquals(HealthChoices.allTypes, c.writeTypes); assertTrue(c.readHistory)
    }
    @Test fun everythingKeepsTheRestOfTheConfig() {
        val prior = SyncConfig(profileId = "old", tokens = mapOf("Weight" to "t"), lastSync = "2026-01-01T00:00:00Z", historyStart = "2025", aggregates = mapOf("a" to 1.0))
        val c = HealthChoices.everything(prior, "p1", history = false)
        assertEquals(prior.tokens, c.tokens); assertEquals(prior.lastSync, c.lastSync); assertEquals(prior.historyStart, c.historyStart); assertEquals(prior.aggregates, c.aggregates)
    }
    @Test fun everythingWithoutHistory() { assertFalse(HealthChoices.everything(SyncConfig(readHistory = true), "p1", history = false).readHistory) }
    @Test fun setAllOnlyTouchesItsColumn() {
        val a = HealthChoices.setAll(SyncConfig(writeTypes = setOf("Weight")), read = true, checked = true)
        assertEquals(HealthChoices.allTypes, a.readTypes); assertEquals(setOf("Weight"), a.writeTypes)
        val b = HealthChoices.setAll(a, read = false, checked = false)
        assertTrue(b.writeTypes.isEmpty()); assertEquals(HealthChoices.allTypes, b.readTypes)
    }
    @Test fun allSelectedFollowsTheColumn() {
        val missing = SyncConfig(readTypes = HealthChoices.allTypes - "Weight", writeTypes = HealthChoices.allTypes)
        assertFalse(HealthChoices.allSelected(missing, read = true)); assertTrue(HealthChoices.allSelected(missing, read = false))
        assertTrue(HealthChoices.allSelected(missing.copy(readTypes = HealthChoices.allTypes), read = true))
    }
}
