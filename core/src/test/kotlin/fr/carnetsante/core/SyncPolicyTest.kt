package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class SyncPolicyTest {
    private fun entry(version: Long) = Entry(id = "e1", profileId = "a", category = Category.MEASURE, title = "Poids", version = version, resource = buildJsonObject { put("resourceType", "Observation") })

    @Test fun clientVersionAlwaysExceedsEarlierPublishes() {
        val now = 1_765_000_000_000L
        assertEquals(now, SyncPolicy.clientVersion(entry(3), now, 0))
        assertTrue(SyncPolicy.clientVersion(entry(3), now, 0) > 3)
    }
    @Test fun clientVersionNeverFallsBelowTheEntryVersion() {
        assertEquals(5_000_000_000_000L, SyncPolicy.clientVersion(entry(5_000_000_000_000L), 1_765_000_000_000L, 0))
    }
    @Test fun clientVersionExceedsTheLastPublishWhenTheClockGoesBack() {
        val published = SyncPolicy.clientVersion(entry(3), 1_765_000_000_000L, 0)
        // The clock is set back an hour: the next publish still goes above the last one, so Health Connect takes it.
        val next = SyncPolicy.clientVersion(entry(4), 1_765_000_000_000L - 3_600_000L, published)
        assertEquals(published + 1, next)
        assertEquals(next + 1, SyncPolicy.clientVersion(entry(5), next - 1, next))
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

    @Test fun ownImportsAreTheHealthConnectRecordsOfUnsharedProfiles() {
        val manual = Entry(id = "m", profileId = "a", category = Category.MEASURE, title = "Poids", resource = buildJsonObject { put("resourceType", "Observation") })
        val state = Snapshot(profiles = listOf(Profile("a", "Sam"), Profile("b", "Léa")), entries = listOf(
            hc("a1", "k1"), hc("a2", "k2"), hc("a-daily", "daily:Steps:2026-11-10"), manual, hc("b1", "k3", profile = "b"),
        ))
        assertEquals(listOf("a" to "k1", "a" to "k2", "b" to "k3"), SyncPolicy.ownImports(state, emptySet()))
        // A shared profile may hold another phone's imports: none is taken as this phone's.
        assertEquals(listOf("a" to "k1", "a" to "k2"), SyncPolicy.ownImports(state, setOf("b")))
    }

    @Test fun acknowledgeMarksPublishedOnlyWhenTheContentSentIsStillCurrent() {
        val sent = entry(5).copy(notes = "avant")
        val same = SyncPolicy.acknowledge(sent, sent, "hc1")
        assertEquals("hc1", same.publishedId); assertEquals(5, same.publishedVersion)
        // A revision received during the insert, with a lower version (other phone's clock): stays unpublished, record id kept.
        val received = entry(3).copy(notes = "reçu", publishedVersion = 2)
        val kept = SyncPolicy.acknowledge(received, sent, "hc1")
        assertEquals("hc1", kept.publishedId); assertEquals(2, kept.publishedVersion); assertTrue(kept.version > kept.publishedVersion)
    }
}
