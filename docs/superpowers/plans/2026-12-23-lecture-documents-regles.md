# Lecture de documents, plan 1 : règles et banc d'essai (module `core`)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** À partir des lignes de texte qu'un OCR a lues sur un bilan ou une ordonnance, produire une fiche proposée (date, soignant, résultats ou médicaments) où chaque champ porte son extrait et son doute, et mesurer la justesse de ces règles sur un jeu de documents fictifs.

**Architecture:** Tout vit dans le module JVM `core`, paquet `fr.carnetsante.core`, sans Android ni réseau. L'OCR est hors de ce plan : les règles reçoivent un `ReadDocument` (lignes de texte avec position et confiance) et rendent un `DocumentProposal`. Un banc d'essai rejoue des sorties d'OCR enregistrées et vérifie les seuils de la spécification.

**Tech Stack:** Kotlin JVM 17, kotlinx-serialization-json (déjà présent), JUnit 4 + kotlin-test (déjà présents). Aucune nouvelle dépendance dans `core`. Scripts du banc en Python 3 (PaddleOCR, hors build Gradle).

**Spec:** `docs/superpowers/specs/2026-12-23-lecture-documents-design.md`

Ce plan couvre l'étape 0 de la spécification (banc d'essai) et la partie « règles » de l'étape 2. Deux autres plans suivront, parce qu'ils dépendent de choses qui n'existent pas encore :

- **Plan 2, lecture dans l'app** (OCR PP-OCRv6 sur ONNX Runtime, « Scanner un document », fiche remplie). Il attend les planches de la maquette validées et les mesures de ce plan.
- **Plan 3, lecture avancée** (llama.cpp, consentement, téléchargement). Il attend le choix du modèle, fait sur le jeu de documents de ce plan.

## Global Constraints

- Aucune donnée de santé réelle : tous les documents, noms et valeurs des tests et du banc sont fictifs. Aucun nom d'hôte interne, aucun prénom du mainteneur.
- Aucune nouvelle dépendance, permission ni accès réseau dans `core` ni dans `app`.
- Les chiffres viennent du document : une valeur proposée est toujours une suite de caractères présente dans le texte lu (après normalisation de la virgule), jamais calculée.
- Une proposition sans preuve n'existe pas : tout `Proposed` porte un `Evidence` dont `quote` est un extrait exact d'une ligne lue.
- Seuils de la spécification, à reprendre tels quels : au moins 95 % des valeurs de bilan proposées sont justes ; aucune valeur fausse sans la marque « à vérifier » ; au plus 15 % des champs proposés marqués « à vérifier » ; au moins 80 % des médicaments proposés avec le bon nom ; 97 % de caractères justes pour l'OCR en français imprimé.
- Texte en français dans les commentaires de test et les messages ; identifiants de code en anglais, comme le reste de `core`.
- Commits au format du dépôt : `type(portée): résumé` en français, portée `lecture`.
- Vérification : `./gradlew :core:test --tests '<classe>'`. Si l'environnement ne joint pas Google Maven, pousser la branche et lire le job `build` de la PR.
- Ne rien changer à l'interface : ce plan ne touche ni `app/`, ni la maquette.

## Review Focus

1. **Colonne « Antériorités ».** Beaucoup de bilans français impriment le résultat précédent et sa date à droite. Cette colonne ne doit devenir ni la valeur, ni les valeurs de référence. Test dans la tâche 3.
2. **Page de travers ou photo inclinée.** Le nom de l'analyse et sa valeur n'ont pas exactement la même hauteur. Le regroupement en rangées doit tenir une pente de 2 % de la hauteur de page sur la largeur. Test dans la tâche 1.
3. **Bilan sur deux colonnes.** Deux analyses sur la même rangée ne doivent jamais échanger leurs valeurs : deux résultats justes, ou rien. Test dans la tâche 3.
4. **Plusieurs dates sur la page.** Date de naissance, date d'édition, date de prélèvement : la date proposée est celle du prélèvement ou de la prescription ; sans libellé, elle est marquée « à vérifier » ; une date de naissance n'est jamais proposée. Test dans la tâche 2.
5. **Texte vide ou illisible.** Manuscrit, photo floue, zéro ligne : le résultat est un `DocumentProposal` de type `OTHER`, vide, sans exception. Test dans la tâche 7.

---

## Structure des fichiers

Tous sous `core/src/main/kotlin/fr/carnetsante/core/` :

| Fichier | Rôle |
| --- | --- |
| `Reading.kt` | Types (`Box`, `ReadLine`, `ReadDocument`, `Evidence`, `Proposed`, `DocumentProposal`…) et `ReadingLayout` (regroupement en rangées) |
| `ReadingHeader.kt` | Type de document, date, soignant ou laboratoire |
| `LabReading.kt` | Lignes de résultats d'un bilan |
| `MedicationNames.kt` | Liste des noms de médicaments français et rapprochement |
| `PosologyReading.kt` | Grammaire des posologies courantes |
| `PrescriptionReading.kt` | Lignes d'une ordonnance |
| `DocumentReader.kt` | Point d'entrée : `ReadDocument` → `DocumentProposal` → `ClinicalInput` |

Ressource : `core/src/main/resources/medicaments-fr.txt`. Tests : un fichier `…Test.kt` par fichier, sous `core/src/test/kotlin/fr/carnetsante/core/`. Banc : `core/src/test/resources/reading/*.json`, `scripts/reading-bench/`, `docs/lecture-banc.md`.

---

### Task 1: Types et regroupement en rangées

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/Reading.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ReadingLayoutTest.kt`

**Interfaces:**
- Consumes: rien.
- Produces:

```kotlin
/** Rectangle sur la page, en fractions de sa largeur et de sa hauteur (0.0 à 1.0), origine en haut à gauche. */
@Serializable data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val middle: Double get() = (top + bottom) / 2
    val height: Double get() = bottom - top
}
/** Un segment de texte lu par l'OCR : un mot, une cellule ou une ligne entière. [page] commence à 1. */
@Serializable data class ReadLine(val page: Int, val text: String, val box: Box, val confidence: Double)
@Serializable data class ReadDocument(val pages: Int, val lines: List<ReadLine>)
/** Une rangée visuelle : les segments de même hauteur, de gauche à droite. */
data class ReadRow(val page: Int, val cells: List<ReadLine>) {
    val text: String get() = cells.joinToString(" ") { it.text }
    val confidence: Double get() = cells.minOf { it.confidence }
}
/** D'où vient une proposition. [doubt] = « à vérifier ». [box] est nul quand l'extrait couvre plusieurs segments. */
data class Evidence(val page: Int, val quote: String, val box: Box?, val doubt: Boolean = false)
data class Proposed<T>(val value: T, val evidence: Evidence)
enum class ReadKind { LAB, PRESCRIPTION, OTHER }
data class DocumentProposal(
    val kind: ReadKind,
    val date: Proposed<String>? = null,            // AAAA-MM-JJ
    val practitioner: Proposed<String>? = null,
    val results: List<Proposed<ResultInput>> = emptyList(),
    val lines: List<Proposed<PrescriptionLine>> = emptyList(),
    val unread: List<ReadRow> = emptyList(),       // rangées du corps que les règles n'ont pas rangées
) {
    val proposedCount: Int   // date + soignant + résultats + lignes présents
    val doubtCount: Int      // ceux dont evidence.doubt est vrai
}
object ReadingLayout {
    const val CONFIDENCE_FLOOR = 0.90   // sous ce score, le champ est « à vérifier »
    fun rows(document: ReadDocument): List<ReadRow>
}
```

- [ ] **Step 1: Écrire les tests qui échouent**

```kotlin
class ReadingLayoutTest {
    private fun line(text: String, left: Double, top: Double, page: Int = 1, right: Double = left + 0.1, conf: Double = 0.99) =
        ReadLine(page, text, Box(left, top, right, top + 0.012), conf)

