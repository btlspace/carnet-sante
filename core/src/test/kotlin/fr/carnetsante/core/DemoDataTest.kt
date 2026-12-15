package fr.carnetsante.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DemoDataTest {
    private val today = LocalDate.of(2026, 12, 4)
    private val zone = ZoneId.of("Europe/Paris")
    private val demo = DemoData.snapshot(today, zone)

    @Test fun `the family of the mockup, one of them an animal`() {
        assertEquals(listOf(DemoData.CAMILLE, DemoData.LEO, DemoData.ZOE, DemoData.FILOU), demo.profiles.map { it.name })
        assertTrue(demo.profiles.single { it.name == DemoData.FILOU }.animal)
        assertEquals(39, java.time.Period.between(LocalDate.parse(demo.profiles.first().birthDate), today).years)
    }

    @Test fun `every screen has something to show`() {
        val camille = demo.profiles.first().id
        val categories = demo.entries.filter { it.profileId == camille }.map { it.category }.toSet()
        listOf(Category.MEASURE, Category.LAB, Category.TREATMENT, Category.PRESCRIPTION, Category.ALLERGY, Category.VACCINE, Category.CONDITION,
            Category.CONSULTATION, Category.EXAM, Category.ACTIVITY, Category.MOOD, Category.SLEEP, Category.INTAKE).forEach {
            assertTrue(it in categories, "Pas de ${it.label} dans la démo")
        }
        demo.profiles.forEach { p -> assertTrue(demo.entries.any { it.profileId == p.id }, p.name) }
        assertTrue(demo.directory.any { it.kind == DirectoryKind.PRACTITIONER && it.animal })
        assertEquals(1, demo.dossiers.size)
    }

    @Test fun `upcoming appointments, an alert and a dose to answer today`() {
        val visits = demo.entries.filter { Appointments.isVisit(it) && Appointments.upcoming(it.date, today, zone) }
        assertEquals(3, visits.size)
        assertTrue(visits.any { Appointments.items(it).isNotEmpty() })
        val lab = demo.entries.single { it.title == "Bilan annuel" }
        assertEquals(2, Clinical.results(lab).count { it.abnormal() })
        val levothyrox = Directory.cards(demo, DirectoryKind.MEDICATION, demo.profiles.first().id).single { it.name == "Lévothyrox 75 µg" }
        val stock = Directory.stock(levothyrox, today)!!
        assertTrue(stock.low, "L'alerte de stock du Lévothyrox")
        assertTrue(stock.remaining in 1.0..7.0, "Quelques comprimés restants : ${stock.remaining}")
        val intakesToday = demo.entries.filter { it.category == Category.INTAKE && it.date.startsWith(today.toString()) }
        assertTrue(intakesToday.isEmpty(), "La prise de ce matin reste à confirmer")
    }

    @Test fun `never linked to Health Connect, and the same shape whatever the day`() {
        assertEquals(SyncConfig(), demo.sync)
        assertTrue(demo.entries.all { it.source == Source.MANUAL && it.publishedVersion == 0L })
        listOf(LocalDate.of(2024, 2, 29), LocalDate.of(2027, 3, 28), LocalDate.of(2026, 10, 25)).forEach { day ->
            assertEquals(demo.entries.size, DemoData.snapshot(day, zone).entries.size)
        }
    }

    @Test fun `exports as valid FHIR like any carnet`() {
        demo.profiles.forEach { p -> Fhir.export(demo, Selection(p.id), emptyMap()) }
    }

    @Test fun `a baby with two weeks of meals and diapers, the pale stool already seen`() {
        val zoe = demo.profiles.single { it.name == DemoData.ZOE }
        assertTrue(BabyLog.enabled(demo, zoe, today))
        assertEquals(4L, BabyLog.ageInMonths(zoe, today))
        assertEquals(2 * 53, BabyLog.feedings(demo, zoe.id).size)
        assertEquals(2 * 49, BabyLog.diapers(demo, zoe.id).size)
        assertTrue(BabyLog.diapers(demo, zoe.id).any { it.second.pale })
        assertTrue(BabyLog.paleAlerts(demo, zoe.id).isEmpty(), "La couche décolorée est marquée vue")
        assertEquals(today.minusDays(1), BabyLog.feedings(demo, zoe.id).last().second.start.atZoneSameInstant(zone).toLocalDate())
        assertEquals(listOf(120, 90), BabyLog.recentVolumes(demo, zoe.id, "bottle-other", "formula"))
    }
}
