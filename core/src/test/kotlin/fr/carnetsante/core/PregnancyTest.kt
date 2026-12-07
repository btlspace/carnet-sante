package fr.carnetsante.core

import kotlin.test.*
import org.junit.Test
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.ZoneId

class PregnancyTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 2)
    private val start = LocalDate.of(2026, 7, 14)
    private fun details(steps: String = "", extra: Map<String, String> = emptyMap()) = mapOf(
        "conditionKind" to Pregnancy.KIND, Pregnancy.START to start.toString(), Pregnancy.BASIS to "lmp", Pregnancy.STEPS to steps) + extra
    private fun pregnancy(id: String = "g", profile: String = "a", steps: String = "", extra: Map<String, String> = emptyMap()) =
        Clinical.create(profile, ClinicalInput(Category.CONDITION, "Grossesse", start.toString(), details = details(steps, extra)), id = id)
    private fun visit(id: String, date: String, details: Map<String, String> = emptyMap()) =
        Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Consultation prénatale", date, details = details), id = id)
    private fun snapshot(vararg entries: Entry, profile: Profile = Profile("a", "Camille", gender = "female")) =
        Snapshot(profiles = listOf(profile), entries = entries.toList()).validate()

    @Test fun oneDateGivesTheOthers() {
        assertEquals(start, Pregnancy.start(PregnancyBasis.LMP, LocalDate.of(2026, 6, 30)))
        assertEquals(start, Pregnancy.start(PregnancyBasis.CONCEPTION, start))
        assertEquals(start, Pregnancy.start(PregnancyBasis.DUE, LocalDate.of(2027, 4, 14)))
        assertEquals(LocalDate.of(2027, 4, 14), Pregnancy.due(start))
        assertEquals(LocalDate.of(2026, 6, 30), Pregnancy.entered(PregnancyBasis.LMP, start))
    }

    @Test fun progressIsReadInWeeksMonthsAndTrimesters() {
        assertEquals(22 to 1, Pregnancy.weeks(start, today))
        assertEquals("22 SA + 1 j", Pregnancy.weeksText(start, today))
        assertEquals("2 SA", Pregnancy.weeksText(start, start))
        assertEquals("5e mois", Pregnancy.monthText(start, today))
        assertEquals("2e trimestre", Pregnancy.trimesterText(start, today))
        assertEquals("1er mois", Pregnancy.monthText(start, start))
        assertEquals("9e mois", Pregnancy.monthText(start, LocalDate.of(2027, 4, 13)))
        assertEquals("Terme dépassé", Pregnancy.monthText(start, LocalDate.of(2027, 4, 14)))
        assertEquals("3e trimestre", Pregnancy.trimesterText(start, LocalDate.of(2027, 4, 20)))
        val p = Pregnancy.progress(start, today)
        assertEquals(1f, p[0]); assertTrue(p[1] > 0.5f && p[1] < 0.6f); assertEquals(0f, p[2])
        assertEquals("dans 19 semaines", Pregnancy.dueIn(start, today))
        assertEquals("dans 5 jours", Pregnancy.dueIn(start, LocalDate.of(2027, 4, 9)))
        assertEquals("aujourd'hui", Pregnancy.dueIn(start, LocalDate.of(2027, 4, 14)))
        assertEquals("dépassé de 1 jour", Pregnancy.dueIn(start, LocalDate.of(2027, 4, 15)))
    }

    @Test fun startIsBounded() {
        assertNull(Pregnancy.startError(start, today))
        assertNotNull(Pregnancy.startError(today.plusDays(1), today))
        assertNotNull(Pregnancy.startError(today.minusMonths(11), today))
    }

    @Test fun everyStepHasItsPeriod() {
        assertEquals(19, Pregnancy.steps.size)
        assertEquals(Pregnancy.steps.size, Pregnancy.steps.map { it.code }.toSet().size)
        Pregnancy.steps.forEach { s -> Pregnancy.window(s.code, start).let { (from, to) -> assertFalse(to.isBefore(from), s.code) } }
        assertEquals(start to LocalDate.of(2026, 10, 13), Pregnancy.window("consult-1", start))
        assertEquals(LocalDate.of(2026, 9, 15) to LocalDate.of(2026, 10, 5), Pregnancy.window("echo-1", start))
        assertEquals(LocalDate.of(2026, 11, 14) to LocalDate.of(2026, 12, 13), Pregnancy.window("consult-3", start))
        assertEquals(LocalDate.of(2026, 11, 17) to LocalDate.of(2026, 12, 28), Pregnancy.window("echo-2", start))
        assertEquals(LocalDate.of(2026, 12, 14) to LocalDate.of(2027, 1, 13), Pregnancy.window("consult-4", start))
        assertEquals(LocalDate.of(2027, 3, 14) to LocalDate.of(2027, 4, 13), Pregnancy.window("consult-7", start))
        // After the birth: from the due date while the birth is not known, from the birth once it is.
        assertEquals(LocalDate.of(2027, 4, 14) to LocalDate.of(2027, 6, 9), Pregnancy.window("postnatal-examen", start))
        assertEquals(LocalDate.of(2027, 4, 1) to LocalDate.of(2027, 5, 27), Pregnancy.window("postnatal-examen", start, LocalDate.of(2027, 4, 1)))
        assertFailsWith<IllegalArgumentException> { Pregnancy.window("unknown", start) }
    }

    @Test fun stepsReadTheirStateFromMarksAndLinkedRecords() {
        val booked = visit("rdv", "2026-12-08T10:30:00+01:00")
        val toBook = visit("echo", "2026-12-01", mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to "2026-12-28"))
        val past = visit("old", "2026-09-22")
        val marks = listOf(
            StepMark("consult-2", Pregnancy.DONE, "2026-11-03"), StepMark("consult-3", ref = "Encounter/rdv"), StepMark("echo-2", ref = "Encounter/echo"),
            StepMark("echo-1", ref = "Encounter/old"), StepMark("epp", Pregnancy.SKIPPED), StepMark("bilan-1", ref = "DiagnosticReport/gone"))
        val g = pregnancy(steps = Pregnancy.encode(marks))
        val views = Pregnancy.views(snapshot(g, booked, toBook, past), g, today, zone).associateBy { it.step.code }
        assertEquals(StepState.DONE, views.getValue("consult-2").state)
        assertEquals("Faite le 3 nov.", Pregnancy.stateText(views.getValue("consult-2"), today))
        assertEquals(StepState.BOOKED, views.getValue("consult-3").state)
        assertEquals("Rendez-vous le 8 déc.", Pregnancy.stateText(views.getValue("consult-3"), today))
        assertEquals(StepState.TO_BOOK, views.getValue("echo-2").state)
        assertEquals("À prendre avant le 28 déc.", Pregnancy.stateText(views.getValue("echo-2"), today))
        assertEquals(StepState.DONE, views.getValue("echo-1").state)
        assertEquals("Faite le 22 sept.", Pregnancy.stateText(views.getValue("echo-1"), today))
        assertEquals(StepState.SKIPPED, views.getValue("epp").state)
        // A link to a record that no longer exists is ignored: the step falls back on its dates, without any alarm.
        assertEquals(StepState.UNRECORDED, views.getValue("bilan-1").state)
        assertEquals("Non renseignée", Pregnancy.stateText(views.getValue("bilan-1"), today))
        assertEquals(StepState.CURRENT, views.getValue("dentaire").state)
        assertEquals(StepState.UPCOMING, views.getValue("consult-4").state)
        assertEquals("Du 14 déc. au 13 janv. 2027", Pregnancy.stateText(views.getValue("consult-4"), today))
        assertEquals("consult-3", Pregnancy.next(views.values.toList())?.step?.code)
        assertEquals("dentaire", Pregnancy.next(views.values.filter { it.state != StepState.BOOKED && it.state != StepState.TO_BOOK })?.step?.code)
    }

    @Test fun marksTravelAsTextAndInTheCondition() {
        val marks = listOf(StepMark("consult-1", Pregnancy.DONE, "2026-08-20"), StepMark("echo-1", ref = "DiagnosticReport/e1"), StepMark("epp", Pregnancy.SKIPPED))
        val text = Pregnancy.encode(marks + StepMark("unknown", Pregnancy.DONE) + StepMark("consult-2"))
        assertEquals("consult-1|done|2026-08-20|\necho-1|||DiagnosticReport/e1\nepp|skipped||", text)
        assertEquals(marks, Pregnancy.decode(text))
        assertEquals(emptyList(), Pregnancy.decode("consult-1|weird|x|not a ref\n\nnope|done"))
        val g = pregnancy(steps = text, extra = mapOf(Pregnancy.BABIES to "2"))
        val ext = g.resource.array("extension").map { it.jsonObject }.single { it.text("url") == Pregnancy.EXTENSION }
        assertEquals(3, ext.array("extension").count { it.jsonObject.text("url") == "step" })
        val data = assertNotNull(Pregnancy.data(g))
        assertEquals(start, data.start); assertEquals(PregnancyBasis.LMP, data.basis); assertEquals(2, data.babies); assertEquals(marks, data.marks)
        // The details read back rebuild the same resource: a revision keeps everything.
        val again = Clinical.revise(g, ClinicalInput(Category.CONDITION, g.title, g.date, details = Clinical.details(g)))
        assertEquals(g.resource, again.resource)
        assertEquals(listOf(StepMark("epp", Pregnancy.DONE)), Pregnancy.with(listOf(StepMark("epp", Pregnancy.SKIPPED)), StepMark("epp", Pregnancy.DONE)))
        assertEquals(emptyList(), Pregnancy.with(listOf(StepMark("epp", Pregnancy.SKIPPED)), StepMark("epp")))
    }

    @Test fun plainPregnancyAntecedentHasNoFollowUp() {
        val plain = Clinical.create("a", ClinicalInput(Category.CONDITION, "Grossesse", "2019", details = mapOf("conditionKind" to Pregnancy.KIND, "clinicalStatus" to "resolved")))
        assertNull(Pregnancy.data(plain)); assertFalse(Pregnancy.ongoing(plain))
        assertFailsWith<IllegalArgumentException> {
            Clinical.create("a", ClinicalInput(Category.CONDITION, "Asthme", "2026-07-14", details = mapOf("conditionKind" to "chronic", Pregnancy.START to "2026-07-14")))
        }
        assertFailsWith<IllegalArgumentException> { pregnancy(extra = mapOf(Pregnancy.BABIES to "0")) }
    }

    @Test fun onePregnancyGoesOnPerPersonAndNoneForAnAnimal() {
        val g = pregnancy()
        val s = snapshot(g)
        assertEquals(g.id, Pregnancy.current(s, "a")?.id)
        assertFalse(Pregnancy.offered(s, s.profiles.single()))
        assertTrue(Pregnancy.offered(Snapshot(profiles = s.profiles), s.profiles.single()))
        assertFalse(Pregnancy.offered(Snapshot(), Profile("m", "Léo", gender = "male")))
        assertFalse(Pregnancy.offered(Snapshot(), Profile("f", "Filou", kind = ProfileKind.ANIMAL)))
        assertFailsWith<IllegalArgumentException> { snapshot(g, pregnancy(id = "g2")) }
        assertFailsWith<IllegalArgumentException> { snapshot(pregnancy(), profile = Profile("a", "Filou", kind = ProfileKind.ANIMAL)) }
    }

    @Test fun closingKeepsTheHistoryAndTheBirthMovesTheLastSteps() {
        val g = pregnancy(steps = "consult-1|done|2026-08-20|")
        val closed = Clinical.revise(g, ClinicalInput(Category.CONDITION, g.title, g.date, details = Clinical.details(g) +
            mapOf("clinicalStatus" to "resolved", "endDate" to "2027-04-01", Pregnancy.OUTCOME to Pregnancy.BIRTH)))
        assertFalse(Pregnancy.ongoing(closed))
        val data = assertNotNull(Pregnancy.data(closed))
        assertEquals(LocalDate.of(2027, 4, 1), data.end); assertEquals(Pregnancy.BIRTH, data.outcome)
        val s = snapshot(closed)
        assertNull(Pregnancy.current(s, "a")); assertTrue(Pregnancy.offered(s, s.profiles.single()))
        val views = Pregnancy.views(s, closed, LocalDate.of(2027, 4, 10), zone)
        assertEquals(LocalDate.of(2027, 4, 1), views.single { it.step.code == "postnatal-examen" }.from)
        assertEquals(StepState.DONE, views.first().state)
        // Closed without a birth: nothing is said after it.
        val other = Clinical.revise(g, ClinicalInput(Category.CONDITION, g.title, g.date, details = Clinical.details(g) + mapOf("clinicalStatus" to "resolved", "endDate" to "2026-12-01")))
        assertTrue(Pregnancy.views(snapshot(other), other, today, zone).none { it.step.group == StepGroup.AFTER })
        assertNull(Pregnancy.summaryLine(other, today))
    }

    @Test fun summaryNamesTheDueDate() {
        assertEquals("Grossesse en cours · terme prévu le 14 avr. 2027 (22 SA + 1 j au 2 déc. 2026)", Pregnancy.summaryLine(pregnancy(), today))
        assertEquals("En cours · terme prévu le 14 avr. 2027 (22 SA + 1 j au 2 déc. 2026)", Pregnancy.summaryDetail(pregnancy(), today))
    }

    @Test fun formAndPageBuildTheirRevisions() {
        val g = Clinical.create("a", Pregnancy.input(start, PregnancyBasis.DUE, 2, " Mme Petit ", ""))
        assertTrue(Pregnancy.ongoing(g)); assertEquals("Grossesse", g.title); assertEquals("Mme Petit", g.practitioner)
        val marked = Clinical.revise(g, Pregnancy.withMark(g, StepMark("consult-1", Pregnancy.DONE, "2026-08-20")))
        assertEquals(listOf(StepMark("consult-1", Pregnancy.DONE, "2026-08-20")), Pregnancy.data(marked)?.marks)
        // Correcting the date after the first ultrasound keeps what was noted.
        val moved = Clinical.revise(marked, Pregnancy.input(start.plusDays(3), PregnancyBasis.CONCEPTION, 2, "Mme Petit", "", marked))
        val data = assertNotNull(Pregnancy.data(moved))
        assertEquals(start.plusDays(3), data.start); assertEquals(1, data.marks.size); assertEquals(PregnancyBasis.CONCEPTION, data.basis)
        assertEquals(emptyList(), Pregnancy.data(Clinical.revise(moved, Pregnancy.withMark(moved, StepMark("consult-1"))))?.marks)
        val closed = Clinical.revise(moved, Pregnancy.closed(moved, LocalDate.of(2027, 4, 2), birth = true, notes = "Tout s'est bien passé."))
        assertFalse(Pregnancy.ongoing(closed)); assertEquals(Pregnancy.BIRTH, Pregnancy.data(closed)?.outcome); assertEquals("Tout s'est bien passé.", closed.notes)
        assertNull(Pregnancy.endError(start, today, today)); assertNotNull(Pregnancy.endError(start, start.minusDays(1), today)); assertNotNull(Pregnancy.endError(start, today.plusDays(1), today))
    }

    /** A PDF linked to a step becomes a DiagnosticReport once results are entered: the step still finds it, and the export names its new type. */
    @Test fun aStepFollowsItsRecordWhenItsTypeChanges() {
        val pdf = Clinical.create("a", ClinicalInput(Category.DOCUMENT, "Compte rendu", "2026-09-20"), id = "doc")
            .let { it.copy(category = Category.LAB, resource = JsonObject(it.resource + ("type" to buildJsonObject { put("text", "Bilan") }))) }
        val g = pregnancy()
        val linked = Clinical.revise(g, Pregnancy.withMark(g, StepMark("consult-1", ref = Appointments.refOf(pdf))))
        assertEquals("DocumentReference/doc", Pregnancy.data(linked)?.marks?.single()?.ref)
        val report = Clinical.revise(pdf.copy(source = Source.MANUAL), ClinicalInput(Category.LAB, "Compte rendu", "2026-09-20", results = listOf(ResultInput("TSH", "2", "mUI/L"))))
        assertEquals("DiagnosticReport", report.resource.text("resourceType"))
        val state = Snapshot(profiles = listOf(Profile("a", "Camille", gender = "female")), entries = listOf(report, linked))
        assertEquals("doc", Pregnancy.views(state, linked, today, zone).single { it.step.code == "consult-1" }.entry?.id)
        val condition = Fhir.export(state, Selection("a"), emptyMap()).array("entry").map { it.jsonObject.obj("resource") }.single { it.text("resourceType") == "Condition" }
        val ref = condition.array("extension").map { it.jsonObject }.single { it.text("url") == Pregnancy.EXTENSION }
            .array("extension").map { it.jsonObject }.single { it.text("url") == "step" }
            .array("extension").map { it.jsonObject }.single { it.text("url") == "entry" }.obj("valueReference").text("reference")
        assertEquals("DiagnosticReport/doc", ref)
    }
}
