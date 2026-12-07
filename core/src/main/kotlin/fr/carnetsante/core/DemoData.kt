package fr.carnetsante.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The sample carnet of the demo mode (mockup rule 29): the family of the mockup, Camille Martin, her son Léo and their cat
 * Filou, with a few months of fictive records dated around [today], so that every screen has something to show.
 *
 * Every name, number and address is invented: phone numbers are in the 01 99 00 range that ARCEP keeps for fiction, e-mail
 * addresses end in example.org. The snapshot is never linked to Health Connect ([Snapshot.sync] stays empty).
 */
object DemoData {
    const val CAMILLE = "Camille Martin"
    const val LEO = "Léo Martin"
    const val FILOU = "Filou"

    private const val GP = "Dr Sophie Lefèvre"
    private const val ENDO = "Dr Antoine Martin"
    private const val DENTIST = "Dr Julie Roux"
    private const val PEDIATRICIAN = "Dr Nadia Benali"
    private const val RADIOLOGIST = "Dr Élise Moreau"
    private const val VET = "Dr Marc Petit"
    private const val LAB = "Laboratoire des Lilas"
    private const val VET_CLINIC = "Clinique vétérinaire du Parc"
    private const val LEVOTHYROX = "Lévothyrox 75 µg"
    private const val VITAMIN_D = "Vitamine D3"

