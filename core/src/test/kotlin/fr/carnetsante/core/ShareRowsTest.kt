package fr.carnetsante.core

import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class ShareRowsTest {
    private fun record(id: String, profile: String, title: String, practitioner: String = "") =
        Clinical.create(profile, ClinicalInput(Category.CONSULTATION, title, "2026-11-10", practitioner = practitioner)).copy(id = id)
    private val e1 = StockEvent("e1", "2026-11-01T08:00:00+01:00", 30.0)
    private val e2 = StockEvent("e2", "2026-11-10T08:00:00+01:00", 2.0, refill = true)
    private val medication = DirectoryItem("med", DirectoryKind.MEDICATION, "Lévothyroxine 75 µg", profileId = "a", stock = listOf(e1, e2))
    private val doctor = DirectoryItem("doc", DirectoryKind.PRACTITIONER, "Dr Martin", phone = "0102030405")
    private val snapshot = Snapshot(
        profiles = listOf(Profile("a", "Sam"), Profile("b", "Lou")),
        entries = listOf(
            record("a1", "a", "Consultation", "Dr Martin").copy(publishedId = "hc-1", publishedVersion = 3), record("b1", "b", "Visite"),
            record("a2", "a", "Bilan").copy(related = listOf("a1")), record("b2", "b", "Contrôle"),
        ),
        dossiers = listOf(Dossier("da", "a", "Thyroïde"), Dossier("db", "b", "Suivi")),
        links = listOf(Link("da", "a1"), Link("db", "b1")),
        documents = listOf(Document("d1", "a", "bilan.pdf", "ab".repeat(32), 12), Document("d2", "b", "autre.pdf", "cd".repeat(32), 7)),
        directory = listOf(medication, doctor),
    ).validate()
    private val key = { kind: RowKind, id: String -> RowKey(kind, id) }

    @Test fun rowKeyRoundTrips() {
        assertEquals("LINK/d+e", RowKey(RowKind.LINK, "d+e").toString())
        RowKind.entries.forEach { assertEquals(RowKey(it, "x/y"), RowKey.parse(RowKey(it, "x/y").toString())) }
        listOf("", "ENTRY", "ENTRY/", "entry/a", "NOPE/a", "ENTRY a").forEach { assertFailsWith<IllegalArgumentException>(it) { RowKey.parse(it) } }
    }

    @Test fun roundTripIsIdentity() {
        listOf("a", "b").forEach { assertEquals(snapshot, ShareRows.into(snapshot, it, ShareRows.of(snapshot, it))) }
    }

    @Test fun scopeIsTheProfileAndItsSharedCards() {
        val keys = ShareRows.of(snapshot, "a").keys
        assertEquals(setOf(key(RowKind.PROFILE, "a"), key(RowKind.ENTRY, "a1"), key(RowKind.ENTRY, "a2"), key(RowKind.DOCUMENT, "d1"), key(RowKind.DOSSIER, "da"),
            key(RowKind.LINK, "da+a1"), key(RowKind.DIRECTORY, "med"), key(RowKind.DIRECTORY, "doc")), keys)
        assertEquals(JsonPrimitive(true), ShareRows.of(snapshot, "a").getValue(key(RowKind.LINK, "da+a1"))["present"])
        assertFalse(key(RowKind.DIRECTORY, "med") in ShareRows.of(snapshot, "b"))
    }

    @Test fun entryIsOneFieldWithoutPublishedFields() {
        val rows = ShareRows.of(snapshot, "a")
        val k = key(RowKind.ENTRY, "a1")
        assertEquals(setOf("entry"), rows.getValue(k).keys)
        val whole = rows.getValue(k).getValue("entry").jsonObject
        assertTrue(whole.keys.none { it == "publishedId" || it == "publishedVersion" })
        assertEquals(JsonPrimitive("Consultation"), whole["title"])
        val edited = rows + (k to mapOf("entry" to JsonObject(whole + ("title" to JsonPrimitive("Nouveau titre")))))
        val e = ShareRows.into(snapshot, "a", edited).entries.single { it.id == "a1" }
        assertEquals("Nouveau titre", e.title); assertEquals("hc-1", e.publishedId)
        assertTrue(e.publishedVersion < e.version, "changed content is published again")
        assertEquals(3, ShareRows.into(snapshot, "a", rows).entries.single { it.id == "a1" }.publishedVersion)
    }

    @Test fun stockEventsAreSeparateFields() {
        val rows = ShareRows.of(snapshot, "a")
        val med = rows.getValue(key(RowKind.DIRECTORY, "med"))
        assertTrue(med.keys.containsAll(setOf("stock:e1", "stock:e2"))); assertFalse("stock" in med)
        // Another phone adds an event, drops one with null: both merge into the card.
        val e3 = StockEvent("e3", "2026-11-12T08:00:00+01:00", 1.0)
        val merged = rows + (key(RowKind.DIRECTORY, "med") to med + ("stock:e3" to json.encodeToJsonElement(e3)) + ("stock:e1" to JsonNull))
        assertEquals(listOf(e2, e3), ShareRows.into(snapshot, "a", merged).directory.single { it.id == "med" }.stock)
    }

    @Test fun otherProfileUntouched() {
        val out = ShareRows.into(snapshot, "a", emptyMap())
        assertEquals(snapshot.entries.filter { it.profileId == "b" }, out.entries)
        assertEquals(listOf("b"), out.profiles.filter { it.id == "b" }.map { it.id })
        assertEquals(listOf(Dossier("db", "b", "Suivi")), out.dossiers); assertEquals(listOf(Link("db", "b1")), out.links)
        assertEquals(listOf(snapshot.documents[1]), out.documents)
        assertFalse(out.directory.any { it.id == "med" })
    }

    @Test fun sharedProfileRowAbsentKeepsProfiles() {
        val rows = ShareRows.of(snapshot, "a") - key(RowKind.PROFILE, "a")
        assertEquals(snapshot.profiles, ShareRows.into(snapshot, "a", rows).profiles)
    }

    @Test fun sharedPractitionerUsedByOtherProfileIsKept() {
        val both = snapshot.copy(entries = snapshot.entries + record("b3", "b", "Autre visite", "docteur martin")).validate()
        assertTrue(ShareRows.into(both, "a", emptyMap()).directory.any { it.id == "doc" })
        assertFalse(ShareRows.into(snapshot, "a", emptyMap()).directory.any { it.id == "doc" })
    }

    @Test fun newRowsAreAppendedAndExistingKeepTheirPlace() {
        val rows = ShareRows.of(snapshot, "a").toMutableMap()
        val a2 = rows.getValue(key(RowKind.ENTRY, "a2")).getValue("entry").jsonObject
        rows[key(RowKind.ENTRY, "a3")] = mapOf("entry" to JsonObject(a2 + ("id" to JsonPrimitive("a3")) + ("related" to JsonArray(emptyList()))))
        rows[key(RowKind.ENTRY, "a2")] = mapOf("entry" to JsonObject(a2 + ("related" to JsonArray(listOf(JsonPrimitive("gone"))))))
        val out = ShareRows.into(snapshot, "a", rows)
        assertEquals(listOf("a1", "b1", "a2", "b2", "a3"), out.entries.map { it.id })
        assertEquals(emptyList(), out.entries.single { it.id == "a2" }.related, "a link to an unknown record is dropped")
        out.validate()
    }

    @Test fun remoteEditOfSharedCardCitedByOtherProfileLands() {
        val both = snapshot.copy(entries = snapshot.entries + record("b3", "b", "Autre visite", "docteur martin")).validate()
        val rows = ShareRows.of(both, "a")
        val k = key(RowKind.DIRECTORY, "doc")
        val out = ShareRows.into(both, "a", rows + (k to rows.getValue(k) + ("phone" to JsonPrimitive("0999999999"))))
        assertEquals("0999999999", out.directory.single { it.id == "doc" }.phone)
    }

    @Test fun cardsNotCitedByTheProfileAreNotShared() {
        val other = DirectoryItem("dur", DirectoryKind.PRACTITIONER, "Dr Durand", phone = "0607080910")
        val unused = DirectoryItem("lab", DirectoryKind.ORGANIZATION, "Laboratoire du centre")
        val family = snapshot.copy(entries = snapshot.entries + record("b3", "b", "Visite", "Dr Durand"), directory = snapshot.directory + other + unused).validate()
        val keys = ShareRows.of(family, "a").keys
        assertTrue(key(RowKind.DIRECTORY, "doc") in keys)
        assertFalse(key(RowKind.DIRECTORY, "dur") in keys); assertFalse(key(RowKind.DIRECTORY, "lab") in keys)
        assertEquals(family, ShareRows.into(family, "a", ShareRows.of(family, "a")))
        // A received card the profile does not cite here yet (its citing record comes in the same rows) still lands.
        val rows = ShareRows.of(family, "a") + (key(RowKind.DIRECTORY, "dur") to ShareRows.of(family, "b").getValue(key(RowKind.DIRECTORY, "dur")) + ("phone" to JsonPrimitive("0999999999")))
        assertEquals("0999999999", ShareRows.into(family, "a", rows).directory.single { it.id == "dur" }.phone)
    }

    @Test fun linkToRemovedEntryIsDropped() {
        val rows = ShareRows.of(snapshot, "a") - key(RowKind.ENTRY, "a1")
        assertTrue(key(RowKind.LINK, "da+a1") in rows)
        val out = ShareRows.into(snapshot, "a", rows).validate()
        assertFalse(out.links.any { it.entryId == "a1" })
        assertTrue(out.links.contains(Link("db", "b1")))
    }

    @Test fun linkToRemovedDossierIsDropped() {
        val rows = ShareRows.of(snapshot, "a") - key(RowKind.DOSSIER, "da")
        val out = ShareRows.into(snapshot, "a", rows).validate()
        assertFalse(out.links.any { it.dossierId == "da" })
    }
}
