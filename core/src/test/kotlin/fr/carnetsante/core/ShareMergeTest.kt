package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class ShareMergeTest {
    private var time = 1_765_000_000_000L
    private val day = 86_400_000L

    /** One phone sharing profile "a": its vault, its sync metadata and its clock (wall time = shared test time + [skew]). */
    private inner class Phone(device: String, var state: Snapshot = Snapshot(), skew: Long = 0) {
        val clock = ShareClock(device, now = { time++ + skew })
        var meta = ShareMeta("space", "a", device)
        fun edit(change: (Snapshot) -> Snapshot) { val next = change(state).validate(); meta = ShareDiff.record(state, next, meta, clock); state = next }
        fun send(): List<ShareOp> = meta.pending.also { meta = meta.copy(pending = emptyList()) }
        fun receive(ops: List<ShareOp>): ShareResult = ShareMerge.apply(state, meta, ops, clock).also { state = it.state; meta = it.meta }
        fun rows() = ShareRows.of(state, "a")
        fun entry(id: String) = state.entries.singleOrNull { it.id == id }
    }

    private val ids = listOf("aaaaaaaaaaaaaaaa", "bbbbbbbbbbbbbbbb", "cccccccccccccccc", "dddddddddddddddd")
    private fun record(id: String, title: String) = Clinical.create("a", ClinicalInput(Category.CONSULTATION, title, "2026-11-10")).copy(id = id)
    private val s1 = StockEvent("s1", "2026-11-01T08:00:00+01:00", 30.0)
    private val med = DirectoryItem("med", DirectoryKind.MEDICATION, "Lévothyroxine 75 µg", profileId = "a", stock = listOf(s1))
    private val folder = Dossier("dx", "a", "Thyroïde")
    private val base = Snapshot(profiles = listOf(Profile("a", "Sam")), entries = listOf(record("e1", "Visite"), record("e2", "Bilan")), directory = listOf(med), dossiers = listOf(folder))
    private fun Snapshot.withEntry(id: String, change: (Entry) -> Entry) = copy(entries = entries.map { if (it.id == id) change(it) else it })
    private fun Snapshot.withDossier(id: String, change: (Dossier) -> Dossier) = copy(dossiers = dossiers.map { if (it.id == id) change(it) else it })
    private fun Snapshot.revise(id: String, title: String, notes: String) =
        putEntry(Clinical.revise(entries.single { it.id == id }, ClinicalInput(Category.CONSULTATION, title, "2026-11-10", notes = notes)))
    private fun Phone.dossier(id: String) = state.dossiers.singleOrNull { it.id == id }
    private fun Phone.whole(id: String) = rows().getValue(RowKey(RowKind.ENTRY, id)).getValue("entry")
    private fun Snapshot.withStock(change: (List<StockEvent>) -> List<StockEvent>) = copy(directory = directory.map { if (it.id == "med") it.copy(stock = change(it.stock)) else it })

    private var creation = emptyList<ShareOp>()

    /** [n] phones sharing [base]: the first creates it, the others receive it. */
    private fun phones(n: Int, skews: List<Long> = List(n) { 0L }): List<Phone> {
        val all = (0 until n).map { Phone(ids[it], skew = skews[it]) }
        all[0].edit { base }
        creation = all[0].send()
        all.drop(1).forEach { it.receive(creation) }
        return all
    }

    /** Same data on every phone: rows and tombstoned rows. Conflicts are a per-phone record and are asserted by each scenario. */
    private fun assertSame(vararg phones: Phone) {
        phones.drop(1).forEach { assertEquals(phones[0].rows(), it.rows()); assertEquals(phones[0].meta.tombstones.keys, it.meta.tombstones.keys) }
    }

    @Test fun firstReceiveCreatesTheProfile() {
        val (a, b) = phones(2)
        assertEquals(a.rows(), b.rows())
        assertEquals(base.entries, b.state.entries)
        assertEquals(ids[0], b.meta.creators["ENTRY/e1"])
        assertEquals(a.meta.stamps, b.meta.stamps)
        assertEquals(b.clock.latest.toString(), b.meta.clock)
    }

    @Test fun concurrentCreatesAreBothKept() {
        val (a, b) = phones(2)
        a.edit { it.copy(entries = it.entries + record("e3", "Radio")) }
        b.edit { it.copy(entries = it.entries + record("e4", "Échographie")) }
        val fromA = a.send(); val fromB = b.send()
        assertTrue(a.receive(fromB).conflicts.isEmpty()); assertTrue(b.receive(fromA).conflicts.isEmpty())
        assertSame(a, b)
        assertEquals(setOf("e1", "e2", "e3", "e4"), a.state.entries.map { it.id }.toSet())
        assertEquals(ids[1], a.meta.creators["ENTRY/e4"]); assertEquals(ids[0], b.meta.creators["ENTRY/e3"])
        assertTrue(a.meta.conflicts.isEmpty())
    }

    @Test fun differentFieldsMerge() {
        val (a, b) = phones(2)
        a.edit { it.withDossier("dx") { d -> d.copy(notes = "Bilan tous les 6 mois") } }
        b.edit { it.withDossier("dx") { d -> d.copy(title = "Thyroïde (Hashimoto)") } }
        val fromA = a.send(); val fromB = b.send()
        a.receive(fromB); b.receive(fromA)
        assertSame(a, b)
        assertEquals(Dossier("dx", "a", "Thyroïde (Hashimoto)", "Bilan tous les 6 mois"), a.dossier("dx"))
        assertTrue(a.meta.conflicts.isEmpty()); assertTrue(b.meta.conflicts.isEmpty())
    }

    @Test fun entryRevisionsAreOneRegister() {
        val (a, b) = phones(2)
        a.edit { it.revise("e1", "Visite annuelle", "") }
        b.edit { it.revise("e1", "Visite", "RAS") }
        val lost = a.whole("e1")
        val fromA = a.send(); val fromB = b.send()
        val revised = b.entry("e1")!!
        assertEquals(listOf("entry"), (fromA + fromB).map { it.field }.distinct())
        val expected = ShareConflict("ENTRY/e1", "entry", lost, fromA.single().at, fromB.single().at)
        assertEquals(listOf(expected), a.receive(fromB).conflicts); assertEquals(listOf(expected), b.receive(fromA).conflicts)
        assertSame(a, b)
        listOf(a, b).forEach { p ->
            assertEquals(revised, p.entry("e1"))   // the latest revision whole: title, notes, resource and version agree
            assertEquals("Visite", p.entry("e1")!!.title); assertEquals("RAS", p.entry("e1")!!.notes); assertEquals(2, p.entry("e1")!!.version)
        }
        assertEquals(JsonPrimitive("Visite annuelle"), (a.meta.conflicts.single().lost as JsonObject)["title"])
    }

    @Test fun sameFieldLastWriterWinsAndLoserIsKept() {
        val (a, b) = phones(2)
        a.edit { it.withEntry("e1") { e -> e.copy(notes = "Tension 12/8") } }
        b.edit { it.withEntry("e1") { e -> e.copy(notes = "Tension 13/8") } }
        val fromA = a.send(); val fromB = b.send()
        val lostAt = fromA.single().at; val keptAt = fromB.single().at
        val expected = ShareConflict("ENTRY/e1", "entry", a.whole("e1"), lostAt, keptAt)
        assertEquals(listOf(expected), a.receive(fromB).conflicts)
        assertEquals(listOf(expected), b.receive(fromA).conflicts)
        assertSame(a, b)
        assertEquals("Tension 13/8", a.entry("e1")!!.notes)
        assertEquals(listOf(expected), a.meta.conflicts); assertEquals(listOf(expected), b.meta.conflicts)
        // The same packet again changes nothing and reports nothing new.
        val again = a.receive(fromB)
        assertTrue(again.conflicts.isEmpty()); assertEquals(listOf(expected), a.meta.conflicts); assertEquals("Tension 13/8", a.entry("e1")!!.notes)
    }

    @Test fun editBeatsUnseenDelete() {
        val (a, b) = phones(2)
        a.edit { it.copy(entries = it.entries.filter { e -> e.id != "e2" }) }
        b.edit { it.withEntry("e2") { e -> e.copy(notes = "À refaire") } }
        val fromA = a.send(); val fromB = b.send()
        val delete = fromA.single { it.field == "*" }
        val restoredOnA = a.receive(fromB).conflicts
        val restoredOnB = b.receive(fromA).conflicts
        assertSame(a, b)
        assertEquals("À refaire", a.entry("e2")!!.notes); assertEquals(base.entries[1].title, a.entry("e2")!!.title)
        assertNotNull(a.meta.tombstones["ENTRY/e2"])                                // kept under the live row, for a later delete
        val expected = ShareConflict("ENTRY/e2", "*", null, delete.at, "", restored = true)
        assertEquals(listOf(expected), restoredOnA); assertEquals(listOf(expected), restoredOnB)
    }

    @Test fun deleteAfterSeenEditDeletes() {
        val (a, b) = phones(2)
        b.edit { it.withEntry("e2") { e -> e.copy(notes = "À refaire") } }
        a.receive(b.send())
        a.edit { it.copy(entries = it.entries.filter { e -> e.id != "e2" }) }
        assertTrue(b.receive(a.send()).conflicts.isEmpty())
        assertSame(a, b)
        assertNull(b.entry("e2")); assertNotNull(b.meta.tombstones["ENTRY/e2"])
        assertTrue(b.meta.conflicts.isEmpty())
    }

    @Test fun causalEditRecordsNoConflict() {
        val (a, b, c) = phones(3)
        a.edit { it.withEntry("e1") { e -> e.copy(notes = "Tension 12/8") } }
        val fromA = a.send()
        b.receive(fromA)
        b.edit { it.withEntry("e1") { e -> e.copy(notes = "Tension 13/8") } }
        val fromB = b.send()
        assertTrue(c.receive(fromB).conflicts.isEmpty())        // B's edit, based on A's, arrives first
        assertTrue(c.receive(fromA).conflicts.isEmpty())
        a.receive(fromB)
        assertSame(a, b, c)
        assertEquals("Tension 13/8", c.entry("e1")!!.notes)
        listOf(a, b, c).forEach { assertTrue(it.meta.conflicts.isEmpty()) }
    }

    @Test fun undoDeleteRestoresWithoutConflict() {
        val (a, b, c) = phones(3)
        a.edit { it.copy(entries = it.entries.filter { e -> e.id != "e2" }) }
        val delete = a.send()
        a.edit { base }                                          // undo: the same row comes back with its id
        val undo = a.send()
        assertNotNull(a.meta.tombstones["ENTRY/e2"])
        assertTrue(undo.filter { it.row == "ENTRY/e2" }.all { it.prev == delete.single().at })
        assertTrue(b.receive(delete).conflicts.isEmpty()); assertNull(b.entry("e2"))
        assertTrue(b.receive(undo).conflicts.isEmpty())
        assertTrue(c.receive(delete + undo).conflicts.isEmpty())
        assertSame(a, b, c)
        assertEquals(base.entries[1], b.entry("e2"))
        listOf(a, b, c).forEach { assertTrue(it.meta.conflicts.isEmpty()) }
    }

    @Test fun lateEditSeenByTheDeleterStaysDeleted() {
        val (a, b, c) = phones(3)
        b.edit { it.withEntry("e2") { e -> e.copy(notes = "À refaire") } }
        val edit = b.send()
        a.receive(edit)
        a.edit { it.copy(entries = it.entries.filter { e -> e.id != "e2" }) }
        c.receive(a.send())                     // the delete reaches C before the edit it had seen
        assertTrue(c.receive(edit).conflicts.isEmpty())
        assertNull(c.entry("e2"))
    }

    @Test fun editSeenByTheDeleterSurvivesWhenTheDeleteArrivesFirst() {
        val (a, b, c, x) = phones(4)
        b.edit { it.withDossier("dx") { d -> d.copy(notes = "F1") } }
        val edit = b.send()
        a.receive(edit)
        a.edit { it.copy(dossiers = emptyList()) }
        val delete = a.send()
        c.edit { it.withDossier("dx") { d -> d.copy(title = "Thyroïde C") } }   // C saw neither: its edit beats the delete
        val title = c.send()
        a.receive(title); b.receive(delete); b.receive(title); c.receive(delete); c.receive(edit)
        x.receive(delete); x.receive(edit); x.receive(title)
        assertSame(a, b, c, x)
        listOf(a, b, c, x).forEach { assertEquals(Dossier("dx", "a", "Thyroïde C", "F1"), it.dossier("dx")) }
        assertTrue(x.meta.quarantine.isEmpty())
    }

    @Test fun editBeforeItsCreateIsParkedThenApplied() {
        for (editFirst in listOf(true, false)) {
            val (a, b) = phones(2)
            a.edit { it.copy(entries = it.entries + record("e3", "Radio")) }
            val create = a.send()
            b.receive(create)
            b.edit { it.withEntry("e3") { e -> e.copy(notes = "Vu") } }
            val edit = b.send()
            a.receive(edit)
            val x = Phone(ids[3]).also { it.receive(creation) }
            if (editFirst) {
                val parked = x.receive(edit)
                assertTrue(parked.quarantined.isEmpty()); assertEquals(edit, x.meta.parked); assertNull(x.entry("e3"))
                x.receive(edit)                                          // the same packet again: parked once
                assertEquals(edit, x.meta.parked)
                x.receive(create)
            } else { x.receive(create); x.receive(edit) }
            assertSame(a, b, x)
            assertEquals("Vu", x.entry("e3")!!.notes)
            assertTrue(x.meta.quarantine.isEmpty()); assertTrue(x.meta.parked.isEmpty()); assertTrue(x.meta.conflicts.isEmpty())
            assertEquals(ids[0], x.meta.creators["ENTRY/e3"])
        }
    }

    @Test fun unseenEditOfARowDeletedBeforeItsCreateArrivedWaitsForTheCreate() {
        val (a, b, c) = phones(3)
        a.edit { it.copy(entries = it.entries + record("e3", "Radio")) }
        val create = a.send()
        b.receive(create); c.receive(create)
        b.edit { it.copy(entries = it.entries.filter { e -> e.id != "e3" }) }
        val delete = b.send()
        c.edit { it.withEntry("e3") { e -> e.copy(notes = "À revoir") } }   // C never saw the delete: its edit wins
        val edit = c.send()
        a.receive(delete); a.receive(edit); b.receive(edit); c.receive(delete)
        val x = Phone(ids[3]).also { it.receive(creation) }
        x.receive(delete); x.receive(edit); x.receive(create)
        assertSame(a, b, c, x)
        assertEquals("À revoir", x.entry("e3")!!.notes)
        assertTrue(x.meta.quarantine.isEmpty()); assertTrue(x.meta.parked.isEmpty())
    }

    @Test fun unseenEditWaitsForTheCreateEvenAfterASeenEditWasFolded() {
        val (a, b, c, d) = phones(4)
        a.edit { it.copy(dossiers = it.dossiers + Dossier("dn", "a", "Genou")) }
        val create = a.send()
        listOf(b, c, d).forEach { it.receive(create) }
        b.edit { it.withDossier("dn") { f -> f.copy(title = "Genou droit") } }
        val seen = b.send()
        d.receive(seen)
        d.edit { it.copy(dossiers = it.dossiers.filter { f -> f.id != "dn" }) }   // D deletes after seeing B's edit
        val delete = d.send()
        c.edit { it.withDossier("dn") { f -> f.copy(notes = "IRM prévue") } }    // C saw neither: its edit beats the delete
        val unseen = c.send()
        a.receive(seen); a.receive(delete); a.receive(unseen)
        b.receive(delete); b.receive(unseen)
        c.receive(seen); c.receive(delete)
        d.receive(unseen)
        val x = Phone("eeeeeeeeeeeeeeee").also { it.receive(creation) }
        x.receive(delete); x.receive(seen); x.receive(unseen); x.receive(create)
        assertSame(a, b, c, d, x)
        assertEquals(Dossier("dn", "a", "Genou droit", "IRM prévue"), x.dossier("dn"))
        assertTrue(x.meta.quarantine.isEmpty()); assertTrue(x.meta.parked.isEmpty())
    }

    @Test fun deletingARecordWithAPdfLosesToAnUnseenEditOnEveryPhone() {
        val scan = Document("d1", "a", "compte-rendu.pdf", "ab".repeat(32), 12)
        val (a, b, c) = phones(3)
        a.edit { it.putEntry(it.entries.single { e -> e.id == "e1" }, attached = listOf(scan)) }
        val attach = a.send()
        b.receive(attach); c.receive(attach)
        a.edit { it.deleteEntry("e1") }                                           // the unused PDF goes with the record
        val delete = a.send()
        assertEquals(setOf("ENTRY/e1", "DOCUMENT/d1"), delete.filter { it.field == "*" }.map { it.row }.toSet())
        b.edit { it.revise("e1", "Visite", "Revoir le compte-rendu") }
        val edit = b.send()
        a.receive(edit); b.receive(delete)
        val y = Phone(ids[3]).also { it.receive(creation); it.receive(attach) }
        c.receive(edit); c.receive(delete)                                         // a third phone, in both orders
        y.receive(delete); y.receive(edit)
        assertSame(a, b, c, y)
        listOf(a, b, c, y).forEach { p ->
            assertEquals("Revoir le compte-rendu", p.entry("e1")!!.notes); assertEquals(listOf("d1"), p.entry("e1")!!.attachmentIds)
            assertEquals(listOf(scan), p.state.documents)
            assertTrue(p.meta.quarantine.isEmpty())
        }
        assertTrue(b.meta.conflicts.any { it.row == "DOCUMENT/d1" && it.restored })
    }

    @Test fun stockEventsUnion() {
        val (a, b) = phones(2)
        val s2 = StockEvent("s2", "2026-11-10T08:00:00+01:00", 30.0, refill = true)
        val s3 = StockEvent("s3", "2026-11-12T08:00:00+01:00", 1.0)
        a.edit { it.withStock { _ -> listOf(s2) } }          // adds s2, removes s1
        b.edit { it.withStock { st -> st + s3 } }
        val fromA = a.send(); val fromB = b.send()
        a.receive(fromB); b.receive(fromA)
        assertSame(a, b)
        listOf(a, b).forEach { p -> assertEquals(setOf(s2, s3), p.state.directory.single { it.id == "med" }.stock.toSet()) }
        assertTrue(a.meta.conflicts.isEmpty())
    }

    @Test fun quarantineKeepsTheRest() {
        val treatment = Clinical.create("b", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01", details = mapOf("status" to "active"))).copy(id = "t1")
        val receiver = Phone(ids[0], Snapshot(profiles = listOf(Profile("a", "Sam"), Profile("b", "Lou")), entries = listOf(treatment)).validate())
        val sender = Phone(ids[1], Snapshot(profiles = listOf(Profile("a", "Sam"))))
        val intake = Clinical.create("a", ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-12-01T08:04:00+01:00", details = mapOf("treatment" to "t1"))).copy(id = "i1")
        val mood = Clinical.create("a", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01T20:15:00+01:00", value = "4")).copy(id = "m1")
        sender.edit { it.copy(entries = listOf(intake, mood)) }
        val ops = sender.send()
        val result = receiver.receive(ops)
        assertEquals(ops.filter { it.row == "ENTRY/i1" }, result.quarantined)
        assertEquals(result.quarantined, receiver.meta.quarantine)
        assertEquals(listOf("t1", "m1"), receiver.state.entries.map { it.id })
        assertTrue(receiver.meta.stamps.keys.none { it.startsWith("ENTRY/i1#") }); assertTrue(receiver.meta.stamps.keys.any { it.startsWith("ENTRY/m1#") })
        assertNull(receiver.meta.creators["ENTRY/i1"]); assertEquals(ids[1], receiver.meta.creators["ENTRY/m1"])
    }

    @Test fun quarantineDoesNotDependOnRowOrder() {
        val treatment = Clinical.create("b", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01", details = mapOf("status" to "active"))).copy(id = "t1")
        val receiver = Phone(ids[0], Snapshot(profiles = listOf(Profile("a", "Sam"), Profile("b", "Lou")), entries = listOf(treatment)).validate())
        val sender = Phone(ids[1], Snapshot(profiles = listOf(Profile("a", "Sam"))))
        val intake = Clinical.create("a", ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-12-01T08:04:00+01:00", details = mapOf("treatment" to "t1"))).copy(id = "i1")
        val scan = Document("d1", "a", "radio.pdf", "ab".repeat(32), 12)
        val report = record("r1", "Radio").copy(attachmentIds = listOf("d1"))
        sender.edit { it.copy(entries = listOf(report, intake), documents = listOf(scan)) }
        val byRow = sender.send().groupBy { it.row }
        // The record is checked alone before the document it attaches: only the foreign intake may be refused.
        val ops = listOf("ENTRY/r1", "ENTRY/i1", "DOCUMENT/d1").flatMap { byRow.getValue(it) }
        val result = receiver.receive(ops)
        assertEquals(byRow.getValue("ENTRY/i1"), result.quarantined)
        assertEquals(listOf("t1", "r1"), receiver.state.entries.map { it.id }); assertEquals(listOf(scan), receiver.state.documents)
    }

    @Test fun reapplyingAQuarantinedPacketChangesNothing() {
        val treatment = Clinical.create("b", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01", details = mapOf("status" to "active"))).copy(id = "t1")
        val receiver = Phone(ids[0], Snapshot(profiles = listOf(Profile("a", "Sam"), Profile("b", "Lou")), entries = listOf(treatment)).validate())
        val sender = Phone(ids[1], Snapshot(profiles = listOf(Profile("a", "Sam"))))
        val intake = Clinical.create("a", ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-12-01T08:04:00+01:00", details = mapOf("treatment" to "t1"))).copy(id = "i1")
        sender.edit { it.copy(entries = listOf(intake)) }
        val ops = sender.send()
        val first = receiver.receive(ops)
        val second = receiver.receive(ops)
        assertEquals(ops, first.meta.quarantine)
        assertEquals(first.meta, second.meta); assertEquals(first.state, second.state)
    }

    @Test fun malformedOpIsQuarantined() {
        val receiver = Phone(ids[0], Snapshot(profiles = listOf(Profile("a", "Sam"))))
        val bad = listOf(ShareOp("ENTRY/x", "notes", JsonPrimitive("?"), "hier"), ShareOp("NOPE/x", "notes", JsonPrimitive("?"), Hlc(1, 0, ids[1]).toString()))
        val result = receiver.receive(bad)
        assertEquals(bad, result.quarantined); assertEquals(Snapshot(profiles = listOf(Profile("a", "Sam"))), result.state)
    }

    @Test fun unseenEditOfAnotherFieldBeatsTheDeleteEvenWithAnOlderStamp() {
        val (a, b) = phones(2)
        b.edit { it.withDossier("dx") { d -> d.copy(title = "Thyroïde B") } }    // offline, stamped before A's edits
        a.edit { it.withDossier("dx") { d -> d.copy(notes = "Notes A") } }
        a.edit { it.copy(dossiers = emptyList()) }                               // A deletes without having seen B's title
        val fromA = a.send(); val fromB = b.send()
        assertTrue(fromB.single().at < fromA.first().at)
        val x = Phone(ids[3]).also { it.receive(creation) }
        val y = Phone(ids[2]).also { it.receive(creation) }
        a.receive(fromB); b.receive(fromA); x.receive(fromA); x.receive(fromB); y.receive(fromB); y.receive(fromA)
        assertSame(a, b, x, y)
        listOf(a, b, x, y).forEach { p ->
            assertEquals(Dossier("dx", "a", "Thyroïde B", "Notes A"), p.dossier("dx"))
            assertTrue(p.meta.conflicts.any { it.row == "DOSSIER/dx" && it.restored })
        }
    }

    @Test fun deleteThatSawEveryFieldStillDeletesWhateverTheStampOrder() {
        val (a, b) = phones(2)
        b.edit { it.withDossier("dx") { d -> d.copy(title = "Thyroïde B") } }
        a.edit { it.withDossier("dx") { d -> d.copy(notes = "Notes A") } }
        a.receive(b.send())
        a.edit { it.copy(dossiers = emptyList()) }
        val fromA = a.send()
        assertTrue(b.receive(fromA).conflicts.isEmpty())
        assertSame(a, b); assertNull(b.dossier("dx")); assertNotNull(b.meta.tombstones["DOSSIER/dx"])
    }

    @Test fun undoKeepsTheOriginalCreator() {
        val (a, b) = phones(2)
        b.edit { it.copy(entries = it.entries + record("e3", "Prise")) }
        a.receive(b.send())
        a.edit { it.deleteEntry("e3") }
        a.edit { it.copy(entries = it.entries + b.entry("e3")!!) }                 // undo on A
        b.receive(a.send())
        assertSame(a, b)
        assertEquals(ids[1], a.meta.creators["ENTRY/e3"]); assertEquals(ids[1], b.meta.creators["ENTRY/e3"])
    }

    @Test fun linkToARecordStillInTransitAppearsWhenItArrives() {
        val (a, b) = phones(2)
        a.edit { it.copy(entries = it.entries + record("e3", "Radio")) }
        val create = a.send()
        b.receive(create)
        b.edit { it.link("dx", "e3").relate("e1", "e3") }                          // B saw e3, X has not yet
        val linked = b.send()
        val x = Phone(ids[3]).also { it.receive(creation) }
        assertTrue(x.receive(linked).quarantined.isEmpty())
        assertTrue(x.meta.parked.isNotEmpty())
        x.receive(create)
        assertSame(b, x)
        assertTrue(Link("dx", "e3") in x.state.links); assertEquals(listOf("e3"), x.entry("e1")!!.related)
        assertTrue(x.meta.parked.isEmpty()); assertTrue(x.meta.quarantine.isEmpty())
    }

    @Test fun linkToADeletedRecordStaysOutOfTheVaultAndWaits() {
        val (a, b) = phones(2)
        a.edit { it.copy(entries = it.entries + record("e3", "Radio")) }
        val create = a.send()
        b.receive(create)
        b.edit { it.link("dx", "e3") }
        val linked = b.send()
        a.edit { it.deleteEntry("e3") }
        val delete = a.send()
        val x = Phone(ids[3]).also { it.receive(creation) }
        x.receive(create); x.receive(delete); x.receive(linked)
        assertTrue(x.state.links.none { it.entryId == "e3" }); assertTrue(x.meta.quarantine.isEmpty())
        assertEquals(listOf("LINK/dx+e3"), x.meta.parked.map { it.row })           // an unseen edit of e3 may still bring it back
        val (state, meta) = x.state to x.meta
        x.receive(linked)                                                           // the same packet again changes nothing
        assertEquals(state, x.state); assertEquals(meta, x.meta)
    }

    @Test fun relationComesBackWhenALosingDeleteOfItsTargetIsUndoneByAnUnseenEdit() {
        val (a, b, c) = phones(3)
        a.edit { it.relate("e1", "e2") }                                             // A links e1 to e2
        val link = a.send()
        b.edit { it.deleteEntry("e2") }                                              // B deletes e2 without having seen the link
        val delete = b.send()
        c.edit { it.revise("e2", "Bilan complet", "Revu") }                          // C edits e2 without having seen the delete
        val edit = c.send()
        a.receive(delete); a.receive(edit)
        b.receive(link); b.receive(edit)
        c.receive(link); c.receive(delete)
        assertSame(a, b, c)
        listOf(a, b, c).forEach { assertTrue(it.state.related("e1", "e2")); assertTrue(it.meta.quarantine.isEmpty()) }
        val observers = orders(listOf(link, delete, edit)).map { order -> Phone(ids[3]).also { o -> o.receive(creation); order.forEach { o.receive(it) } } }
        assertSame(a, *observers.toTypedArray())
        // Once the target is back, nothing waits any more.
        listOf(a, b, c, *observers.toTypedArray()).forEach { assertTrue(it.meta.parked.isEmpty()) }
    }

    @Test fun dossierLinkComesBackWhenALosingDeleteOfItsRecordIsUndoneByAnUnseenEdit() {
        val (a, b, c) = phones(3)
        a.edit { it.link("dx", "e2") }
        val link = a.send()
        b.edit { it.deleteEntry("e2") }
        val delete = b.send()
        c.edit { it.revise("e2", "Bilan complet", "Revu") }
        val edit = c.send()
        a.receive(delete); a.receive(edit)
        b.receive(link); b.receive(edit)
        c.receive(link); c.receive(delete)
        assertSame(a, b, c)
        listOf(a, b, c).forEach { assertTrue(Link("dx", "e2") in it.state.links); assertTrue(it.meta.quarantine.isEmpty()) }
        val observers = orders(listOf(link, delete, edit)).map { order -> Phone(ids[3]).also { o -> o.receive(creation); order.forEach { o.receive(it) } } }
        assertSame(a, *observers.toTypedArray())
        listOf(a, b, c, *observers.toTypedArray()).forEach { assertTrue(it.meta.parked.isEmpty()) }
    }

    // Found by ShareConvergenceTest: a PDF restored for a record whose winning revision no longer names it stayed on some phones only.
    @Test fun deletedPdfFollowsTheWinningRevisionWhateverTheOrder() {
        val (a, b, c) = phones(3)
        val bytes = "%PDF-1.7 radio".toByteArray()
        val pdf = Document("d1", "a", "radio.pdf", Crypto.sha256(bytes), bytes.size.toLong())
        a.edit { it.putEntry(it.entries.single { e -> e.id == "e1" }, listOf(pdf)) }
        val attach = a.send()
        b.receive(attach); c.receive(attach)
        b.edit { it.detach("e1", "d1") }                                             // B detaches (and so deletes) the PDF
        val detach = b.send()
        c.edit { it.revise("e1", "Visite", "Vu par C") }                             // C, not having seen it, revises e1 with the PDF
        val revisedByC = c.send()
        a.receive(detach)
        a.edit { it.revise("e1", "Visite", "Vu par A") }                             // A, after the detach, revises e1 last: no PDF
        val revisedByA = a.send()
        val all = listOf(attach, detach, revisedByC, revisedByA)
        b.receive(revisedByC); b.receive(revisedByA)                                 // the PDF came back with C's revision, then A's won
        c.receive(detach); c.receive(revisedByA)
        a.receive(revisedByC)
        val observers = orders(all.drop(1)).map { order -> Phone(ids[3]).also { o -> o.receive(creation); o.receive(attach); order.forEach { o.receive(it) } } }
        assertSame(a, b, c, *observers.toTypedArray())
        listOf(a, b, c, *observers.toTypedArray()).forEach { p -> assertTrue(p.state.documents.none { it.id == "d1" }); assertEquals(emptyList(), p.entry("e1")!!.attachmentIds) }
    }

    // Found by ShareConvergenceTest: a card of this phone only that a received record started to cite was never sent.
    @Test fun aLocalCardThatAReceivedRecordCitesIsSent() {
        val (a, b) = phones(2)
        b.edit { Directory.save(it, DirectoryItem("loc", DirectoryKind.PRACTITIONER, "Dr Durand", phone = "0102030405")) }
        assertTrue(b.send().isEmpty())                                               // no record of the profile cites it yet
        a.edit { it.revise("e1", "Visite", "Chez Dr Durand").withEntry("e1") { e -> e.copy(practitioner = "Dr Durand") } }
        b.receive(a.send())
        a.receive(b.send())
        assertSame(a, b)
        assertEquals("0102030405", a.state.directory.single { it.id == "loc" }.phone)
    }

    // Found by ShareConvergenceTest: the delete of a card that no record cites here (out of the scope) left it in the vault.
    @Test fun aDeletedCardGoesAlsoWhereNoRecordCitesIt() {
        val (a, b) = phones(2)
        a.edit { Directory.save(it.withEntry("e1") { e -> e.copy(practitioner = "Dr Durand") }, DirectoryItem("dur", DirectoryKind.PRACTITIONER, "Dr Durand")) }
        b.receive(a.send())
        b.edit { it.withEntry("e1") { e -> e.copy(practitioner = "") } }            // on B no record cites the card any more
        val uncited = b.send()
        a.edit { Directory.delete(it, "dur") }
        b.receive(a.send())
        assertTrue(b.state.directory.none { it.id == "dur" })
        a.receive(uncited)
        a.edit { it.withEntry("e2") { e -> e.copy(practitioner = "Dr Durand") } }   // cited again: neither phone has the card
        b.receive(a.send())
        assertSame(a, b)
    }

    // Found by ShareConvergenceTest: a shared card out of the scope was dropped without a delete for a shared card of the same name.
    @Test fun aSharedCardOutOfTheScopeStillCountsForTheSameName() {
        val (a, b, c) = phones(3)
        a.edit { Directory.save(it.withEntry("e1") { e -> e.copy(practitioner = "Dr Martin") }, DirectoryItem("m2", DirectoryKind.PRACTITIONER, "Dr Martin")) }
        val fromA = a.send()
        c.edit { Directory.save(it.withEntry("e2") { e -> e.copy(practitioner = "Docteur Martin") }, DirectoryItem("m1", DirectoryKind.PRACTITIONER, "Docteur Martin", phone = "0102030405")) }
        c.edit { it.withEntry("e2") { e -> e.copy(practitioner = "") } }            // m1 leaves the scope on C
        val fromC = c.send()
        c.receive(fromA); a.receive(fromC); b.receive(fromC + fromA)
        repeat(2) { val ops = listOf(a, b, c).map { it.send() }; listOf(a, b, c).forEachIndexed { i, p -> ops.forEachIndexed { j, o -> if (i != j) p.receive(o) } } }
        assertSame(a, b, c)
        listOf(a, b, c).forEach { p ->
            assertTrue(p.meta.quarantine.isEmpty())
            val card = p.state.directory.single { it.kind == DirectoryKind.PRACTITIONER }
            assertEquals("m1", card.id); assertEquals("0102030405", card.phone)
            assertEquals("m1", Directory.practitionerOf(p.state, p.entry("e1")!!)?.item?.id)
        }
    }

    // Found by ShareConvergenceTest: the edit of a shared card that no record cites here was not sent.
    @Test fun anEditOfASharedCardOutOfTheScopeIsSent() {
        val (a, b) = phones(2)
        a.edit { Directory.save(it.withEntry("e1") { e -> e.copy(practitioner = "Dr Martin") }, DirectoryItem("m2", DirectoryKind.PRACTITIONER, "Dr Martin")) }
        b.receive(a.send())
        a.edit { it.withEntry("e1") { e -> e.copy(practitioner = "") } }            // the card leaves the scope on both phones
        b.receive(a.send())
        b.edit { s -> Directory.save(s, s.directory.single { it.id == "m2" }.copy(name = "Dr Petit")) }
        val renamed = b.send()
        assertTrue(renamed.isNotEmpty())
        a.edit { it.withEntry("e2") { e -> e.copy(practitioner = "Dr Petit") } }    // cited again, by its new name
        b.receive(a.send()); a.receive(renamed)
        assertSame(a, b)
        assertEquals("Dr Petit", Directory.practitionerOf(a.state, a.entry("e2")!!)?.item?.name)
    }

    @Test fun quarantinedEditIsRetriedOnceItsDocumentArrives() {
        val scan = Document("d1", "a", "compte-rendu.pdf", "ab".repeat(32), 12)
        val (a, b) = phones(2)
        a.edit { it.putEntry(it.entries.single { e -> e.id == "e2" }, attached = listOf(scan)) }
        val attach = a.send()
        b.receive(attach)
        b.edit { it.revise("e2", "Bilan", "Voir le compte-rendu") }
        val edit = b.send()
        val x = Phone(ids[3]).also { it.receive(creation) }
        assertEquals(edit, x.receive(edit).quarantined)                            // A's packet is a gap for now
        assertEquals(x.meta, x.receive(edit).meta)                                 // the same packet again changes nothing
        x.receive(attach)
        assertSame(b, x)
        assertEquals("Voir le compte-rendu", x.entry("e2")!!.notes); assertTrue(x.meta.quarantine.isEmpty())
    }

    @Test fun winningRevisionFromAnotherPhoneIsPublishedAgain() {
        val (a, b) = phones(2)
        fun Phone.publish() { state = state.withEntry("e1") { e -> e.copy(publishedId = "hc-e1", publishedVersion = e.version) } }
        a.edit { it.revise("e1", "Visite", "A") }; a.publish()
        b.edit { it.revise("e1", "Visite", "B") }
        val fromA = a.send(); val fromB = b.send()
        b.receive(fromA); a.receive(fromB)
        assertEquals("B", a.entry("e1")!!.notes)
        assertEquals("hc-e1", a.entry("e1")!!.publishedId)
        assertTrue(a.entry("e1")!!.version > a.entry("e1")!!.publishedVersion)
        // Content the phone already holds keeps its publication state.
        a.publish(); b.edit { it.withDossier("dx") { d -> d.copy(notes = "RAS") } }
        a.receive(b.send())
        assertEquals(a.entry("e1")!!.version, a.entry("e1")!!.publishedVersion)
    }

    @Test fun cardThatLeavesTheProfileIsNotDeletedElsewhere() {
        val doctor = DirectoryItem("doc", DirectoryKind.PRACTITIONER, "Dr Martin")
        val (a, b) = phones(2)
        a.edit { it.withEntry("e1") { e -> e.copy(practitioner = "Dr Martin") }.copy(directory = it.directory + doctor) }
        b.receive(a.send())
        assertEquals(doctor, b.state.directory.single { it.id == "doc" })
        a.edit { it.withEntry("e1") { e -> e.copy(practitioner = "") } }          // no record of the profile cites it any more
        val fromA = a.send()
        assertTrue(fromA.none { it.field == "*" })
        b.edit { it.copy(directory = it.directory.map { d -> if (d.id == "doc") d.copy(phone = "0102030405") else d }) }
        val fromB = b.send()
        a.receive(fromB); b.receive(fromA)
        listOf(a, b).forEach { assertEquals("0102030405", it.state.directory.single { d -> d.id == "doc" }.phone); assertTrue(it.meta.parked.isEmpty()) }
        assertSame(a, b)
    }

    @Test fun concurrentDeletesThatEachSawOneEditDeleteWhateverTheOrder() {
        val (a, b, c, d) = phones(4)
        c.edit { it.withDossier("dx") { x -> x.copy(title = "Thyroïde C") } }
        val title = c.send()
        d.edit { it.withDossier("dx") { x -> x.copy(notes = "Notes D") } }
        val notes = d.send()
        a.receive(title); a.edit { it.copy(dossiers = emptyList()) }               // A saw the title only
        b.receive(notes); b.edit { it.copy(dossiers = emptyList()) }               // B saw the notes only
        val fromA = a.send(); val fromB = b.send()
        val deletesFirst = Phone(ids[3]).also { it.receive(creation); it.receive(fromA); it.receive(fromB); it.receive(title); it.receive(notes) }
        val editsFirst = Phone(ids[3]).also { it.receive(creation); it.receive(title); it.receive(notes); it.receive(fromA); it.receive(fromB) }
        val mixed = Phone(ids[3]).also { it.receive(creation); it.receive(title); it.receive(fromB); it.receive(notes); it.receive(fromA) }
        a.receive(fromB); a.receive(notes); b.receive(fromA); b.receive(title)
        c.receive(notes); c.receive(fromA); c.receive(fromB); d.receive(fromB); d.receive(title); d.receive(fromA)
        assertSame(a, b, c, d, deletesFirst, editsFirst, mixed)
        listOf(a, b, c, d, deletesFirst, editsFirst, mixed).forEach { assertNull(it.dossier("dx")) }
        // An edit none of the deleters saw still brings the row back, on every phone.
        val later = Phone("eeeeeeeeeeeeeeee").also { it.receive(creation) }
        later.edit { it.withDossier("dx") { x -> x.copy(notes = "Notes tardives") } }
        val late = later.send()
        listOf(a, editsFirst, deletesFirst).forEach { it.receive(late) }
        listOf(a, editsFirst, deletesFirst).forEach { assertEquals("Notes tardives", it.dossier("dx")?.notes) }
        assertSame(a, editsFirst, deletesFirst)
    }

    @Test fun reciprocalLinksCreatedOnTwoPhonesMergeIntoOne() {
        val (a, b) = phones(2)
        a.edit { it.relate("e1", "e2") }
        b.edit { it.relate("e2", "e1") }
        val fromA = a.send(); val fromB = b.send()
        val x = Phone(ids[3]).also { it.receive(creation) }
        assertTrue(a.receive(fromB).quarantined.isEmpty()); assertTrue(b.receive(fromA).quarantined.isEmpty())
        x.receive(fromB); x.receive(fromA)
        assertSame(a, b, x)
        listOf(a, b, x).forEach { p ->
            assertTrue(p.state.related("e1", "e2")); assertTrue(p.meta.quarantine.isEmpty())
            assertEquals(listOf("e2"), p.entry("e1")!!.related); assertEquals(emptyList(), p.entry("e2")!!.related)
        }
        // The vault stays writable, and a later edit of either record still converges.
        b.edit { it.withEntry("e2") { e -> e.copy(notes = "Suite") } }
        a.receive(b.send())
        assertSame(a, b)
        assertTrue(a.state.related("e1", "e2"))
    }

    @Test fun reciprocalLinksThenAnUnlinkConvergeOnAPhoneThatNeverHeldBoth() {
        val (a, b) = phones(2)
        a.edit { it.relate("e1", "e2") }
        b.edit { it.relate("e2", "e1") }
        val linkA = a.send(); val linkB = b.send()
        a.receive(linkB); b.receive(linkA)
        val trims = a.send() + b.send()                                              // each phone sends the link kept on one side
        a.edit { it.unrelate("e1", "e2") }
        val unlink = a.send()
        b.receive(trims); b.receive(unlink); a.receive(trims)
        val x = Phone(ids[3]).also { it.receive(creation); it.receive(linkB); it.receive(unlink); it.receive(linkA); it.receive(trims) }
        assertSame(a, b, x)
        listOf(a, b, x).forEach { assertFalse(it.state.related("e1", "e2")); assertTrue(it.meta.quarantine.isEmpty()) }
    }

    @Test fun stockCountsOfTheSameSecondGiveTheSameStockEverywhere() {
        val (a, b) = phones(2)
        val fromA = StockEvent("zz", "2026-11-10T08:00:00+01:00", 10.0)
        val fromB = StockEvent("aa", "2026-11-10T07:00:00Z", 5.0)                   // the same instant, written in UTC
        a.edit { it.withStock { st -> st + fromA } }
        b.edit { it.withStock { st -> st + fromB } }
        val opsA = a.send(); val opsB = b.send()
        a.receive(opsB); b.receive(opsA)
        assertSame(a, b)
        fun Phone.left() = Directory.stock(Directory.cards(state, DirectoryKind.MEDICATION, "a").single(), java.time.LocalDate.parse("2026-11-10"))!!.remaining
        assertEquals(a.left(), b.left())
        assertEquals(a.state.directory.single { it.id == "med" }.stock, b.state.directory.single { it.id == "med" }.stock)
    }

    @Test fun localHomonymCardIsMergedIntoTheReceivedOne() {
        val (a, b) = phones(2)
        // B keeps « Dr Martin » for another profile; A creates a card of the same name for the shared profile.
        b.edit { it.copy(profiles = it.profiles + Profile("o", "Autre"), entries = it.entries + Clinical.create("o", ClinicalInput(Category.CONSULTATION, "Visite", "2026-11-11")).copy(id = "o1", practitioner = "Dr Martin"),
            directory = it.directory + DirectoryItem("local", DirectoryKind.PRACTITIONER, "Docteur Martin", email = "martin@example.org", notes = "Pour Alex")) }
        assertTrue(b.send().isEmpty())
        a.edit { it.withEntry("e1") { e -> e.copy(practitioner = "Dr Martin") }.copy(directory = it.directory + DirectoryItem("doc", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405")) }
        val result = b.receive(a.send())
        assertTrue(result.quarantined.isEmpty()); assertTrue(b.meta.quarantine.isEmpty())
        val card = b.state.directory.single { it.kind == DirectoryKind.PRACTITIONER }
        assertEquals("doc", card.id); assertEquals("0102030405", card.phone); assertEquals("martin@example.org", card.email)
        a.receive(b.send())                                                            // the details B kept reach A as B's edit
        assertSame(a, b)
        assertEquals("martin@example.org", a.state.directory.single { it.id == "doc" }.email)
    }

    /** All the orders of [items]. */
    private fun <T> orders(items: List<T>): List<List<T>> =
        if (items.size <= 1) listOf(items) else items.indices.flatMap { i -> orders(items.filterIndexed { j, _ -> j != i }).map { listOf(items[i]) + it } }

    @Test fun homonymCardsCreatedAtOnceMergeIntoTheSmallerIdWhateverTheOrder() {
        val (a, b) = phones(2)
        // A and B each create offline a card « Dr Martin » for the shared profile, and a record that cites it.
        a.edit { Directory.save(it.putEntry(Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Visite A", "2026-11-12", practitioner = "Dr Martin"), id = "e3")),
            DirectoryItem("m2", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405", notes = "Vu par A")) }
        b.edit { Directory.save(it.putEntry(Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Visite B", "2026-11-13", practitioner = "Docteur Martin"), id = "e4")),
            DirectoryItem("m1", DirectoryKind.PRACTITIONER, "Docteur Martin", address = "1 rue de la Paix", notes = "Vu par B")) }
        val fromA = a.send(); val fromB = b.send()
        // Both receive at once and both resolve the pair: the smaller id wins on both phones.
        assertTrue(a.receive(fromB).quarantined.isEmpty()); assertTrue(b.receive(fromA).quarantined.isEmpty())
        val fixA = a.send(); val fixB = b.send()
        a.receive(fixB); b.receive(fixA)
        assertSame(a, b)
        for (p in listOf(a, b)) {
            assertTrue(p.meta.quarantine.isEmpty()); assertTrue(p.meta.parked.isEmpty())
            val card = p.state.directory.single { it.kind == DirectoryKind.PRACTITIONER }
            assertEquals("m1", card.id); assertEquals("0102030405", card.phone); assertEquals("1 rue de la Paix", card.address)
            assertEquals(setOf("Vu par A", "Vu par B"), card.notes.split("\n").toSet())
            assertEquals(listOf("m1", "m1"), listOf("e3", "e4").map { Directory.practitionerOf(p.state, p.entry(it)!!)?.item?.id })
            assertNotNull(p.meta.tombstones["DIRECTORY/m2"])
        }
        assertTrue(a.send().isEmpty() && b.send().isEmpty())                       // settled: nothing more to send
        // Another phone, whatever the order (and with a packet delivered twice), ends with the same data.
        val observers = orders(listOf(fromA, fromB, fixA, fixB)).map { order ->
            Phone(ids[3]).also { o -> o.receive(creation); order.forEach { o.receive(it) }; o.receive(order.first()) }
        }
        observers.forEach { assertTrue(it.meta.quarantine.isEmpty()); assertTrue(it.meta.parked.isEmpty()) }
        assertSame(a, *observers.toTypedArray())
        // What an observer resolved itself in the meantime changes nothing once delivered.
        observers.forEach { o -> val ops = o.send(); a.receive(ops); b.receive(ops) }
        assertSame(a, b, *observers.toTypedArray())
        assertTrue(a.meta.quarantine.isEmpty() && b.meta.quarantine.isEmpty())
    }

    @Test fun anUnseenEditOfTheLosingCardBringsItBackAndItIsMergedAgain() {
        val (a, b) = phones(2)
        a.edit { Directory.save(it.withEntry("e1") { e -> e.copy(practitioner = "Dr Martin") }, DirectoryItem("m2", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405")) }
        b.edit { Directory.save(it.withEntry("e2") { e -> e.copy(practitioner = "Dr Martin") }, DirectoryItem("m1", DirectoryKind.PRACTITIONER, "Dr Martin")) }
        val fromA = a.send(); val fromB = b.send()
        b.receive(fromA)                                                           // B resolves: m2 merged into m1, deleted
        val fixB = b.send()
        a.edit { it.copy(directory = it.directory.map { c -> if (c.id == "m2") c.copy(email = "martin@example.org") else c }) }   // A has seen nothing
        val late = a.send()
        b.receive(late)                                                            // the edit B's delete had not seen: m2 back, merged again
        val again = b.send()
        assertTrue(again.any { it.row == "DIRECTORY/m2" && it.field == "*" })
        a.receive(fromB + fixB + again)
        assertTrue(a.send().isEmpty())                                             // A sees nothing left to resolve
        assertSame(a, b)
        for (p in listOf(a, b)) {
            assertTrue(p.meta.quarantine.isEmpty())
            val card = p.state.directory.single { it.kind == DirectoryKind.PRACTITIONER }
            assertEquals(Triple("m1", "0102030405", "martin@example.org"), Triple(card.id, card.phone, card.email))
        }
        val observers = orders(listOf(fromA, fromB, fixB, late, again)).map { order -> Phone(ids[3]).also { o -> o.receive(creation); order.forEach { o.receive(it) } } }
        observers.forEach { assertTrue(it.meta.quarantine.isEmpty()) }
        assertSame(a, *observers.toTypedArray())
    }

    @Test fun homonymMedicationsCreatedAtOnceKeepBothStocks() {
        val (a, b) = phones(2)
        val sa = StockEvent("sa", "2026-11-12T08:00:00+01:00", 20.0)
        val sb = StockEvent("sb", "2026-11-13T08:00:00+01:00", 16.0)
        fun treatment(id: String) = Clinical.create("a", ClinicalInput(Category.TREATMENT, "Doliprane 1000 mg", "2026-11-12", details = mapOf("status" to "active")), id = id)
        a.edit { Directory.save(it.putEntry(treatment("t1")), DirectoryItem("p2", DirectoryKind.MEDICATION, "Doliprane 1000 mg", profileId = "a", form = "comprimé", stock = listOf(sa))) }
        b.edit { Directory.save(it.putEntry(treatment("t2")), DirectoryItem("p1", DirectoryKind.MEDICATION, "Doliprane 1000 mg", profileId = "a", route = "Orale", stock = listOf(sb))) }
        val fromA = a.send(); val fromB = b.send()
        // A resolves first and sends its fix before B has seen anything.
        assertTrue(a.receive(fromB).quarantined.isEmpty())
        val fixA = a.send()
        assertTrue(b.receive(fixA + fromA).quarantined.isEmpty())
        a.receive(b.send())
        assertSame(a, b)
        for (p in listOf(a, b)) {
            assertTrue(p.meta.quarantine.isEmpty())
            val card = p.state.directory.single { it.kind == DirectoryKind.MEDICATION && it.name.startsWith("Doliprane") }
            assertEquals("p1", card.id); assertEquals("comprimé", card.form); assertEquals("Orale", card.route)
            assertEquals(listOf(sa, sb), card.stock)
            assertEquals(listOf("p1", "p1"), listOf("t1", "t2").map { Directory.medicationOf(p.state, p.entry(it)!!)?.item?.id })
        }
    }

    @Test fun convergesInAnyOrder() {
        val (a, b, c) = phones(3)
        val s2 = StockEvent("s2", "2026-11-10T08:00:00+01:00", 30.0, refill = true)
        b.edit { it.withEntry("e2") { e -> e.copy(notes = "F1") } }
        val seen = b.send()
        a.receive(seen)                                          // A deletes e2 after seeing B's notes
        a.edit { it.withEntry("e1") { e -> e.copy(notes = "A") }.withStock { st -> st + s2 } }
        a.edit { it.copy(entries = it.entries.filter { e -> e.id != "e2" }) }
        b.edit { it.withEntry("e1") { e -> e.copy(notes = "B") }.withEntry("e2") { e -> e.copy(title = "Bilan complet") }.let { s -> s.copy(entries = s.entries + record("e3", "Radio")) } }
        c.edit { it.withEntry("e1") { e -> e.copy(notes = "C", title = "Visite C") } }
        val lists = listOf(listOf(a.send()), listOf(seen, b.send()), listOf(c.send()))
        fun Phone.take(d: Int) = lists[d].forEach { receive(it) }
        a.take(1); a.take(2)
        b.take(2); b.take(0)
        c.take(0); c.take(1)
        val orders = listOf(listOf(0, 1, 2), listOf(0, 2, 1), listOf(1, 0, 2), listOf(1, 2, 0), listOf(2, 0, 1), listOf(2, 1, 0))
        val observers = orders.map { order -> Phone(ids[3]).also { o -> o.receive(creation); order.forEach { o.take(it) } } }
        assertSame(a, b, c, *observers.toTypedArray())
        assertEquals("C", a.entry("e1")!!.notes); assertEquals("Bilan complet", a.entry("e2")!!.title); assertEquals("F1", a.entry("e2")!!.notes); assertNotNull(a.entry("e3"))
        assertEquals(setOf(s1, s2), a.state.directory.single { it.id == "med" }.stock.toSet())
        assertEquals(setOf(JsonPrimitive("A"), JsonPrimitive("B"), null), a.meta.conflicts.map { (it.lost as? JsonObject)?.get("notes") }.toSet())
    }

    @Test fun convergesWithSkewedClock() {
        val (a, b) = phones(2, skews = listOf(0L, 2 * day))
        b.edit { it.withEntry("e1") { e -> e.copy(notes = "Vu par B") } }
        a.receive(b.send())
        a.edit { it.withEntry("e1") { e -> e.copy(notes = "Corrigé par A") } }   // later edit by the phone whose clock is behind
        val fix = a.send().single()
        assertTrue(fix.at > b.meta.stamps.getValue("ENTRY/e1#entry").at)
        assertTrue(b.receive(listOf(fix)).conflicts.isEmpty())
        // Then the skewed phone edits again after seeing A: its edit wins too.
        b.edit { it.withEntry("e1") { e -> e.copy(notes = "Repris par B") } }
        a.receive(b.send())
        assertSame(a, b)
        assertEquals("Repris par B", a.entry("e1")!!.notes)
        assertTrue(a.meta.conflicts.isEmpty())
        // Concurrent edits: one deterministic winner on both phones.
        a.edit { it.withEntry("e1") { e -> e.copy(title = "Titre A") } }
        b.edit { it.withEntry("e1") { e -> e.copy(title = "Titre B") } }
        val fromA = a.send(); val fromB = b.send()
        a.receive(fromB); b.receive(fromA)
        assertSame(a, b)
        assertEquals(1, a.meta.conflicts.size)
    }
}
