package fr.carnetsante.core

import ca.uhn.fhir.context.FhirContext
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator
import org.junit.Test
import kotlin.test.assertTrue

class FhirConformanceTest {
    @Test fun manualClinicalBundleConformsToOfficialR4BaseDefinitions() {
        val p = Profile("patient-1", "Patient fictif", "1980-01-01")
        val entries = Category.entries.filter { it !in setOf(Category.DOCUMENT, Category.OTHER, Category.ACTIVITY) }.map { category ->
            Clinical.create(p.id, ClinicalInput(category, "Exemple ${category.label}", "2026-11-17T09:30:00+01:00", value = "70", unit = "kg"))
        }
        val bundle = Fhir.export(Snapshot(profiles = listOf(p), entries = entries), Selection(p.id))
        val context = FhirContext.forR4()
        val validator = context.newValidator().registerValidatorModule(FhirInstanceValidator(context))
        val result = validator.validateWithResult(bundle.toString())
        assertTrue(result.isSuccessful, result.messages.joinToString("\n") { "${it.severity}: ${it.locationString} ${it.message}" })
    }
}
