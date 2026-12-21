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

    @Test fun anAppointmentWithATimeJoinsThePastOnceItsTimeHasGoneBy() {
        fun at(h: Int, m: Int) = ZonedDateTime.of(today, LocalTime.of(h, m), zone)
        val morning = visit("morning", "2026-12-02T10:00:00+01:00")
        val evening = visit("evening", "2026-12-02T18:30:00+01:00")
        val allDay = visit("allday", "2026-12-02")
        val toBook = visit("book", "2026-11-20", details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK))
        val state = Snapshot(profiles = listOf(Profile("a", "Alice")), entries = listOf(morning, evening, allDay, toBook))
        // Before its time, and at the very minute, it is still to come.
        assertEquals(listOf("morning", "evening", "allday", "book"), Appointments.upcoming(state, "a", today, zone, at(9, 0)).map { it.id })
        assertTrue(Appointments.isUpcoming(morning, today, zone, at(10, 0)))
        // A minute later it is a consultation; one dated by its day alone stays to come all day, one to book until it has a date.
        assertEquals(listOf("evening", "allday", "book"), Appointments.upcoming(state, "a", today, zone, at(10, 1)).map { it.id })
        assertEquals(listOf("allday", "book"), Appointments.upcoming(state, "a", today, zone, at(23, 59)).map { it.id })
        val (soon, rest) = Appointments.splitUpcoming(listOf(morning, evening, allDay), today, zone, at(19, 0))
        assertEquals(listOf("allday"), soon.map { it.id }); assertEquals(listOf("morning", "evening"), rest.map { it.id })
        // The next day, all of them are in the past, the time aside.
        assertTrue(Appointments.upcoming(state, "a", today.plusDays(1), zone, at(0, 0).plusDays(1)).map { it.id } == listOf("book"))
        // The time is read in the phone's zone: 10:00 in Paris is 09:00 UTC.
        assertTrue(Appointments.upcoming("2026-12-02T09:00:00Z", today, zone, at(9, 30)))
        assertFalse(Appointments.upcoming("2026-12-02T09:00:00Z", today, zone, at(10, 30)))
        // Within its minute it is still to come, seconds aside.
        assertTrue(Appointments.isUpcoming(morning, today, zone, at(10, 0).plusSeconds(30)))
        // The night the clocks go back, 02:15+01:00 comes after 02:45+02:00: still to come.
        val back = LocalDate.of(2026, 10, 25)
        assertTrue(Appointments.upcoming("2026-10-25T02:15:00+01:00", back, zone, ZonedDateTime.ofStrict(java.time.LocalDateTime.of(2026, 10, 25, 2, 45), java.time.ZoneOffset.ofHours(2), zone)))
        // Without a time of day, today counts whole, as before.
        assertTrue(Appointments.isUpcoming(morning, today, zone))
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

    @Test fun aPointToBringKeepsItsRecord() {
        val items = listOf(PrepItem("Apporter : Bilan thyroïdien du 5 nov.", ref = "DiagnosticReport/lab-1"), PrepItem("Question", done = true), PrepItem("Fait", true, "DocumentReference/doc_2"))
        val text = Appointments.encode(items)
        assertEquals("[ref:DiagnosticReport/lab-1] Apporter : Bilan thyroïdien du 5 nov.\n[x] Question\n[x] [ref:DocumentReference/doc_2] Fait", text)
        assertEquals(items, Appointments.decode(text))
        // Written by hand, « [ref: » with a space is only text.
        assertEquals(listOf(PrepItem("[ref: x] mot")), Appointments.decode("[ref: x] mot"))
        val e = visit("v", "2026-12-08", details = mapOf(Appointments.KEY to text))
        assertEquals(items, Appointments.items(e))
        assertEquals(setOf("lab-1", "doc_2"), Appointments.refs(items))
    }

    /** A point keeps naming its record after an export and an import into another vault, where ids change. */
    @Test fun aPointToBringSurvivesAFhirRoundTrip() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val lab = Clinical.create(p.id, ClinicalInput(Category.LAB, "Bilan thyroïdien", "2026-11-05", results = listOf(ResultInput("TSH", "2", "mUI/L"))), id = "lab")
        val rdv = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Endocrinologie", "2026-12-08",
            details = mapOf(Appointments.KEY to Appointments.encode(listOf(PrepItem("Apporter : Bilan", ref = Appointments.refOf(lab)))))), id = "rdv")
        val state = Snapshot(profiles = listOf(p), entries = listOf(lab, rdv)).relate("rdv", "lab")
        assertEquals("lab", Appointments.resolve(state, p.id, Appointments.items(rdv).single().ref!!)?.id)
        val bundle = Fhir.export(state, Selection(p.id), emptyMap())
        val target = Snapshot(profiles = listOf(Profile("other", "Autre")))
        val preview = Fhir.preview(bundle.toString())
        val imported = Fhir.apply(target, preview, mapOf(preview.patients.single().key to "other"))
        val visit = imported.entries.single { it.category == Category.CONSULTATION }
        val bilan = imported.entries.single { it.category == Category.LAB }
        assertNotEquals("lab", bilan.id)
        assertEquals(bilan.id, Appointments.resolve(imported, "other", Appointments.items(visit).single().ref!!)?.id)
    }

    /** A PDF filed as a report becomes a DiagnosticReport once results are entered: its point still finds it and exports its new type. */
    @Test fun aPointFollowsItsRecordWhenItsTypeChanges() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val pdf = Clinical.create(p.id, ClinicalInput(Category.DOCUMENT, "Compte rendu", "2026-11-05"), id = "doc")
            .let { it.copy(category = Category.LAB, resource = JsonObject(it.resource + ("type" to buildJsonObject { put("text", "Bilan") }))) }
        val rdv = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Endocrinologie", "2026-12-08",
            details = mapOf(Appointments.KEY to Appointments.encode(listOf(PrepItem("Apporter : Compte rendu", ref = Appointments.refOf(pdf)))))), id = "rdv")
        assertEquals("DocumentReference/doc", Appointments.items(rdv).single().ref)
        val report = Clinical.revise(pdf.copy(source = Source.MANUAL), ClinicalInput(Category.LAB, "Compte rendu", "2026-11-05", results = listOf(ResultInput("TSH", "2", "mUI/L"))))
        assertEquals("DiagnosticReport", report.resource.text("resourceType"))
        val state = Snapshot(profiles = listOf(p), entries = listOf(report, rdv))
        assertEquals("doc", Appointments.resolve(state, p.id, "DocumentReference/doc")?.id)
        val bundle = Fhir.export(state, Selection(p.id), emptyMap())
        val encounter = bundle.array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "Encounter" }
        val ref = encounter.array("extension").map { it.jsonObject }.single { it.text("url") == Appointments.PREPARATION_EXTENSION }
            .array("extension").map { it.jsonObject }.single { it.text("url") == "entry" }.obj("valueReference").text("reference")
        assertEquals("DiagnosticReport/doc", ref)
    }

    @Test fun anAppointmentToBookStaysUpcomingUntilItIsBooked() {
        val noted = visit("later", "2026-11-20", details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to "2027-01"))
        val anytime = visit("any", "2026-10-01", details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK))
        val late = visit("late", "2026-09-01", details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to "2026-11-30"))
        val booked = visit("booked", "2026-12-09")
        assertTrue(Appointments.toBook(noted)); assertFalse(Appointments.toBook(booked))
        assertEquals("2027-01", Appointments.deadline(noted)); assertEquals("", Appointments.deadline(anytime))
        assertEquals("planned", noted.resource.text("status")); assertEquals("planned", late.resource.text("status"))
        assertEquals(Appointments.TO_BOOK, Clinical.details(noted)[Appointments.BOOKING]); assertEquals("2027-01", Clinical.details(noted)[Appointments.DEADLINE])
        assertEquals("", Clinical.details(booked)[Appointments.BOOKING].orEmpty())
        assertTrue(Clinical.detailLines(noted).none { it.first == "Rendez-vous" || it.first == "À prendre avant" })
        val state = Snapshot(profiles = listOf(Profile("a", "Alice")), entries = listOf(anytime, noted, booked, late))
        // Booked first, by date; then to book, the nearest deadline first, those without one last.
        assertEquals(listOf("booked", "late", "later", "any"), Appointments.upcoming(state, "a", today, zone).map { it.id })
        assertTrue(Appointments.overdue(late, today)); assertFalse(Appointments.overdue(noted, today)); assertFalse(Appointments.overdue(anytime, today))
        // Entering its date makes it an appointment like any other; the deadline goes with the state.
        val bookedNow = Clinical.revise(noted, ClinicalInput(Category.CONSULTATION, noted.title, "2026-12-15", details = Clinical.details(noted) + (Appointments.BOOKING to "")))
        assertFalse(Appointments.toBook(bookedNow)); assertEquals("", Appointments.deadline(bookedNow))
        // Ticking a point keeps the state.
        assertTrue(Appointments.toBook(Clinical.revise(noted, Appointments.withItems(noted, listOf(PrepItem("Q", true))))))
        assertFailsWith<IllegalArgumentException> { visit("bad", "2026-12-01", details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to "janvier")) }
    }

    @Test fun deadlineReadsAsADayAMonthOrLate() {
        assertEquals("À prendre avant fin janvier", Appointments.deadlineText("2027-01", today))
        assertEquals("À prendre avant le 15 janv.", Appointments.deadlineText("2027-01-15", today))
        assertEquals("À prendre avant fin mars 2028", Appointments.deadlineText("2028-03", today))
        assertEquals("À prendre · en retard (fin novembre)", Appointments.deadlineText("2026-11", today))
        assertEquals("À prendre", Appointments.deadlineText("", today))
        assertEquals(LocalDate.of(2027, 2, 28), Appointments.deadlineEnd("2027-02"))
    }

    @Test fun aDatedListPutsWhatIsToComeFirstSoonestFirst() {
        val past = visit("past", "2026-11-12")
        val yesterday = visit("yesterday", "2026-12-01T09:00:00+01:00")
        val far = visit("far", "2027-01-04T14:00:00+01:00")
        val soon = visit("soon", "2026-12-08T10:30:00+01:00")
        val toBook = visit("book", "2026-10-01", details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to "2027-01"))
        // A list sorted oldest first keeps its order for the past, but what is to come stays soonest first, on top.
        val (soonList, rest) = Appointments.splitUpcoming(listOf(toBook, past, yesterday, soon, far), today, zone)
        assertEquals(listOf("soon", "far", "book"), soonList.map { it.id })
        // The day after its date, an appointment is a consultation like the others.
        assertEquals(listOf("past", "yesterday"), rest.map { it.id })
        assertEquals("Dans 6 jours", Appointments.soonTag(soon, today, zone))
        assertEquals("Aujourd'hui", Appointments.soonTag(visit("t", "2026-12-02"), today, zone))
        assertEquals("Demain", Appointments.soonTag(visit("d", "2026-12-03"), today, zone))
        assertEquals("Avant fin janvier", Appointments.soonTag(toBook, today, zone))
        assertNull(Appointments.soonTag(visit("n", "2026-10-01", details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK)), today, zone))
        assertEquals("Avant le 15 janv.", Appointments.deadlineTag("2027-01-15", today))
        assertEquals("En retard (fin novembre)", Appointments.deadlineTag("2026-11", today))
    }

    @Test fun appointmentToBookExportsAsAValidEncounter() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val e = Clinical.create(p.id, ClinicalInput(Category.CONSULTATION, "Ophtalmologie", "2026-11-20", practitioner = "Dr Lenoir",
            details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to "2027-01", Appointments.KEY to "Apporter : Ordonnance")), id = "rdv")
        val bundle = Fhir.export(Snapshot(profiles = listOf(p), entries = listOf(e)), Selection(p.id), emptyMap())
        val context = FhirContext.forR4()
        val result = context.newValidator().registerValidatorModule(FhirInstanceValidator(context)).validateWithResult(bundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
    }
}
