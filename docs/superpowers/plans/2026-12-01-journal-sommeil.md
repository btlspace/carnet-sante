# Journal (2/3) : notes de sommeil reliées aux nuits du téléphone — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Noter chaque nuit (qualité de 1 à 5 et commentaire) à côté des données de sommeil lues dans Health Connect (durée, phases), et l'exporter par jour, semaine ou mois.

**Architecture:** Nouvelle catégorie `SLEEP` (une `Observation` « Qualité du sommeil » datée du jour du réveil) ajoutée à `Journal`. Le regroupement des sessions de sommeil en nuits (`core/Sleep.kt`) s'appuie sur la déduplication des périodes déplacée de `HealthData` vers `core/Readings.kt`, pour être partagée par l'écran Mesures et le rapport. `JournalReport`/`JournalExport` reçoivent une section Sommeil ; l'onglet Journal reçoit la carte « Nuit dernière ».

**Tech Stack:** Kotlin 2.1, Compose Material 3, Health Connect `connect-client` 1.1.0 (données déjà synchronisées, aucun appel nouveau), JUnit 4, HAPI FHIR 7.6.1 (tests).

**Spec:** [../specs/2026-12-01-journal-sommeil-humeur-prises-design.md](../specs/2026-12-01-journal-sommeil-humeur-prises-design.md)

**Prérequis :** plan [Journal (1/3) : humeur](2026-12-01-journal-humeur.md) terminé (`Journal`, `Periods`, `JournalReport`, `JournalExport`, `JournalScreen`, `JournalExportDialog`).

## Global Constraints

- Mêmes contraintes globales que le plan 1/3 (base de branche, SDK, aucune dépendance nouvelle, coffre sans migration, CI GitHub pour la vérification, commits en anglais), y compris sa section « Design ».
- Une nuit est rattachée à la **date locale de fin** de la session (le réveil) ; libellé `"Nuit du 30/11 au 01/12"`.
- Sources de nuits : entrées actives du profil dont le type de mesure est `SleepSession` (Health Connect, FHIR ou saisie manuelle), dédupliquées par `Readings.dedupeIntervals`.
- Phases Health Connect (`SleepSessionRecord.STAGE_TYPE_*`) lues dans l'extension `health-connect-record` déjà écrite par `HealthMapper.fromRecord` : `5` profond, `4` léger, `6` paradoxal, `1`/`3`/`7` éveil, `0`/`2` autre.
- Temps de sommeil = temps au lit − minutes d'éveil quand des phases existent, sinon temps au lit.
- Qualité : `1` Très mauvaise, `2` Mauvaise, `3` Moyenne, `4` Bonne, `5` Excellente. Une seule note par nuit et par profil.
- Aucune écriture vers Health Connect ; aucune nouvelle permission.

## Review Focus

1. **Même nuit enregistrée par la montre et le téléphone** : comptée une fois (la plus longue). Testé en tâche 2 (`overlappingSessionsCountOnce`).
2. **Nuit à cheval sur minuit** : rattachée au jour du réveil, pas au jour du coucher. Testé en tâche 2 (`nightBelongsToWakeDate`).
3. **Session sans phases** (saisie manuelle, appli sans phases) : pas de phases inventées, sommeil = temps au lit. Testé en tâche 2 (`sessionWithoutStagesHasNoStages`).
4. **Note sans données de sommeil** (profil non associé) : la note est gardée, affichée et exportée avec sa qualité, sans compter de nuit. Testé en tâche 2 (`noteWithoutSessionIsANightWithoutDuration`) et tâche 3 (`noteOnlyNightsCountQualityNotDuration`).
5. **Profil non associé ou lecture du sommeil désactivée** : l'écran l'explique au lieu d'afficher « 0 min ». Testé en tâche 2 (`sourceExplainsMissingData`).

---

