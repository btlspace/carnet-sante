package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class ShareDiffTest {
    private val device = "0123456789abcdef"
    private fun clock() = ShareClock(device, now = object : () -> Long { var t = 1_000_000L; override fun invoke() = t++ })
    private fun meta() = ShareMeta("space", "a", device)
    private val bases = HashMap<String, Entry>()
    private fun record(profile: String, title: String, notes: String = "") =
        bases.getOrPut("$profile/$title") { Clinical.create(profile, ClinicalInput(Category.CONSULTATION, title, "2026-11-10")).copy(id = "e1") }.copy(notes = notes)
    private val profiles = listOf(Profile("a", "Sam"), Profile("b", "Lou"))
    private val empty = Snapshot(profiles = profiles)
    private fun withEntry(e: Entry) = empty.copy(entries = listOf(e))
    private fun hc(id: String) = Entry(
        id = id, profileId = "a", category = Category.MEASURE, title = "Poids", date = "2026-11-17", source = Source.HEALTH_CONNECT, sourceKey = "k$id", healthType = "Weight",
        resource = buildJsonObject { put("resourceType", "Observation"); put("status", "final") },
    )

    @Test fun newEntryEmitsOneRegisterOp() {
        val next = withEntry(record("a", "Visite"))
        val out = ShareDiff.record(empty, next, meta(), clock())
        val op = out.pending.single()
        assertEquals(Triple("ENTRY/e1", "entry", ""), Triple(op.row, op.field, op.prev))
        assertEquals(ShareRows.of(next, "a").getValue(RowKey(RowKind.ENTRY, "e1")).getValue("entry"), op.value)
        assertEquals(device, out.creators["ENTRY/e1"])
        assertEquals(Stamp(op.at), out.stamps["ENTRY/e1#entry"])
        assertEquals(out.clock, op.at)
    }

    // B14: only the records that changed are flattened; the ops are those of a diff of every row.
    @Test fun diffOfChangedRecordsOnlyGivesTheOpsOfAFullDiff() {
        val many = (1..2_000).map { hc("h$it") }
        val old = empty.copy(entries = many)
        val base = ShareDiff.record(empty, old, meta(), clock()).copy(pending = emptyList())
        val next = old.copy(entries = old.entries.mapNotNull {
            when (it.id) {
                "h5" -> it.copy(notes = "Après le repas")            // edited
                "h6" -> null                                          // deleted
                "h7" -> it.copy(profileId = "b")                      // moved to another profile
                "h8" -> it.copy()                                     // same values, another instance
                else -> it
            }
        } + hc("h9999"))
        fun fixed() = ShareClock(device, Hlc.parse(base.clock)) { 2_000_000L }
        val fast = ShareDiff.record(old, next, base, fixed())
        val full = ShareDiff.recordRows(ShareRows.of(old, "a"), ShareRows.of(next, "a"), base, fixed())
        assertEquals(full.pending, fast.pending)
        assertEquals(listOf("ENTRY/h5", "ENTRY/h9999", "ENTRY/h6", "ENTRY/h7"), fast.pending.map { it.row })
        assertEquals(full.stamps, fast.stamps); assertEquals(full.tombstones, fast.tombstones)
    }

    @Test fun editEmitsTheWholeRevisionWithPrev() {
        val created = ShareDiff.record(empty, withEntry(record("a", "Visite")), meta(), clock())
        val out = ShareDiff.record(withEntry(record("a", "Visite")), withEntry(record("a", "Visite", notes = "RAS")), created.copy(pending = emptyList()), ShareClock(device, Hlc.parse(created.clock)))
        val op = out.pending.single()
        assertEquals("ENTRY/e1", op.row); assertEquals("entry", op.field)
        assertEquals(JsonPrimitive("RAS"), op.value!!.jsonObject["notes"]); assertEquals(JsonPrimitive("Visite"), op.value!!.jsonObject["title"])
        assertEquals(created.stamps.getValue("ENTRY/e1#entry").at, op.prev)
        assertEquals(Stamp(op.at, op.prev), out.stamps["ENTRY/e1#entry"])
        assertTrue(op.at > op.prev)
    }

    @Test fun deleteEmitsTombstoneWithTheStampOfEveryField() {
        val old = withEntry(record("a", "Visite"))
        val created = ShareDiff.record(empty, old, meta(), clock())
        val out = ShareDiff.record(old, empty, created.copy(pending = emptyList()), ShareClock(device, Hlc.parse(created.clock)))
        val op = out.pending.single()
        assertEquals("ENTRY/e1", op.row); assertEquals("*", op.field); assertEquals("", op.prev)
        val seen = mapOf("entry" to created.stamps.getValue("ENTRY/e1#entry").at)
        assertEquals(JsonObject(seen.mapValues { JsonPrimitive(it.value) }), op.value)
        assertEquals(Tombstone(op.at, seen, ShareRows.of(old, "a").getValue(RowKey(RowKind.ENTRY, "e1"))), out.tombstones["ENTRY/e1"])
    }

    @Test fun undoKeepsTheCreatorRecorded() {
        val old = withEntry(record("a", "Visite"))
        val created = ShareDiff.record(empty, old, meta(), clock()).let { it.copy(pending = emptyList(), creators = mapOf("ENTRY/e1" to "fedcba9876543210")) }
        val deleted = ShareDiff.record(old, empty, created, ShareClock(device, Hlc.parse(created.clock)))
        val back = ShareDiff.record(empty, old, deleted.copy(pending = emptyList()), ShareClock(device, Hlc.parse(deleted.clock)))
        assertEquals("fedcba9876543210", back.creators["ENTRY/e1"])
    }

    @Test fun stockEventRemovalEmitsNull() {
        val e1 = StockEvent("s1", "2026-11-01T08:00:00+01:00", 30.0)
        val e2 = StockEvent("s2", "2026-11-10T08:00:00+01:00", 2.0, refill = true)
        fun snap(vararg ev: StockEvent) = empty.copy(directory = listOf(DirectoryItem("med", DirectoryKind.MEDICATION, "Lévothyroxine", profileId = "a", stock = ev.toList())))
        val created = ShareDiff.record(empty, snap(e1, e2), meta(), clock())
        val out = ShareDiff.record(snap(e1, e2), snap(e1), created.copy(pending = emptyList()), ShareClock(device, Hlc.parse(created.clock)))
        val op = out.pending.single()
        assertEquals(Triple("DIRECTORY/med", "stock:s2", JsonNull), Triple(op.row, op.field, op.value))
        assertEquals(created.stamps.getValue("DIRECTORY/med#stock:s2").at, op.prev)
    }

    @Test fun otherProfileChangesEmitNothing() {
        val out = ShareDiff.record(empty, withEntry(record("b", "Visite")), meta(), clock())
        assertEquals(empty.profiles.size, 2)
        assertTrue(out.pending.isEmpty()); assertTrue(out.stamps.isEmpty()); assertEquals("", out.clock)
        val renamed = ShareDiff.record(empty, empty.copy(profiles = listOf(Profile("a", "Sam"), Profile("b", "Autre"))), meta(), clock())
        assertTrue(renamed.pending.isEmpty())
    }

    @Test fun clockIsKeptWhenNothingIsStamped() {
        val saved = Hlc(2_000_000L, 3, device).toString()
        val out = ShareDiff.record(empty, empty, meta().copy(clock = saved), ShareClock(device))
        assertEquals(saved, out.clock)
    }

    @Test fun deletingTheSharedProfileSendsNothing() {
        val old = withEntry(record("a", "Visite"))
        val created = ShareDiff.record(empty, old, meta(), clock()).copy(pending = emptyList())
        val next = Snapshot(profiles = listOf(Profile("b", "Lou")))
        val out = ShareDiff.record(old, next, created, ShareClock(device, Hlc.parse(created.clock)))
        assertTrue(out.pending.isEmpty())
        assertEquals(created.tombstones, out.tombstones)
        assertEquals(created.stamps, out.stamps)
        assertEquals(created, out)
    }

    @Test fun recreatedRowKeepsTombstoneAndPointsAtIt() {
        val old = withEntry(record("a", "Visite"))
        val created = ShareDiff.record(empty, old, meta(), clock())
        val deleted = ShareDiff.record(old, empty, created.copy(pending = emptyList()), ShareClock(device, Hlc.parse(created.clock)))
        assertNotNull(deleted.tombstones["ENTRY/e1"])
        val back = ShareDiff.record(empty, old, deleted.copy(pending = emptyList()), ShareClock(device, Hlc.parse(deleted.clock)))
        assertEquals(deleted.tombstones["ENTRY/e1"], back.tombstones["ENTRY/e1"])     // what the delete saw still counts
        assertTrue(back.pending.isNotEmpty())
        back.pending.forEach { assertEquals(deleted.tombstones.getValue("ENTRY/e1").at, it.prev) }
    }

    @Test fun largeProfileProducesOneCreateBatch() {
        val old = Snapshot(profiles = listOf(Profile("a", "Sam")))
        val next = old.copy(entries = (1..20_000).map { hc("h$it") })
        val perEntry = ShareRows.of(next, "a").getValue(RowKey(RowKind.ENTRY, "h1")).size
        val out = ShareDiff.record(old, next, meta(), clock())
        assertEquals(20_000 * perEntry, out.pending.size)
        assertEquals(20_000, out.creators.size)
        assertEquals(out.pending.size, out.pending.map { it.at }.toSet().size)
    }
}
