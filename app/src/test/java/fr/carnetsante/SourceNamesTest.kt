package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.health.SourceNames
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.*
import org.junit.Test

class SourceNamesTest {
    private fun entry(source: Source, label: String) = Entry(profileId = "p1", category = Category.MEASURE, title = "Poids", source = source, sourceLabel = label, resource = buildJsonObject { })

    @Test fun installedNameWins() { assertEquals("Santé Samsung", SourceNames.label("com.sec.android.app.shealth") { "Santé Samsung" }) }
    @Test fun knownNameIsUsedWhenTheAppIsNotInstalled() { assertEquals("Samsung Health", SourceNames.label("com.sec.android.app.shealth") { null }) }
    @Test fun blankInstalledNameFallsBack() { assertEquals("Withings", SourceNames.label("com.withings.wiscale2") { " " }) }
    @Test fun unknownPackageKeepsItsName() { assertEquals("org.example.tracker", SourceNames.label("org.example.tracker") { null }) }
    @Test fun packageShapes() {
        listOf("com.strava", "fi.polar.polarflow", "com.fitbit.FitbitMobile").forEach { assertTrue(it, SourceNames.looksLikePackage(it)) }
        listOf("Samsung Health", "Health Connect", "", "Dr. Martin", "strava").forEach { assertFalse(it, SourceNames.looksLikePackage(it)) }
    }
    @Test fun relabelRenamesPackageLabelledHealthConnectEntries() {
        val e = entry(Source.HEALTH_CONNECT, "com.withings.wiscale2").copy(version = 3)
        val out = SourceNames.relabel(Snapshot(entries = listOf(e))) { null }.entries.single()
        assertEquals("Withings", out.sourceLabel); assertEquals(e.id, out.id); assertEquals(3L, out.version)
    }
    @Test fun relabelLeavesOtherSourcesAlone() {
        val fhir = entry(Source.FHIR, "com.strava"); val manual = entry(Source.MANUAL, "com.strava"); val done = entry(Source.HEALTH_CONNECT, "Withings")
        val out = SourceNames.relabel(Snapshot(entries = listOf(fhir, manual, done))) { "Autre" }.entries
        assertSame(fhir, out[0]); assertSame(manual, out[1]); assertSame(done, out[2])
    }
    @Test fun relabelReturnsTheSameStateWhenNothingChanges() {
        val state = Snapshot(entries = listOf(entry(Source.HEALTH_CONNECT, "org.example.tracker")))
        assertSame(state, SourceNames.relabel(state) { null })
    }
}
