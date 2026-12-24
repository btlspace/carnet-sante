package fr.carnetsante.core

import java.text.Normalizer

/** One choice of a drop-down list: the stored code and the French label shown to people. */
data class Option(val code: String, val label: String)

/**
 * How a field is entered:
 * - [CHOICE]: fixed list, the code is stored (FHIR coded value);
 * - [SUGGEST]: free text with suggestions, so wording stays consistent without forbidding anything else;
 * - [TEXT]: free text; [LONG_TEXT]: several lines; [DATE]: calendar; [SCALE]: slider from 0 to 10, blank when not set;
 * [TIMES]: times of day, stored as "08:00,20:00" (sorted, no duplicate);
 * [HIDDEN]: set by the app (a linked id, a raw date-time), never entered nor shown.
 */
/** [NAMES]: several names, one per line (the other medications of a prescription). */
enum class FieldKind { CHOICE, SUGGEST, TEXT, LONG_TEXT, DATE, SCALE, TIMES, HIDDEN, NAMES }

data class FieldSpec(
    val key: String, val label: String, val kind: FieldKind, val options: List<Option> = emptyList(),
    val default: String = "", val supporting: String? = null,
) {
    fun display(value: String): String = when (kind) {
        FieldKind.CHOICE -> options.find { it.code == value }?.label ?: value
        FieldKind.SCALE -> "$value/10"
        FieldKind.TIMES -> value.split(",").filter { it.isNotBlank() }.joinToString(" · ") { Hours.text(it.trim()) }
        FieldKind.NAMES -> value.lines().filter { it.isNotBlank() }.joinToString(" · ") { it.trim() }
        FieldKind.DATE -> frenchDate(value)
        else -> value
    }
}

/** Laboratory analyte: LOINC code (for the default unit family), default unit and the units of the same kind. */
data class Analyte(val code: String, val label: String, val unit: String, val units: List<String> = listOf(unit), val aliases: List<String> = emptyList())
data class Panel(val label: String, val analytes: List<String>)

/** How a laboratory or exam result is written. */
enum class ResultKind(val label: String) { NUMBER("Nombre"), QUALITATIVE("Qualitatif"), TEXT("Texte") }

/**
 * Vocabularies shared by forms, display and FHIR mapping. French wording, standard FHIR codes where a code system
 * exists (LOINC for analytes, HL7 terminologies for statuses); everything else is stored as readable text.
 */
object Vocabulary {
    fun key(text: String): String = Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    // ---- Biologie ----

