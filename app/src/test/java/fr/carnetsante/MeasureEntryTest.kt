package fr.carnetsante

import fr.carnetsante.ui.GlucoseUnit
import fr.carnetsante.ui.HealthData
import fr.carnetsante.ui.MeasureEntry
import fr.carnetsante.ui.MeasureUnits
import fr.carnetsante.ui.PressureUnit
import fr.carnetsante.ui.middleCut
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class MeasureEntryTest {
    @After fun storedUnits() { MeasureUnits.glucose = GlucoseUnit.MG_DL; MeasureUnits.pressure = PressureUnit.MMHG }

    @Test fun theCountryGivesTheFirstUnits() {
        assertEquals(GlucoseUnit.G_L, MeasureUnits.defaultGlucose("FR"))
        assertEquals(GlucoseUnit.MG_DL, MeasureUnits.defaultGlucose("us"))
        assertEquals(GlucoseUnit.MMOL_L, MeasureUnits.defaultGlucose("GB"))
        assertEquals(GlucoseUnit.MMOL_L, MeasureUnits.defaultGlucose(""))
        assertEquals(PressureUnit.MMHG, MeasureUnits.defaultPressure("FR"))
    }

    @Test fun glucoseIsTypedAndReadInTheChosenUnitAndStoredInMgDl() {
        MeasureUnits.glucose = GlucoseUnit.G_L
        assertEquals("98" to "", MeasureEntry.normalized("BloodGlucose", "0,98", ""))
        assertNull(MeasureEntry.check("BloodGlucose", "0,98", ""))
        // 98 g/L is a value typed in the wrong unit: refused, with the limits in g/L.
        assertEquals("Glycémie : valeur attendue entre 0,1 et 15 g/L.", MeasureEntry.check("BloodGlucose", "98", ""))
        assertEquals("0,98 g/L", HealthData.display("BloodGlucose", 98.0, "mg/dL"))
        assertEquals("0,98", MeasureEntry.typed("BloodGlucose", "98.0"))
        MeasureUnits.glucose = GlucoseUnit.MMOL_L
        assertEquals("5,4 mmol/L", HealthData.display("BloodGlucose", 97.2864, "mg/dL"))
        assertEquals("97.286", MeasureEntry.normalized("BloodGlucose", "5,4", "").first)
        MeasureUnits.glucose = GlucoseUnit.MG_DL
        assertEquals("98 mg/dL", HealthData.display("BloodGlucose", 98.0, "mg/dL"))
        assertEquals("98 mg/dL", HealthData.display("BloodGlucose", 0.98, "g/L"))
        assertNotNull(MeasureEntry.check("BloodGlucose", "0,98", ""))
    }

    @Test fun bloodPressureSaidInCentimetresIsStoredInMillimetres() {
        assertEquals("125" to "80", MeasureEntry.normalized("BloodPressure", "12,5", "8"))
        assertEquals("125" to "80", MeasureEntry.normalized("BloodPressure", "125", "80"))
        assertNull(MeasureEntry.check("BloodPressure", "12,5", "8"))
        assertNotNull(MeasureEntry.check("BloodPressure", "80", "120"))
        assertNotNull(MeasureEntry.check("BloodPressure", "9999", "80"))
        assertNotNull(MeasureEntry.check("BloodPressure", "0", "0"))
        MeasureUnits.pressure = PressureUnit.CMHG
        assertEquals("12,5", HealthData.display("BloodPressure", 125.0, bare = true))
        assertEquals("12,5", MeasureEntry.typed("BloodPressure", "125"))
        assertEquals("125" to "80", MeasureEntry.normalized("BloodPressure", "12,5", "8"))
    }

    @Test fun durationsAreHoursAndMinutes() {
        assertEquals("450", MeasureEntry.minutes("7", "30"))
        assertEquals("45", MeasureEntry.minutes("", "45"))
        assertEquals("", MeasureEntry.minutes("", ""))
    }

    @Test fun aLongNameKeepsItsStartAndItsEnd() {
        val name = "Ordonnance · Ritaline LI 10 mg, Concerta LP 36 mg, Sertraline 50 mg"
        val cut = middleCut(name, 30)
        assertTrue(cut.startsWith("Ordonnance · Ri")); assertTrue(cut.endsWith("traline 50 mg")); assertTrue(" … " in cut)
        assertEquals(name, middleCut(name, name.length))
    }

    @Test fun anAdultWeightHasAFloorAChildOrAnAnimalHasNone() {
        assertNull(MeasureEntry.check("Weight", "1", ""))
        assertNull(MeasureEntry.check("Weight", "64,5", "", adult = true))
        assertTrue(MeasureEntry.check("Weight", "1", "", adult = true)!!.contains("adulte"))
    }

    @Test fun aHeightInMetresOrAZeroHeadIsRefused() {
        assertTrue(MeasureEntry.check("Height", "1,75", "")!!.contains("entre 20 et 300"))
        assertNull(MeasureEntry.check("Height", "175", "")); assertNull(MeasureEntry.check("Height", "48", ""))
        assertNull("a hamster", MeasureEntry.check("Height", "5", "", animal = true))
        assertNotNull(MeasureEntry.check("HeadCircumference", "3,5", "")); assertNull(MeasureEntry.check("HeadCircumference", "35", ""))
        assertNotNull(MeasureEntry.check("Weight", "0", "")); assertNull("a hamster", MeasureEntry.check("Weight", "0,03", ""))
    }

    @Test fun aTimeLaterThanNowIsRefused() {
        val now = java.time.LocalDateTime.of(2026, 12, 18, 10, 0)
        assertNull(MeasureEntry.checkWhen(now.minusHours(2), now)); assertNull(MeasureEntry.checkWhen(now.plusMinutes(3), now))
        assertNotNull(MeasureEntry.checkWhen(now.plusHours(1), now))
    }

    /** Rule 48 (board SaisieMesureErreur): the error of a blood pressure names the missing number and sits under its field. */
    @Test fun pressureErrorPointsAtTheMissingNumber() {
        assertEquals("Il manque le second chiffre, par exemple 80.", MeasureEntry.check("BloodPressure", "124", ""))
        assertEquals(false to true, MeasureEntry.wrongFields("BloodPressure", "124", ""))
        assertEquals(true to false, MeasureEntry.wrongFields("BloodPressure", "", "80"))
        assertEquals(true to true, MeasureEntry.wrongFields("BloodPressure", "80", "120"))
        assertEquals(true to false, MeasureEntry.wrongFields("HeartRate", "abc", ""))
    }
}
