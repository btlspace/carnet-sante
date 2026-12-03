package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*

class VaultChangesTest {
    private fun entry(id: String, profile: String, title: String = id, attachments: List<String> = emptyList()) = Entry(
        id = id, profileId = profile, category = Category.MEASURE, title = title, date = "2026-11-17", attachmentIds = attachments,
        resource = buildJsonObject { put("resourceType", "Observation"); put("status", "final"); putJsonObject("code") { put("text", title) } }
    )
    private val state = Snapshot(
        profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")),
        entries = listOf(entry("e1", "a"), entry("e2", "a"), entry("e3", "a", attachments = listOf("doc-a")), entry("e4", "b", attachments = listOf("doc-b"))),
        documents = listOf(Document("doc-a", "a", "a.pdf", "00", 1), Document("doc-b", "b", "b.pdf", "11", 1)),
        dossiers = listOf(Dossier("d1", "a", "Suivi"), Dossier("d2", "b", "Lou")),
        links = listOf(Link("d1", "e1"), Link("d1", "e2"), Link("d2", "e4")),
        sync = SyncConfig(profileId = "a", lastSync = "2026-11-30T08:00:00Z")
    ).validate()
    private val mood = entry("mood", "a", "Humeur")

    /** Applies [c] to in-memory tables built from this snapshot, as the targeted database write does. */
    private fun Snapshot.applying(c: SnapshotChanges, target: Snapshot): Snapshot {
        fun <T> table(rows: List<T>, id: (T) -> String, changes: RowChanges<T>): List<T> {
            val map = rows.associateBy(id).toMutableMap()
            changes.deletes.forEach { map.remove(it) }; changes.upserts.forEach { map[id(it)] = it }
            return map.values.toList()
        }
        return Snapshot(
            profiles = table(profiles, { it.id }, c.profiles), entries = table(entries, { it.id }, c.entries),
            documents = table(documents, { it.id }, c.documents), dossiers = table(dossiers, { it.id }, c.dossiers),
            links = (links.toSet() - c.removedLinks.toSet() + c.addedLinks).toList(),
            sync = if (c.settings) target.sync else sync, pendingDeletes = if (c.settings) target.pendingDeletes else pendingDeletes,
            directory = table(directory, { it.id }, c.directory),
        )
    }

    @Test fun unchangedSnapshotHasNoChanges() { assertTrue(state.changesFrom(state).isEmpty) }
    @Test fun equalButRebuiltEntriesAreNotRewritten() {
        val rebuilt = state.copy(entries = state.entries.map { it.copy() })
        assertTrue(rebuilt.changesFrom(state).isEmpty)
    }
    @Test fun oneNewNoteWritesOneRow() {
        val next = state.copy(entries = state.entries + mood)
        val c = next.changesFrom(state)
        assertEquals(listOf(mood), c.entries.upserts); assertTrue(c.entries.deletes.isEmpty())
        assertTrue(c.profiles.isEmpty && c.documents.isEmpty && c.dossiers.isEmpty && c.addedLinks.isEmpty() && c.removedLinks.isEmpty() && !c.settings)
    }
    @Test fun settingsChangeAloneIsDetected() {
        val c = state.copy(pendingDeletes = listOf(PendingDelete("a", "Weight", "e1"))).changesFrom(state)
        assertTrue(c.settings); assertFalse(c.isEmpty); assertTrue(c.entries.isEmpty && c.addedLinks.isEmpty())
    }
    @Test fun revisedProfileAndDocumentAreUpsertedNotDeleted() {
        val alice = Profile("a", "Alice Martin", birthDate = "1980-02-03"); val docA = state.documents[0].copy(name = "bilan.pdf")
        val next = state.copy(profiles = state.profiles.map { if (it.id == "a") alice else it }, documents = state.documents.map { if (it.id == "doc-a") docA else it })
        val c = next.changesFrom(state)
        assertEquals(listOf(alice), c.profiles.upserts); assertTrue(c.profiles.deletes.isEmpty())
        assertEquals(listOf(docA), c.documents.upserts); assertTrue(c.documents.deletes.isEmpty())
        assertTrue(c.entries.isEmpty && c.dossiers.isEmpty && c.addedLinks.isEmpty() && c.removedLinks.isEmpty() && !c.settings)
    }
    @Test fun changesReproduceTheNewSnapshot() {
        // one entry revised, one deleted with its link, one added, a dossier renamed, a profile deleted with all it owns, sync.lastSync changed
        val next = state.deleteProfile("b").deleteEntry("e2")
            .let { s -> s.copy(entries = s.entries.map { if (it.id == "e1") it.copy(title = "Poids révisé", version = 2) else it } + mood,
                dossiers = s.dossiers.map { it.copy(title = "Suivi renommé") }, sync = s.sync.copy(lastSync = "2026-12-01T08:00:00Z")) }
            .link("d1", "mood")
        val c = next.changesFrom(state)
        assertEquals(setOf("e2", "e4"), c.entries.deletes.toSet()); assertEquals(setOf("e1", "mood"), c.entries.upserts.map { it.id }.toSet())
        assertEquals(listOf("b"), c.profiles.deletes); assertEquals(listOf("doc-b"), c.documents.deletes); assertEquals(listOf("d2"), c.dossiers.deletes)
        assertEquals(listOf(Link("d1", "mood")), c.addedLinks); assertEquals(setOf(Link("d1", "e2"), Link("d2", "e4")), c.removedLinks.toSet())
        val result = state.applying(c, next)
        assertEquals(next.entries.toSet(), result.entries.toSet()); assertEquals(next.links.toSet(), result.links.toSet())
        assertEquals(next.profiles.toSet(), result.profiles.toSet()); assertEquals(next.documents.toSet(), result.documents.toSet())
        assertEquals(next.dossiers.toSet(), result.dossiers.toSet()); assertEquals(next.sync, result.sync); assertEquals(next.pendingDeletes, result.pendingDeletes)
    }

