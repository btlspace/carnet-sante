package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test

class ShareAlertsTest {
    private val treatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Doliprane", "2026-11-01", details = mapOf("status" to "active")))
    private fun intake(date: String, treatmentId: String = treatment.id, id: String = newId()) =
        Clinical.create("p1", ClinicalInput(Category.INTAKE, "Doliprane", date, details = mapOf("treatment" to treatmentId))).copy(id = id)
    private fun meta(creators: Map<String, String> = emptyMap(), devices: Map<String, String> = mapOf("bbbbbbbbbbbbbbbb" to "Téléphone de Lou")) =
        ShareMeta(space = "s", profileId = "p1", device = "aaaaaaaaaaaaaaaa", creators = creators, devices = devices)
    private fun state(vararg e: Entry) = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(treatment) + e).validate()
    private fun byOther(e: Entry, device: String = "bbbbbbbbbbbbbbbb") = mapOf("ENTRY/${e.id}" to device)

    @Test fun alertsOnOtherPhoneIntakeWithinAnHour() {
        val mine = intake("2026-12-01T08:00:00+01:00"); val other = intake("2026-12-01T08:40:00+01:00")
        val far = intake("2026-12-01T08:55:00+01:00")
        val hit = ShareAlerts.intakeByOtherNear(state(mine, other, far), meta(byOther(other) + byOther(far)), mine)
        assertEquals(other.id, hit?.first?.id); assertEquals("Téléphone de Lou", hit?.second)
    }
    @Test fun notTakenIntakesRaiseNoAlert() {
        val mine = intake("2026-12-01T08:00:00+01:00"); val other = intake("2026-12-01T08:20:00+01:00")
        val skipped = Clinical.create("p1", ClinicalInput(Category.INTAKE, "Doliprane", "2026-12-01T08:10:00+01:00",
            details = mapOf("treatment" to treatment.id, "intakeStatus" to "not-done")))
        assertNull(ShareAlerts.intakeByOtherNear(state(mine, skipped), meta(byOther(skipped)), mine))
        assertNull(ShareAlerts.intakeByOtherNear(state(skipped, other), meta(byOther(other)), skipped))
        assertEquals(other.id, ShareAlerts.intakeByOtherNear(state(mine, skipped, other), meta(byOther(skipped) + byOther(other)), mine)?.first?.id)
    }

    @Test fun closestWinsAndTiesGoToSmallestId() {
        val mine = intake("2026-12-01T08:00:00+01:00")
        val a = intake("2026-12-01T07:50:00+01:00", id = "aaa1"); val b = intake("2026-12-01T08:10:00+01:00", id = "aaa0"); val c = intake("2026-12-01T08:30:00+01:00")
        val m = meta(byOther(a) + byOther(b) + byOther(c))
        assertEquals("aaa0", ShareAlerts.intakeByOtherNear(state(mine, a, b, c), m, mine)?.first?.id)
    }
    @Test fun unknownDeviceAndMixedOffsetsAndLocalDateTime() {
        val mine = intake("2026-12-01T08:00:00+01:00"); val other = intake("2026-12-01T07:30:00Z")
        assertEquals("l'autre téléphone", ShareAlerts.intakeByOtherNear(state(mine, other), meta(byOther(other, "cccccccccccccccc")), mine)?.second)
        val local = intake("2026-12-01T08:00:00+01:00").copy(date = "2026-12-01T08:00:00"); val o2 = intake("2026-12-01T08:20:00+01:00").copy(date = "2026-12-01T08:20:00")
        assertNotNull(ShareAlerts.intakeByOtherNear(Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(treatment, local, o2)), meta(byOther(o2)), local))
    }
    @Test fun noAlertForOwnIntakeOrOtherTreatment() {
        val mine = intake("2026-12-01T08:00:00+01:00"); val own = intake("2026-12-01T08:10:00+01:00")
        assertNull(ShareAlerts.intakeByOtherNear(state(mine, own), meta(byOther(own, "aaaaaaaaaaaaaaaa")), mine))
        assertNull(ShareAlerts.intakeByOtherNear(state(mine, own), meta(), mine)) // absent from creators = this phone
        val otherTreatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Autre", "2026-11-01", details = mapOf("status" to "active")))
        val x = intake("2026-12-01T08:10:00+01:00", otherTreatment.id).copy(title = "Autre")
        assertNull(ShareAlerts.intakeByOtherNear(Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(treatment, otherTreatment, mine, x)).validate(), meta(byOther(x)), mine))
    }
    private fun asNeeded(title: String, date: String) =
        Clinical.create("p1", ClinicalInput(Category.INTAKE, title, date))
    @Test fun asNeededIntakeWithoutTreatmentIsFlaggedByName() {
        val mine = asNeeded("Doliprane", "2026-12-01T08:00:00+01:00"); val other = asNeeded(" doliprane ", "2026-12-01T08:20:00+01:00")
        val hit = ShareAlerts.intakeByOtherNear(state(mine, other), meta(byOther(other)), mine)
        assertEquals(other.id, hit?.first?.id)
        assertNotNull(ShareAlerts.intakeWarning(state(mine, other), meta(byOther(other)), mine, java.time.OffsetDateTime.parse("2026-12-01T08:30:00+01:00").toInstant().toEpochMilli(), java.time.ZoneId.of("Europe/Paris")))
    }
    @Test fun asNeededIntakeOfAnotherMedicationOrOwnPhoneIsNotFlagged() {
        val mine = asNeeded("Doliprane", "2026-12-01T08:00:00+01:00")
        val otherDrug = asNeeded("Ibuprofène", "2026-12-01T08:10:00+01:00"); val own = asNeeded("Doliprane", "2026-12-01T08:10:00+01:00")
        assertNull(ShareAlerts.intakeByOtherNear(state(mine, otherDrug), meta(byOther(otherDrug)), mine))
        assertNull(ShareAlerts.intakeByOtherNear(state(mine, own), meta(byOther(own, "aaaaaaaaaaaaaaaa")), mine))
        val late = asNeeded("Doliprane", "2026-12-01T09:30:00+01:00")
        assertNull(ShareAlerts.intakeByOtherNear(state(mine, late), meta(byOther(late)), mine))
    }
    @Test fun treatmentIntakeAndAsNeededIntakeOfTheSameMedicationFlagEachOther() {
        val linked = intake("2026-12-01T08:00:00+01:00"); val loose = asNeeded("Doliprane", "2026-12-01T08:15:00+01:00")
        assertEquals(loose.id, ShareAlerts.intakeByOtherNear(state(linked, loose), meta(byOther(loose)), linked)?.first?.id)
        assertEquals(linked.id, ShareAlerts.intakeByOtherNear(state(linked, loose), meta(byOther(linked)), loose)?.first?.id)
    }
    @Test fun noAlertAfterTheWindow() {
        val mine = intake("2026-12-01T08:00:00+01:00"); val late = intake("2026-12-01T09:01:00+01:00")
        assertNull(ShareAlerts.intakeByOtherNear(state(mine, late), meta(byOther(late)), mine))
    }
    @Test fun inactiveEntriesAndBadDatesGiveNoAlert() {
        val mine = intake("2026-12-01T08:00:00+01:00"); val gone = intake("2026-12-01T08:05:00+01:00").copy(active = false)
        assertNull(ShareAlerts.intakeByOtherNear(state(mine, gone), meta(byOther(gone)), mine))
        val bad = mine.copy(date = "n'importe quoi")
        assertNull(ShareAlerts.intakeByOtherNear(Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(treatment, bad, intake("2026-12-01T08:05:00+01:00"))), meta(), bad))
    }

    @Test fun warningNamesTheOtherPhoneAndTheTime() {
        val zone = java.time.ZoneId.of("Europe/Paris")
        val mine = intake("2026-12-01T09:00:00+01:00"); val other = intake("2026-12-01T08:40:00+01:00")
        val now = java.time.OffsetDateTime.parse("2026-12-01T09:00:00+01:00").toInstant().toEpochMilli()
        assertEquals("Téléphone de Lou a déjà noté une prise de Doliprane à 8:40 (il y a 20 min).",
            ShareAlerts.intakeWarning(state(mine, other), meta(byOther(other)), mine, now, zone))
        val later = java.time.OffsetDateTime.parse("2026-12-02T10:00:00+01:00").toInstant().toEpochMilli()
        assertEquals("Téléphone de Lou a déjà noté une prise de Doliprane hier à 8:40.", ShareAlerts.intakeWarning(state(mine, other), meta(byOther(other)), mine, later, zone))
        assertEquals("L'autre téléphone a déjà noté une prise de Doliprane à 8:40 (il y a 1 h 20).",
            ShareAlerts.intakeWarning(state(mine, other), meta(byOther(other, "cccccccccccccccc")), mine, now + 60 * 60_000, zone))
        assertNull(ShareAlerts.intakeWarning(state(mine), meta(), mine, now, zone))
    }
}