    val analytes = listOf(
        // Hémogramme
        Analyte("789-8", "Hématies", "T/L", aliases = listOf("Globules rouges", "Érythrocytes", "GR")),
        Analyte("718-7", "Hémoglobine", "g/dL", listOf("g/dL", "g/L"), aliases = listOf("Hb")),
        Analyte("4544-3", "Hématocrite", "%"),
        Analyte("787-2", "VGM", "fL", aliases = listOf("Volume globulaire moyen")),
        Analyte("785-6", "TCMH", "pg", aliases = listOf("Teneur corpusculaire moyenne en hémoglobine")),
        Analyte("786-4", "CCMH", "g/dL", listOf("g/dL", "g/L"), aliases = listOf("Concentration corpusculaire moyenne en hémoglobine")),
        Analyte("6690-2", "Leucocytes", "G/L", aliases = listOf("Globules blancs", "GB")),
        Analyte("751-8", "Polynucléaires neutrophiles", "G/L", aliases = listOf("Neutrophiles")),
        Analyte("731-0", "Lymphocytes", "G/L"),
        Analyte("742-7", "Monocytes", "G/L"),
        Analyte("711-2", "Polynucléaires éosinophiles", "G/L", aliases = listOf("Éosinophiles")),
        Analyte("704-7", "Polynucléaires basophiles", "G/L", aliases = listOf("Basophiles")),
        Analyte("777-3", "Plaquettes", "G/L", aliases = listOf("Thrombocytes")),
        Analyte("4537-7", "Vitesse de sédimentation", "mm/h", aliases = listOf("VS")),
        // Glucides
        Analyte("1558-6", "Glycémie à jeun", "g/L", listOf("g/L", "mg/dL"), aliases = listOf("Glycémie", "Glucose", "Glucose à jeun")),
        Analyte("4548-4", "Hémoglobine glyquée (HbA1c)", "%", aliases = listOf("HbA1c", "Hémoglobine glyquée")),
        // Lipides
        Analyte("2093-3", "Cholestérol total", "g/L", listOf("g/L", "mg/dL")),
        Analyte("2085-9", "Cholestérol HDL", "g/L", listOf("g/L", "mg/dL"), aliases = listOf("HDL")),
        Analyte("2089-1", "Cholestérol LDL", "g/L", listOf("g/L", "mg/dL"), aliases = listOf("LDL")),
        Analyte("2571-8", "Triglycérides", "g/L", listOf("g/L", "mg/dL")),
        // Rein et ionogramme
        Analyte("14682-9", "Créatinine", "µmol/L", aliases = listOf("Créatininémie")),
        Analyte("62238-1", "DFG (CKD-EPI)", "mL/min/1,73 m²", aliases = listOf("DFG", "Débit de filtration glomérulaire", "Clairance de la créatinine")),
        Analyte("22664-7", "Urée", "mmol/L"),
        Analyte("14933-6", "Acide urique", "µmol/L", aliases = listOf("Uricémie")),
        Analyte("2951-2", "Sodium", "mmol/L", aliases = listOf("Natrémie", "Na")),
        Analyte("2823-3", "Potassium", "mmol/L", aliases = listOf("Kaliémie", "K")),
        Analyte("2075-0", "Chlore", "mmol/L", aliases = listOf("Chlorure", "Chlorémie")),
        Analyte("1963-8", "Bicarbonates", "mmol/L", aliases = listOf("CO2 total", "Réserve alcaline")),
        Analyte("2000-8", "Calcium", "mmol/L", aliases = listOf("Calcémie")),
        Analyte("", "Magnésium", "mmol/L", aliases = listOf("Magnésémie")),
        Analyte("2885-2", "Protéines totales", "g/L", aliases = listOf("Protidémie")),
        Analyte("1751-7", "Albumine", "g/L"),
        // Foie, muscle, pancréas
        Analyte("1920-8", "ASAT (TGO)", "UI/L", aliases = listOf("ASAT", "TGO", "SGOT")),
        Analyte("1742-6", "ALAT (TGP)", "UI/L", aliases = listOf("ALAT", "TGP", "SGPT")),
        Analyte("2324-2", "Gamma-GT", "UI/L", aliases = listOf("GGT", "Gamma glutamyl transférase")),
        Analyte("6768-6", "Phosphatases alcalines", "UI/L", aliases = listOf("PAL")),
        Analyte("14631-6", "Bilirubine totale", "µmol/L", aliases = listOf("Bilirubine")),
        Analyte("2157-6", "CPK", "UI/L", aliases = listOf("Créatine kinase", "CK")),
        Analyte("3040-3", "Lipase", "UI/L"),
        // Inflammation, fer, vitamines
        Analyte("1988-5", "CRP", "mg/L", aliases = listOf("Protéine C réactive", "C.R.P.")),
        Analyte("2276-4", "Ferritine", "µg/L", listOf("µg/L", "ng/mL")),
        Analyte("14798-3", "Fer sérique", "µmol/L", aliases = listOf("Fer", "Sidérémie")),
        Analyte("2502-3", "Coefficient de saturation de la transferrine", "%", aliases = listOf("CST", "Saturation de la transferrine")),
        Analyte("62292-8", "Vitamine D (25-OH)", "ng/mL", listOf("ng/mL", "µg/L"), aliases = listOf("Vitamine D", "25-OH vitamine D")),
        Analyte("2132-9", "Vitamine B12", "pg/mL", listOf("pg/mL", "ng/L"), aliases = listOf("Cobalamine")),
        Analyte("2284-8", "Folates", "ng/mL", listOf("ng/mL", "µg/L"), aliases = listOf("Vitamine B9", "Acide folique")),
        // Hormones, marqueurs, coagulation
        Analyte("3016-3", "TSH", "mUI/L", aliases = listOf("TSH us", "Thyréostimuline", "T.S.H.", "TSH ultrasensible")),
        Analyte("14920-3", "T4 libre", "pmol/L", aliases = listOf("T4L", "Thyroxine libre")),
        Analyte("2857-1", "PSA total", "ng/mL", listOf("ng/mL", "µg/L"), aliases = listOf("PSA")),
        Analyte("33762-6", "NT-proBNP", "pg/mL", listOf("pg/mL", "ng/L")),
        Analyte("6301-6", "INR", ""),
        Analyte("", "Taux de prothrombine (TP)", "%", aliases = listOf("TP")),
    )