### Task 1: Catégorie « Notes de sommeil » dans le cœur

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (`Category.SLEEP`, après `MOOD`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Vocabulary.kt` (`sleepQualities`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Journal.kt` (`categories`, `create`, `summary`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Clinical.kt` (`when` exhaustif : `Category.SLEEP -> "Observation"`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Fhir.kt` (`category`)
- Modify: `app/src/main/java/fr/carnetsante/ui/Theme.kt` (`SLEEP` → `Hue.VIOLET`, `Icons.Outlined.Bedtime`, « Note de sommeil » : mêmes teinte et icône que la mesure Sommeil de l'écran Mesures)
- Test: `core/src/test/kotlin/fr/carnetsante/core/JournalSleepNoteTest.kt`
- Modify test: `core/src/test/kotlin/fr/carnetsante/core/FhirConformanceTest.kt`

**Interfaces:**
- Consumes: `Journal.create`, `Journal.SYSTEM`, `Journal.level`.
- Produces:
  - `Category.SLEEP` (label `"Notes de sommeil"`) ; `Journal.categories` contient `MOOD` et `SLEEP`.
  - `Vocabulary.sleepQualities: List<Option>` (codes `"1"`…`"5"`).
  - Saisie : `ClinicalInput(Category.SLEEP, "Nuit", "<AAAA-MM-JJ du réveil>", notes = commentaire, value = "1".."5")` ; ressource `Observation` `survey`, code `sleep-quality` « Qualité du sommeil », `effectiveDateTime` = la date, `valueInteger`.
  - `Journal.summary(note) == "Bonne"` pour 4.

- [ ] **Step 1: Write the failing tests**

```kotlin
class JournalSleepNoteTest {
    private fun note(date: String = "2026-12-01", value: String = "4", notes: String = "Réveillé à 4 h") =
        Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", date, notes, value = value))

    @Test fun sleepNoteIsAQualityObservationDatedOnWakeDay() {
        val e = note()
        assertEquals("sleep-quality", Journal.code(e.resource))
        assertEquals("2026-12-01", e.resource.text("effectiveDateTime"))
        assertEquals(4, Journal.level(e)); assertEquals("Bonne", Clinical.summary(e))
        assertEquals("Réveillé à 4 h", e.resource.array("note")[0].jsonObject.text("text"))
    }
    @Test fun sleepNoteNeedsADayAndAQuality() {
        assertFailsWith<IllegalArgumentException> { note(date = "2026-12-01T07:00:00+01:00") }
        assertFailsWith<IllegalArgumentException> { note(date = "2026-12") }
        assertFailsWith<IllegalArgumentException> { note(value = "0") }
    }
    @Test fun importedSleepNoteStaysASleepNote() {
        val r = note().resource
        assertEquals(Category.SLEEP, Fhir.category(r))
    }
}
```

Dans `FhirConformanceTest`, ajouter à `detailed` : `ClinicalInput(Category.SLEEP, "Nuit", "2026-11-17", "Plusieurs réveils", value = "2")`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.JournalSleepNoteTest'`
Expected: FAIL at compilation, `Unresolved reference 'SLEEP'`.

- [ ] **Step 3: Implement**

Dans `Journal.create`, branche `SLEEP` : date de 10 caractères lisible par `LocalDate.parse` (« Indiquez la date du réveil. »), `value` entier de 1 à 5 (« Choisissez la qualité de la nuit. »), `details` ignorés. `Fhir.category` : `Journal.code(r) == "sleep-quality"` → `SLEEP`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core app/src/main/java/fr/carnetsante/ui/Theme.kt
git commit -m "feat: store a sleep quality note per night"
```

---

### Task 2: Nuits de sommeil à partir des sessions

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/Readings.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/HealthData.kt:39-94` (`measureType`, `period`, `dedupeIntervals` délèguent à `Readings`)
- Create: `core/src/main/kotlin/fr/carnetsante/core/Sleep.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/SleepTest.kt`

**Interfaces:**
- Consumes: `measures`, `Snapshot.sync` (`profileId`, `readTypes`), `Category.SLEEP`, `Journal.level`.
- Produces:
  - `object Readings { fun measureType(entry: Entry): String?; fun period(entry: Entry): Pair<Instant, Instant>?; fun dedupeIntervals(entries: List<Entry>): List<Entry> }` — code déplacé tel quel depuis `HealthData` ; `HealthData` garde ses fonctions publiques en délégation d'une ligne (les tests `HealthDataTest` existants restent inchangés et verts).
  - `data class SleepStages(val deep: Long, val light: Long, val rem: Long, val awake: Long, val other: Long)` (minutes)
  - `data class Night(val wakeDate: LocalDate, val sessions: List<Entry>, val inBedMinutes: Long, val asleepMinutes: Long, val stages: SleepStages?, val note: Entry?)`
  - `enum class SleepSource { HEALTH_CONNECT, NOT_READ, OTHER_PROFILE, NOT_LINKED }`
  - `object Sleep { fun stages(entry: Entry): List<Triple<Instant, Instant, Int>>; fun nights(snapshot: Snapshot, profileId: String, from: LocalDate, to: LocalDate, zone: ZoneId): List<Night>; fun night(snapshot: Snapshot, profileId: String, wakeDate: LocalDate, zone: ZoneId): Night?; fun source(snapshot: Snapshot, profileId: String): SleepSource; fun duration(minutes: Long): String }`
  - `nights` : dates de réveil croissantes, nuits sans session mais avec note incluses ; `stages` nul si aucune session de la nuit n'a de phases ; une session sans phases ajoute sa durée à `other` quand une autre en a. `duration(432) == "7 h 12"`, `duration(45) == "45 min"`.
  - `source` : `HEALTH_CONNECT` si `sync.profileId == profileId` et `"SleepSession" in sync.readTypes`, `NOT_READ` si associé sans lecture du sommeil, `OTHER_PROFILE` si un autre profil est associé, `NOT_LINKED` sinon.

- [ ] **Step 1: Write the failing tests**

```kotlin
class SleepTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun d(s: String) = LocalDate.parse(s)
    private fun session(start: String, minutes: Int, source: Source = Source.HEALTH_CONNECT, app: String = "montre", profileId: String = "p1") =
        Clinical.create(profileId, ClinicalInput(Category.ACTIVITY, "Sommeil", start, measure = "SleepSession", value = "$minutes"))
            .copy(source = source, sourceLabel = app, sourceKey = "$app|$start")
    /** Adds Health Connect stages the way HealthMapper.fromRecord stores them. */
    private fun withStages(e: Entry, vararg stages: Triple<String, String, Int>): Entry {
        val payload = buildJsonObject { putJsonArray("stages") { stages.forEach { (s, t, k) -> add(buildJsonObject { put("start", s); put("end", t); put("stage", k) }) } } }
        val ext = buildJsonObject { put("url", "https://carnet.invalid/fhir/StructureDefinition/health-connect-record"); put("valueString", payload.toString()) }
        return e.copy(resource = JsonObject(e.resource + ("extension" to JsonArray(listOf(ext)))))
    }
    private fun note(date: String, value: String) = Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", date, value = value))
    private fun state(vararg e: Entry, sync: SyncConfig = SyncConfig()) = Snapshot(profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou")), entries = e.toList(), sync = sync)

    @Test fun nightBelongsToWakeDate() {
        val night = Sleep.nights(state(session("2026-11-30T23:10:00+01:00", 475)), "p1", d("2026-11-29"), d("2026-12-02"), paris).single()
        assertEquals(d("2026-12-01"), night.wakeDate); assertEquals(475, night.inBedMinutes)
    }
    @Test fun overlappingSessionsCountOnce() {
        val nights = Sleep.nights(state(session("2026-11-30T23:00:00+01:00", 480), session("2026-11-30T23:20:00+01:00", 440, app = "téléphone")),
            "p1", d("2026-12-01"), d("2026-12-01"), paris)
        assertEquals(480, nights.single().inBedMinutes); assertEquals(1, nights.single().sessions.size)
    }
    @Test fun stagesGiveAsleepTime() {
        val s = withStages(session("2026-11-30T23:00:00+01:00", 480),
            Triple("2026-11-30T22:00:00Z", "2026-11-30T22:10:00Z", 1), Triple("2026-11-30T22:10:00Z", "2026-11-30T23:10:00Z", 5),
            Triple("2026-11-30T23:10:00Z", "2026-12-01T04:30:00Z", 4), Triple("2026-12-01T04:30:00Z", "2026-12-01T06:00:00Z", 6))
        val night = Sleep.nights(state(s), "p1", d("2026-12-01"), d("2026-12-01"), paris).single()
        assertEquals(SleepStages(deep = 60, light = 320, rem = 90, awake = 10, other = 0), night.stages)
        assertEquals(470, night.asleepMinutes)
    }
    @Test fun sessionWithoutStagesHasNoStages() {
        val night = Sleep.nights(state(session("2026-11-30T23:00:00+01:00", 420, Source.MANUAL)), "p1", d("2026-12-01"), d("2026-12-01"), paris).single()
        assertNull(night.stages); assertEquals(420, night.asleepMinutes)
    }
    @Test fun noteWithoutSessionIsANightWithoutDuration() {
        val night = Sleep.night(state(note("2026-12-02", "2")), "p1", d("2026-12-02"), paris)!!
        assertTrue(night.sessions.isEmpty()); assertEquals(0, night.inBedMinutes); assertEquals(2, Journal.level(night.note!!))
    }
    @Test fun otherProfilesAndInactiveSessionsAreIgnored() {
        val gone = session("2026-11-30T23:00:00+01:00", 420).copy(active = false)
        assertTrue(Sleep.nights(state(gone, session("2026-11-30T23:00:00+01:00", 400, profileId = "p2")), "p1", d("2026-12-01"), d("2026-12-01"), paris).isEmpty())
    }
    @Test fun sourceExplainsMissingData() {
        assertEquals(SleepSource.NOT_LINKED, Sleep.source(state(), "p1"))
        assertEquals(SleepSource.OTHER_PROFILE, Sleep.source(state(sync = SyncConfig(profileId = "p2")), "p1"))
        assertEquals(SleepSource.NOT_READ, Sleep.source(state(sync = SyncConfig(profileId = "p1", readTypes = setOf("Steps"))), "p1"))
        assertEquals(SleepSource.HEALTH_CONNECT, Sleep.source(state(sync = SyncConfig(profileId = "p1", readTypes = setOf("SleepSession"))), "p1"))
    }
    @Test fun durationsReadLikeTheApp() { assertEquals("7 h 12", Sleep.duration(432)); assertEquals("45 min", Sleep.duration(45)) }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.SleepTest'`
Expected: FAIL at compilation, `Unresolved reference 'Sleep'`.

- [ ] **Step 3: Implement `Readings` (move) and `Sleep`**

`Sleep.stages` lit la première extension dont l'`url` finit par `health-connect-record`, parse son `valueString` et renvoie le tableau `stages` (liste vide si absent ou illisible). `nights` : filtrer les sessions actives du profil (`Readings.measureType(e) == "SleepSession"` et `Readings.period(e) != null`), dédupliquer avec `Readings.dedupeIntervals`, grouper par `period.second.atZone(zone).toLocalDate()`, garder `[from, to]`, puis ajouter les notes `SLEEP` actives du profil (au plus une par date : la plus récente en version si doublon importé). Les phases sont bornées à la session qui les porte avant de sommer.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test` puis `./gradlew :app:testDebugUnitTest --tests 'fr.carnetsante.HealthDataTest'`
Expected: PASS (le déplacement ne change pas le comportement de l'écran Mesures).

- [ ] **Step 5: Commit**

```bash
git add core app/src/main/java/fr/carnetsante/ui/HealthData.kt
git commit -m "feat: group sleep sessions into nights with stages"
```

---

### Task 3: Rapport de sommeil par période

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/JournalReport.kt` (`SleepRow`, `JournalReport.sleep`, sections de `JournalExport`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/SleepReportTest.kt`

**Interfaces:**
- Consumes: `Sleep.nights`, `Sleep.duration`, `Periods.of`, `csvLine`.
- Produces:
  - `data class SleepRow(val period: Period, val nights: Int, val asleepAverage: Long, val inBedAverage: Long, val asleepTotal: Long, val stages: SleepStages?, val quality: Double?, val comments: List<String>)` — `nights` et moyennes ne comptent que les nuits avec au moins une session ; `quality` = moyenne des notes de la période ; `stages` = somme des phases des nuits qui en ont.
  - `fun JournalReport.sleep(snapshot: Snapshot, profileId: String, granularity: Granularity, from: LocalDate, to: LocalDate, zone: ZoneId): List<SleepRow>`
  - `JournalExport.csv` : fichier `sommeil-<jour|semaine|mois>.csv` quand `Category.SLEEP in request.kinds`, en-tête `periode,debut,fin,nuits,sommeil_moyen_min,au_lit_moyen_min,sommeil_total_min,profond_min,leger_min,paradoxal_min,eveil_min,qualite_moyenne,commentaires`.
  - `JournalExport.lines` : section `"SOMMEIL"` après `"HUMEUR"` ; ligne de période `"<libellé> — 7 h 50 de sommeil en moyenne sur 2 nuits (au lit 8 h 00) · qualité 3/5"` (« sur 1 nuit » au singulier ; « (au lit …) » omis quand il égale le sommeil ; « · qualité … » omis sans note), puis `"Profond 1 h 00 · Léger 5 h 20 · Paradoxal 1 h 30 · Éveil 10 min"` si des phases existent, puis les commentaires entre « » ; période qui n'a que des notes : `"<libellé> — pas de donnée de sommeil · qualité 2/5"` ; sans ligne : `"Aucune nuit sur la période."`. Dans le CSV, une période sans session laisse vides les colonnes de durée et de phases (jamais 0).

- [ ] **Step 1: Write the failing tests**

```kotlin
class SleepReportTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun d(s: String) = LocalDate.parse(s)
    private fun session(start: String, minutes: Int) =
        Clinical.create("p1", ClinicalInput(Category.ACTIVITY, "Sommeil", start, measure = "SleepSession", value = "$minutes")).copy(source = Source.MANUAL)
    private fun note(date: String, value: String, text: String = "") = Clinical.create("p1", ClinicalInput(Category.SLEEP, "Nuit", date, text, value = value))
    private val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(
        session("2026-11-30T23:00:00+01:00", 480), session("2026-12-01T23:30:00+01:00", 420),
        note("2026-12-01", "4", "Calme"), note("2026-12-03", "2", "Insomnie")))

    @Test fun weekAveragesNightsWithSessions() {
        val row = JournalReport.sleep(state, "p1", Granularity.WEEK, d("2026-11-30"), d("2026-12-06"), paris).single()
        assertEquals(2, row.nights); assertEquals(450, row.asleepAverage); assertEquals(900, row.asleepTotal)
        assertEquals(3.0, row.quality!!, 0.001); assertEquals(listOf("Calme", "Insomnie"), row.comments)
    }
    @Test fun noteOnlyNightsCountQualityNotDuration() {
        val row = JournalReport.sleep(state, "p1", Granularity.DAY, d("2026-12-03"), d("2026-12-03"), paris).single()
        assertEquals(0, row.nights); assertEquals(0, row.asleepAverage); assertEquals(2.0, row.quality!!, 0.001)
    }
    @Test fun exportAddsASleepFileAndSection() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD, Category.SLEEP), Granularity.WEEK, d("2026-11-30"), d("2026-12-06"))
        assertEquals(setOf("humeur-semaine.csv", "sommeil-semaine.csv"), JournalExport.csv(state, request, paris).keys)
        val lines = JournalExport.lines(state, request, paris)
        assertTrue(lines.indexOf("HUMEUR") < lines.indexOf("SOMMEIL"))
        assertTrue(lines.any { it.startsWith("Semaine du 30/11/2026 — 7 h 30 de sommeil en moyenne sur 2 nuits") })
    }
    @Test fun noteOnlyPeriodIsWrittenWithoutDuration() {
        val request = JournalExportRequest("p1", setOf(Category.SLEEP), Granularity.DAY, d("2026-12-03"), d("2026-12-03"))
        assertTrue(JournalExport.lines(state, request, paris).contains("03/12/2026 — pas de donnée de sommeil · qualité 2/5"))
        val row = JournalExport.csv(state, request, paris).getValue("sommeil-jour.csv").lines()[1]
        assertEquals("\"03/12/2026\",\"2026-12-03\",\"2026-12-03\",\"0\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"2.0\",\"Insomnie\"", row)
    }
    @Test fun emptyRangeSaysSo() {
        val request = JournalExportRequest("p1", setOf(Category.SLEEP), Granularity.MONTH, d("2027-01-01"), d("2027-01-31"))
        assertTrue(JournalExport.lines(state, request, paris).contains("Aucune nuit sur la période."))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.SleepReportTest'`
Expected: FAIL at compilation, `Unresolved reference 'sleep'`.

- [ ] **Step 3: Implement `JournalReport.sleep` and the export sections**

Moyennes arrondies à la minute (`Math.round`). Qualité CSV avec une décimale et un point ; PDF à la française via `Clinical.format`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core
git commit -m "feat: summarise sleep by day, week or month"
```

---

### Task 4: Carte « Nuit dernière », note de nuit et historique

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/SleepNoteForm.kt`
- Create: `app/src/main/java/fr/carnetsante/ui/SleepViews.kt` (`SleepStagesBar`, `NightCard`, `SleepHistoryScreen`)
- Modify: `app/src/main/java/fr/carnetsante/ui/Theme.kt` (`sleepStageColors()`)
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (`EntryDetails` d'une note de sommeil)
- Modify: `app/src/main/java/fr/carnetsante/ui/JournalScreen.kt` (carte, historique, `available` de l'export)
- Modify: `app/src/main/java/fr/carnetsante/ui/JournalData.kt` (`nightLabel`)
- Test: `app/src/test/java/fr/carnetsante/JournalDataTest.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/SleepNoteFormTest.kt`
- Modify: `README.md`, `docs/DEVICE-VALIDATION.md`

**Interfaces:**
- Consumes: `Sleep.night`, `Sleep.nights`, `Sleep.source`, `Sleep.duration`, `Night`, `SleepStages`, `Vocabulary.sleepQualities`, `ChipChoice`, `DateField`, `vm.saveEntry`.
- Produces:
  - `fun JournalData.nightLabel(wakeDate: LocalDate): String` → `"Nuit du 30/11 au 01/12"`.
  - `@Composable fun SleepNoteForm(prior: Entry?, wakeDate: LocalDate, night: Night?, noteFor: (LocalDate) -> Entry?, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit)`.
  - `@Composable @ReadOnlyComposable fun sleepStageColors(): List<Color>` dans `Theme.kt` (profond, léger, paradoxal, éveil, autre), en thème clair et sombre, seul endroit où ces couleurs sont écrites : une gamme de violets du plus dense (profond) au plus clair (léger), le bleu `tertiary` pour le paradoxal, l'ambre pour l'éveil, `outline` pour « autre » ; chaque couleur à 3:1 au moins contre le fond de carte dans les deux thèmes.
  - `@Composable fun SleepStagesBar(stages: SleepStages, modifier: Modifier = Modifier)` : barre horizontale proportionnelle de 10 dp de haut aux extrémités arrondies (profond, léger, paradoxal, éveil, autre, 2 dp d'écart entre segments) et, dessous, légende en `FlowRow` : pastille de couleur, nom et durée (`Sleep.duration`) pour chaque phase non nulle, en `bodySmall` ; description d'accessibilité de la barre reprenant la légende.
  - `@Composable fun SleepHistoryScreen(ui: UiState, vm: CarnetViewModel, onBack: () -> Unit)`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// JournalDataTest
@Test fun nightLabelNamesBothDays() {
    assertEquals("Nuit du 30/11 au 01/12", JournalData.nightLabel(LocalDate.parse("2026-12-01")))
}
```

```kotlin
class SleepNoteFormTest {
    @get:Rule val compose = createComposeRule()
    @Test fun qualityAndCommentProduceANoteForTheWakeDate() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { SleepNoteForm(null, LocalDate.parse("2026-12-01"), null, noteFor = { null }, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithText("Bonne").performClick()
        compose.onNodeWithText("Commentaire").performScrollTo().performTextInput("Endormi vite")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val e = Clinical.create("p1", saved!!)
            assertEquals("2026-12-01", e.date); assertEquals(4, Journal.level(e)); assertEquals("Endormi vite", e.notes)
        }
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests 'fr.carnetsante.JournalDataTest'`
Expected: FAIL at compilation, `Unresolved reference 'nightLabel'`.

- [ ] **Step 3: Implement**

- `SleepNoteForm` : `FullScreenDialog` « Ma nuit » ; `DateField` « Date du réveil » (sous-titre `nightLabel`) ; résumé en lecture seule de `night` (sommeil, temps au lit, `SleepStagesBar`, sources) ou « Aucune donnée de sommeil pour cette nuit. » ; `ChipChoice` « Qualité de la nuit » sur `Vocabulary.sleepQualities` ; champ « Commentaire » (3 lignes). Si la date choisie a déjà une note autre que `prior` (`noteFor`), refuser avec « Une note existe déjà pour cette nuit : modifiez-la depuis l'historique. ». Valider avec `Clinical.create("preview", input)`.
- `JournalScreen`, sous `SectionLabel("Sommeil")`, carte « Nuit dernière » (réveil aujourd'hui) : en tête `IconBadge(Icons.Outlined.Bedtime, Category.SLEEP.tone())`, titre `nightLabel`, sommeil en grand (`Sleep.duration(asleepMinutes)`, `headlineMedium`), « au lit 8 h 00 » en complément, `SleepStagesBar` si phases, qualité notée en `StatusTag` (« Bonne », ton neutre) suivie du début du commentaire ; sans session, le texte « Aucune donnée de sommeil pour cette nuit. » remplace la durée (jamais « 0 min ») ; `OutlinedButton` « Noter ma nuit » ou `TextButton` « Modifier ma note » (`prior = night.note`). Sous la carte, un `Notice` selon `Sleep.source` : `NOT_LINKED` « Associez ce profil à Health Connect (Profil → Réglages) pour retrouver les nuits de votre téléphone ou de votre montre. », `OTHER_PROFILE` « Health Connect est associé à <nom>. », `NOT_READ` « Activez la lecture du sommeil dans les réglages Health Connect du carnet. » ; rien pour `HEALTH_CONNECT`.
- `SleepHistoryScreen` : `SubHeader("Sommeil", onBack)` ; 30 dernières nuits (`Sleep.nights(today − 29, today)`, plus récentes d'abord) : `nightLabel`, sommeil, qualité, début du commentaire ; un toucher ouvre `SleepNoteForm` de cette nuit. `NavCard` « Historique du sommeil » sur l'écran Journal.
- `JournalExportDialog` : `available = setOf(Category.MOOD, Category.SLEEP)`.
- `EntryDetails` d'une note de sommeil : titre `nightLabel` de sa date au lieu de « Nuit », carte de valeur intitulée « Qualité de la nuit ».
- `README.md` : compléter la ligne Journal (« notes de sommeil reliées aux nuits Health Connect ») ; `docs/DEVICE-VALIDATION.md` : « Profil associé à Health Connect avec lecture du sommeil, nuit écrite par une montre avec phases : la carte Nuit dernière affiche durée et phases après synchronisation ; une note s'enregistre et ressort dans l'export Sommeil par semaine. ».

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebugAndroidTest` ; puis pousser la branche et lire le check GitHub « Android checks and APK ».
Expected: PASS ; avec un émulateur, `SleepNoteFormTest` PASS.

- [ ] **Step 5: Commit**

```bash
git add app README.md docs/DEVICE-VALIDATION.md
git commit -m "feat: show last night's sleep and note it in the Journal"
```