    fun snapshot(today: LocalDate, zone: ZoneId): Snapshot {
        val camille = Profile(name = CAMILLE, birthDate = today.minusYears(39).minusDays(52).toString(), gender = "female")
        val leo = Profile(name = LEO, birthDate = today.minusYears(8).minusDays(185).toString(), gender = "male")
        val filou = Profile(name = FILOU, birthDate = today.minusYears(4).minusDays(30).toString(), kind = ProfileKind.ANIMAL, icon = "🐱", species = "Chat")
        val b = Builder(today, zone)
        b.camille(camille.id); b.leo(leo.id); b.filou(filou.id)
        val directory = listOf(
            DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = GP, specialty = "Médecin généraliste", phone = "01 99 00 12 34", email = "cabinet.lefevre@example.org", address = "12 rue des Lilas, 75020 Paris"),
            DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = ENDO, specialty = "Endocrinologue", phone = "01 99 00 23 45", address = "4 avenue du Parc, 75020 Paris"),
            DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = DENTIST, specialty = "Chirurgien-dentiste", phone = "01 99 00 34 56"),
            DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = PEDIATRICIAN, specialty = "Pédiatre", phone = "01 99 00 45 67"),
            DirectoryItem(kind = DirectoryKind.ORGANIZATION, name = LAB, organizationType = "Laboratoire", phone = "01 99 00 56 78", address = "30 rue des Lilas, 75020 Paris"),
            DirectoryItem(kind = DirectoryKind.PRACTITIONER, name = VET, specialty = "Vétérinaire", phone = "01 99 00 67 89", organization = VET_CLINIC, animal = true),
            DirectoryItem(kind = DirectoryKind.ORGANIZATION, name = VET_CLINIC, organizationType = "Clinique vétérinaire", phone = "01 99 00 67 80", animal = true),
            // Counted two weeks ago: the doses taken since leave a few days, so Accueil shows the stock alert.
            DirectoryItem(kind = DirectoryKind.MEDICATION, name = LEVOTHYROX, profileId = camille.id, form = "comprimé", route = "Voie orale",
                stock = listOf(StockEvent(date = b.at(14, 7, 0), quantity = 20.0))),
            DirectoryItem(kind = DirectoryKind.MEDICATION, name = VITAMIN_D, profileId = camille.id, form = "goutte", route = "Voie orale"),
        )
        val thyroid = Dossier(profileId = camille.id, title = "Thyroïde", notes = "Suivi de l'hypothyroïdie : bilans, échographie et ordonnances.")
        val links = b.thyroid.map { Link(thyroid.id, it) }
        return Snapshot(profiles = listOf(camille, leo, filou), entries = b.entries, dossiers = listOf(thyroid), links = links, directory = directory).validate()
    }

    private class Builder(val today: LocalDate, val zone: ZoneId) {
        val entries = mutableListOf<Entry>()
        val thyroid = mutableListOf<String>()

        fun day(daysAgo: Long): String = today.minusDays(daysAgo).toString()
        /** Date and time with offset, [daysAgo] before today (negative: to come). */
        fun at(daysAgo: Long, hour: Int, minute: Int): String = fhirDateTime(today.minusDays(daysAgo).atTime(LocalTime.of(hour, minute)).atZone(zone).toOffsetDateTime())

        fun add(profileId: String, input: ClinicalInput, related: List<String> = emptyList()): Entry {
            val entry = Clinical.create(profileId, input).copy(related = related)
            entries += entry
            return entry
        }

        fun camille(p: String) {
            val condition = add(p, ClinicalInput(Category.CONDITION, "Hypothyroïdie", today.minusYears(6).toString().take(7),
                notes = "Découverte sur un bilan de fatigue. Traitée par lévothyroxine.", details = mapOf("conditionKind" to "chronic", "clinicalStatus" to "active")))
            add(p, ClinicalInput(Category.FAMILY, "Diabète de type 2", today.toString(), details = mapOf("relationship" to "FTH", "onsetAge" to "52")))
            add(p, ClinicalInput(Category.FAMILY, "Cancer du sein", today.toString(), details = mapOf("relationship" to "MGRMTH", "onsetAge" to "vers 60 ans", "deceased" to "yes")))
            add(p, ClinicalInput(Category.ALLERGY, "Pénicilline", today.minusYears(20).year.toString(), details = mapOf(
                "allergyType" to "allergy", "allergyCategory" to "medication", "reaction" to "Urticaire", "criticality" to "high", "verification" to "confirmed")))
            add(p, ClinicalInput(Category.ALLERGY, "Pollens de graminées", today.minusYears(15).year.toString(), details = mapOf(
                "allergyType" to "allergy", "allergyCategory" to "environment", "reaction" to "Rhinite, yeux qui piquent", "criticality" to "low", "verification" to "unconfirmed")))
            add(p, ClinicalInput(Category.VACCINE, "DTP (diphtérie, tétanos, polio)", day(365L * 20 - 12), details = mapOf("doseNumber" to "Rappel", "lot" to "DEMO-1234",
                "nextDose" to today.plusDays(12).toString())))
            add(p, ClinicalInput(Category.VACCINE, "Grippe saisonnière", day(52), practitioner = GP, details = mapOf("doseNumber" to "Dose unique")))

            val levothyrox = add(p, ClinicalInput(Category.TREATMENT, LEVOTHYROX, today.minusYears(6).toString().take(7), details = mapOf(
                "status" to "active", "dose" to "1 comprimé", "frequency" to "Le matin", "route" to "Voie orale", "times" to "08:00", "reminder" to "on"),
                notes = "À jeun, 30 minutes avant le petit-déjeuner."))
            val vitaminD = add(p, ClinicalInput(Category.TREATMENT, VITAMIN_D, day(40), details = mapOf(
                "status" to "active", "dose" to "4 gouttes", "frequency" to "Le soir", "route" to "Voie orale", "times" to "20:00", "reminder" to "on")))
            // Two weeks of doses; this morning's is left to answer, and one evening was missed.
            for (d in 1L..14L) {
                intake(p, levothyrox, LEVOTHYROX, "1 comprimé", d, 8, (d * 7 % 20).toInt())
                intake(p, vitaminD, VITAMIN_D, "4 gouttes", d, 20, (d * 11 % 30).toInt(), taken = d != 3L)
            }

            val oldLab = add(p, ClinicalInput(Category.LAB, "Bilan thyroïdien", day(200), practitioner = LAB, results = listOf(
                ResultInput("TSH", "3,1", "mUI/L", low = "0,4", high = "4,0"),
                ResultInput("T4 libre", "14", "pmol/L", low = "9", high = "19"),
            )))
            val lab = add(p, ClinicalInput(Category.LAB, "Bilan annuel", day(20), practitioner = LAB, notes = "Prélèvement à jeun.", results = listOf(
                ResultInput("TSH", "4,8", "mUI/L", low = "0,4", high = "4,0"),
                ResultInput("T4 libre", "12", "pmol/L", low = "9", high = "19"),
                ResultInput("Glycémie à jeun", "0,98", "g/L", low = "0,70", high = "1,10"),
                ResultInput("Cholestérol total", "2,35", "g/L", high = "2,00"),
                ResultInput("Cholestérol LDL", "1,42", "g/L", high = "1,60"),
                ResultInput("Hémoglobine", "13,4", "g/dL", low = "12", high = "16"),
            )))
            val echo = add(p, ClinicalInput(Category.EXAM, "Échographie thyroïdienne", day(95), practitioner = RADIOLOGIST, details = mapOf(
                "examType" to "Échographie", "conclusion" to "Thyroïde de taille normale, sans nodule.")))
            val prescription = add(p, ClinicalInput(Category.PRESCRIPTION, "", day(18), practitioner = GP, lines = listOf(
                PrescriptionLine(LEVOTHYROX, "1 comprimé", "Le matin", "3 mois", renewals = 1, instructions = "À jeun"),
                PrescriptionLine(VITAMIN_D, "4 gouttes", "Le soir", "3 mois"),
            )))
            add(p, ClinicalInput(Category.CONSULTATION, "Consultation de suivi", day(18), practitioner = GP, notes = "TSH un peu haute : contrôle chez l'endocrinologue. Vitamine D en hiver.",
                details = mapOf("specialty" to "Médecin généraliste", "setting" to "AMB", "reason" to "Résultats du bilan annuel")), related = listOf(lab.id, prescription.id))
            val appointment = add(p, ClinicalInput(Category.CONSULTATION, "Endocrinologie", at(-6, 10, 30), practitioner = ENDO, details = mapOf(
                "specialty" to "Endocrinologue", "setting" to "AMB", "reason" to "TSH au-dessus de la norme",
                Appointments.KEY to "Apporter le bilan annuel\n[x] Noter l'heure des prises\nDemander s'il faut ajuster la dose")))
            add(p, ClinicalInput(Category.CONSULTATION, "Dentiste", at(-33, 14, 0), practitioner = DENTIST, details = mapOf(
                "specialty" to "Chirurgien-dentiste", "setting" to "AMB", "reason" to "Détartrage annuel")))
            thyroid += listOf(condition.id, levothyrox.id, oldLab.id, lab.id, echo.id, prescription.id, appointment.id)

            // Measures: weight each week for three months, blood pressure every other day for a month.
            for (w in 0L..12L) add(p, ClinicalInput(Category.MEASURE, "Poids", at(w * 7 + 1, 7, 30), measure = "Weight", value = Clinical.format(64.0 + ((w * 37) % 15) / 10.0)))
            for (d in 0L..14L) add(p, ClinicalInput(Category.MEASURE, "Tension artérielle", at(d * 2 + 1, 19, 15), measure = "BloodPressure",
                value = "${118 + (d * 5 % 11)}", secondValue = "${74 + (d * 3 % 9)}"))
            add(p, ClinicalInput(Category.MEASURE, "Taille", day(200), measure = "Height", value = "166"))
            // Activity and sleep, as a watch would note them.
            for (d in 0L..13L) {
                add(p, ClinicalInput(Category.ACTIVITY, "Pas", at(d + 1, 0, 0), measure = "Steps", value = "${4200 + (d * 1733 % 6100)}", secondValue = "1440"))
                add(p, ClinicalInput(Category.ACTIVITY, "Sommeil", at(d + 1, 23, (d * 13 % 40).toInt()), measure = "SleepSession", value = "${390 + (d * 29 % 90)}"))
            }
            add(p, ClinicalInput(Category.ACTIVITY, "Marche rapide", at(2, 18, 0), measure = "ExerciseSession", value = "45"))
            // Journal: a mood most days, a few sleep notes. Today's mood is left to the visitor.
            val moods = listOf(4, 4, 3, 5, 4, 2, 3, 4, 4, 5, 3, 4, 4, 3)
            moods.forEachIndexed { i, level ->
                val details = if (i % 3 == 0) mapOf("stress" to "${3 + i % 4}", "fatigue" to "${2 + i % 5}", "energy" to "${7 - i % 4}") else emptyMap()
                add(p, ClinicalInput(Category.MOOD, "Humeur", at(i + 1L, 21, 10), value = "$level", details = details,
                    notes = if (level <= 2) "Journée chargée au travail." else ""))
            }
            listOf(4, 3, 4, 2, 5, 4, 3).forEachIndexed { i, q ->
                add(p, ClinicalInput(Category.SLEEP, "Sommeil", day(i.toLong()), value = "$q", notes = if (q <= 2) "Réveillée vers 3 h, mal rendormie." else ""))
            }
        }

        fun intake(p: String, treatment: Entry, name: String, dose: String, daysAgo: Long, hour: Int, minute: Int, taken: Boolean = true) {
            val scheduled = at(daysAgo, hour, 0)
            add(p, ClinicalInput(Category.INTAKE, name, if (taken) at(daysAgo, hour, minute) else scheduled, details = mapOf(
                "dose" to dose, "intakeStatus" to if (taken) "completed" else "not-done", "treatment" to treatment.id, "scheduled" to scheduled)))
        }

        fun leo(p: String) {
            add(p, ClinicalInput(Category.CONDITION, "Asthme léger", today.minusYears(3).toString().take(7), details = mapOf("conditionKind" to "chronic", "clinicalStatus" to "active")))
            add(p, ClinicalInput(Category.ALLERGY, "Arachide", today.minusYears(5).year.toString(), details = mapOf(
                "allergyType" to "allergy", "allergyCategory" to "food", "reaction" to "Gonflement des lèvres", "criticality" to "high", "verification" to "confirmed")))
            add(p, ClinicalInput(Category.TREATMENT, "Ventoline", today.minusYears(3).toString().take(7), details = mapOf(
                "status" to "active", "dose" to "2 bouffées", "frequency" to "Si besoin", "route" to "Inhalation")))
            add(p, ClinicalInput(Category.VACCINE, "ROR (rougeole, oreillons, rubéole)", today.minusYears(7).toString(), practitioner = PEDIATRICIAN, details = mapOf("doseNumber" to "2e dose")))
            add(p, ClinicalInput(Category.VACCINE, "DTCaP (diphtérie, tétanos, coqueluche, polio)", today.minusYears(2).minusDays(40).toString(), practitioner = PEDIATRICIAN,
                details = mapOf("doseNumber" to "Rappel", "nextDose" to today.plusYears(3).toString())))
            add(p, ClinicalInput(Category.CONSULTATION, "Visite des 8 ans", day(120), practitioner = PEDIATRICIAN, notes = "Croissance régulière. Asthme bien contrôlé.",
                details = mapOf("specialty" to "Pédiatre", "setting" to "AMB", "reason" to "Bilan de santé")))
            add(p, ClinicalInput(Category.MEASURE, "Poids", at(120, 10, 0), measure = "Weight", value = "26,5"))
            add(p, ClinicalInput(Category.MEASURE, "Taille", day(120), measure = "Height", value = "129"))
            add(p, ClinicalInput(Category.MEASURE, "Poids", at(10, 8, 0), measure = "Weight", value = "27,2"))
        }

        fun filou(p: String) {
            add(p, ClinicalInput(Category.VACCINE, "Typhus et coryza", day(270), practitioner = VET, details = mapOf("doseNumber" to "Rappel", "nextDose" to today.plusDays(95).toString())))
            add(p, ClinicalInput(Category.CONSULTATION, "Visite annuelle", day(270), practitioner = VET, notes = "En pleine forme. Surveiller le poids.",
                details = mapOf("setting" to "AMB", "reason" to "Vaccins et contrôle")))
            add(p, ClinicalInput(Category.TREATMENT, "Vermifuge", day(270), details = mapOf("status" to "active", "dose" to "1 comprimé", "frequency" to "1 fois par mois", "route" to "Voie orale")))
            add(p, ClinicalInput(Category.MEASURE, "Poids", at(270, 11, 0), measure = "Weight", value = "4,4"))
            add(p, ClinicalInput(Category.MEASURE, "Poids", at(30, 18, 0), measure = "Weight", value = "4,6"))
        }
    }
}
