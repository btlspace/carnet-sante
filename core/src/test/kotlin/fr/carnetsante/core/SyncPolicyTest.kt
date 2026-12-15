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
}
