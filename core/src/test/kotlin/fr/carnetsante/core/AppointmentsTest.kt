package fr.carnetsante.core

import ca.uhn.fhir.context.FhirContext
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator
import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AppointmentsTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 2)
    private fun visit(id: String, date: String, practitioner: String = "Dr Martin", details: Map<String, String> = emptyMap(), profile: String = "a") =
        Clinical.create(profile, ClinicalInput(Category.CONSULTATION, "Endocrinologie", date, practitioner = practitioner, details = details), id = id)

    @Test fun listTravelsAsTextAndIsWrittenInTheEncounter() {
        val text = Appointments.encode(listOf(PrepItem("Apporter le bilan", done = true), PrepItem("  Demander si la dose\ndoit changer "), PrepItem("   ")))
        assertEquals("[x] Apporter le bilan\nDemander si la dose doit changer", text)
        assertEquals(listOf(PrepItem("Apporter le bilan", true), PrepItem("Demander si la dose doit changer")), Appointments.decode(text))
        val e = visit("v", "2026-12-08", details = mapOf(Appointments.KEY to text))
        val ext = e.resource.array("extension").map { it.jsonObject }.filter { it.text("url") == Appointments.PREPARATION_EXTENSION }
        assertEquals(2, ext.size)
        assertEquals(Appointments.decode(text), Appointments.items(e))
        assertEquals(text, Clinical.details(e)[Appointments.KEY])
        // The list is not a fact of the page: it has its own section.
        assertTrue(Clinical.detailLines(e).none { it.first == "À préparer" })
    }

    @Test fun tickingAPointKeepsTheRestOfTheConsultation() {
        val e = visit("v", "2026-12-08T10:30:00+01:00", details = mapOf("specialty" to "Endocrinologie", "reason" to "Contrôle", Appointments.KEY to "Apporter le bilan"))
            .copy(notes = "Code porte 1234")
        val input = Appointments.withItems(e, listOf(PrepItem("Apporter le bilan", true), PrepItem("Question")))
        val revised = Clinical.revise(e, input.copy(notes = e.notes))
        assertEquals(listOf(PrepItem("Apporter le bilan", true), PrepItem("Question")), Appointments.items(revised))
        assertEquals("Contrôle", Clinical.details(revised)["reason"]); assertEquals("Endocrinologie", Clinical.details(revised)["specialty"])
        assertEquals(e.date, revised.date); assertEquals("Dr Martin", revised.practitioner); assertEquals("Code porte 1234", revised.notes)
        assertEquals(2, revised.version)
    }

    @Test fun anAppointmentIsAConsultationDatedTodayOrLater() {
        val ahead = visit("ahead", "2026-12-08T10:30:00+01:00")
        val sameDay = visit("same", "2026-12-02")
        val past = visit("past", "2026-11-12")
        val partial = visit("partial", "2026-12")
        val other = visit("other", "2026-12-09", profile = "b")
        val state = Snapshot(profiles = listOf(Profile("a", "Alice"), Profile("b", "Lou")), entries = listOf(ahead, sameDay, past, partial, other))
        assertEquals(listOf("same", "ahead"), Appointments.upcoming(state, "a", today, zone).map { it.id })
        assertFalse(Appointments.isUpcoming(ahead.copy(active = false), today, zone))
        assertEquals(6, Appointments.daysUntil(ahead, today, zone))
        assertEquals("dans 6 jours", Appointments.inDays(6)); assertEquals("demain", Appointments.inDays(1)); assertEquals("aujourd'hui", Appointments.inDays(0))
        assertEquals(LocalTime.of(10, 30), Appointments.time(ahead.date, zone)); assertNull(Appointments.time(sameDay.date, zone))
        // A PDF filed as a consultation is a DocumentReference: no date to come, no list.
        val pdf = sameDay.copy(resource = buildJsonObject { put("resourceType", "DocumentReference"); put("extension", sameDay.resource["extension"] ?: JsonArray(emptyList())) })
        assertFalse(Appointments.isVisit(pdf)); assertFalse(Appointments.isUpcoming(pdf, today, zone)); assertTrue(Appointments.items(pdf).isEmpty())
    }

    @Test fun onOneDayTimedAppointmentsComeFirst() {
        val state = Snapshot(profiles = listOf(Profile("a", "Alice")), entries = listOf(visit("noon", "2026-12-05"), visit("am", "2026-12-05T09:00:00+01:00"), visit("next", "2026-12-04")))
        assertEquals(listOf("next", "am", "noon"), Appointments.upcoming(state, "a", today, zone).map { it.id })
    }

    @Test fun statusIsPlannedUntilTheAppointment() {
        val now = ZonedDateTime.of(2026, 12, 2, 14, 0, 0, 0, zone)
        assertEquals("planned", Appointments.status("2026-12-08", now))
        assertEquals("planned", Appointments.status("2026-12-02", now))
        assertEquals("planned", Appointments.status("2026-12-02T16:00:00+01:00", now))
        assertEquals("finished", Appointments.status("2026-12-02T09:00:00+01:00", now))
        assertEquals("finished", Appointments.status("2026-11-12", now))
        assertEquals("finished", Appointments.status("2026-11", now))
        assertEquals("planned", visit("v", LocalDate.now().plusDays(3).toString()).resource.text("status"))
        assertEquals("finished", visit("v", "2020-01-01").resource.text("status"))
    }

    @Test fun suggestionsAreLinkedRecordsThenTheSamePractitionersLatest() {
        val appointment = visit("rdv", "2026-12-08")
        fun record(id: String, c: Category, date: String, who: String = "Dr Martin") = Clinical.create("a", when (c) {
            Category.PRESCRIPTION -> ClinicalInput(c, "", date, practitioner = who, lines = listOf(PrescriptionLine("Lévothyrox 75 µg")))
            Category.LAB -> ClinicalInput(c, "Bilan $id", date, practitioner = who, results = listOf(ResultInput("TSH", "2", "mUI/L")))
            else -> ClinicalInput(c, "Doc $id", date, practitioner = who)
        }, id = id)
        val oldRx = record("rx1", Category.PRESCRIPTION, "2026-05-01"); val newRx = record("rx2", Category.PRESCRIPTION, "2026-11-12")
        val lab = record("lab", Category.LAB, "2026-11-05", who = "Laboratoire Sud"); val doc = record("doc", Category.DOCUMENT, "2026-10-01", who = "")
        val state = Snapshot(profiles = listOf(Profile("a", "Alice")), entries = listOf(appointment, oldRx, newRx, lab, doc)).relate("rdv", "lab")
        assertEquals(listOf("lab", "rx2"), Appointments.suggestions(state, state.entries.single { it.id == "rdv" }).map { it.id })
        assertEquals("Apporter : Bilan lab du 5 nov. 2026", Appointments.bringText(lab, "5 nov. 2026"))
    }

    @Test fun appointmentExportsAsAValidEncounter() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val e = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Endocrinologie", LocalDate.now().plusDays(6).toString() + "T10:30:00+01:00",
            practitioner = "Dr Martin", details = mapOf(Appointments.KEY to "[x] Apporter le bilan\nDemander si la dose doit changer")), id = "rdv")
        val bundle = Fhir.export(Snapshot(profiles = listOf(p), entries = listOf(e)), Selection(p.id), emptyMap())
        val context = FhirContext.forR4()
        val result = context.newValidator().registerValidatorModule(FhirInstanceValidator(context)).validateWithResult(bundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
        val encounter = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "Encounter" }
        assertEquals("planned", encounter.text("status"))
    }
}
