package fr.carnetsante

import org.junit.Assert.*
import org.junit.Test
import fr.carnetsante.core.*
import fr.carnetsante.health.HealthChoices
import fr.carnetsante.health.HealthMapper
import androidx.health.connect.client.records.*
import java.time.Instant

class HealthMapperTest {
    @Test fun weightWriteKeepsUnitsTimeAndStableClientId() {
        val entry = Clinical.create("p", ClinicalInput(Category.MEASURE, "Poids", "2026-11-17T09:30:00+01:00", measure = "Weight", value = "72.5"), "record-1")
        val record = HealthMapper.toRecord(entry) as WeightRecord
        assertEquals(72.5, record.weight.inKilograms, 0.001)
        assertEquals(Instant.parse("2026-11-17T08:30:00Z"), record.time)
        assertEquals("record-1", record.metadata.clientRecordId)
        assertEquals(1L, record.metadata.clientRecordVersion)
    }
    @Test(expected = IllegalArgumentException::class) fun dateWithoutTimeCannotInventMeasurementTime() {
        HealthMapper.toRecord(Clinical.create("p", ClinicalInput(Category.MEASURE, "Poids", "2026-11-17", value = "70")))
    }
    @Test fun systolicAndDiastolicAreNotSwapped() {
        val entry = Clinical.create("p", ClinicalInput(Category.MEASURE, "Tension", "2026-11-17T10:00:00Z", measure = "BloodPressure", value = "123", secondValue = "82"))
        val record = HealthMapper.toRecord(entry) as BloodPressureRecord
        assertEquals(123.0, record.systolic.inMillimetersOfMercury, 0.01)
        assertEquals(82.0, record.diastolic.inMillimetersOfMercury, 0.01)
    }
    @Test fun choicesCoverExactlyTheMappedTypes() { assertEquals(HealthMapper.types.keys, HealthChoices.allTypes) }
}
