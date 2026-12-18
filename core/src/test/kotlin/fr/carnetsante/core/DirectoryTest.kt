package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDate
import kotlin.test.*

class DirectoryTest {
    private val profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou"))
    private fun record(category: Category, title: String, practitioner: String = "", profile: String = "p1", date: String = "2026-11-10", details: Map<String, String> = emptyMap()) =
        Clinical.create(profile, ClinicalInput(category, title, date, practitioner = practitioner, details = details, results = if (category == Category.LAB) listOf(ResultInput("CRP", "3", "mg/L")) else emptyList()))
    private fun treatment(profile: String = "p1", dose: String = "1 comprimé", times: String = "08:00,20:00") =
        record(Category.TREATMENT, "Lévothyroxine 75 µg", profile = profile, date = "2026-11-01", details = mapOf("status" to "active", "dose" to dose, "times" to times))
    private fun intake(at: String, dose: String = "1 comprimé", status: String = "completed", profile: String = "p1", title: String = "Lévothyroxine 75 µg") =
        Clinical.create(profile, ClinicalInput(Category.INTAKE, title, at, details = mapOf("dose" to dose, "intakeStatus" to status)))

    @Test fun aNameWrittenOnceIsACard() {
        val s = Snapshot(profiles = profiles, entries = listOf(
            record(Category.CONSULTATION, "Consultation", "Dr Martin"), record(Category.PRESCRIPTION, "Amoxicilline", "docteur martin", profile = "p2", date = "2026-10-01"),
            record(Category.LAB, "Bilan", "Laboratoire Marceau"), record(Category.LAB, "Bilan 2", "Biolab"),
        )).validate()
        val people = Directory.cards(s, DirectoryKind.PRACTITIONER, "p1")
        assertEquals(listOf("Dr Martin"), people.map { it.name }, "Dr Martin and docteur martin are one card, shared by the family")
        assertEquals(2, people.single().entries.size)
        assertEquals(listOf("Biolab", "Laboratoire Marceau"), Directory.cards(s, DirectoryKind.ORGANIZATION, "p1").map { it.name }.sorted(), "a laboratory is a facility")
        assertEquals(listOf("Dr Martin", "Biolab", "Laboratoire Marceau").sorted(), Directory.practitionerNames(s, "p1").sorted())
    }

