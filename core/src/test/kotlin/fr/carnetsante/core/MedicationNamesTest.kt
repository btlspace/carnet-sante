package fr.carnetsante.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class MedicationNamesTest {
    @Test fun findsTheLongestNameAtStart() {
        assertEquals(MedicationNames.Match("Doliprane", 1, true), MedicationNames.atStart("DOLIPRANE 1000 mg cp"))
        assertEquals("Paracetamol Biogaran", MedicationNames.atStart("Paracétamol Biogaran 1 g")!!.name)
        assertNull(MedicationNames.atStart("Prendre le matin à jeun"))
        assertNull(MedicationNames.atStart(""))
    }
    @Test fun oneLetterOffIsAMatchButNotExact() {
        val m = MedicationNames.atStart("DOLIPRANF 1000 mg")!!
        assertEquals("Doliprane", m.name); assertFalse(m.exact)
        assertNull(MedicationNames.atStart("Dolxpranf 1000 mg"))
    }
    @Test fun theUsersDirectoryComesFirstWithItsSpelling() {
        assertEquals("Lévothyrox 75 µg", MedicationNames.atStart("LEVOTHYROX 75 µg cp séc", known = listOf("Lévothyrox 75 µg"))!!.name)
    }
    @Test fun resourceIsSortedUniqueAndCredited() {
        assertTrue(MedicationNames.source.startsWith("# Source : Base de données publique des médicaments, https://base-donnees-publique.medicaments.gouv.fr, mise à jour du "))
        val names = MedicationNames::class.java.getResource("/medicaments-fr.txt")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(names.sorted().distinct(), names); assertTrue(names.all { it.length >= 4 })
    }
}