    @Test fun deletingALinkedEntryRewritesTheOtherSide() {
        val linked = state.relate("e1", "e2").relate("e3", "e2")
        val next = linked.deleteEntry("e2")
        val c = next.changesFrom(linked)
        assertEquals(listOf("e2"), c.entries.deletes); assertEquals(setOf("e1", "e3"), c.entries.upserts.map { it.id }.toSet())
        assertEquals(next.entries.toSet(), linked.applying(c, next).entries.toSet())
    }

    @Test fun directoryChangesAreWritten() {
        val doctor = DirectoryItem("p1", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405")
        val pills = DirectoryItem("m1", DirectoryKind.MEDICATION, "Doliprane", profileId = "a", form = "comprimé",
            stock = listOf(StockEvent("s1", "2026-12-01T08:00:00+01:00", 16.0)))
        val added = Directory.save(Directory.save(state, doctor), pills)
        val c1 = added.changesFrom(state)
        assertFalse(c1.isEmpty); assertEquals(setOf("p1", "m1"), c1.directory.upserts.map { it.id }.toSet())
        assertEquals(added.directory.toSet(), state.applying(c1, added).directory.toSet())
        // A new box, then the practitioner removed, then the profile owning the medication deleted.
        val refilled = Directory.save(added, added.directory.single { it.id == "m1" }.let { it.copy(stock = it.stock + StockEvent("s2", "2026-12-02T08:00:00+01:00", 8.0, refill = true)) })
        assertEquals(listOf("m1"), refilled.changesFrom(added).directory.upserts.map { it.id })
        val removed = Directory.delete(refilled, "p1").deleteProfile("a")
        val c3 = removed.changesFrom(refilled)
        assertEquals(setOf("p1", "m1"), c3.directory.deletes.toSet())
        assertEquals(removed.directory.toSet(), refilled.applying(c3, removed).directory.toSet())
    }
    /**
     * Every field of [Snapshot] must reach the database through [changesFrom]: a field added later (a new table) and
     * forgotten here would be kept in memory only, and lost at the next lock.
     */
    @Test fun everySnapshotFieldIsCoveredByTheChanges() {
        val covered = setOf("profiles", "entries", "documents", "dossiers", "links", "sync", "pendingDeletes", "directory")
        val notStored = setOf("version") // checked by validate(), never written
        val fields = Snapshot.serializer().descriptor.let { d -> (0 until d.elementsCount).map(d::getElementName) }.toSet()
        assertEquals(emptySet(), fields - covered - notStored, "Champs de Snapshot absents de changesFrom : ajoutez-les à SnapshotChanges et à VaultDatabase.write(old, next).")
    }
}