    @Test fun storedDetailsFollowTheNameAndItsAliases() {
        var s = Snapshot(profiles = profiles, entries = listOf(record(Category.CONSULTATION, "Consultation", "Dr Martin"))).validate()
        val card = Directory.cards(s, DirectoryKind.PRACTITIONER, "p1").single()
        assertNull(card.item)
        s = Directory.save(s, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Jean Martin", phone = "0102030405"), formerName = card.name)
        val renamed = Directory.cards(s, DirectoryKind.PRACTITIONER, "p1").single()
        assertEquals("Dr Jean Martin", renamed.name); assertEquals(1, renamed.entries.size, "the record written « Dr Martin » stays on the renamed card")
        assertEquals(listOf("Dr Martin"), renamed.item!!.aliases)
        assertEquals("Dr Jean Martin", Directory.practitionerOf(s, s.entries.single())?.name)
        // Another card cannot take a name already used.
        assertFailsWith<IllegalArgumentException> { Directory.save(s, DirectoryItem(kind = DirectoryKind.ORGANIZATION, name = "Docteur Martin")) }
        // Deleting the details leaves the name written in the record.
        s = Directory.delete(s, renamed.item!!.id)
        assertEquals(listOf("Dr Martin"), Directory.cards(s, DirectoryKind.PRACTITIONER, "p1").map { it.name })
    }

    @Test fun mergeKeepsBothNamesAndFillsTheGaps() {
        var s = Snapshot(profiles = profiles, entries = listOf(record(Category.CONSULTATION, "C1", "Dr Martin"), record(Category.CONSULTATION, "C2", "Martin J."))).validate()
        val target = DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Martin", phone = "01")
        s = Directory.save(s, target)
        s = Directory.save(s, DirectoryItem(id = "other", kind = DirectoryKind.PRACTITIONER, name = "Martin J.", email = "m@example.org"))
        val from = Directory.cards(s, DirectoryKind.PRACTITIONER, "p1").single { it.name == "Martin J." }
        s = Directory.merge(s, from, target)
        val merged = Directory.cards(s, DirectoryKind.PRACTITIONER, "p1").single()
        assertEquals(2, merged.entries.size); assertEquals("01", merged.item!!.phone); assertEquals("m@example.org", merged.item!!.email)
        assertEquals(1, s.directory.size)
    }

    @Test fun medicationsBelongToOneProfile() {
        val s = Snapshot(profiles = profiles, entries = listOf(treatment(), treatment(profile = "p2"), intake("2026-11-20T08:00:00+01:00", title = "Paracétamol 1 g"))).validate()
        assertEquals(listOf("Lévothyroxine 75 µg", "Paracétamol 1 g"), Directory.medicationNames(s, "p1").sorted())
        assertEquals(1, Directory.cards(s, DirectoryKind.MEDICATION, "p2").size)
        val withItem = Directory.save(s, DirectoryItem(kind = DirectoryKind.MEDICATION, name = "Lévothyroxine 75 µg", profileId = "p2"))
        assertNull(Directory.cards(withItem, DirectoryKind.MEDICATION, "p1").single { it.name.startsWith("Lévo") }.item, "Lou's card is not Sam's")
        assertTrue(withItem.deleteProfile("p2").directory.isEmpty())
    }

    @Test fun dosesInUnits() {
        assertEquals(1.0, Directory.units("1 comprimé")); assertEquals(2.0, Directory.units("2"))
        assertEquals(0.5, Directory.units("1/2 comprimé")); assertEquals(0.5, Directory.units("½ comprimé")); assertEquals(1.5, Directory.units("1 1/2"))
        assertEquals(0.5, Directory.units("0,5")); assertEquals(2.5, Directory.units("2,5 ml"))
        assertNull(Directory.units("500 mg")); assertNull(Directory.units("1 à 2 comprimés")); assertNull(Directory.units("2x500 mg"))
        assertNull(Directory.units("")); assertNull(Directory.units("une cuillère")); assertNull(Directory.units("1 ou 2"))
    }

    @Test fun stockIsCountedDownByTakenIntakes() {
        val entries = listOf(
            treatment(),
            intake("2026-11-30T20:00:00+01:00"), // before the count: not counted
            intake("2026-12-01T08:00:00+01:00"), intake("2026-12-01T20:00:00+01:00", dose = "1/2 comprimé"),
            intake("2026-12-02T08:00:00+01:00", status = "not-done"), intake("2026-12-02T20:00:00+01:00", dose = "1 à 2 comprimés"),
        )
        var s = Snapshot(profiles = profiles, entries = entries).validate()
        val card = Directory.cards(s, DirectoryKind.MEDICATION, "p1").single()
        assertNull(Directory.stock(card, LocalDate.parse("2026-12-02")), "no stock before a first count")
        val item = DirectoryItem(kind = DirectoryKind.MEDICATION, name = card.name, profileId = "p1", form = "comprimé", stock = listOf(
            StockEvent(date = "2026-12-01T07:00:00+01:00", quantity = 10.0), StockEvent(date = "2026-12-02T10:00:00+01:00", quantity = 28.0, refill = true)))
        s = Directory.save(s, item)
        val stock = Directory.stock(Directory.cards(s, DirectoryKind.MEDICATION, "p1").single(), LocalDate.parse("2026-12-02"))!!
        assertEquals(10 + 28 - 1.5, stock.remaining); assertEquals(1, stock.unmeasured)
        assertEquals(2.0, stock.perDay); assertEquals(18, stock.daysLeft); assertFalse(stock.low)
        assertEquals("36,5 comprimés", Directory.quantity(stock.remaining, "comprimé"))
        assertEquals(listOf(LocalDate.parse("2026-12-13")), Directory.alertDays(s, LocalDate.parse("2026-12-02")), "alert when 7 days are left")
        // A new count replaces what came before it.
        s = Directory.save(s, item.copy(stock = item.stock + StockEvent(date = "2026-12-03T09:00:00+01:00", quantity = 6.0)))
        val low = Directory.stock(Directory.cards(s, DirectoryKind.MEDICATION, "p1").single(), LocalDate.parse("2026-12-03"))!!
        // Counted at 9:00: the 20:00 intake of that day is planned already.
        assertEquals(5.0, low.remaining); assertEquals(2, low.daysLeft); assertTrue(low.low)
        assertTrue(Directory.alertDays(s, LocalDate.parse("2026-12-03")).isEmpty(), "already low: shown in the app, no alarm")
    }

    @Test fun aFrequencyGivesThePaceWithoutTimes() {
        assertEquals(1.0, Directory.timesPerDay("1 fois par jour")); assertEquals(1.0, Directory.timesPerDay("Le soir")); assertEquals(1.0, Directory.timesPerDay("Au coucher"))
        assertEquals(2.0, Directory.timesPerDay("Matin et soir")); assertEquals(3.0, Directory.timesPerDay("matin, midi et soir"))
        assertEquals(3.0, Directory.timesPerDay("3 fois par jour")); assertEquals(2.0, Directory.timesPerDay("deux fois par jour"))
        assertEquals(0.5, Directory.timesPerDay("1 jour sur 2")); assertEquals(0.5, Directory.timesPerDay("tous les 2 jours"))
        assertEquals(1 / 7.0, Directory.timesPerDay("1 fois par semaine")); assertEquals(2 / 7.0, Directory.timesPerDay("2 fois par semaine"))
        assertEquals(1 / 30.0, Directory.timesPerDay("1 fois par mois")); assertEquals(3.0, Directory.timesPerDay("toutes les 8 h"))
        assertNull(Directory.timesPerDay("Si besoin")); assertNull(Directory.timesPerDay("")); assertNull(Directory.timesPerDay("selon douleur")); assertNull(Directory.timesPerDay("1 fois tous les 3 mois"))
    }

    @Test fun aTreatmentInProgressCountsDownTheStockWithoutNotedIntakes() {
        // « Matin et soir », no times of intake: the treatment Sam follows without noting each intake.
        val t = record(Category.TREATMENT, "Lévothyroxine 75 µg", date = "2026-11-01", details = mapOf("status" to "active", "dose" to "1 comprimé", "frequency" to "Matin et soir"))
        var s = Snapshot(profiles = profiles, entries = listOf(t)).validate()
        val name = Directory.cards(s, DirectoryKind.MEDICATION, "p1").single().name
        val item = DirectoryItem(kind = DirectoryKind.MEDICATION, name = name, profileId = "p1", form = "comprimé", stock = listOf(StockEvent(date = "2026-12-01T09:00:00+01:00", quantity = 30.0)))
        s = Directory.save(s, item)
        fun on(day: String) = Directory.stock(Directory.cards(s, DirectoryKind.MEDICATION, "p1").single(), LocalDate.parse(day))!!
        assertEquals(30.0, on("2026-12-01").remaining, "the count's own day is not counted down")
        val later = on("2026-12-04")
        assertEquals(2.0, later.perDay); assertEquals(30.0 - 3 * 2, later.remaining); assertEquals(3, later.estimatedDays); assertEquals(12, later.daysLeft)
        // A day with a noted intake counts what was noted, not the plan.
        s = s.copy(entries = s.entries + intake("2026-12-03T08:00:00+01:00")).validate()
        assertEquals(30.0 - 2 - 1 - 2, on("2026-12-04").remaining); assertEquals(2, on("2026-12-04").estimatedDays)
        // An end date stops the countdown; a suspended treatment counts nothing.
        val ended = record(Category.TREATMENT, t.title, date = t.date, details = mapOf("status" to "active", "dose" to "1 comprimé", "frequency" to "Matin et soir", "endDate" to "2026-12-02"))
        s = s.copy(entries = s.entries.map { if (it.id == t.id) ended else it }).validate()
        assertEquals(30.0 - 2 - 1, on("2026-12-10").remaining)
        val held = record(Category.TREATMENT, t.title, date = t.date, details = mapOf("status" to "on-hold", "dose" to "1 comprimé", "frequency" to "Matin et soir"))
        s = s.copy(entries = s.entries.map { if (it.id == ended.id) held else it }).validate()
        assertEquals(29.0, on("2026-12-10").remaining); assertNull(on("2026-12-10").perDay)
    }

    @Test fun aWeeklyPaceCountsHalfUnitsRoundedUp() {
        val t = record(Category.TREATMENT, "Vitamine D", date = "2026-11-01", details = mapOf("status" to "active", "dose" to "1", "frequency" to "1 fois par semaine"))
        var s = Snapshot(profiles = profiles, entries = listOf(t)).validate()
        s = Directory.save(s, DirectoryItem(kind = DirectoryKind.MEDICATION, name = "Vitamine D", profileId = "p1", stock = listOf(StockEvent(date = "2026-12-01T09:00:00+01:00", quantity = 4.0))))
        assertEquals(3.5, Directory.stock(Directory.cards(s, DirectoryKind.MEDICATION, "p1").single(), LocalDate.parse("2026-12-04"))!!.remaining)
        assertEquals(3.0, Directory.stock(Directory.cards(s, DirectoryKind.MEDICATION, "p1").single(), LocalDate.parse("2026-12-08"))!!.remaining)
    }

    @Test fun invalidItemsAreRefused() {
        val s = Snapshot(profiles = profiles)
        assertFailsWith<IllegalArgumentException> { Directory.save(s, DirectoryItem(kind = DirectoryKind.MEDICATION, name = "X", profileId = "nobody")) }
        assertFailsWith<IllegalArgumentException> { Directory.save(s, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = " ")) }
        assertFailsWith<IllegalArgumentException> { Directory.save(s, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "A", email = "pas une adresse")) }
        assertEquals("", Directory.save(s, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "A", profileId = "p1")).directory.single().profileId)
    }

    @Test fun guessKind() {
        assertEquals(DirectoryKind.ORGANIZATION, Directory.guessKind("CHU de Nantes", setOf(Category.CONSULTATION)))
        assertEquals(DirectoryKind.PRACTITIONER, Directory.guessKind("Dr Centre", setOf(Category.LAB)))
        assertEquals(DirectoryKind.ORGANIZATION, Directory.guessKind("Biolab", setOf(Category.LAB)))
        assertEquals(DirectoryKind.PRACTITIONER, Directory.guessKind("Mme Leroy", setOf(Category.VACCINE)))
    }

    @Test fun aMedicationCardListsItsPrescriptions() {
        val s = Snapshot(profiles = profiles, entries = listOf(treatment(), record(Category.PRESCRIPTION, "levothyroxine 75 µg", "Dr Martin"),
            record(Category.PRESCRIPTION, "Kinésithérapie", "Dr Martin"))).validate()
        val cards = Directory.cards(s, DirectoryKind.MEDICATION, "p1")
        assertEquals(listOf("Lévothyroxine 75 µg"), cards.map { it.name }, "a prescription alone makes no medication card")
        assertEquals(setOf(Category.TREATMENT, Category.PRESCRIPTION), cards.single().entries.map { it.category }.toSet())
        assertEquals("Lévothyroxine 75 µg", Directory.medicationOf(s, s.entries[1])?.name)
        assertNull(Directory.medicationOf(s, s.entries[2]))
    }

    @Test fun aPrescriptionOfSeveralMedications() {
        val prescription = record(Category.PRESCRIPTION, "Ordonnance du 12/11", "Dr Martin", details = mapOf("medications" to "Lévothyroxine 75 µg\n paracétamol 1 g \n\nParacétamol 1 g"))
        assertEquals("Lévothyroxine 75 µg\nparacétamol 1 g", Clinical.details(prescription)["medications"], "trimmed, blank and repeated lines dropped")
        assertEquals(listOf("Ordonnance du 12/11", "Lévothyroxine 75 µg", "paracétamol 1 g"), Clinical.medications(prescription))
        val s = Snapshot(profiles = profiles, entries = listOf(treatment(), prescription, intake("2026-11-20T08:00:00+01:00", title = "Paracétamol 1 g"))).validate()
        assertEquals(listOf("Lévothyroxine 75 µg", "Paracétamol 1 g"), Directory.medicationNames(s, "p1").sorted(), "the prescription's title makes no card")
        assertEquals(2, Directory.medicationsOf(s, prescription).size)
        Directory.cards(s, DirectoryKind.MEDICATION, "p1").forEach { assertTrue(prescription in it.entries, "${it.name} lists the prescription") }
    }

    @Test fun aWebsiteIsAnHttpAddress() {
        assertEquals("https://www.doctolib.fr/medecin/paris/martin", Directory.webLink("  www.doctolib.fr/medecin/paris/martin "), "the scheme is added")
        assertEquals("http://cabinet-lilas.fr", Directory.webLink("http://cabinet-lilas.fr"))
        assertEquals("https://maiia.com/x", Directory.webLink("HTTPS://maiia.com/x"), "the scheme in lower case, as Android matches it")
        assertEquals("https://doctolib.fr:443/a", Directory.webLink("doctolib.fr:443/a"), "a port is no scheme")
        listOf("", "   ", "javascript:alert(1)", "mailto:a@b.fr", "tel:0102", "file:///etc/passwd", "doctolib", "https://", "https://localhost/x", "doctolib .fr", "intent://x.fr#Intent;end")
            .forEach { assertNull(Directory.webLink(it), it) }
    }

    @Test fun aBookingSiteIsNamed() {
        assertEquals("Doctolib", Directory.siteName("https://www.doctolib.fr/medecin/paris/martin"))
        assertEquals("Maiia", Directory.siteName("https://www.maiia.com/medecin-generaliste/x"))
        assertEquals("Site", Directory.siteName("https://cabinet-lilas.fr"))
        assertEquals("Site", Directory.siteName("https://doctolib.evil.example"), "only the registered name counts, not a subdomain")
        assertEquals("doctolib.fr › martin", Directory.displayLink("https://www.doctolib.fr/medecin/paris/martin/?pid=1"))
        assertEquals("cabinet-lilas.fr", Directory.displayLink("https://cabinet-lilas.fr/"))
    }

    @Test fun aSavedWebsiteIsCleanedAndChecked() {
        val s = Snapshot(profiles = profiles).validate()
        val saved = Directory.save(s, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Martin", website = " doctolib.fr/martin "))
        assertEquals("https://doctolib.fr/martin", saved.directory.single().website)
        assertFailsWith<IllegalArgumentException> { Directory.save(s, DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Dr Martin", website = "javascript:alert(1)")) }
        val merged = Directory.merge(saved, Directory.cards(saved, DirectoryKind.PRACTITIONER, "p1").single(), DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = "Docteur Jean Martin"))
        assertEquals("https://doctolib.fr/martin", merged.directory.single().website, "a merge keeps the website")
        val resource = Directory.resource(saved.directory.single())!!
        assertTrue(resource.toString().contains("\"system\":\"url\""), "the FHIR export carries it")
    }
    @Test fun aPaceOfDaysMultipliesTheTimesOfADay() {
        assertEquals(1.0, Directory.timesPerDay("Matin et soir, 1 jour sur 2")); assertEquals(0.5, Directory.timesPerDay("Le soir, un jour sur deux"))
        assertEquals(2 / 3.0, Directory.timesPerDay("2 fois par jour, tous les 3 jours")); assertEquals(2 / 3.0, Directory.timesPerDay("2 fois tous les 3 jours"))
        assertEquals(0.5, Directory.dayShare("1 jour sur 2")); assertEquals(2 / 7.0, Directory.dayShare("2 fois par semaine")); assertNull(Directory.dayShare("Matin et soir"))
        // With times of intake: two a day, one day in two.
        val t = record(Category.TREATMENT, "Prednisone", date = "2026-11-01", details = mapOf("status" to "active", "dose" to "1 comprimé", "frequency" to "1 jour sur 2", "times" to "08:00,20:00"))
        assertEquals(1.0, Directory.treatmentPerDay(t))
        assertEquals(1 / 3.0, Directory.dayShare("2 fois tous les 3 jours"))
    }

    @Test fun theCountsOwnDayCountsTheTimesAfterTheCount() {
        val t = record(Category.TREATMENT, "Lévothyroxine 75 µg", date = "2026-11-01", details = mapOf("status" to "active", "dose" to "1 comprimé", "frequency" to "Matin et soir", "times" to "08:00,20:00"))
        var s = Snapshot(profiles = profiles, entries = listOf(t)).validate()
        val name = Directory.cards(s, DirectoryKind.MEDICATION, "p1").single().name
        s = Directory.save(s, DirectoryItem(kind = DirectoryKind.MEDICATION, name = name, profileId = "p1", form = "comprimé", stock = listOf(StockEvent(date = "2026-12-01T09:00:00+01:00", quantity = 30.0))))
        fun on(day: String) = Directory.stock(Directory.cards(s, DirectoryKind.MEDICATION, "p1").single(), LocalDate.parse(day))!!
        // Counted at 9:00: the 20:00 intake of that day is still to come.
        assertEquals(29.0, on("2026-12-01").remaining)
        assertEquals(29.0 - 2 * 2, on("2026-12-03").remaining)
        // Noted after the count, that day counts what was noted.
        s = s.copy(entries = s.entries + intake("2026-12-01T20:05:00+01:00", dose = "2 comprimés")).validate()
        assertEquals(28.0, on("2026-12-01").remaining)
    }
}