    @Test fun cellsOfTheSameHeightMakeOneRowLeftToRight() {
        val rows = ReadingLayout.rows(ReadDocument(1, listOf(line("13,8", 0.45, 0.300), line("Hémoglobine", 0.08, 0.301), line("g/dL", 0.60, 0.300), line("Plaquettes", 0.08, 0.330))))
        assertEquals(listOf("Hémoglobine 13,8 g/dL", "Plaquettes"), rows.map { it.text })
    }
    @Test fun aSlightSlopeKeepsTheRow() {   // Review Focus 2 : 2 % de pente sur la largeur
        val rows = ReadingLayout.rows(ReadDocument(1, listOf(line("Ferritine", 0.08, 0.400), line("38", 0.45, 0.408), line("µg/L", 0.60, 0.411), line("30 - 400", 0.80, 0.415))))
        assertEquals(listOf("Ferritine 38 µg/L 30 - 400"), rows.map { it.text })
    }
    @Test fun pagesNeverMix() {
        val rows = ReadingLayout.rows(ReadDocument(2, listOf(line("A", 0.1, 0.3, page = 2), line("B", 0.1, 0.3, page = 1))))
        assertEquals(listOf(1 to "B", 2 to "A"), rows.map { it.page to it.text })
    }
    @Test fun rowConfidenceIsItsWeakestCell() {
        assertEquals(0.71, ReadingLayout.rows(ReadDocument(1, listOf(line("TSH", 0.08, 0.3), line("2,1", 0.45, 0.3, conf = 0.71)))).single().confidence)
    }
    @Test fun countsFollowEvidence() {
        val ok = Evidence(1, "x", null); val doubt = Evidence(1, "y", null, doubt = true)
        val p = DocumentProposal(ReadKind.LAB, date = Proposed("2026-11-12", ok), results = listOf(Proposed(ResultInput("TSH", "2,1"), doubt)))
        assertEquals(2, p.proposedCount); assertEquals(1, p.doubtCount)
    }
}
```

- [ ] **Step 2: Lancer et constater l'échec**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.ReadingLayoutTest'`
Expected: FAIL, `Unresolved reference: ReadingLayout`

- [ ] **Step 3: Écrire `Reading.kt`**

`rows` : par page, trier les segments de gauche à droite, puis rattacher chaque segment à la rangée dont le **dernier** segment (le plus à droite déjà placé) a un milieu vertical distant de moins de 0,75 fois la hauteur du segment ; sinon ouvrir une rangée. Comparer au voisin de gauche, et non à la moyenne de la rangée, est ce qui fait tenir la pente. Rangées rendues de haut en bas, pages dans l'ordre.

- [ ] **Step 4: Lancer et constater le succès**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.ReadingLayoutTest'`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add core/src/main/kotlin/fr/carnetsante/core/Reading.kt core/src/test/kotlin/fr/carnetsante/core/ReadingLayoutTest.kt
git commit -m "feat(lecture): types de lecture et regroupement en rangées"
```

---

### Task 2: Type de document, date, soignant

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ReadingHeader.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ReadingHeaderTest.kt`

**Interfaces:**
- Consumes: `ReadRow`, `Evidence`, `Proposed`, `ReadKind` (tâche 1) ; `Vocabulary.key(text)`, `Directory.key(name)`, `Directory.practitionerNames(snapshot, profileId)` (existants).
- Produces:

```kotlin
object ReadingHeader {
    fun kind(rows: List<ReadRow>): ReadKind
    /** [today] borne les dates : aucune date future n'est proposée. */
    fun date(rows: List<ReadRow>, kind: ReadKind, today: LocalDate): Proposed<String>?
    /** [known] : noms du répertoire du profil. Pour un bilan, le laboratoire ; pour une ordonnance, le prescripteur. */
    fun practitioner(rows: List<ReadRow>, kind: ReadKind, known: List<String>): Proposed<String>?
}
```

Valeurs fixées :

- `kind` : compter, sur `Vocabulary.key` de chaque rangée, les mots repères. Bilan : `laboratoire`, `biologie`, `prelevement`, `preleve`, `valeurs de reference`, `hematologie`, `biochimie`, `anteriorite`. Ordonnance : `ordonnance`, `prescription`, `rpps`, `renouveler`, `qsp`, `comprime`, `gelule`, `posologie`. Le plus haut score gagne s'il vaut au moins 2 ; égalité ou moins de 2 : `OTHER`.
- Formats de date lus : `12/11/2026`, `12-11-2026`, `12.11.2026`, `12/11/26` (20xx), `12 novembre 2026`, `12 nov. 2026`, `1er mars 2026`.
- Libellés qui désignent la bonne date. Bilan : `preleve le`, `prelevement du`, `date de prelevement`, `prelevement`. Ordonnance : `le` en tête de rangée suivi de la date, `fait le`, `date`, ou `<ville>, le`. Une date précédée de `ne le`, `nee le`, `ne e le`, `date de naissance`, `ddn` n'est jamais proposée. Une date précédée de `edite le`, `imprime le`, `valide le` ne sert qu'en dernier recours.
- Sans libellé : la date la plus récente qui n'est ni future ni de naissance, avec `doubt = true`.
- Soignant : d'abord un nom du répertoire retrouvé dans les 12 premières rangées (comparaison par `Directory.key`), rendu **tel qu'écrit dans le répertoire**. Sinon, ordonnance : la première rangée qui commence par `Dr`, `Docteur`, `Pr` ; bilan : la première rangée contenant `laboratoire`. Un nom hors répertoire est rendu tel que lu, avec `doubt = false` si la confiance de la rangée est d'au moins `CONFIDENCE_FLOOR`.

- [ ] **Step 1: Écrire les tests qui échouent**

