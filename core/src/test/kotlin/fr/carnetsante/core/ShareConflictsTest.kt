package fr.carnetsante.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.*
import org.junit.Test

class ShareConflictsTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val me = "aaaaaaaaaaaaaaaa"
    private val lou = "bbbbbbbbbbbbbbbb"
    private fun millis(h: Int, m: Int, day: Int = 15) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private val now = millis(15, 0)
    private fun stamp(millis: Long, device: String) = Hlc(millis, 0, device).toString()
    private val visit = Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Pédiatrie", "2026-12-12", notes = "Contrôle dans un mois. Sirop arrêté."))
    private val treatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Amoxicilline 250 mg", "2026-12-10", details = mapOf("status" to "active")))
    private val state = Snapshot(profiles = listOf(Profile("p1", "Léo Martin")), entries = listOf(visit, treatment)).validate()
    private fun entryJson(e: Entry) = JsonObject(json.encodeToJsonElement(Entry.serializer(), e).let { it as JsonObject } - setOf("publishedId", "publishedVersion"))
    private fun meta(vararg c: ShareConflict, stamps: Map<String, Stamp> = emptyMap()) =
        ShareMeta(space = "s", profileId = "p1", device = me, devices = mapOf(me to "Mon téléphone", lou to "Téléphone de Lou"), conflicts = c.toList(), stamps = stamps)

    @Test fun fieldConflictNamesTheKeptPhoneAndTheChangedField() {
        val lost = visit.copy(notes = "Revoir dans 15 jours si la toux persiste.")
        val c = ShareConflict("ENTRY/${visit.id}", ShareRows.ENTRY_FIELD, entryJson(lost), stamp(millis(13, 50), me), stamp(millis(14, 2), lou))
        val v = ShareConflicts.views(state, meta(c), now, zone).single()
        assertEquals("Remplacé par la version de Téléphone de Lou, 14:02", v.text)
        assertEquals(ShareConflictView.Change("Notes", "Contrôle dans un mois. Sirop arrêté.", "Revoir dans 15 jours si la toux persiste."), v.change)
        assertEquals("Modifiée aussi sur Téléphone de Lou, 14:02. Sa version des notes est gardée.", v.banner)
        assertEquals(Category.CONSULTATION, v.category); assertEquals(visit.id, v.entryId); assertEquals("Pédiatrie", v.title)
        assertTrue(v.canRestore); assertFalse(v.canDeleteAgain)
    }

    // B12: every field that differs is listed, and a conflict edited since cannot be restored over that edit.
    @Test fun allChangedFieldsAreShownAndALaterEditBlocksTheRestore() {
        val lost = visit.copy(title = "Pédiatre", notes = "Revoir dans 15 jours si la toux persiste.")
        val keptAt = stamp(millis(14, 2), lou)
        val c = ShareConflict("ENTRY/${visit.id}", ShareRows.ENTRY_FIELD, entryJson(lost), stamp(millis(13, 50), me), keptAt)
        val fresh = ShareConflicts.views(state, meta(c, stamps = mapOf("ENTRY/${visit.id}#entry" to Stamp(keptAt))), now, zone).single()
        assertEquals(listOf("Titre", "Notes"), fresh.changes.map { it.label })
        assertEquals("Titre", fresh.change!!.label)
        assertTrue(fresh.canRestore)
        assertEquals("Remplacé par la version de Téléphone de Lou, 14:02", fresh.text)

        val edited = meta(c, stamps = mapOf("ENTRY/${visit.id}#entry" to Stamp(stamp(millis(14, 30), me), keptAt)))
        assertTrue(ShareLocal.changedSince(edited, c))
        assertNull(fresh.changedSince)
        // Board PartageConflitsModifie: « Modifié depuis » says when and where, and the restore gives way to « Comparer les versions ».
        val since = ShareConflicts.views(state, edited, now, zone).single()
        assertEquals("14:30 sur ce téléphone", since.changedSince)
        assertEquals("sur ce téléphone, 13:50", since.lostFrom)
        assertEquals(listOf("Titre", "Notes"), since.changes.map { it.label })
        assertFalse(since.canRestore)
        val older = meta(c, stamps = mapOf("ENTRY/${visit.id}#entry" to Stamp(stamp(millis(18, 40, day = 14), lou), keptAt)))
        assertNull(ShareConflicts.views(state, older, now, zone).single().changedSince, "an older stamp is not an edit since")
        val e = assertFailsWith<IllegalArgumentException> { ShareLocal.restore(state, "p1", c, edited) }
        assertTrue(e.message!!.contains("modifié depuis"))
        assertEquals("Pédiatre", ShareLocal.restore(state, "p1", c, meta(c, stamps = mapOf("ENTRY/${visit.id}#entry" to Stamp(keptAt)))).entries.first { it.id == visit.id }.title)
    }

    @Test fun keptOnThisPhoneSaysSo() {
        val lost = visit.copy(notes = "Autre")
        val c = ShareConflict("ENTRY/${visit.id}", ShareRows.ENTRY_FIELD, entryJson(lost), stamp(millis(9, 5, day = 14), lou), stamp(millis(9, 10, day = 14), me))
        val v = ShareConflicts.views(state, meta(c), now, zone).single()
        assertEquals("Remplacé par la version de ce téléphone, hier à 9:10", v.text)
        assertEquals("Modifiée aussi sur Téléphone de Lou, hier à 9:05. La version des notes de ce téléphone est gardée.", v.banner)
    }

    @Test fun restoredElementSaysWhereItWasDeletedAndEdited() {
        val c = ShareConflict("ENTRY/${treatment.id}", "*", null, stamp(millis(9, 0), me), "", restored = true)
        val v = ShareConflicts.views(state, meta(c, stamps = mapOf("ENTRY/${treatment.id}#entry" to Stamp(stamp(millis(9, 15), lou)))), now, zone).single()
        assertEquals("Supprimé sur ce téléphone, modifié en même temps sur Téléphone de Lou, 9:15 : le traitement est restauré.", v.text)
        assertEquals("Supprimé sur ce téléphone, modifié en même temps sur Téléphone de Lou, 9:15 : il est restauré.", v.banner)
        assertTrue(v.canDeleteAgain); assertFalse(v.canRestore); assertNull(v.change)
    }

    @Test fun deleteAgainRemovesTheRestoredRecord() {
        val c = ShareConflict("ENTRY/${treatment.id}", "*", null, stamp(millis(9, 0), me), "", restored = true)
        val next = ShareConflicts.deleteAgain(state, "p1", c)
        assertNull(next.entries.find { it.id == treatment.id }); assertNotNull(next.entries.find { it.id == visit.id })
        assertSame(next, ShareConflicts.deleteAgain(next, "p1", c)) // already gone: nothing to do
        assertFailsWith<IllegalArgumentException> { ShareConflicts.deleteAgain(state, "p1", c.copy(restored = false)) }
    }

    @Test fun deleteAgainRemovesARestoredDossierWithItsLinks() {
        val d = Dossier("d1", "p1", "Thyroïde")
        val s = state.copy(dossiers = listOf(d), links = listOf(Link("d1", visit.id))).validate()
        val next = ShareConflicts.deleteAgain(s, "p1", ShareConflict("DOSSIER/d1", "*", null, stamp(millis(9, 0), me), "", restored = true))
        assertTrue(next.dossiers.isEmpty()); assertTrue(next.links.isEmpty())
    }

    @Test fun dossierFieldConflictShowsItsTitle() {
        val s = state.copy(dossiers = listOf(Dossier("d1", "p1", "Thyroïde"))).validate()
        val c = ShareConflict("DOSSIER/d1", "title", JsonPrimitive("Thyroide"), stamp(millis(8, 0), lou), stamp(millis(8, 1), me))
        val v = ShareConflicts.views(s, meta(c), now, zone).single()
        assertEquals("Dossier", v.kind); assertEquals("Thyroïde", v.title); assertNull(v.entryId)
        assertEquals(ShareConflictView.Change("Titre", "Thyroïde", "Thyroide"), v.change)
        assertEquals("Modifié aussi sur Téléphone de Lou, 8:00. La version du titre de ce téléphone est gardée.", v.banner)
    }

    @Test fun goneRowCannotBeRestoredAndUnknownDeviceIsNamedPlainly() {
        val gone = Clinical.create("p1", ClinicalInput(Category.VACCINE, "ROR", "2026-01-02"))
        val c = ShareConflict("ENTRY/${gone.id}", ShareRows.ENTRY_FIELD, entryJson(gone), stamp(millis(8, 0), me), stamp(millis(8, 1), "cccccccccccccccc"))
        val v = ShareConflicts.views(state, meta(c), now, zone).single()
        assertFalse(v.canRestore); assertNull(v.entryId); assertEquals("ROR", v.title)
        assertEquals("Remplacé par la version d'un autre téléphone, 8:01", v.text)
    }

    @Test fun momentFormats() {
        assertEquals("le 3 déc. 2026 à 7:05", ShareConflicts.moment(millis(7, 5, day = 3), now, zone))
    }
}
