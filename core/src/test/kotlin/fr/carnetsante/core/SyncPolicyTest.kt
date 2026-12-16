package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class SyncPolicyTest {
    private fun entry(version: Long) = Entry(id = "e1", profileId = "a", category = Category.MEASURE, title = "Poids", version = version, resource = buildJsonObject { put("resourceType", "Observation") })

    @Test fun clientVersionAlwaysExceedsEarlierPublishes() {
        val now = 1_765_000_000_000L
        assertEquals(now, SyncPolicy.clientVersion(entry(3), now))
        assertTrue(SyncPolicy.clientVersion(entry(3), now) > 3)
    }
    @Test fun clientVersionNeverFallsBelowTheEntryVersion() {
        assertEquals(5_000_000_000_000L, SyncPolicy.clientVersion(entry(5_000_000_000_000L), 1_765_000_000_000L))
    }

    private fun hc(id: String, key: String, date: String = "2026-11-10T08:00:00Z", profile: String = "a", type: String = "Weight") =
        Entry(id = id, profileId = profile, category = Category.MEASURE, title = "Poids", date = date, source = Source.HEALTH_CONNECT, sourceKey = key,
            healthType = type, resource = buildJsonObject { put("resourceType", "Observation") })

    @Test fun sweepDeactivatesOnlyWhatThisPhoneImported() {
        val from = java.time.Instant.parse("2026-11-01T00:00:00Z"); val to = java.time.Instant.parse("2026-12-01T00:00:00Z")
        val state = Snapshot(profiles = listOf(Profile("a", "Sam"), Profile("b", "Léa")), entries = listOf(
            hc("mine-gone", "k1"),                         // imported here, no longer in Health Connect: deactivated
            hc("mine-seen", "k2"),                         // imported here and read again: kept
            hc("theirs", "k3"),                            // imported by the other phone of the share: kept
            hc("mine-old", "k4", date = "2026-10-01T08:00:00Z"),   // outside the period read: kept
            hc("mine-other-type", "k5", type = "BloodPressure"),
            hc("mine-other-profile", "k6", profile = "b"),
        ))
        val swept = SyncPolicy.sweep(state, "a", "Weight", from, to, seen = setOf("k2"), imported = setOf("k1", "k2", "k4", "k5", "k6"))
        assertEquals(listOf("mine-gone"), swept.entries.filter { !it.active }.map { it.id })
        // Without the local mark nothing is deactivated, whatever the read returned.
        assertEquals(state, SyncPolicy.sweep(state, "a", "Weight", from, to, seen = emptySet(), imported = emptySet()))
    }
}
