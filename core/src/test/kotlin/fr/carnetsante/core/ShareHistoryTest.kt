package fr.carnetsante.core

import org.junit.Test
import java.time.ZoneId
import kotlin.test.*

class ShareHistoryTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val me = "aaaaaaaaaaaaaaaa"
    private val lou = "bbbbbbbbbbbbbbbb"
    private var time = 1_797_000_000_000L
    private fun consult(id: String, title: String, notes: String = "") =
        Clinical.create("p", ClinicalInput(Category.CONSULTATION, title, "2026-12-12", notes = notes)).copy(id = id)
    private val base = Snapshot(profiles = listOf(Profile("p", "Léo")))

    /** The meta and versions of a local write of [device] from [old] to [next]. */
    private fun write(old: Snapshot, next: Snapshot, meta: ShareMeta): Pair<ShareMeta, List<ShareVersion>> {
        time += 60_000
        val after = ShareDiff.record(old, next, meta, ShareLocal.clock(meta) { time })
        return after to ShareHistory.between(old, next, meta, after)
    }

    @Test fun createEditDeleteAreVersionsOfTheirDevice() {
        val m0 = ShareMeta("s", "p", lou)
        val s1 = base.copy(entries = listOf(consult("e1", "Pédiatrie", "Revoir dans 15 jours")))
        val (m1, v1) = write(base, s1, m0)
        val created = v1.single { it.row == "ENTRY/e1" }
        assertEquals(ChangeKind.CREATE, created.kind)
        assertEquals(lou, created.device)
        assertEquals(time, created.at)
        assertEquals("Pédiatrie, consultation", ShareHistory.element(created))
        assertEquals("ajoutée", ShareHistory.verb(created))
        assertTrue(FieldChange("Notes", "Revoir dans 15 jours", null) in ShareHistory.changes(created, zone))

        val s2 = s1.copy(entries = listOf(s1.entries.single().copy(notes = "Contrôle dans un mois")))
        val (m2, v2) = write(s1, s2, m1)
        val edit = v2.single()
        assertEquals(ChangeKind.EDIT, edit.kind)
        assertEquals("notes modifiées", ShareHistory.verb(edit))
        assertEquals(listOf(FieldChange("Notes", "Contrôle dans un mois", "Revoir dans 15 jours")), ShareHistory.changes(edit, zone))

        val (_, v3) = write(s2, base, m2)
        val deleted = v3.single { it.row == "ENTRY/e1" }
        assertEquals(ChangeKind.DELETE, deleted.kind)
        assertEquals("supprimée", ShareHistory.verb(deleted))
        assertEquals("Pédiatrie, consultation", ShareHistory.element(deleted))
    }

    @Test fun nothingChangedIsNoVersion() {
        val m0 = ShareMeta("s", "p", me)
        assertTrue(ShareHistory.between(base, base, m0, m0).isEmpty())
    }

    @Test fun revertingAddsAVersionWithTheOldValues() {
        val m0 = ShareMeta("s", "p", me)
        val s1 = base.copy(entries = listOf(consult("e1", "Pédiatrie", "Revoir dans 15 jours")))
        val (m1, v1) = write(base, s1, m0)
        val s2 = s1.copy(entries = listOf(s1.entries.single().copy(notes = "Contrôle dans un mois", version = 2)))
        write(s1, s2, m1)
        val back = ShareHistory.revert(s2, v1.single { it.row == "ENTRY/e1" })
        val entry = back.entries.single()
        assertEquals("Revoir dans 15 jours", entry.notes)
        assertEquals(3, entry.version)
        assertFailsWith<IllegalArgumentException> { ShareHistory.revert(s2, ShareVersion("p", "ENTRY/e1", 0, me, ChangeKind.DELETE)) }
    }

    @Test fun revertingWithoutADeletedDocumentKeepsTheOthers() {
        val m0 = ShareMeta("s", "p", me)
        val d1 = Document("d1", "p", "a.pdf", "0".repeat(64), 1)
        val d2 = Document("d2", "p", "b.pdf", "1".repeat(64), 1)
        val s1 = base.copy(documents = listOf(d1, d2), entries = listOf(consult("e1", "Pédiatrie").copy(attachmentIds = listOf("d1", "d2"))))
        val (m1, v1) = write(base, s1, m0)
        val s2 = s1.copy(documents = listOf(d2), entries = listOf(s1.entries.single().copy(notes = "Vu", attachmentIds = listOf("d2"), version = 2)))
        write(s1, s2, m1)
        val back = ShareHistory.revert(s2, v1.single { it.row == "ENTRY/e1" }).entries.single()
        assertEquals("", back.notes)
        assertEquals(listOf("d2"), back.attachmentIds)
    }

    @Test fun aDeletedElementDoesNotComeBack() {
        val m0 = ShareMeta("s", "p", me)
        val doc = Document("d1", "p", "a.pdf", "0".repeat(64), 1, paper = "vitale")
        val s1 = base.copy(documents = listOf(doc))
        val (m1, v1) = write(base, s1, m0)
        write(s1, base, m1)
        val created = v1.single { it.row.startsWith("DOCUMENT/") }
        assertFailsWith<IllegalArgumentException> { ShareHistory.revert(base, created) }
    }

    @Test fun aRevertedReportLosesTheFormOfADeletedPdf() {
        val m0 = ShareMeta("s", "p", me)
        val d1 = Document("d1", "p", "a.pdf", "0".repeat(64), 1)
        val d2 = Document("d2", "p", "b.pdf", "1".repeat(64), 1)
        val resource = kotlinx.serialization.json.buildJsonObject {
            put("resourceType", kotlinx.serialization.json.JsonPrimitive("DiagnosticReport"))
            put("presentedForm", kotlinx.serialization.json.JsonArray(listOf("Binary/x1", "Binary/d2").map { u ->
                kotlinx.serialization.json.buildJsonObject { put("url", kotlinx.serialization.json.JsonPrimitive(u)) } }))
        }
        val report = Entry("e1", "p", Category.LAB, "Bilan", "2026-12-12", resource = resource, attachmentIds = listOf("d1", "d2"),
            attachmentReferences = mapOf("Binary/x1" to "d1"))
        val s1 = base.copy(documents = listOf(d1, d2), entries = listOf(report))
        val (m1, v1) = write(base, s1, m0)
        val s2 = s1.detach("e1", "d1").let { it.copy(entries = it.entries.map { e -> e.copy(title = "Bilan sanguin") }) }
        write(s1, s2, m1)
        val back = ShareHistory.revert(s2, v1.single { it.row == "ENTRY/e1" }).entries.single()
        assertEquals("Bilan", back.title)
        assertEquals(listOf("d2"), back.attachmentIds)
        assertEquals(emptyMap(), back.attachmentReferences)
        assertEquals(listOf("Binary/d2"), back.resource.array("presentedForm").map { (it as kotlinx.serialization.json.JsonObject).text("url") })
    }

    @Test fun authorLineAndWords() {
        val now = java.time.ZonedDateTime.of(2026, 12, 16, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val created = java.time.ZonedDateTime.of(2026, 12, 12, 11, 40, 0, 0, zone).toInstant().toEpochMilli()
        val versions = listOf(
            ShareVersion("p", "ENTRY/e1", created, lou, ChangeKind.CREATE),
            ShareVersion("p", "ENTRY/e1", created + 3_600_000, lou, ChangeKind.EDIT),
            ShareVersion("p", "ENTRY/e1", now - 86_400_000, me, ChangeKind.EDIT),
        )
        val names = mapOf(lou to "Téléphone de Lou")
        assertEquals("Noté par Téléphone de Lou" to "12 déc. à 11:40 · modifié 2 fois depuis", ShareHistory.author(versions, null, me, names, now, zone))
        assertEquals("Noté par Vous" to "", ShareHistory.author(emptyList(), me, me, names, now, zone))
        assertNull(ShareHistory.author(emptyList(), null, me, names, now, zone))
        assertEquals("Hier à 18:00", ShareHistory.moment(now - 86_400_000, now, zone))
        assertEquals("Aujourd'hui", ShareHistory.dayHeading(now, now, zone))
        assertEquals("Un autre téléphone", ShareHistory.who("cccccccccccccccc", me, names))
    }
}
