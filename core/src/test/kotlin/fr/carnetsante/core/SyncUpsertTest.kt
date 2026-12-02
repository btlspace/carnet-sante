package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class SyncUpsertTest {
    private fun hc(id: String, key: String, title: String = key, profile: String = "a") = Entry(
        id = id, profileId = profile, category = Category.MEASURE, title = title, date = "2026-11-17", source = Source.HEALTH_CONNECT, sourceKey = key, healthType = "Weight",
        resource = buildJsonObject { put("resourceType", "Observation"); put("status", "final"); putJsonObject("code") { put("text", title) } }
    )
    private val manual = Entry(id = "m1", profileId = "a", category = Category.MEASURE, title = "Poids", resource = buildJsonObject { put("resourceType", "Observation") })
    private val state = Snapshot(profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")), entries = listOf(manual, hc("e1", "r1"), hc("e2", "r2"), hc("b1", "r1", profile = "b")))

    @Test fun updatedRecordKeepsItsEntryIdAndNewOnesAreAdded() {
        val next = SyncPolicy.upsertAll(state, "a", listOf(hc("tmp1", "r1", "Nouveau"), hc("tmp3", "r3")))
        assertEquals(listOf("m1", "e2", "b1", "e1", "tmp3"), next.entries.map { it.id })
        assertEquals("Nouveau", next.entries.single { it.id == "e1" }.title)
        // The other profile's entry with the same source key is not touched.
        assertEquals("r1", next.entries.single { it.id == "b1" }.title)
        next.validate()
    }
    @Test fun aRecordSeenTwiceKeepsOneEntryWithTheLastValue() {
        val next = SyncPolicy.upsertAll(state, "a", listOf(hc("x", "r9", "premier"), hc("y", "r9", "second")))
        val added = next.entries.filter { it.sourceKey == "r9" }
        assertEquals(1, added.size); assertEquals("x", added.single().id); assertEquals("second", added.single().title)
        next.validate()
    }
    @Test fun sameResultAsOneByOneUpsertOnALargeBatch() {
        val incoming = (0 until 20000).map { hc("n$it", "k${it % 15000}", "v$it") }
        val started = System.nanoTime()
        val next = SyncPolicy.upsertAll(state, "a", incoming)
        assertTrue(System.nanoTime() - started < 2_000_000_000L, "20 000 records must merge in well under two seconds")
        assertEquals(state.entries.size + 15000, next.entries.size)
        assertEquals("v19999", next.entries.single { it.sourceKey == "k4999" }.title)
        next.validate()
    }
    @Test fun emptyBatchReturnsTheSameState() { assertSame(state, SyncPolicy.upsertAll(state, "a", emptyList())) }
}