    val panels = listOf(
        Panel("NFS (hémogramme)", listOf("Hématies", "Hémoglobine", "Hématocrite", "VGM", "TCMH", "CCMH", "Leucocytes", "Polynucléaires neutrophiles", "Lymphocytes", "Monocytes", "Polynucléaires éosinophiles", "Polynucléaires basophiles", "Plaquettes")),
        Panel("Bilan lipidique", listOf("Cholestérol total", "Cholestérol HDL", "Cholestérol LDL", "Triglycérides")),
        Panel("Bilan glycémique", listOf("Glycémie à jeun", "Hémoglobine glyquée (HbA1c)")),
        Panel("Ionogramme", listOf("Sodium", "Potassium", "Chlore", "Bicarbonates", "Protéines totales")),
        Panel("Bilan rénal", listOf("Créatinine", "DFG (CKD-EPI)", "Urée")),
        Panel("Bilan hépatique", listOf("ASAT (TGO)", "ALAT (TGP)", "Gamma-GT", "Phosphatases alcalines", "Bilirubine totale")),
        Panel("Bilan thyroïdien", listOf("TSH", "T4 libre")),
        Panel("Bilan martial", listOf("Ferritine", "Fer sérique", "Coefficient de saturation de la transferrine")),
        Panel("Inflammation", listOf("CRP", "Vitesse de sédimentation")),
        Panel("Coagulation", listOf("Taux de prothrombine (TP)", "INR")),
    )

    private val analyteIndex: Map<String, Analyte> = buildMap { analytes.forEach { a -> (listOf(a.label) + a.aliases).forEach { putIfAbsent(key(it), a) } } }
    fun analyte(name: String): Analyte? = analyteIndex[key(name)]
    fun analyteByCode(code: String): Analyte? = analytes.find { it.code.isNotEmpty() && it.code == code }

    /** Units commonly printed on French lab reports, for the unit suggestions. */
    val labUnits = listOf("g/L", "mg/L", "mg/dL", "µg/L", "ng/mL", "pg/mL", "ng/L", "mmol/L", "µmol/L", "pmol/L", "nmol/L", "UI/L", "mUI/L", "UI/mL", "G/L", "T/L", "%", "fL", "pg", "mm/h", "s", "mL/min/1,73 m²")
    private val ucum = mapOf(
        "g/L" to "g/L", "mg/L" to "mg/L", "mg/dL" to "mg/dL", "g/dL" to "g/dL", "µg/L" to "ug/L", "ng/mL" to "ng/mL", "pg/mL" to "pg/mL", "ng/L" to "ng/L",
        "mmol/L" to "mmol/L", "µmol/L" to "umol/L", "pmol/L" to "pmol/L", "nmol/L" to "nmol/L", "UI/L" to "[IU]/L", "mUI/L" to "m[IU]/L", "UI/mL" to "[IU]/mL",
        "G/L" to "10*9/L", "T/L" to "10*12/L", "%" to "%", "fL" to "fL", "pg" to "pg", "mm/h" to "mm/h", "s" to "s", "mL/min/1,73 m²" to "mL/min/{1.73_m2}",
    )
    /** UCUM code of a unit written the French way, or null when unknown (the unit is then kept as text only). */
    fun ucum(unit: String): String? = ucum[unit.trim()]

    val qualitativeValues = listOf("Négatif", "Positif", "Absence", "Présence", "Non détecté", "Détecté", "Normal", "Anormal", "Douteux")

    /** HL7 v3 ObservationInterpretation codes used in result flags. */
    val interpretations = listOf(Option("", "Non précisée"), Option("N", "Normal"), Option("L", "Bas"), Option("H", "Élevé"), Option("A", "Anormal"),
        Option("LL", "Très bas (critique)"), Option("HH", "Très élevé (critique)"), Option("AA", "Anormal (critique)"))

    // ---- Examens ----

    /** Exam types; the code is the HL7 v2-0074 diagnostic service section (RAD imaging, EC electrocardiac…). */
    val examTypes = listOf(
        Option("RAD", "Radiographie"), Option("RAD", "Échographie"), Option("RAD", "Scanner"), Option("RAD", "IRM"), Option("RAD", "Mammographie"),
        Option("NMS", "Scintigraphie"), Option("RAD", "Densitométrie osseuse"), Option("EC", "Électrocardiogramme (ECG)"), Option("EC", "Holter"),
        Option("CUS", "Échographie cardiaque"), Option("EC", "Épreuve d'effort"), Option("PF", "Explorations respiratoires (EFR)"),
        Option("NRS", "Électroencéphalogramme (EEG)"), Option("NRS", "Électromyogramme (EMG)"), Option("GE", "Endoscopie digestive"),
        Option("GE", "Coloscopie"), Option("PAT", "Anatomopathologie (biopsie)"), Option("OTH", "Audiogramme"), Option("OTH", "Examen ophtalmologique"),
        Option("OTH", "Polysomnographie"), Option("OTH", "Autre examen"),
    )

