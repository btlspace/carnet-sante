package fr.carnetsante

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.core.*
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class HomeContentTest {
    @get:Rule val compose = createComposeRule()

    /** Every callback the page made, in order, as « name » or « name:argument ». */
    private val calls = mutableListOf<String>()
    private var answered: Pair<Dose, String>? = null
    private var alerted: HomeAlert? = null
    private val actions = HomeActions(
        onAlert = { alerted = it; calls += "alert" }, onAllowNotifications = { calls += "allow" }, onBackupLater = { calls += "later" },
        onAnswer = { dose, status -> answered = dose to status; calls += "answer" }, onOpenEntry = { calls += "open:$it" }, onMood = { calls += "mood:$it" },
        onNightNote = { calls += "night" }, onAddIntake = { calls += "intake" }, onAddMeasure = { calls += "measure" }, onAddDocument = { calls += "document" },
        onAddOther = { calls += "other" }, onTile = { calls += "tile:$it" }, onAllTracking = { calls += "tracking" },
        onMoodDetails = { calls += "details" }, onMoodUndo = { calls += "undo" }, onAddAppointment = { calls += "appointment" },
        onStartTreatment = { calls += "treatment" }, onConnectHealth = { calls += "health" },
    )

    private fun model(alerts: List<HomeAlert> = emptyList(), doses: List<Dose> = emptyList(), tiles: List<HomeTile> = emptyList(), now: ZonedDateTime = ZonedDateTime.now(),
                      showMood: Boolean = true, showNight: Boolean = true) =
        HomeModel("Bonjour Sam", "Mercredi 2 décembre", alerts, doses, emptyList(), emptyList(), null, now.toLocalDate(), tiles, now, showMood = showMood, showNight = showNight)

    private fun show(model: HomeModel) = compose.setContent { CarnetTheme { HomeContent(model, false, actions) } }

    private fun lowStock(name: String, remaining: Double = 5.0) =
        HomeAlert.LowStock(DirectoryCard(DirectoryKind.MEDICATION, name, null, emptyList(), "p1"), StockStatus(remaining, "2026-12-01", 1.0, 5, 0, true))

    /** « À venir » (rule 22): the next appointments, what is left to prepare, a tap opens one; beyond three, « Voir les N autres ». */
    @Test fun upcomingAppointmentsShowAndOpen() {
        val now = ZonedDateTime.now()
        fun visit(id: String, days: Long, prep: String = "") = Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Consultation $id", now.toLocalDate().plusDays(days).toString(),
            practitioner = "Dr Martin", details = mapOf(Appointments.KEY to prep)), id = id)
        val visits = listOf(visit("a", 1, "[x] Apporter le bilan\nDemander la dose\nSignaler la fatigue"), visit("b", 3), visit("c", 6), visit("d", 9))
        show(model(now = now).copy(appointments = visits))
        compose.onNodeWithText("À venir", ignoreCase = true).assertExists()
        compose.onNodeWithText("Consultation a · Dr Martin").assertExists()
        compose.onNodeWithText("2 points à préparer sur 3", substring = true).assertExists()
        compose.onNodeWithText("Consultation d · Dr Martin").assertDoesNotExist()
        compose.onNodeWithText("Voir l'autre rendez-vous").performClick()
        compose.onNodeWithText("Consultation d · Dr Martin").assertExists()
        compose.onNodeWithText("Consultation a · Dr Martin").performClick()
        compose.runOnIdle { assertEquals(listOf("open:a"), calls) }
    }

    /** « Grossesse » (rule 38): above « À venir », how far it is and the next step; a tap opens the follow-up page, and the appointment of a step says what it belongs to. */
    @Test fun ongoingPregnancyShowsAndOpens() {
        val now = ZonedDateTime.now()
        val visit = Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Échographie", now.toLocalDate().plusDays(4).toString()), id = "v")
        show(model(now = now).copy(appointments = listOf(visit),
            pregnancy = PregnancyHome("g", "22 SA + 1 j", "5e mois · terme prévu le 14 avr. 2027", listOf(1f, 0.6f, 0f), "Échographie du 2e trimestre", setOf("v"), "Grossesse, 22 SA + 1 j")))
        compose.onNodeWithText("Grossesse", ignoreCase = true).assertExists()
        compose.onNodeWithText("Suivi de grossesse", substring = true).assertExists()
        compose.onNodeWithContentDescription("Grossesse, 22 SA + 1 j").performClick()
        compose.runOnIdle { assertEquals(listOf("open:g"), calls) }
    }

    /** Without appointment, « À venir » is absent (rules 22 and 46): an appointment is added by « Ajouter ». */
    @Test fun noAppointmentHidesTheSection() {
        show(model())
        compose.onNodeWithText("À venir", ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithText("Rendez-vous").assertDoesNotExist()
    }

    /** An appointment to book reads its deadline, late once passed. */
    @Test fun appointmentToBookShowsItsDeadline() {
        val now = ZonedDateTime.now()
        fun toBook(id: String, deadline: String) = Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Ophtalmologie", now.toLocalDate().toString(), practitioner = "Dr Lenoir",
            details = mapOf(Appointments.BOOKING to Appointments.TO_BOOK, Appointments.DEADLINE to deadline)), id = id)
        show(model(now = now).copy(appointments = listOf(toBook("a", now.toLocalDate().minusDays(3).toString()), toBook("b", ""))))
        compose.onNodeWithText("en retard", substring = true).assertExists()
        compose.onAllNodesWithText("Ophtalmologie · Dr Lenoir")[1].performClick()
        compose.runOnIdle { assertEquals(listOf("open:b"), calls) }
    }

    @Test fun quietProfileShowsOnlyGreetingAndToday() {
        show(model())
        compose.onNodeWithText("Bonjour Sam").assertExists()
        compose.onNodeWithText("Comment allez-vous aujourd'hui ?").assertExists()
        compose.onNodeWithText("Noter une prise").assertExists()
        compose.onNodeWithText("Un médicament pris aujourd'hui").assertExists()
        compose.onNodeWithText("À surveiller", ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithText("Pour commencer", ignoreCase = true).assertDoesNotExist()
    }

    /** Rule 46 (mockup board AccueilVide): an empty carnet offers three first steps. */
    @Test fun emptyCarnetOffersFirstSteps() {
        show(model().copy(empty = true))
        compose.onNodeWithText("Pour commencer", ignoreCase = true).performScrollTo().assertExists()
        compose.onNodeWithText("Ajouter un traitement").performScrollTo().performClick()
        compose.onNodeWithText("Importer un document").performScrollTo().performClick()
        compose.onNodeWithText("Relier Health Connect").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("treatment", "document", "health"), calls) }
    }

    /** An animal's empty carnet has no Health Connect step. */
    @Test fun emptyAnimalCarnetHasNoHealthConnect() {
        show(model(showMood = false, showNight = false).copy(empty = true, animal = true))
        compose.onNodeWithText("Ajouter un traitement").performScrollTo().assertExists()
        compose.onNodeWithText("Relier Health Connect").assertDoesNotExist()
    }

    /** Rule 35: one row « Noter une prise » names the usual medications and opens the intake form. */
    @Test fun noteAnIntakeRowNamesTheUsualMedications() {
        show(model().copy(quickIntakes = listOf("Doliprane 1000 mg", "Spasfon")))
        compose.onNodeWithText("Doliprane 1000 mg, Spasfon ou un autre").assertExists()
        compose.onNodeWithText("Noter une prise").performClick()
        compose.runOnIdle { assertEquals(listOf("intake"), calls) }
    }

    @Test fun answeringADoseCallsBack() {
        val now = ZonedDateTime.now()
        val treatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyrox", "2026-11-01", details = mapOf("status" to "active", "dose" to "1 comprimé")))
        val dose = Dose(treatment, now.minusHours(1), null)
        show(model(doses = listOf(dose), now = now))
        compose.onNodeWithText("Pris").performClick()
        compose.runOnIdle { assertEquals(dose to "completed", answered) }
    }

    @Test fun pickingAFaceCallsBack() {
        show(model())
        compose.onNodeWithContentDescription("Bien").performClick()
        compose.runOnIdle { assertEquals(listOf("mood:4"), calls) }
    }

    @Test fun aNotedMoodConfirmsAndOffersUndoAndDetails() {
        show(model().copy(noted = NotedMood(4, "14:32")))
        compose.onNodeWithText("noté à 14:32", substring = true).assertExists()
        compose.onNodeWithContentDescription("Bien").assertIsSelected()
        compose.onNodeWithText("Détails").performClick()
        compose.onNodeWithText("Annuler").performClick()
        // Rule 17: another face, while the confirmation shows, is passed on as a new level (the screen replaces the note).
        compose.onNodeWithContentDescription("Mal").performClick()
        compose.runOnIdle { assertEquals(listOf("details", "undo", "mood:2"), calls) }
    }

    @Test fun lowStockAlertOpens() {
        val alert = lowStock("Lévothyrox")
        show(model(alerts = listOf(alert)))
        compose.onNodeWithText("environ 5 jours", substring = true).assertExists()
        compose.onNodeWithText("Lévothyrox bientôt épuisé").assertExists().performClick()
        compose.runOnIdle { assertEquals(alert, alerted) }
    }

    @Test fun emptyStockSaysSo() {
        show(model(alerts = listOf(lowStock("Doliprane", remaining = 0.0)), showMood = false, showNight = false))
        compose.onNodeWithText("Doliprane épuisé").assertExists()
        compose.onNodeWithText("Épuisé").assertExists()
    }

    @Test fun extraAlertsExpand() {
        show(model(alerts = (1..7).map { lowStock("Médicament $it") }, showMood = false, showNight = false))
        compose.onAllNodesWithText("Médicament ", substring = true).assertCountEquals(4)
        compose.onNodeWithText("Médicament 7 bientôt épuisé").assertDoesNotExist()
        compose.onNodeWithText("Voir les 3 autres").performClick()
        compose.onNodeWithText("Médicament 7 bientôt épuisé").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Médicament ", substring = true).assertCountEquals(7)
    }

    @Test fun singleExtraAlertIsSingular() {
        show(model(alerts = (1..5).map { lowStock("Médicament $it") }, showMood = false, showNight = false))
        compose.onNodeWithText("Voir l'autre").assertExists()
        compose.onNodeWithText("Voir les", substring = true).assertDoesNotExist()
    }

    /** Without mood nor night (an animal), « Aujourd'hui » keeps « Noter une prise ». */
    @Test fun hiddenMoodAndNightKeepsNoteAnIntake() {
        show(model(showMood = false, showNight = false))
        compose.onNodeWithText("Comment allez-vous aujourd'hui ?").assertDoesNotExist()
        compose.onNodeWithText("Noter une prise").assertExists()
    }

    @Test fun nightRowWithoutNoteAsksForOne() {
        show(model(showMood = false))
        compose.onNodeWithText("Noter ma nuit").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("night"), calls) }
    }

    /** The band says how many points need attention (mockup board Accueil); the backup advice is a neutral card apart, not one of them. */
    @Test fun alertPillCountsHealthPointsOnly() {
        show(model(alerts = listOf(lowStock("Lévothyrox"), HomeAlert.Backup(BackupAdvice.SUGGEST)), showMood = false, showNight = false))
        compose.onNodeWithText("1 point à surveiller").assertExists()
        compose.onNodeWithText("Sauvegarder").performScrollTo().performClick()
        compose.onNodeWithText("Plus tard").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("alert", "later"), calls) }
    }
}