```kotlin
class ReadingHeaderTest {
    private fun rows(vararg texts: String, conf: Double = 0.99) = texts.mapIndexed { i, t -> ReadRow(1, listOf(ReadLine(1, t, Box(0.08, 0.05 + i * 0.03, 0.9, 0.062 + i * 0.03), conf))) }
    private val today = LocalDate.parse("2026-12-23")

    @Test fun kindFromLandmarks() {
        assertEquals(ReadKind.LAB, ReadingHeader.kind(rows("Laboratoire du Parc", "Prélevé le 12/11/2026", "Hématologie")))
        assertEquals(ReadKind.PRESCRIPTION, ReadingHeader.kind(rows("Dr Camille Martin", "RPPS 10000000001", "Ordonnance")))
        assertEquals(ReadKind.OTHER, ReadingHeader.kind(rows("Compte rendu de consultation", "Laboratoire")))
        assertEquals(ReadKind.OTHER, ReadingHeader.kind(emptyList()))
    }
    @Test fun samplingDateWinsOverBirthAndPrintDates() {   // Review Focus 4
        val r = rows("Né le 03/02/1988", "Édité le 14/11/2026", "Prélèvement du 12/11/2026 à 08h10")
        val d = ReadingHeader.date(r, ReadKind.LAB, today)!!
        assertEquals("2026-11-12", d.value); assertFalse(d.evidence.doubt); assertEquals("12/11/2026", d.evidence.quote)
    }
    @Test fun unlabelledDateIsDoubtfulAndNeverTheBirthDate() {
        val d = ReadingHeader.date(rows("Mme Léa Fictive, née le 03/02/1988", "Paris 12 novembre 2026"), ReadKind.PRESCRIPTION, today)!!
        assertEquals("2026-11-12", d.value); assertTrue(d.evidence.doubt)
        assertNull(ReadingHeader.date(rows("Née le 03/02/1988"), ReadKind.LAB, today))
    }
    @Test fun futureDatesAreIgnored() { assertNull(ReadingHeader.date(rows("Prélevé le 12/01/2027"), ReadKind.LAB, today)) }
    @Test fun writtenMonthsAndShortYears() {
        assertEquals("2026-03-01", ReadingHeader.date(rows("Fait le 1er mars 2026"), ReadKind.PRESCRIPTION, today)!!.value)
        assertEquals("2026-11-12", ReadingHeader.date(rows("Prélevé le 12.11.26"), ReadKind.LAB, today)!!.value)
    }
    @Test fun knownPractitionerKeepsTheDirectorySpelling() {
        val p = ReadingHeader.practitioner(rows("DOCTEUR CAMILLE MARTIN", "Médecine générale"), ReadKind.PRESCRIPTION, listOf("Dr Camille Martin"))!!
        assertEquals("Dr Camille Martin", p.value); assertEquals("DOCTEUR CAMILLE MARTIN", p.evidence.quote)
    }
    @Test fun unknownPractitionerIsProposedAsRead() {
        assertEquals("Dr Noé Durand", ReadingHeader.practitioner(rows("Dr Noé Durand", "Ordonnance"), ReadKind.PRESCRIPTION, emptyList())!!.value)
        assertEquals("Laboratoire du Parc", ReadingHeader.practitioner(rows("Laboratoire du Parc", "Biologie médicale"), ReadKind.LAB, emptyList())!!.value)
        assertTrue(ReadingHeader.practitioner(rows("Dr Noé Durand", conf = 0.6), ReadKind.PRESCRIPTION, emptyList())!!.evidence.doubt)
    }
}
```