    // ---- Champs propres à chaque rubrique ----

    val specialties = listOf(
        "Médecin généraliste", "Allergologue", "Cardiologue", "Chirurgien", "Chirurgien-dentiste", "Dermatologue", "Endocrinologue", "Gastro-entérologue",
        "Gynécologue", "Infirmier ou infirmière", "Kinésithérapeute", "Néphrologue", "Neurologue", "Oncologue", "Ophtalmologiste", "ORL", "Orthopédiste",
        "Pédiatre", "Pneumologue", "Psychiatre", "Psychologue", "Radiologue", "Rhumatologue", "Sage-femme", "Urologue",
    ).map { Option(it, it) }
    val encounterSettings = listOf(
        Option("AMB", "Cabinet ou centre de santé"), Option("VR", "Téléconsultation"), Option("EMER", "Urgences"),
        Option("IMP", "Hospitalisation"), Option("HH", "Visite à domicile"),
    )
    val frequencies = listOf(
        "1 fois par jour", "Le matin", "Le midi", "Le soir", "Au coucher", "Matin et soir", "3 fois par jour", "4 fois par jour",
        "1 jour sur 2", "1 fois par semaine", "1 fois par mois", "Si besoin",
    ).map { Option(it, it) }
    /** Renewals of a prescription line: none, then 1 to 12 times (short labels: the field is narrow on a phone). */
    val renewals = listOf(Option("0", "Aucun")) + (1..12).map { Option("$it", "$it fois") }
    val routes = listOf(
        "Voie orale", "Sublinguale", "Application cutanée", "Patch", "Inhalation", "Pulvérisation nasale", "Collyre", "Gouttes auriculaires",
        "Injection sous-cutanée", "Injection intramusculaire", "Perfusion intraveineuse", "Voie rectale", "Voie vaginale",
    ).map { Option(it, it) }
    val reminderModes = listOf(Option("off", "Pas de rappel"), Option("on", "Rappel discret"), Option("named", "Rappel avec le nom du médicament"))
    val medicationStatuses = listOf(Option("active", "En cours"), Option("on-hold", "Suspendu"), Option("completed", "Terminé"), Option("stopped", "Arrêté"))
    val allergyTypes = listOf(Option("allergy", "Allergie"), Option("intolerance", "Intolérance"))
    val allergyCategories = listOf(Option("medication", "Médicament"), Option("food", "Aliment"), Option("environment", "Environnement (pollen, acariens, animaux…)"), Option("biologic", "Produit biologique (vaccin, sang…)"))
    val criticalities = listOf(Option("low", "Faible"), Option("high", "Élevée (réaction grave possible)"), Option("unable-to-assess", "Inconnue"))
    val allergyStatuses = listOf(Option("active", "Active"), Option("inactive", "Inactive"), Option("resolved", "Disparue"))
    val verifications = listOf(Option("unconfirmed", "Suspectée"), Option("confirmed", "Confirmée par un professionnel"))
    val vaccines = listOf(
        "Diphtérie, tétanos, coqueluche, poliomyélite (DTCaP)", "Diphtérie, tétanos, poliomyélite (dTP)", "Hexavalent (DTCaP, Hib, hépatite B)",
        "Rougeole, oreillons, rubéole (ROR)", "Hépatite B", "Hépatite A", "Pneumocoque", "Méningocoque C", "Méningocoque ACWY", "Méningocoque B",
        "Papillomavirus (HPV)", "Grippe saisonnière", "COVID-19", "Zona", "Varicelle", "BCG (tuberculose)", "Rotavirus", "VRS (bronchiolite)",
        "Fièvre jaune", "Typhoïde", "Rage", "Encéphalite à tiques", "Encéphalite japonaise",
    ).map { Option(it, it) }
    val doseNumbers = listOf("1re dose", "2e dose", "3e dose", "Rappel", "Dose unique").map { Option(it, it) }
    val conditionKinds = listOf(
        Option("disease", "Maladie ou problème de santé"), Option("chronic", "Maladie chronique"), Option("surgery", "Intervention chirurgicale"),
        Option("hospitalisation", "Hospitalisation"), Option("injury", "Accident ou blessure"), Option("pregnancy", "Grossesse"), Option("other", "Autre"),
    )
    /** Family members, coded with HL7 v3 RoleCode (the value set of FamilyMemberHistory.relationship). */
    val familyMembers = listOf(
        Option("MTH", "Mère"), Option("FTH", "Père"), Option("SIS", "Sœur"), Option("BRO", "Frère"), Option("DAU", "Fille"), Option("SON", "Fils"),
        Option("MGRMTH", "Grand-mère maternelle"), Option("MGRFTH", "Grand-père maternel"), Option("PGRMTH", "Grand-mère paternelle"), Option("PGRFTH", "Grand-père paternel"),
        Option("AUNT", "Tante"), Option("UNCLE", "Oncle"), Option("FAMMEMB", "Autre membre de la famille"),
    )
    val yesNo = listOf(Option("no", "Non"), Option("yes", "Oui"))
    val conditionStatuses = listOf(Option("active", "Actif"), Option("remission", "En rémission"), Option("resolved", "Guéri ou terminé"), Option("inactive", "Inactif"))

