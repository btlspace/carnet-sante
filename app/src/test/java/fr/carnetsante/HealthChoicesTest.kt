package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.health.HealthChoices
import org.junit.Assert.*
import org.junit.Test

class HealthChoicesTest {
    @Test fun headCircumferenceStaysInTheCarnet() {
        assertTrue(measures.any { it.type == "HeadCircumference" })
        assertTrue("HeadCircumference" !in HealthChoices.allTypes)
    }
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
    private fun entry(id: String, type: String, date: String, profile: String = "p1", active: Boolean = true) =
        Entry(id = id, profileId = profile, category = Category.MEASURE, title = type, date = date, resource = kotlinx.serialization.json.JsonObject(emptyMap()), healthType = type, active = active)
    @Test fun countLines() {
        assertTrue(HealthChoices.countLines(Snapshot()).isEmpty())
        val vault = listOf(
            entry("a", "OxygenSaturation", "2026-11-30T08:00:00+01:00"), entry("b", "OxygenSaturation", "2026-11-30T09:00:00+01:00"),
            entry("c", "OxygenSaturation", "2026-11-30T10:00:00+01:00", active = false), entry("d", "OxygenSaturation", "2026-11-30T10:00:00+01:00", profile = "p2"),
            entry("e", "Steps", "2026-11-29T00:00:00+01:00"), entry("f", "Steps", "2026-11-30T00:00:00+01:00"), entry("g", "Steps", "2026-11-30T12:00:00+01:00"))
        val sync = SyncConfig(profileId = "p1", lastCounts = mapOf("OxygenSaturation" to 0, "Steps" to 3, "SleepSession" to -1))
        assertEquals(listOf("SpO₂ : 0 nouvelle mesure · 2 dans le carnet", "Pas : 3 nouveaux jours · 2 dans le carnet", "Sommeil : non autorisé"),
            HealthChoices.countLines(Snapshot(entries = vault, sync = sync)))
        assertEquals(listOf("Fréquence cardiaque : 0 nouveau jour · 0 dans le carnet", "SpO₂ : 2 nouvelles mesures · 0 dans le carnet", "Pas : 1 nouveau jour · 0 dans le carnet",
            "Sommeil : 3 nouvelles sessions · 0 dans le carnet", "Séance d’activité : 1 nouvelle séance · 1 dans le carnet", "Calories et distance : 1 séance mesurée"),
            HealthChoices.countLines(Snapshot(entries = listOf(entry("s", "ExerciseSession", "2026-11-30T18:00:00+01:00")), sync = SyncConfig(profileId = "p1",
                lastCounts = mapOf("ExerciseSession" to 1, "SessionMetrics" to 1, "Steps" to 1, "OxygenSaturation" to 2, "HeartRate" to 0, "SleepSession" to 3)))))
        assertEquals(listOf("Séance d’activité : 2 nouvelles séances · 0 dans le carnet", "Calories et distance : non autorisé"),
            HealthChoices.countLines(Snapshot(sync = SyncConfig(profileId = "p1", lastCounts = mapOf("ExerciseSession" to 2, "SessionMetrics" to -1)))))
        assertEquals(listOf("Calories et distance : 4 séances mesurées"),
            HealthChoices.countLines(Snapshot(sync = SyncConfig(profileId = "p1", lastCounts = mapOf("ExerciseSession" to 0, "SessionMetrics" to 4)))).drop(1))
    }

    // B19: the end of a sync changes tokens, last date and counts, not the choices: the page keeps what is being ticked.
    @Test fun aSyncDoesNotChangeTheChoices() {
        val before = SyncConfig(profileId = "p1", readTypes = setOf("Weight"), writeTypes = setOf("Steps"), readHistory = true)
        val after = before.copy(tokens = mapOf("Weight" to "t2"), lastSync = "2026-12-16T10:00:00Z", lastCounts = mapOf("Weight" to 3), aggregates = mapOf("a" to 2.0))
        assertEquals(HealthChoices.choices(before), HealthChoices.choices(after))
        assertNotEquals(HealthChoices.choices(before), HealthChoices.choices(before.copy(readTypes = setOf("Steps"))))
    }
    @Test fun savingTheChoicesKeepsWhatASyncWrote() {
        val opened = SyncConfig(profileId = "p1", readTypes = setOf("Weight"), tokens = mapOf("Weight" to "t1"), lastSync = "2026-12-16T09:00:00Z")
        val current = opened.copy(tokens = mapOf("Weight" to "t2"), lastSync = "2026-12-16T10:00:00Z", lastCounts = mapOf("Weight" to 3))
        val saved = HealthChoices.applied(current, opened.copy(writeTypes = setOf("Weight")))
        assertEquals(setOf("Weight"), saved.writeTypes); assertEquals(mapOf("Weight" to "t2"), saved.tokens)
        assertEquals("2026-12-16T10:00:00Z", saved.lastSync); assertEquals(mapOf("Weight" to 3), saved.lastCounts)
    }
}
