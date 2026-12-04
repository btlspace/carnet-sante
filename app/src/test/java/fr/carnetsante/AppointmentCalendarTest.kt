package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.AppointmentCalendar
import fr.carnetsante.ui.appointmentWhen
import fr.carnetsante.ui.prepSummary
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AppointmentCalendarTest {
    private val zone = ZoneId.of("Europe/Paris")
    private fun visit(date: String, practitioner: String = "Dr Martin", details: Map<String, String> = emptyMap()) =
        Clinical.create("a", ClinicalInput(Category.CONSULTATION, "Endocrinologie", date, practitioner = practitioner, details = details), id = "rdv")

    @Test fun byDefaultTheCalendarGetsNoHealthData() {
        val e = visit("2026-12-08T10:30:00+01:00", details = mapOf("reason" to "Contrôle thyroïde", Appointments.KEY to "Apporter le bilan"))
        val event = AppointmentCalendar.event(e, "12 rue des Lilas, Lyon", withDetails = false, zone = zone)!!
        assertEquals("Rendez-vous Dr Martin", event.title)
        assertEquals("", event.description)
        assertEquals("12 rue des Lilas, Lyon", event.location)
        assertFalse(event.allDay)
        assertEquals(ZonedDateTime.of(2026, 12, 8, 10, 30, 0, 0, zone).toInstant().toEpochMilli(), event.begin)
        assertEquals(30 * 60_000L, event.end - event.begin)
    }

    @Test fun withDetailsTheReasonAndTheListAreAdded() {
        val e = visit("2026-12-08", details = mapOf("reason" to "Contrôle thyroïde", Appointments.KEY to "[x] Apporter le bilan\nDemander si la dose doit changer"))
        val event = AppointmentCalendar.event(e, "", withDetails = true, zone = zone)!!
        assertEquals("Rendez-vous Dr Martin · Endocrinologie", event.title)
        assertEquals("Motif : Contrôle thyroïde\nÀ préparer :\n- Apporter le bilan\n- Demander si la dose doit changer", event.description)
        // No time: a whole day, on UTC midnights as the calendar expects.
        assertTrue(event.allDay)
        assertEquals(LocalDate.of(2026, 12, 8).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(), event.begin)
        assertEquals(86_400_000L, event.end - event.begin)
    }

    @Test fun withoutPractitionerOrAddress() {
        val e = visit("2026-12-08", practitioner = "", details = mapOf("setting" to "VR"))
        val event = AppointmentCalendar.event(e, "", withDetails = false, zone = zone)!!
        assertEquals("Rendez-vous médical", event.title)
        assertEquals("Téléconsultation", event.location)
        assertNull(AppointmentCalendar.event(visit("2026-12"), "", false, zone))
    }

    @Test fun aTeleconsultationOrHomeVisitIsNotAtTheOffice() {
        val office = "12 rue des Lilas, Lyon"
        assertEquals("Téléconsultation", AppointmentCalendar.location(visit("2026-12-08", details = mapOf("setting" to "VR")), office))
        assertEquals("Visite à domicile", AppointmentCalendar.location(visit("2026-12-08", details = mapOf("setting" to "HH")), office))
        assertEquals(office, AppointmentCalendar.location(visit("2026-12-08", details = mapOf("setting" to "AMB")), office))
    }

    @Test fun homeRowSaysWhenAndWhatIsLeft() {
        val e = visit("2026-12-08T10:30:00+01:00")
        assertEquals("8 déc. à 10:30 · dans 6 jours", appointmentWhen(e, LocalDate.of(2026, 12, 2), zone))
        assertNull(prepSummary(emptyList()))
        assertEquals("2 points à préparer sur 3", prepSummary(listOf(PrepItem("a", true), PrepItem("b"), PrepItem("c"))))
        assertEquals("Tout est prêt", prepSummary(listOf(PrepItem("a", true))))
    }

    @Test fun aNewAppointmentIsConfirmedAsSuch() {
        assertEquals("Rendez-vous enregistré", Feedback.saved(Category.CONSULTATION, edit = false, appointment = true))
        assertEquals("Consultation enregistrée", Feedback.saved(Category.CONSULTATION, edit = false))
        assertEquals("Modifications enregistrées", Feedback.saved(Category.CONSULTATION, edit = true, appointment = true))
    }
}