    // ---- Journal ----

    val moodLevels = listOf(Option("1", "Très mal"), Option("2", "Mal"), Option("3", "Moyen"), Option("4", "Bien"), Option("5", "Très bien"))
    val sleepQualities = listOf(Option("1", "Très mauvaise"), Option("2", "Mauvaise"), Option("3", "Moyenne"), Option("4", "Bonne"), Option("5", "Excellente"))
    val intakeStatuses = listOf(Option("completed", "Prise"), Option("not-done", "Non prise"))
    val moodFactors = listOf(
        Option("stress", "Stress"), Option("anxiety", "Anxiété"), Option("fatigue", "Fatigue"),
        Option("energy", "Énergie"), Option("boredom", "Ennui"), Option("irritability", "Irritabilité"),
    )

    /** Fields of each record category, in form order. Measures, activity and documents have none. */
    fun fields(category: Category): List<FieldSpec> = when (category) {
        Category.CONSULTATION -> listOf(
            FieldSpec("specialty", "Spécialité", FieldKind.SUGGEST, specialties),
            FieldSpec("setting", "Lieu", FieldKind.CHOICE, encounterSettings, "AMB"),
            FieldSpec("reason", "Motif", FieldKind.TEXT, supporting = "Par exemple : douleur au genou, renouvellement, suivi"),
            // The « À préparer » list of an appointment: edited by its own editor and on its page, never as a plain field.
            FieldSpec(Appointments.KEY, "À préparer", FieldKind.HIDDEN),
            FieldSpec(Appointments.BOOKING, "Rendez-vous", FieldKind.HIDDEN),
            FieldSpec(Appointments.DEADLINE, "À prendre avant", FieldKind.HIDDEN),
            // Rule 54: « Me le rappeler », on unless written off; edited by its own switch.
            FieldSpec(Appointments.REMINDER, "Rappel", FieldKind.HIDDEN),
        )
        Category.EXAM -> listOf(
            FieldSpec("examType", "Type d'examen", FieldKind.SUGGEST, examTypes.map { Option(it.label, it.label) }),
            FieldSpec("conclusion", "Conclusion du compte rendu", FieldKind.LONG_TEXT),
        )
        Category.LAB -> emptyList()
        Category.TREATMENT -> listOf(
            FieldSpec("status", "Statut", FieldKind.CHOICE, medicationStatuses, "active"),
            FieldSpec("dose", "Dose", FieldKind.TEXT, supporting = "Par exemple : 1 comprimé, 500 mg, 2 bouffées"),
            FieldSpec("frequency", "Fréquence", FieldKind.SUGGEST, frequencies),
            FieldSpec("route", "Voie", FieldKind.SUGGEST, routes),
            FieldSpec("endDate", "Date de fin", FieldKind.DATE),
            FieldSpec("times", "Heures de prise", FieldKind.TIMES, supporting = "Par exemple 8:00 et 20:00"),
            FieldSpec("reminder", "Rappel quotidien", FieldKind.CHOICE, reminderModes, "off"),
            FieldSpec(Reminders.SINCE, "Rappel depuis", FieldKind.HIDDEN),
        )
        Category.PRESCRIPTION -> emptyList() // lines are edited as PrescriptionLine, see Prescriptions
        Category.ALLERGY -> listOf(
            FieldSpec("allergyType", "Nature", FieldKind.CHOICE, allergyTypes, "allergy"),
            FieldSpec("allergyCategory", "Type d'allergène", FieldKind.CHOICE, allergyCategories),
            FieldSpec("reaction", "Réaction", FieldKind.TEXT, supporting = "Par exemple : urticaire, gonflement, troubles digestifs"),
            FieldSpec("criticality", "Gravité", FieldKind.CHOICE, criticalities, "unable-to-assess"),
            FieldSpec("clinicalStatus", "Statut", FieldKind.CHOICE, allergyStatuses, "active"),
            FieldSpec("verification", "Diagnostic", FieldKind.CHOICE, verifications, "unconfirmed"),
        )
        Category.VACCINE -> listOf(
            FieldSpec("doseNumber", "Dose", FieldKind.SUGGEST, doseNumbers),
            FieldSpec("lot", "Numéro de lot", FieldKind.TEXT, supporting = "Inscrit sur l'étiquette collée dans le carnet de vaccination"),
            FieldSpec("nextDose", "Prochain rappel", FieldKind.DATE, supporting = "Facultatif : une notification discrète vous le rappellera"),
        )
        Category.CONDITION -> listOf(
            FieldSpec("conditionKind", "Nature", FieldKind.CHOICE, conditionKinds, "disease"),
            FieldSpec("clinicalStatus", "Statut", FieldKind.CHOICE, conditionStatuses, "active"),
            FieldSpec("endDate", "Date de fin ou de guérison", FieldKind.DATE),
            // A followed pregnancy (see [Pregnancy]): set by its own form and page, never by the antecedent form.
            FieldSpec(Pregnancy.START, "Début de grossesse", FieldKind.HIDDEN),
            FieldSpec(Pregnancy.BASIS, "Date connue", FieldKind.HIDDEN),
            FieldSpec(Pregnancy.BABIES, "Nombre de bébés", FieldKind.HIDDEN),
            FieldSpec(Pregnancy.STEPS, "Étapes du suivi", FieldKind.HIDDEN),
            FieldSpec(Pregnancy.OUTCOME, "Issue", FieldKind.HIDDEN),
        )
        Category.FAMILY -> listOf(
            FieldSpec("relationship", "Membre de la famille", FieldKind.CHOICE, familyMembers),
            FieldSpec("onsetAge", "Âge au moment du diagnostic (facultatif)", FieldKind.TEXT, supporting = "Même approximatif : un soignant s'en sert pour évaluer un risque."),
            FieldSpec("deceased", "Décédé(e) de cette maladie", FieldKind.CHOICE, yesNo, "no"),
        )
        Category.MOOD -> moodFactors.map { FieldSpec(it.code, it.label, FieldKind.SCALE) }
        Category.INTAKE -> listOf(
            FieldSpec("dose", "Dose", FieldKind.TEXT, supporting = "Par exemple : 1 comprimé, 500 mg, 2 bouffées"),
            FieldSpec("intakeStatus", "Statut", FieldKind.CHOICE, intakeStatuses, "completed"),
            FieldSpec("treatment", "Traitement", FieldKind.HIDDEN),
            FieldSpec("scheduled", "Heure prévue", FieldKind.HIDDEN),
        )
        else -> emptyList()
    }

    /** Suggestions for the title field, when the title itself names something from a list. */
    fun titleSuggestions(category: Category): List<String> = when (category) {
        Category.VACCINE -> vaccines.map { it.label }
        Category.LAB -> listOf("Bilan sanguin", "Bilan annuel", "Bilan de contrôle", "Analyse d'urine", "Sérologie") + panels.map { it.label }
        Category.EXAM -> examTypes.map { it.label }
        else -> emptyList()
    }
}

private val frenchDay = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.FRENCH)
private val frenchMonth = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.FRENCH)
/** « 16 déc. 2026 », « 1er janv. 2019 », « décembre 2026 »: a stored day or month as it is read; anything else is left as written. */
fun frenchDate(value: String): String = runCatching {
    when (value.length) {
        10 -> java.time.LocalDate.parse(value).let { d -> d.format(frenchDay).let { if (d.dayOfMonth == 1) "1er" + it.drop(1) else it } }
        7 -> java.time.YearMonth.parse(value).format(frenchMonth)
        else -> value
    }
}.getOrDefault(value)
