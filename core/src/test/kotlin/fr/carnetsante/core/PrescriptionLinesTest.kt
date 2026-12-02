package fr.carnetsante.core

import kotlinx.serialization.json.*
import kotlin.test.*

class PrescriptionLinesTest {
    @Test fun eachLineKeepsItsOwnRules() {
        val input = ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", practitioner = "Dr Martin", lines = listOf(
            PrescriptionLine("Lévothyrox 75 µg", "1 comprimé", "1 fois par jour", "3 mois", 2, "le matin à jeun"),
            PrescriptionLine("Paracétamol 1 g", "1 comprimé si douleur", "3 fois par jour maximum", "5 jours"),
            PrescriptionLine(""),
        ))
        val e = Clinical.create("p", input)
        assertEquals(listOf("Lévothyrox 75 µg", "Paracétamol 1 g"), Prescriptions.lines(e).map { it.medication })
        assertEquals(2, Prescriptions.lines(e)[0].renewals); assertEquals("5 jours", Prescriptions.lines(e)[1].duration)
        assertEquals("Ordonnance · Lévothyrox 75 µg, Paracétamol 1 g", e.title)
        assertEquals(listOf("Lévothyrox 75 µg", "Paracétamol 1 g"), Clinical.medications(e))
        assertEquals(input.lines.take(2), Prescriptions.lines(e))
        assertEquals("l2", e.resource.array("contained").single().jsonObject.text("id"))
        assertTrue(e.resource.array("extension").none { it.jsonObject.text("url") == Clinical.PRESCRIBED_EXTENSION })
    }

    @Test fun prescriptionNeedsOneMedication() {
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", lines = listOf(PrescriptionLine("")))) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12")) }
    }

    private fun legacy(): Entry {
        val resource = buildJsonObject {
            put("resourceType", "MedicationRequest"); put("id", "old"); put("status", "active"); put("intent", "proposal")
            putJsonObject("subject") { put("reference", "Patient/p") }
            putJsonObject("medicationCodeableConcept") { put("text", "Lévothyrox") }
            putJsonArray("dosageInstruction") { add(buildJsonObject { put("text", "1 cp le matin") }) }
            putJsonObject("dispenseRequest") { put("numberOfRepeatsAllowed", 2) }
            putJsonArray("extension") { add(buildJsonObject { put("url", Clinical.PRESCRIBED_EXTENSION); put("valueString", "Vitamine D") }) }
        }
        return Entry("old", "p", Category.PRESCRIPTION, "Lévothyrox", "2026-10-01", resource = resource)
    }

    @Test fun legacyPrescriptionReadsAsLines() {
        assertEquals(listOf(PrescriptionLine("Lévothyrox", dose = "1 cp le matin", renewals = 2), PrescriptionLine("Vitamine D")), Prescriptions.lines(legacy()))
        assertEquals(listOf("Lévothyrox", "Vitamine D"), Clinical.medications(legacy()))
    }

    @Test fun legacyPrescriptionEditKeepsEveryMedicationAndTitle() {
        val prior = legacy()
        val revised = Clinical.revise(prior, ClinicalInput(Category.PRESCRIPTION, prior.title, prior.date, lines = Prescriptions.lines(prior)))
        assertEquals(listOf("Lévothyrox", "Vitamine D"), Clinical.medications(revised))
        assertEquals("Lévothyrox", revised.title)
        assertEquals(Prescriptions.lines(prior), Prescriptions.lines(revised))
    }

    @Test fun oldCallersWithoutLinesStillGetOneLinePerMedication() {
        val e = Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "Amoxicilline 1 g", "2026-11-01", details = mapOf("posology" to "7 jours", "renewals" to "2", "medications" to "Paracétamol 1 g\namoxicilline 1 g")))
        assertEquals(listOf(PrescriptionLine("Amoxicilline 1 g", dose = "7 jours", renewals = 2), PrescriptionLine("Paracétamol 1 g")), Prescriptions.lines(e))
        assertEquals("Amoxicilline 1 g", e.title)
    }

    @Test fun summaryJoinsTheLine() {
        assertEquals("1 comprimé · 1 fois par jour · 3 mois · 2 renouvellements · le matin à jeun", Prescriptions.summary(PrescriptionLine("L", "1 comprimé", "1 fois par jour", "3 mois", 2, "le matin à jeun")))
        assertEquals("non renouvelable", Prescriptions.summary(PrescriptionLine("L")))
        assertEquals("1 comprimé · 1 renouvellement", Prescriptions.summary(PrescriptionLine("L", dose = "1 comprimé", renewals = 1)))
    }

    @Test fun defaultTitleIsCut() {
        val title = Prescriptions.defaultTitle(List(10) { PrescriptionLine("Médicament numéro $it") })
        assertTrue(title.length <= 81 && title.endsWith("…"), title)
    }
}