- [ ] **Step 2: Lancer et constater l'échec**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.ReadingHeaderTest'`
Expected: FAIL, `Unresolved reference: ReadingHeader`

- [ ] **Step 3: Écrire `ReadingHeader.kt`** selon les valeurs fixées ci-dessus.

- [ ] **Step 4: Lancer et constater le succès**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.ReadingHeaderTest'`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add core/src/main/kotlin/fr/carnetsante/core/ReadingHeader.kt core/src/test/kotlin/fr/carnetsante/core/ReadingHeaderTest.kt
git commit -m "feat(lecture): type de document, date et soignant"
```

---

### Task 3: Lignes de résultats d'un bilan

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/LabReading.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Vocabulary.kt` (alias d'analyses)
- Test: `core/src/test/kotlin/fr/carnetsante/core/LabReadingTest.kt`

**Interfaces:**
- Consumes: `ReadRow`, `Proposed`, `Evidence`, `ReadingLayout.CONFIDENCE_FLOOR` (tâche 1) ; `Vocabulary.analyte(name)`, `Analyte.units`, `Vocabulary.labUnits`, `ResultInput` (existants).
- Produces:

```kotlin
object LabReading {
    data class Read(val results: List<Proposed<ResultInput>>, val unread: List<ReadRow>)
    fun read(rows: List<ReadRow>): Read
}
```

Règles fixées :

- **Nom** : le plus long préfixe de la rangée (cellule par cellule, puis mot par mot) que `Vocabulary.analyte` reconnaît. Le `ResultInput` porte `name = analyte.label` et `code = analyte.code`.
- **Valeur** : le premier nombre **à droite du nom**. Formats : `13,8`, `13.8` (rendu `13,8`), `1 250` (rendu `1250`), comparateur en tête `<0,5` gardé dans `comparator`. La valeur rendue est la chaîne lue, virgule normalisée.
- **Unité** : le premier jeton après la valeur présent dans `analyte.units`, sinon dans `Vocabulary.labUnits` (comparaison sans casse ni espaces, `ug/L` et `µg/L` équivalents, `10^9/L` équivalent à `G/L`).
- **Valeurs de référence** : après l'unité, `13,0 - 17,0`, `13,0 à 17,0`, `(13,0-17,0)`, `13,0 – 17,0` donnent `low` et `high` ; `< 5` ou `inf. à 5` donnent `high` ; `> 60` ou `sup. à 60` donnent `low`.
- **Antériorités** : si une rangée d'en-tête contient `anteriorite` ou `resultats anterieurs`, la position gauche de cette cellule borne la zone lue : aucune cellule dont le bord gauche est à droite de cette position n'est utilisée. Sans en-tête, tout ce qui suit les valeurs de référence est ignoré, et un nombre suivi d'une date (`12,9 le 03/05/2026`, `12,9 (03/05/26)`) n'est jamais une valeur de référence.
- **Deux colonnes** : si une rangée contient deux noms d'analyses reconnus, elle est coupée au bord gauche du second ; chaque moitié est lue seule.
- **Qualitatif** : une valeur parmi `Vocabulary.qualitativeValues` donne `kind = ResultKind.QUALITATIVE`.
- **« À vérifier »** (`doubt = true`) si l'une de ces conditions est vraie : confiance de la rangée sous `CONFIDENCE_FLOOR` ; unité lue absente de `analyte.units` ; unité absente ; valeur hors de l'intervalle `[low / 10, high × 10]` quand les deux bornes sont lues ; `low` supérieur à `high`.
- **Non rangé** : une rangée du corps qui contient un nombre mais pas d'analyse reconnue va dans `unread`. Les rangées sans nombre (titres, mentions légales) sont ignorées. Une rangée avec un nom reconnu mais sans valeur va dans `unread`.
- `Evidence.quote` = le texte de la rangée (ou de la moitié de rangée), `box` = l'union des cellules utilisées.

Alias à ajouter dans `Vocabulary.analytes` (seulement pour des analyses déjà présentes ; ne pas en créer) : relever dans le jeu de documents de la tâche 8 les libellés non reconnus et les ajouter. Point de départ : `Hémoglobine` ← `Hb` ; `Hématies` ← `GR` ; `Leucocytes` ← `Globules blancs`, `GB` ; `Plaquettes` ← `Thrombocytes` ; `Glycémie à jeun` ← `Glucose à jeun`, `Glycémie` ; `CRP` ← `Protéine C réactive`, `C.R.P.` ; `TSH` ← `T.S.H.`, `TSH ultrasensible` ; `Créatinine` ← `Créatininémie`. Vérifier chaque libellé cible avec `Vocabulary.analyte` avant d'ajouter ; ignorer ceux dont la cible n'existe pas.

- [ ] **Step 1: Écrire les tests qui échouent**

```kotlin
class LabReadingTest {
    private var y = 0.20
    private fun row(vararg cells: Pair<Double, String>, conf: Double = 0.99): ReadRow { y += 0.03
        return ReadRow(1, cells.map { (x, t) -> ReadLine(1, t, Box(x, y, x + 0.10, y + 0.012), conf) }) }
    private fun one(vararg cells: Pair<Double, String>, conf: Double = 0.99) = LabReading.read(listOf(row(*cells, conf = conf)))

    @Test fun aPlainRow() {
        val r = one(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", 0.72 to "13,0 - 17,0").results.single()
        assertEquals(ResultInput("Hémoglobine", "13,8", "g/dL", low = "13,0", high = "17,0", code = "718-7"), r.value)
        assertFalse(r.evidence.doubt); assertEquals("Hémoglobine 13,8 g/dL 13,0 - 17,0", r.evidence.quote)
    }
    @Test fun oneCellRowAndDotDecimal() {
        val r = one(0.08 to "Hémoglobine 13.8 g/dL (13,0-17,0)").results.single().value
        assertEquals("13,8", r.value); assertEquals("13,0", r.low); assertEquals("17,0", r.high)
    }
    @Test fun aliasesAndComparators() {
        assertEquals("Hématies", one(0.08 to "Globules rouges", 0.45 to "4,85", 0.58 to "T/L").results.single().value.name)
        val r = one(0.08 to "CRP", 0.45 to "<0,5", 0.58 to "mg/L", 0.72 to "< 5").results.single().value
        assertEquals("<", r.comparator); assertEquals("0,5", r.value); assertEquals("", r.low); assertEquals("5", r.high)
    }
    @Test fun previousResultsColumnIsNeverRead() {   // Review Focus 1
        val head = row(0.08 to "Analyse", 0.45 to "Résultat", 0.72 to "Valeurs de référence", 0.86 to "Antériorités")
        val r = LabReading.read(listOf(head, row(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", 0.72 to "13,0 - 17,0", 0.86 to "12,9"))).results.single().value
        assertEquals("13,8", r.value); assertEquals("17,0", r.high)
        val bare = one(0.08 to "Ferritine", 0.45 to "38", 0.58 to "µg/L", 0.72 to "12,9 le 03/05/2026").results.single().value
        assertEquals("", bare.low); assertEquals("", bare.high)
    }
    @Test fun twoAnalytesOnARowNeverSwapValues() {   // Review Focus 3
        val r = one(0.05 to "Hémoglobine", 0.22 to "13,8", 0.30 to "g/dL", 0.52 to "Hématocrite", 0.70 to "41", 0.78 to "%").results.map { it.value.name to it.value.value }
        assertEquals(listOf("Hémoglobine" to "13,8", "Hématocrite" to "41"), r)
    }
    @Test fun doubtRules() {
        assertTrue(one(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", conf = 0.80).results.single().evidence.doubt)          // confiance
        assertTrue(one(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "mmol/L").results.single().evidence.doubt)                    // unité inattendue
        assertTrue(one(0.08 to "Hémoglobine", 0.45 to "13,8").results.single().evidence.doubt)                                      // unité absente
        assertTrue(one(0.08 to "Hémoglobine", 0.45 to "1380", 0.58 to "g/dL", 0.72 to "13,0 - 17,0").results.single().evidence.doubt) // implausible
    }
    @Test fun unknownAndValuelessRowsAreKeptAside() {
        val read = LabReading.read(listOf(row(0.08 to "Analyse inconnue XYZ", 0.45 to "12", 0.58 to "UI/L"), row(0.08 to "Hémoglobine"), row(0.08 to "Biologiste responsable : Dr Fictif")))
        assertTrue(read.results.isEmpty()); assertEquals(2, read.unread.size)
    }
    @Test fun qualitativeValue() {
        val r = one(0.08 to "CRP", 0.45 to "Négatif").results.single().value
        assertEquals(ResultKind.QUALITATIVE, r.kind); assertEquals("Négatif", r.value)
    }
    @Test fun valueIsAlwaysTextFromTheRow() {
        val r = one(0.08 to "Plaquettes", 0.45 to "1 250", 0.58 to "G/L").results.single()
        assertEquals("1250", r.value.value); assertTrue(r.evidence.quote.contains("1 250"))
    }
}
```

- [ ] **Step 2: Lancer et constater l'échec**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.LabReadingTest'`
Expected: FAIL, `Unresolved reference: LabReading`

- [ ] **Step 3: Écrire `LabReading.kt`** et ajouter les alias dans `Vocabulary.kt`.

- [ ] **Step 4: Lancer et constater le succès**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.LabReadingTest' --tests 'fr.carnetsante.core.ClinicalTest'`
Expected: PASS (`ClinicalTest` vérifie que les alias n'ont rien cassé)

- [ ] **Step 5: Commit**

```bash
git add core/src/main/kotlin/fr/carnetsante/core/LabReading.kt core/src/main/kotlin/fr/carnetsante/core/Vocabulary.kt core/src/test/kotlin/fr/carnetsante/core/LabReadingTest.kt
git commit -m "feat(lecture): lignes de résultats d'un bilan"
```

---

### Task 4: Noms de médicaments français

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/MedicationNames.kt`
- Create: `core/src/main/resources/medicaments-fr.txt`
- Create: `scripts/reading-bench/bdpm_names.py`
- Test: `core/src/test/kotlin/fr/carnetsante/core/MedicationNamesTest.kt`

**Interfaces:**
- Consumes: `Vocabulary.key(text)`.
- Produces:

```kotlin
object MedicationNames {
    /** [name] tel qu'à afficher (« Doliprane »), [words] = nombre de mots du texte consommés, [exact] faux si rapproché à une faute près. */
    data class Match(val name: String, val words: Int, val exact: Boolean)
    /** Cherche un nom de médicament au début de [text]. [known] (répertoire du profil) passe avant la liste embarquée. */
    fun atStart(text: String, known: List<String> = emptyList()): Match?
    val source: String   // première ligne de commentaire du fichier, pour l'écran des licences
}
```

Format de `medicaments-fr.txt` : UTF-8, première ligne `# Source : Base de données publique des médicaments, https://base-donnees-publique.medicaments.gouv.fr, mise à jour du AAAA-MM-JJ`, puis un nom par ligne, trié, sans doublon. Un nom est le début de la dénomination de la spécialité (colonne 2 de `CIS_bdpm.txt`, encodage ISO-8859-1, séparateur tabulation), coupé avant le premier chiffre ou la première virgule, en capitale initiale par mot (`DOLIPRANE 1000 mg, comprimé` → `Doliprane` ; `PARACETAMOL BIOGARAN 1 g, comprimé` → `Paracetamol Biogaran`). Ajouter aussi le premier mot seul quand le nom en a plusieurs (`Paracetamol`). Écarter les noms de moins de 4 lettres. Ne pas modifier les données au-delà de cette coupe (condition de la licence).

`bdpm_names.py <CIS_bdpm.txt> <date AAAA-MM-JJ>` écrit le fichier sur la sortie standard. Le fichier `CIS_bdpm.txt` se télécharge à la main depuis la page « Téléchargement » du site ; il n'est pas versionné. **Si le site est injoignable depuis l'environnement d'exécution**, écrire le script et son test, livrer un `medicaments-fr.txt` de 30 noms courants avec la date `0000-00-00` dans l'en-tête, et le signaler dans la PR : le mainteneur lancera le script.

Rapprochement : comparer par `Vocabulary.key`, le plus long nom d'abord (jusqu'à 4 mots). À défaut de correspondance exacte, accepter une distance d'édition de 1 sur le premier mot s'il fait au moins 7 lettres (`exact = false`). `known` est essayé en premier et rend l'orthographe du répertoire.

- [ ] **Step 1: Écrire les tests qui échouent**

```kotlin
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
```

- [ ] **Step 2: Lancer et constater l'échec**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.MedicationNamesTest'`
Expected: FAIL, `Unresolved reference: MedicationNames`

- [ ] **Step 3: Écrire `bdpm_names.py`, produire `medicaments-fr.txt`, écrire `MedicationNames.kt`** (liste chargée une fois, paresseusement, indexée par clé du premier mot).

- [ ] **Step 4: Lancer et constater le succès**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.MedicationNamesTest'`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add core/src/main/kotlin/fr/carnetsante/core/MedicationNames.kt core/src/main/resources/medicaments-fr.txt scripts/reading-bench/bdpm_names.py core/src/test/kotlin/fr/carnetsante/core/MedicationNamesTest.kt
git commit -m "feat(lecture): noms de médicaments français (BDPM)"
```

---

### Task 5: Grammaire des posologies

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/PosologyReading.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/PosologyReadingTest.kt`

**Interfaces:**
- Consumes: `Vocabulary.key`, `Vocabulary.frequencies` (existants).
- Produces:

```kotlin
object PosologyReading {
    /** Ce qui a été compris de [text]. Les champs non compris restent vides ; [rest] garde le texte non rangé. */
    data class Posology(val dose: String = "", val frequency: String = "", val duration: String = "", val renewals: Int = 0, val rest: String = "") {
        val understood: Boolean get() = dose.isNotEmpty() && (frequency.isNotEmpty() || duration.isNotEmpty())
    }
    fun parse(text: String): Posology
}
```

Règles fixées :

- **Dose** : nombre (`1`, `2`, `1/2`, `½`, `0,5`, `un`, `une`, `deux`, `trois`) suivi d'une forme. Formes et abréviations, rendues en toutes lettres et accordées : `comprimé` (`cp`, `cpr`, `comp`), `gélule` (`gél`, `gel`), `sachet`, `goutte` (`gte`, `gttes`), `bouffée`, `cuillère à café` (`cac`, `c. à c.`), `cuillère à soupe` (`cas`), `ampoule` (`amp`), `suppositoire` (`suppo`), `application`, `mL`, `injection`. `1 cp` → `1 comprimé`, `2 gel` → `2 gélules`.
- **Fréquence** : rendre le libellé exact de `Vocabulary.frequencies` quand le sens correspond (`matin et soir`, `2 fois par jour matin et soir` → `Matin et soir` ; `le matin`, `au réveil` → `Le matin` ; `midi` → `Le midi` ; `le soir` → `Le soir` ; `au coucher` → `Au coucher` ; `1/j`, `1 par jour`, `1x/j` → `1 fois par jour` ; `3 fois par jour`, `3/j`, `3x/j`, `matin midi et soir` → `3 fois par jour` ; `4 fois par jour` ; `1 jour sur 2` ; `1 fois par semaine` ; `1 fois par mois` ; `si besoin`, `si douleur`, `en cas de …` → `Si besoin`). Sinon, une fréquence reconnue mais hors liste est rendue en clair, capitale initiale : `toutes les 8 heures` → `Toutes les 8 heures`.
- **Durée** : `pendant 7 jours`, `7 j`, `durant 1 mois`, `QSP 3 mois`, `pour 6 semaines` → `7 jours`, `1 mois`, `3 mois`, `6 semaines`.
- **Renouvellements** : `à renouveler 2 fois`, `AR 2`, `renouvelable 2 fois`, `R x2` → `2`. `à renouveler` seul → `1`. `ne pas renouveler`, `NR` → `0`.
- **Reste** : ce qui n'a été rangé nulle part, espaces normalisés (`maximum 3 par jour`, `à jeun`).
- Rien n'est deviné : un texte sans dose reconnue rend `Posology(rest = texte)`.

- [ ] **Step 1: Écrire les tests qui échouent**

```kotlin
class PosologyReadingTest {
    private fun p(t: String) = PosologyReading.parse(t)
    @Test fun commonForms() {
        assertEquals(PosologyReading.Posology("1 comprimé", "Matin et soir", "7 jours"), p("1 comprimé matin et soir pendant 7 jours"))
        assertEquals(PosologyReading.Posology("2 gélules", "3 fois par jour", "5 jours"), p("2 gél 3 fois par jour pendant 5 jours"))
        assertEquals(PosologyReading.Posology("1 comprimé", "Le soir", "1 mois"), p("1 cp le soir, 1 mois"))
        assertEquals(PosologyReading.Posology("1/2 comprimé", "Le matin", "3 mois", 2, "à jeun"), p("1/2 cp le matin à jeun QSP 3 mois à renouveler 2 fois"))
        assertEquals(PosologyReading.Posology("1 comprimé", "1 fois par jour", "3 mois", 1), p("Un comprimé 1x/j QSP 3 mois AR 1"))
    }
    @Test fun asNeededKeepsTheLimitAside() {
        assertEquals(PosologyReading.Posology("1 sachet", "Si besoin", rest = "maximum 3 par jour"), p("1 sachet si besoin, maximum 3 par jour"))
    }
    @Test fun aPaceOutsideTheListIsKeptInWords() { assertEquals("Toutes les 8 heures", p("1 gélule toutes les 8 heures pendant 6 jours").frequency) }
    @Test fun nothingIsGuessed() {
        val x = p("selon schéma remis au patient")
        assertFalse(x.understood); assertEquals("selon schéma remis au patient", x.rest); assertEquals("", x.dose)
        assertEquals(PosologyReading.Posology(), p(""))
    }
    @Test fun frequenciesComeFromTheVocabulary() {
        val known = Vocabulary.frequencies.map { it.code }
        listOf("1 cp matin et soir", "1 cp le matin", "1 cp au coucher", "1 cp 3/j", "1 cp 1 jour sur 2", "1 cp si douleur").forEach { assertTrue(p(it).frequency in known, it) }
    }
    @Test fun understoodNeedsADoseAndAPaceOrDuration() {
        assertTrue(p("1 cp le soir").understood); assertTrue(p("1 cp pendant 7 jours").understood); assertFalse(p("1 cp").understood)
    }
}
```

- [ ] **Step 2: Lancer et constater l'échec**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.PosologyReadingTest'`
Expected: FAIL, `Unresolved reference: PosologyReading`

- [ ] **Step 3: Écrire `PosologyReading.kt`** : travailler sur `Vocabulary.key(text)` pour reconnaître, retirer chaque morceau reconnu, puis reconstruire `rest` à partir du texte d'origine.

- [ ] **Step 4: Lancer et constater le succès**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.PosologyReadingTest'`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add core/src/main/kotlin/fr/carnetsante/core/PosologyReading.kt core/src/test/kotlin/fr/carnetsante/core/PosologyReadingTest.kt
git commit -m "feat(lecture): grammaire des posologies courantes"
```

---

### Task 6: Lignes d'une ordonnance

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/PrescriptionReading.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/PrescriptionReadingTest.kt`

**Interfaces:**
- Consumes: `ReadRow`, `Proposed`, `Evidence`, `ReadingLayout.CONFIDENCE_FLOOR` (tâche 1) ; `MedicationNames.atStart(text, known): Match?` (tâche 4) ; `PosologyReading.parse(text): Posology` (tâche 5) ; `PrescriptionLine` (existant).
- Produces:

```kotlin
object PrescriptionReading {
    data class Read(val lines: List<Proposed<PrescriptionLine>>, val unread: List<ReadRow>)
    /** [known] : noms de médicaments du répertoire du profil. */
    fun read(rows: List<ReadRow>, known: List<String>): Read
}
```

Règles fixées :

- Une **ligne de médicament commence** à une rangée où `MedicationNames.atStart` répond (après retrait d'une puce ou d'un numéro en tête : `-`, `•`, `1)`, `1.`, `1/`). Le nom proposé est `match.name` suivi du dosage qui le suit immédiatement, s'il y en a un (`\d+([.,]\d+)? ?(mg|g|µg|mcg|mL|UI|%)`, y compris `500 mg/5 mL`) : `Doliprane 1000 mg`. Si le nom vient de `known` et contient déjà le dosage, ne pas le répéter.
- La **forme** qui suit le dosage sur la rangée du nom est ignorée : `cp`, `cpr`, `comprimé(s)`, `gél`, `gélule(s)`, `sachet(s)`, `sécable`, `séc`, `pelliculé`, `LP`, `sol buv`, `boîte de N`, ainsi qu'un `:` de séparation.
- La **posologie** est le reste de cette rangée plus les rangées suivantes, jusqu'à la prochaine ligne de médicament ou jusqu'à une rangée de fin (`signature`, `rpps`, `membre d une association`, `en cas d urgence`) ; au plus 3 rangées. Le tout passe par `PosologyReading.parse`.
- `PrescriptionLine(medication, dose, frequency, duration, renewals, instructions = rest)`.
- **Médicament inconnu** : une rangée du corps, avant toute rangée de fin, qui contient un dosage mais aucun nom connu, est proposée avec comme nom le texte avant le dosage plus le dosage, et `doubt = true`.
- **« À vérifier »** : confiance d'une rangée utilisée sous `CONFIDENCE_FLOOR` ; nom rapproché à une faute près (`exact = false`) ; médicament inconnu. Une posologie non comprise ne met **pas** la ligne en doute : les champs restent vides, le texte va dans `instructions`.
- Le **corps** commence après la dernière rangée d'en-tête parmi les 12 premières (`ordonnance`, `rpps`, date, `ne le`, `nee le`, nom du patient précédé de `m`, `mme`, `enfant`). Les rangées du corps non rangées vont dans `unread`.
- `Evidence.quote` = texte des rangées utilisées, joint par un espace ; `box` = celle de la première rangée ; `page` = celle de la première rangée.

- [ ] **Step 1: Écrire les tests qui échouent**

```kotlin
class PrescriptionReadingTest {
    private fun rows(vararg texts: String, conf: Double = 0.99) = texts.mapIndexed { i, t -> ReadRow(1, listOf(ReadLine(1, t, Box(0.08, 0.05 + i * 0.03, 0.9, 0.062 + i * 0.03), conf))) }
    private val head = arrayOf("Dr Camille Martin", "RPPS 10000000001", "Le 12/11/2026", "Mme Léa Fictive")

    @Test fun twoMedicationsWithTheirOwnRules() {
        val read = PrescriptionReading.read(rows(*head, "DOLIPRANE 1000 mg cp", "1 comprimé matin et soir pendant 7 jours", "- Amoxicilline 500 mg : 2 gél 3 fois par jour pendant 5 jours", "Signature"), emptyList())
        assertEquals(listOf(
            PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Matin et soir", "7 jours"),
            PrescriptionLine("Amoxicilline 500 mg", "2 gélules", "3 fois par jour", "5 jours"),
        ), read.lines.map { it.value })
        assertTrue(read.lines.none { it.evidence.doubt }); assertTrue(read.unread.isEmpty())
        assertEquals("DOLIPRANE 1000 mg cp 1 comprimé matin et soir pendant 7 jours", read.lines[0].evidence.quote)
    }
    @Test fun directorySpellingIsKeptWithoutRepeatingTheStrength() {
        val l = PrescriptionReading.read(rows(*head, "LEVOTHYROX 75 µg", "1 cp le matin à jeun QSP 3 mois AR 2"), listOf("Lévothyrox 75 µg")).lines.single().value
        assertEquals(PrescriptionLine("Lévothyrox 75 µg", "1 comprimé", "Le matin", "3 mois", 2, "à jeun"), l)
    }
    @Test fun aPosologyNotUnderstoodStaysAsText() {
        val l = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg", "selon schéma remis au patient"), emptyList()).lines.single()
        assertEquals(PrescriptionLine("Doliprane 1000 mg", instructions = "selon schéma remis au patient"), l.value); assertFalse(l.evidence.doubt)
    }
    @Test fun unknownMedicationIsProposedWithDoubt() {
        val l = PrescriptionReading.read(rows(*head, "Zyxomab 40 mg : 1 injection 1 fois par semaine"), emptyList()).lines.single()
        assertEquals("Zyxomab 40 mg", l.value.medication); assertEquals("1 fois par semaine", l.value.frequency); assertTrue(l.evidence.doubt)
    }
    @Test fun doubtFromConfidenceOrNearMatch() {
        assertTrue(PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir", conf = 0.7), emptyList()).lines.single().evidence.doubt)
        assertTrue(PrescriptionReading.read(rows(*head, "DOLIPRANF 1000 mg 1 cp le soir"), emptyList()).lines.single().evidence.doubt)
    }
    @Test fun headerAndFooterAreNotMedications() {
        val read = PrescriptionReading.read(rows(*head, "Doliprane 1000 mg 1 cp le soir", "Signature", "Membre d'une association de gestion agréée 500 mg"), emptyList())
        assertEquals(1, read.lines.size)
    }
    @Test fun nothingReadableGivesNothing() { assertEquals(PrescriptionReading.Read(emptyList(), emptyList()), PrescriptionReading.read(emptyList(), emptyList())) }
}
```

- [ ] **Step 2: Lancer et constater l'échec**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.PrescriptionReadingTest'`
Expected: FAIL, `Unresolved reference: PrescriptionReading`

- [ ] **Step 3: Écrire `PrescriptionReading.kt`.** Si « Amoxicilline » ou « Doliprane » manquent du fichier de noms de secours de la tâche 4, les y ajouter.

- [ ] **Step 4: Lancer et constater le succès**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.PrescriptionReadingTest'`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add core/src/main/kotlin/fr/carnetsante/core/PrescriptionReading.kt core/src/test/kotlin/fr/carnetsante/core/PrescriptionReadingTest.kt
git commit -m "feat(lecture): lignes d'une ordonnance"
```

---

### Task 7: Point d'entrée et passage au formulaire

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/DocumentReader.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (retirer `ExtractionProposal` et `LocalDocumentExtractor`, que rien n'utilise)
- Test: `core/src/test/kotlin/fr/carnetsante/core/DocumentReaderTest.kt`

**Interfaces:**
- Consumes: tout ce que produisent les tâches 1 à 6 ; `Directory.practitionerNames(snapshot, profileId)`, `Directory.medicationNames(snapshot, profileId)`, `ClinicalInput`, `Category`, `Snapshot` (existants).
- Produces (ce que le plan 2 appellera depuis l'app) :

```kotlin
object DocumentReader {
    fun read(document: ReadDocument, snapshot: Snapshot, profileId: String, today: LocalDate): DocumentProposal
    /** La fiche à ouvrir, ou null pour un document de type OTHER (écran « Classer le document »). */
    fun input(proposal: DocumentProposal): ClinicalInput?
}
```

- `read` : `ReadingLayout.rows`, puis `ReadingHeader.kind/date/practitioner`, puis `LabReading.read` ou `PrescriptionReading.read` selon le type. Pour `OTHER`, la date et le soignant sont quand même proposés (`ReadingHeader.date(rows, OTHER, today)` cherche tous les libellés) ; `results`, `lines` et `unread` sont vides.
- Un bilan sans aucun résultat, ou une ordonnance sans aucune ligne, est rendu avec le type `OTHER`.
- `input` : `ClinicalInput(Category.LAB, title = "", date, practitioner, results = …)` ou `ClinicalInput(Category.PRESCRIPTION, title = "", date, practitioner, lines = …)` ; date absente → `""`.

- [ ] **Step 1: Écrire les tests qui échouent**

```kotlin
class DocumentReaderTest {
    private val today = LocalDate.parse("2026-12-23")
    private fun doc(vararg rows: List<Pair<Double, String>>) = ReadDocument(1, rows.flatMapIndexed { i, cells -> cells.map { (x, t) -> ReadLine(1, t, Box(x, 0.05 + i * 0.03, x + 0.1, 0.062 + i * 0.03), 0.99) } })
    private fun one(t: String) = listOf(0.08 to t)

    @Test fun aLabReportBecomesALabForm() {
        val p = DocumentReader.read(doc(one("Laboratoire du Parc"), one("Biologie médicale"), one("Prélèvement du 12/11/2026"),
            listOf(0.08 to "Hémoglobine", 0.45 to "13,8", 0.58 to "g/dL", 0.72 to "13,0 - 17,0")), Snapshot(), "p", today)
        assertEquals(ReadKind.LAB, p.kind)
        val input = DocumentReader.input(p)!!
        assertEquals(Category.LAB, input.category); assertEquals("2026-11-12", input.date); assertEquals("Laboratoire du Parc", input.practitioner)
        assertEquals("13,8", input.results.single().value)
        Clinical.create("p", input.copy(title = "Bilan"))   // la fiche proposée est acceptée par le modèle
    }
    @Test fun aPrescriptionBecomesAPrescriptionForm() {
        val p = DocumentReader.read(doc(one("Dr Camille Martin"), one("RPPS 10000000001"), one("Ordonnance"), one("Le 12/11/2026"), one("Doliprane 1000 mg 1 cp matin et soir pendant 7 jours")), Snapshot(), "p", today)
        val input = DocumentReader.input(p)!!
        assertEquals(Category.PRESCRIPTION, input.category); assertEquals("Dr Camille Martin", input.practitioner)
        assertEquals(PrescriptionLine("Doliprane 1000 mg", "1 comprimé", "Matin et soir", "7 jours"), input.lines.single())
        Clinical.create("p", input)
    }
    @Test fun emptyOrUnreadableTextIsAnEmptyOtherDocument() {   // Review Focus 5
        val empty = DocumentReader.read(ReadDocument(1, emptyList()), Snapshot(), "p", today)
        assertEquals(DocumentProposal(ReadKind.OTHER), empty); assertNull(DocumentReader.input(empty))
        val noise = DocumentReader.read(doc(one("~~ lll ///"), one("§§ 0O0 ..")), Snapshot(), "p", today)
        assertEquals(ReadKind.OTHER, noise.kind); assertEquals(0, noise.proposedCount)
    }
    @Test fun aLabReportWithNoReadableResultFallsBackToOther() {
        val p = DocumentReader.read(doc(one("Laboratoire du Parc"), one("Biologie médicale"), one("Prélèvement du 12/11/2026")), Snapshot(), "p", today)
        assertEquals(ReadKind.OTHER, p.kind); assertEquals("2026-11-12", p.date!!.value); assertEquals("Laboratoire du Parc", p.practitioner!!.value)
    }
    @Test fun everyProposalQuotesTheDocument() {
        val d = doc(one("Laboratoire du Parc"), one("Biologie médicale"), one("Prélèvement du 12/11/2026"), listOf(0.08 to "TSH", 0.45 to "2,1", 0.58 to "mUI/L"))
        val all = d.lines.joinToString(" ") { it.text }
        val p = DocumentReader.read(d, Snapshot(), "p", today)
        (listOfNotNull(p.date, p.practitioner) + p.results).forEach { assertTrue(it.evidence.quote.split(' ').all { w -> w in all }, it.evidence.quote) }
    }
}
```

Si `Snapshot()` n'a pas de constructeur sans argument, construire le coffre vide comme le font les autres tests de `core` (voir `DirectoryTest.kt`).

- [ ] **Step 2: Lancer et constater l'échec**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.DocumentReaderTest'`
Expected: FAIL, `Unresolved reference: DocumentReader`

- [ ] **Step 3: Écrire `DocumentReader.kt` et retirer les deux déclarations de `Model.kt`** (lignes « Future local OCR/LLM boundary »). Vérifier avec `git grep -n "LocalDocumentExtractor\|ExtractionProposal"` qu'il ne reste que des mentions dans `docs/`.

- [ ] **Step 4: Lancer toute la suite de `core`**

Run: `./gradlew :core:test`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add core/src/main/kotlin/fr/carnetsante/core/DocumentReader.kt core/src/main/kotlin/fr/carnetsante/core/Model.kt core/src/test/kotlin/fr/carnetsante/core/DocumentReaderTest.kt
git commit -m "feat(lecture): du texte lu à la fiche proposée"
```

---

### Task 8: Jeu de documents fictifs et banc d'essai

**Files:**
- Create: `scripts/reading-bench/make_docs.py`, `scripts/reading-bench/ocr.py`, `scripts/reading-bench/README.md`
- Create: `core/src/test/resources/reading/*.json` (au moins 20 fichiers)
- Create: `core/src/test/kotlin/fr/carnetsante/core/ReadingBenchTest.kt`
- Create: `docs/lecture-banc.md`

**Interfaces:**
- Consumes: `DocumentReader.read`, `ReadDocument` (sérialisable), `DocumentProposal`.
- Produces: le jeu de documents que le plan 3 réutilisera pour choisir le modèle d'IA, et les chiffres qui décident de la suite.

Format d'un fichier du jeu :

```json
{
  "name": "bilan-a-scan",
  "source": "scan",
  "document": { "pages": 1, "lines": [ { "page": 1, "text": "Hémoglobine", "box": { "left": 0.08, "top": 0.31, "right": 0.30, "bottom": 0.322 }, "confidence": 0.99 } ] },
  "truthText": "le texte exact imprimé sur le document, ligne par ligne",
  "expected": {
    "kind": "LAB", "date": "2026-11-12", "practitioner": "Laboratoire du Parc",
    "results": [ { "name": "Hémoglobine", "value": "13,8", "unit": "g/dL", "low": "13,0", "high": "17,0" } ],
    "lines": [ { "medication": "Doliprane 1000 mg", "dose": "1 comprimé", "frequency": "Matin et soir", "duration": "7 jours" } ]
  }
}
```

Le jeu, tout fictif :

- 5 mises en page de bilan (une colonne ; deux colonnes ; avec colonne « Antériorités » ; valeurs de référence entre parenthèses ; deux pages) et 5 mises en page d'ordonnance (une ligne par médicament ; posologie sur la ligne suivante ; liste numérotée ; avec renouvellement ; ordonnance de vétérinaire).
- Chaque mise en page en deux sources : `scan` (PDF rendu à 200 points par pouce, léger bruit, rotation de 0,5°) et `photo` (perspective légère, ombre, rotation de 2°). Soit au moins 20 fichiers.
- `make_docs.py` fabrique les PDF et les images et écrit `truthText` et `expected`. `ocr.py` lance PaddleOCR (PP-OCRv6 small, détection + reconnaissance) et écrit `document`. Les PDF et images ne sont pas versionnés (ils se régénèrent) ; les `.json` le sont. `README.md` donne les deux commandes et les versions de PaddleOCR utilisées.
- **Si PaddleOCR ne peut pas s'installer ou télécharger ses modèles dans l'environnement d'exécution** : écrire les deux scripts, fabriquer à la main 4 fichiers `.json` (un bilan et une ordonnance, en `scan` seulement, `source: "synthetic"`, lignes construites depuis `truthText` avec une confiance de 0,99), abaisser `MIN_FILES` à 4 dans le test, et le dire dans la PR et dans `docs/lecture-banc.md`. Le mainteneur lancera le banc complet sur sa machine.

`ReadingBenchTest` charge tous les fichiers et calcule, sur l'ensemble :

- `valuesRight` = résultats proposés dont nom, valeur et unité sont ceux attendus ÷ résultats proposés ;
- `wrongUnflagged` = nombre de résultats proposés faux (valeur ou unité différente de l'attendu pour ce nom) dont `doubt` est faux ;
- `doubtShare` = `doubtCount` ÷ `proposedCount`, sommés ;
- `medicationsRight` = lignes proposées dont `medication` est attendu ÷ lignes attendues ;
- `posologyRight` = lignes proposées dont médicament, dose, fréquence et durée sont attendus ÷ lignes attendues (mesuré, sans seuil : c'est la référence du plan 3) ;
- `charAccuracy` = 1 − distance d'édition entre le texte lu (rangées jointes) et `truthText`, ÷ longueur de `truthText`, moyenne sur les fichiers `scan` et `photo`.

- [ ] **Step 1: Écrire le test qui échoue**

```kotlin
class ReadingBenchTest {
    companion object { const val MIN_FILES = 20 }
    private val bench = ReadingBench.load()   // classe de test, dans le même fichier : charge /reading/*.json et calcule les six mesures

    @Test fun theSetIsBigEnoughAndFictional() {
        assertTrue(bench.files.size >= MIN_FILES, "${bench.files.size} fichiers")
        assertTrue(bench.files.any { it.expected.kind == ReadKind.LAB } && bench.files.any { it.expected.kind == ReadKind.PRESCRIPTION })
    }
    @Test fun labValuesMeetTheSpec() {
        assertTrue(bench.valuesRight >= 0.95, "valeurs justes : ${bench.valuesRight}")
        assertEquals(0, bench.wrongUnflagged, "valeurs fausses sans « à vérifier »")
    }
    @Test fun doubtStaysRare() { assertTrue(bench.doubtShare <= 0.15, "part « à vérifier » : ${bench.doubtShare}") }
    @Test fun medicationNamesMeetTheSpec() { assertTrue(bench.medicationsRight >= 0.80, "médicaments justes : ${bench.medicationsRight}") }
    @Test fun kindIsRight() { bench.files.forEach { assertEquals(it.expected.kind, it.proposal.kind, it.name) } }
    @Test fun printTheReport() { println(bench.report()) }   // le tableau recopié dans docs/lecture-banc.md
}
```

- [ ] **Step 2: Lancer et constater l'échec**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.ReadingBenchTest'`
Expected: FAIL, `Unresolved reference: ReadingBench`

- [ ] **Step 3: Écrire les scripts, produire le jeu, écrire `ReadingBench`.**

- [ ] **Step 4: Lancer le banc et faire monter les règles jusqu'aux seuils**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.ReadingBenchTest' -i`
Expected: PASS. Quand un seuil n'est pas atteint, corriger les règles des tâches 2 à 6 (alias d'analyses, formes de posologie, repères), **jamais** les valeurs attendues ni les seuils. Chaque correction de règle ajoute son cas au test unitaire de la tâche concernée. Si `charAccuracy` est sous 0,97, ne pas compenser dans les règles : le noter dans le rapport, c'est le signal pour comparer avec Tesseract.

- [ ] **Step 5: Écrire `docs/lecture-banc.md`**

Contenu : la date, les versions (PaddleOCR, modèle), le tableau des six mesures séparées `scan` / `photo` / ensemble, les seuils en regard, la liste des rangées `unread` les plus fréquentes, et une conclusion en trois lignes : l'OCR passe-t-il 97 % en français imprimé ; les règles passent-elles les seuils ; quelle part des posologies reste non comprise (`1 − posologyRight`), qui est ce que l'IA du plan 3 devra gagner (au moins 15 points pour être gardée).

- [ ] **Step 6: Lancer toute la suite et committer**

Run: `./gradlew :core:test`
Expected: PASS

```bash
git add scripts/reading-bench core/src/test/resources/reading core/src/test/kotlin/fr/carnetsante/core/ReadingBenchTest.kt docs/lecture-banc.md core/src/main core/src/test
git commit -m "test(lecture): jeu de documents fictifs et banc d'essai des règles"
```

---

## Après ce plan

- La PR décrit dans « Vérifications » les six mesures du banc et ce qui n'a pas pu tourner dans l'environnement (BDPM, PaddleOCR).
- Le plan 2 s'écrit quand les planches de la maquette sont validées ; il branche un OCR Android sur `DocumentReader.read` et ouvre le formulaire avec `DocumentReader.input`.
- Le plan 3 s'écrit quand `docs/lecture-banc.md` donne la part des posologies non comprises ; il compare les modèles candidats sur ce même jeu.
