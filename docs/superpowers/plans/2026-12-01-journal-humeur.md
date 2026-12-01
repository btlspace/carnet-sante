# Journal (1/3) : onglet Journal, note d'humeur et export par période — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Noter son humeur (smiley de 1 à 5, curseurs facultatifs de 0 à 10, commentaire) dans un nouvel onglet Journal, et l'exporter par jour, semaine ou mois en PDF ou CSV.

**Architecture:** Nouvelle catégorie `MOOD` stockée comme une `Entry` du coffre portant une `Observation` FHIR ; la construction et la relecture des ressources du journal vivent dans `core/Journal.kt`, appelé depuis `Clinical`. Un moteur de périodes et de rapports pur (`core/Periods.kt`, `core/JournalReport.kt`) produit les lignes d'export, réutilisé par les plans Sommeil et Prises. L'onglet Journal (`app/ui/JournalScreen.kt`) et l'export (`JournalExportDialog`) s'appuient sur l'infrastructure existante (`runTask`, `OutputFile`, sélecteur de destination).

**Tech Stack:** Kotlin 2.1, Jetpack Compose Material 3 (BOM 2025.04.01), kotlinx.serialization 1.8.1, `android.graphics.pdf.PdfDocument`, JUnit 4, HAPI FHIR 7.6.1 (tests).

**Spec:** [../specs/2026-12-01-journal-sommeil-humeur-prises-design.md](../specs/2026-12-01-journal-sommeil-humeur-prises-design.md)

**Ordre des plans :** ce plan d'abord ; puis [Sommeil](2026-12-01-journal-sommeil.md) et [Prises et rappels](2026-12-01-prises-et-rappels.md), qui réutilisent l'onglet, `Journal`, `Periods`, `JournalReport`, `JournalExport` et `JournalExportDialog`.

## Global Constraints

- Partir de la branche de la PR #3 (`claude/project-thread-qq6d5g`), ou de `main` une fois #1, #2 et #3 fusionnées.
- Toute date-heure écrite par l'application porte ses secondes et son décalage (`2026-12-01T08:00:00+01:00`), comme l'exige le type `dateTime` de FHIR : `OffsetDateTime.toString()` omet les secondes nulles et ne doit pas servir à écrire une date. Utiliser `fhirDateTime(...)` (tâche 1).
- `app/.../ui/JournalData.kt` reste du Kotlin pur (aucun import `android.*`, `androidx.*` ni Compose), pour être testé sur la JVM comme `HealthData`. Les fichiers de `ui/` ne lisent pas l'état Android (permissions, réglages système) : il leur est passé en paramètre.
- `minSdk = 31`, `targetSdk = 35`, `compileSdk = 36` ; aucune nouvelle dépendance Gradle.
- Interface en français ; codes stockés en anglais ; dates ISO 8601 ; une heure s'écrit toujours avec son décalage (`Dates.dateTime(day, time)`).
- Les notes du journal restent dans le coffre (`Snapshot.entries`) : pas de nouvelle table Room, pas de migration, `Snapshot.version == 1`.
- Les catégories du journal ne sont jamais publiées vers Health Connect et n'apparaissent pas dans le Carnet ni dans sa vue Historique (`HealthData.recordCategories` inchangé).
- Système de codes local : `https://carnet.invalid/fhir/CodeSystem/journal`.
- Échelle d'humeur : `1` Très triste, `2` Triste, `3` Neutre, `4` Content, `5` Joyeux. Curseurs : `stress` Stress, `anxiety` Anxiété, `fatigue` Fatigue, `energy` Énergie, `boredom` Ennui, `irritability` Irritabilité ; entiers de 0 à 10 ; un curseur non touché n'est pas enregistré (absent ≠ 0).
- Semaine = lundi à dimanche ; périodes calculées dans le fuseau du téléphone (`ZoneId.systemDefault()`, paramètre `zone` dans le code pur).
- Vérification : la session cloud n'atteint pas Google Maven. Pousser la branche et lire le check GitHub « Android checks and APK » (`./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest`). Pour itérer vite sur `core`, un projet scratch `kotlin("jvm")` dont les `sourceSets` pointent sur `core/src` (dépendances de `core/build.gradle.kts`) fonctionne depuis Maven Central.
- Messages de commit en anglais, style `feat:` / `test:` / `refactor:` comme l'historique.

## Design (commun aux trois plans)

Le Journal doit se lire comme les écrans Carnet et Mesures de la PR #3. Règles à suivre, à vérifier en revue :

- **Briques existantes uniquement** (`ui/Design.kt`, `ui/Components.kt`, `ui/RecordFields.kt`) : `ScreenTitle`, `SubHeader`, `SectionLabel`, `CarnetCard`, `ListRow`, `RowDivider`, `NavCard`, `IconBadge`, `StatusTag`, `ValueText`, `Notice`, `EmptyState`, `Section`, `ActionItem`, `FullScreenDialog`, `Field`, `SuggestField`, `ChipChoice`, `DateField`, `TimeField`, `CheckRow`, `RadioRow`. Pas de `Card`, `ElevatedCard` ni `ListItem` nus dans les nouveaux écrans.
- **Couleurs** : seulement `MaterialTheme.colorScheme` et les tons de `Theme.kt` (`Category.tone()`). Aucune couleur écrite en dur hors de `Theme.kt`. Le rouille (`error`, `TagTone.ALERT`) ne sert qu'à ce qui demande une action : une prise « À confirmer », une erreur de saisie. Une nuit courte ou une humeur basse ne sont pas des alertes.
- **Jamais la couleur seule** : un état porte un mot (et une icône quand il compte) ; un choix sélectionné porte une coche ou un libellé, et la sémantique `selected`.
- **Mise en page** : écran principal en `LazyColumn` avec `contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp)` et `Arrangement.spacedBy(10.dp)`, comme `MeasuresScreen` ; un `SectionLabel` au-dessus de chaque groupe ; contenu d'une carte avec 16 dp de marge intérieure ; sous-écrans avec `SubHeader` et `BackHandler`.
- **Typographie** : styles de `MaterialTheme.typography` sans taille en dur ; une grande valeur (durée de sommeil) en `headlineMedium`, ses compléments en `bodySmall` `onSurfaceVariant`.
- **Boutons** : action principale `Button`, action secondaire `OutlinedButton`, action discrète `TextButton` ; cibles tactiles d'au moins 48 dp ; toute action qui écrit dans le coffre est désactivée quand `ui.busy`.
- **Formulaires** : `FullScreenDialog` avec le bouton « Enregistrer » ; l'erreur de validation s'affiche en tête par `Notice(texte, error = true)` et s'efface à la première modification, comme `EntryForm`.
- **Vocabulaire** : phrases courtes, vouvoiement, mêmes mots que le reste de l'app (« Enregistrer », « Modifier », « Supprimer du carnet », « Historique », « Exporter »).
- **Accessibilité** : description de contenu pour toute icône porteuse de sens et tout graphique (barre de phases, courbe) ; rien ne dépend d'un geste autre que le toucher simple.

## Review Focus

1. **Curseur non renseigné enregistré comme 0** : un facteur laissé vide ne doit produire ni `component` FHIR ni valeur dans les moyennes. Testé en tâche 1 (`unsetFactorsAreNotStored`) et tâche 2 (`absentFactorsDoNotLowerAverages`).
2. **Note de 23 h 30 rangée le mauvais jour** : une humeur saisie à 23:30 heure de Paris (22:30 UTC) appartient à ce jour local, et la semaine commence le lundi. Testé en tâche 2 (`lateEveningMoodBelongsToItsLocalDay`, `weekStartsOnMonday`).
3. **Plusieurs humeurs dans la journée** : toutes sont conservées et la période en donne la moyenne, le minimum et le maximum. Testé en tâche 2 (`twoMoodsTheSameDayAreAveraged`).
4. **Export sans donnée sur la plage** : pas de plantage ; CSV réduit à l'en-tête et PDF avec « Aucune note d'humeur sur la période. ». Testé en tâche 2 (`emptyRangeGivesHeaderOnly`).
5. **Aller-retour FHIR** : une humeur exportée puis réimportée redevient `MOOD`, pas une mesure. Testé en tâche 1 (`exportedMoodIsImportedAsMood`).

---

### Task 1: Catégorie Humeur dans le cœur

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (enum `Category`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Vocabulary.kt` (`FieldKind`, `FieldSpec.display`, `fields`)
- Create: `core/src/main/kotlin/fr/carnetsante/core/Journal.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Clinical.kt` (`create`, `details`, `summary`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Fhir.kt:278-286` (`category`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Archive.kt:10-21` (colonne valeur du CSV)
- Modify: `app/src/main/java/fr/carnetsante/ui/Theme.kt:83-125` (`hue`, `icon`, `addLabel`, exhaustifs)
- Modify: `app/src/main/java/fr/carnetsante/ui/RecordFields.kt:30-50` (`DetailFields`, `when` exhaustif sur `FieldKind`)
- Modify: `app/src/main/java/fr/carnetsante/ui/Components.kt` (nouveau `ScaleField`)
- Modify: `app/src/main/java/fr/carnetsante/ui/Dates.kt` (`dateTime` écrit les secondes) et `app/src/test/java/fr/carnetsante/DatesAndLockTest.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/JournalMoodTest.kt`
- Modify test: `core/src/test/kotlin/fr/carnetsante/core/FhirConformanceTest.kt`

**Interfaces:**
- Consumes: `Clinical.create`, `ClinicalInput`, `coding(...)`, `JsonObject.text/obj/array`.
- Produces:
  - `Category.MOOD` (label `"Humeur"`), placé après `ACTIVITY`.
  - `FieldKind.SCALE` ; `FieldSpec.display("7") == "7/10"` pour une échelle.
  - Dans `Model.kt` : `fun fhirDateTime(value: java.time.OffsetDateTime): String` (`ISO_OFFSET_DATE_TIME` après troncature à la seconde : `"2026-07-01T08:00:00+02:00"`). `Dates.dateTime` (app) l'utilise ; le test `DatesAndLockTest` qui attendait `"2026-07-01T08:00+02:00"` attend désormais `"2026-07-01T08:00:00+02:00"`.
  - `Vocabulary.moodLevels: List<Option>` (codes `"1"`…`"5"`), `Vocabulary.moodFactors: List<Option>` (codes ci-dessus) ; `Vocabulary.fields(Category.MOOD)` = un `FieldSpec(code, label, FieldKind.SCALE)` par facteur.
  - `object Journal { const val SYSTEM: String; val categories: Set<Category>; fun create(profileId: String, input: ClinicalInput, id: String): Entry; fun code(resource: JsonObject): String?; fun level(entry: Entry): Int?; fun factors(entry: Entry): Map<String, Int>; fun details(entry: Entry): Map<String, String>; fun summary(entry: Entry): String }`.
  - Saisie d'une humeur : `ClinicalInput(Category.MOOD, "Humeur", "<date-heure avec décalage>", notes = commentaire, value = "1".."5", details = facteur → "0".."10")`.
  - `@Composable fun ScaleField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier)` (valeur `""` = non renseigné).

- [ ] **Step 1: Write the failing tests**

```kotlin
class JournalMoodTest {
    private val at = "2026-12-01T20:15:00+01:00"
    private fun mood(value: String = "4", details: Map<String, String> = emptyMap(), notes: String = "") =
        Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", at, notes, value = value, details = details))

    @Test fun moodIsASurveyObservationWithFactors() {
        val e = mood(details = mapOf("stress" to "7", "fatigue" to "3"), notes = "Journée chargée")
        val r = e.resource
        assertEquals("Observation", r.text("resourceType"))
        assertEquals("mood", Journal.code(r))
        assertEquals(4, Journal.level(e))
        assertEquals(mapOf("stress" to 7, "fatigue" to 3), Journal.factors(e))
        assertTrue(r.array("category").toString().contains("survey"))
        assertEquals("Journée chargée", r.array("note")[0].jsonObject.text("text"))
        assertEquals("Content", Clinical.summary(e))
        assertEquals("", e.healthType)
    }
    @Test fun unsetFactorsAreNotStored() {
        val e = mood(details = mapOf("stress" to "", "energy" to "0"))
        assertEquals(mapOf("energy" to 0), Journal.factors(e))
        assertEquals(1, e.resource.array("component").size)
    }
    @Test fun invalidMoodsAreRejected() {
        assertFailsWith<IllegalArgumentException> { mood(value = "6") }
        assertFailsWith<IllegalArgumentException> { mood(value = "") }
        assertFailsWith<IllegalArgumentException> { mood(details = mapOf("stress" to "11")) }
        assertFailsWith<IllegalArgumentException> { mood(details = mapOf("joie" to "5")) }
        assertFailsWith<IllegalArgumentException> { Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01", value = "3")) }
    }
    @Test fun detailsReadBackForEditing() {
        val e = mood(details = mapOf("anxiety" to "5"))
        assertEquals(mapOf("anxiety" to "5"), Clinical.details(e))
        val revised = Clinical.revise(e, ClinicalInput(Category.MOOD, "Humeur", at, value = "2"))
        assertEquals(2, Journal.level(revised)); assertEquals(2L, revised.version)
    }
    @Test fun dateTimesAlwaysCarrySeconds() {
        assertEquals("2026-07-01T08:00:00+02:00", fhirDateTime(OffsetDateTime.parse("2026-07-01T08:00+02:00")))
        assertEquals("2026-07-01T08:00:42+02:00", fhirDateTime(OffsetDateTime.parse("2026-07-01T08:00:42.123+02:00")))
    }
    @Test fun exportedMoodIsImportedAsMood() {
        val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(mood()))
        val preview = Fhir.preview(Fhir.export(state, Selection("p1")).toString())
        val imported = Fhir.apply(Snapshot(profiles = listOf(Profile("p2", "Sam"))), preview, preview.patients.associate { it.key to "p2" })
        assertEquals(listOf(Category.MOOD), imported.entries.map { it.category })
    }
}
```

In `FhirConformanceTest`, exclude `Journal.categories` from the generic `Category.entries` loop and add to `detailed`:
`ClinicalInput(Category.MOOD, "Humeur", "2026-11-17T21:00:00+01:00", "Bonne soirée", value = "4", details = mapOf("stress" to "2", "energy" to "6"))`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.JournalMoodTest'`
Expected: FAIL at compilation, `Unresolved reference 'MOOD'`.

- [ ] **Step 3: Implement**

- `Journal.create` : appelé en tête de `Clinical.create` (juste après les `require` sur le titre et la date) quand `input.category in Journal.categories`. Pour `MOOD` : la date doit se lire avec `OffsetDateTime.parse` (« L'humeur nécessite une date et une heure. ») ; `value` entier de 1 à 5 (« Choisissez une humeur. ») ; chaque clé de `details` doit être un code de `Vocabulary.moodFactors` (« Curseur inconnu. ») et chaque valeur non vide un entier de 0 à 10 (« <Libellé> : valeur de 0 à 10. »). Ressource : `resourceType` Observation, `id`, `subject`, `status` final, `category` = `coding(".../observation-category", "survey")`, `code` = `coding(Journal.SYSTEM, "mood", "Humeur")`, `effectiveDateTime`, `valueInteger`, un `component` par facteur renseigné (`code` = `coding(Journal.SYSTEM, facteur, libellé)`, `valueInteger`), `note` si commentaire. `Entry.healthType` vide.
- Dans le `when` exhaustif de `Clinical.create`, ajouter `Category.MOOD -> "Observation"` (branche jamais atteinte, requise par le compilateur).
- `Clinical.details` et `Clinical.summary` délèguent à `Journal` pour `entry.category in Journal.categories`. `Journal.summary` d'une humeur = libellé de `Vocabulary.moodLevels`.
- `Fhir.category` : une `Observation` dont `Journal.code(r) == "mood"` donne `Category.MOOD` (tester avant `laboratory`/`activity`).
- `Exports.csv` : la colonne `valeur` prend `Clinical.value(e)?.toString() ?: Journal.level(e)?.toString().orEmpty()`.
- `Theme.kt` : `MOOD` → `Hue.AMBER`, `Icons.Outlined.Mood`, `addLabel` « Humeur ».
- `Clinical.detailLines` n'affiche que les champs renseignés (déjà le cas) : une humeur liste ses curseurs sous la forme « Stress » → « 7/10 ».
- `Dates.dateTime` renvoie `fhirDateTime(...)` ; adapter l'attente de `DatesAndLockTest`.
- `ScaleField` : libellé (`labelLarge`) et valeur à droite (« Non renseigné » en `onSurfaceVariant`, ou « 7/10 » en gras) sur une ligne, `Slider` de 0 à 10 (`steps = 9`), `IconButton` « Effacer » (`Icons.Outlined.Close`, description « Effacer <libellé> ») visible quand une valeur existe ; tant que la valeur est vide, le curseur est affiché atténué (piste et pouce en `outlineVariant`/`outline`, poignée à 0) et le premier toucher ou glissement fixe la valeur. La description de contenu du curseur est « <libellé> : 7 sur 10 » ou « <libellé> : non renseigné ». `DetailFields` : `FieldKind.SCALE -> ScaleField(spec.label, value, { onChange(spec.key, it) })`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test :app:testDebugUnitTest`
Expected: PASS, y compris `FhirConformanceTest`, `DatesAndLockTest` et les tests existants.

- [ ] **Step 5: Commit**

```bash
git add core app/src/main/java/fr/carnetsante/ui app/src/test
git commit -m "feat: store mood notes as survey observations"
```

---

### Task 2: Périodes et rapport d'humeur

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/Periods.kt`
- Create: `core/src/main/kotlin/fr/carnetsante/core/JournalReport.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Archive.kt` (extraire l'échappement CSV)
- Test: `core/src/test/kotlin/fr/carnetsante/core/JournalReportTest.kt`

**Interfaces:**
- Consumes: `Journal.level`, `Journal.factors`, `Vocabulary.moodFactors`, `Vocabulary.moodLevels`.
- Produces:
  - `enum class Granularity(val label: String) { DAY("Jour"), WEEK("Semaine"), MONTH("Mois") }`
  - `data class Period(val start: LocalDate, val end: LocalDate, val label: String)` (bornes incluses)
  - `object Periods { fun of(day: LocalDate, granularity: Granularity): Period; fun localDay(date: String, zone: ZoneId): LocalDate? }` — `localDay` lit `AAAA-MM-JJ` tel quel et une date-heure avec décalage dans `zone` ; `null` sinon.
  - Libellés : jour `"01/12/2026"`, semaine `"Semaine du 30/11/2026"`, mois `"Décembre 2026"`.
  - `data class MoodRow(val period: Period, val count: Int, val average: Double, val min: Int, val max: Int, val factors: Map<String, Double>, val comments: List<String>)`
  - `data class JournalExportRequest(val profileId: String, val kinds: Set<Category>, val granularity: Granularity, val from: LocalDate, val to: LocalDate)`
  - `object JournalReport { fun mood(snapshot: Snapshot, profileId: String, granularity: Granularity, from: LocalDate, to: LocalDate, zone: ZoneId): List<MoodRow> }` — entrées actives du profil, jour local dans `[from, to]`, périodes croissantes, périodes vides omises ; `factors` ne contient que les facteurs renseignés au moins une fois.
  - `object JournalExport { fun csv(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): Map<String, String>; fun lines(snapshot: Snapshot, request: JournalExportRequest, zone: ZoneId): List<String> }` — un fichier par catégorie demandée, nommé `humeur-<jour|semaine|mois>.csv`.
  - Dans `Archive.kt` : `fun csvLine(values: List<String>): String` (échappement actuel de `Exports.csv`, réutilisé par `Exports.csv`).

- [ ] **Step 1: Write the failing tests**

```kotlin
class JournalReportTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val profile = Profile("p1", "Sam")
    private fun mood(at: String, value: String, details: Map<String, String> = emptyMap(), notes: String = "", profileId: String = "p1") =
        Clinical.create(profileId, ClinicalInput(Category.MOOD, "Humeur", at, notes, value = value, details = details))
    private fun state(vararg e: Entry) = Snapshot(profiles = listOf(profile, Profile("p2", "Lou")), entries = e.toList())
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun weekStartsOnMonday() {
        assertEquals(Period(d("2026-11-30"), d("2026-12-06"), "Semaine du 30/11/2026"), Periods.of(d("2026-12-03"), Granularity.WEEK))
        assertEquals(Period(d("2026-12-01"), d("2026-12-31"), "Décembre 2026"), Periods.of(d("2026-12-15"), Granularity.MONTH))
        assertEquals("01/12/2026", Periods.of(d("2026-12-01"), Granularity.DAY).label)
    }
    @Test fun lateEveningMoodBelongsToItsLocalDay() {
        val rows = JournalReport.mood(state(mood("2026-11-30T23:30:00+01:00", "2")), "p1", Granularity.DAY, d("2026-11-01"), d("2026-12-31"), paris)
        assertEquals(d("2026-11-30"), rows.single().period.start)
    }
    @Test fun twoMoodsTheSameDayAreAveraged() {
        val row = JournalReport.mood(state(mood("2026-12-01T08:00:00+01:00", "2"), mood("2026-12-01T20:00:00+01:00", "5")),
            "p1", Granularity.DAY, d("2026-12-01"), d("2026-12-01"), paris).single()
        assertEquals(2, row.count); assertEquals(3.5, row.average, 0.001); assertEquals(2, row.min); assertEquals(5, row.max)
    }
    @Test fun absentFactorsDoNotLowerAverages() {
        val row = JournalReport.mood(state(mood("2026-12-01T08:00:00+01:00", "3", mapOf("stress" to "8")), mood("2026-12-02T08:00:00+01:00", "3")),
            "p1", Granularity.WEEK, d("2026-11-30"), d("2026-12-06"), paris).single()
        assertEquals(mapOf("stress" to 8.0), row.factors)
    }
    @Test fun otherProfilesInactiveAndOutOfRangeAreIgnored() {
        val gone = mood("2026-12-01T08:00:00+01:00", "1").copy(active = false)
        val rows = JournalReport.mood(state(gone, mood("2026-12-01T09:00:00+01:00", "1", profileId = "p2"), mood("2026-10-01T09:00:00+02:00", "1")),
            "p1", Granularity.MONTH, d("2026-11-01"), d("2026-12-31"), paris)
        assertTrue(rows.isEmpty())
    }
    @Test fun emptyRangeGivesHeaderOnly() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD), Granularity.WEEK, d("2026-12-01"), d("2026-12-31"))
        val files = JournalExport.csv(state(), request, paris)
        assertEquals(setOf("humeur-semaine.csv"), files.keys)
        assertEquals(1, files.values.single().lines().size)
        assertTrue(JournalExport.lines(state(), request, paris).contains("Aucune note d'humeur sur la période."))
    }
    @Test fun pdfLinesReadTheFrenchWay() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD), Granularity.DAY, d("2026-12-01"), d("2026-12-02"))
        val lines = JournalExport.lines(state(mood("2026-12-01T08:00:00+01:00", "2", mapOf("stress" to "8")), mood("2026-12-01T20:00:00+01:00", "5", notes = "Mieux ce soir"),
            mood("2026-12-02T08:00:00+01:00", "4")), request, paris)
        assertEquals(listOf("CARNET SANTÉ — JOURNAL", "Sam", "Du 01/12/2026 au 02/12/2026 · par jour"), lines.take(3))
        assertTrue(lines.contains("01/12/2026 — humeur moyenne 3,5/5 (de 2 à 5), 2 notes"))
        assertTrue(lines.contains("Stress 8/10")); assertTrue(lines.contains("« Mieux ce soir »"))
        assertTrue(lines.contains("02/12/2026 — humeur moyenne 4/5, 1 note"))
    }
    @Test fun csvHasOneLinePerPeriodAndEscapesComments() {
        val request = JournalExportRequest("p1", setOf(Category.MOOD), Granularity.DAY, d("2026-12-01"), d("2026-12-01"))
        val csv = JournalExport.csv(state(mood("2026-12-01T08:00:00+01:00", "4", mapOf("fatigue" to "6"), "=bonne journée")), request, paris).values.single()
        assertEquals("periode,debut,fin,notes,humeur_moyenne,humeur_min,humeur_max,stress,anxiete,fatigue,energie,ennui,irritabilite,commentaires", csv.lines()[0])
        assertEquals("\"01/12/2026\",\"2026-12-01\",\"2026-12-01\",\"1\",\"4.0\",\"4\",\"4\",\"\",\"\",\"6.0\",\"\",\"\",\"\",\"'=bonne journée\"", csv.lines()[1])
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.JournalReportTest'`
Expected: FAIL at compilation, `Unresolved reference 'Periods'`.

- [ ] **Step 3: Implement `Periods`, `JournalReport.mood` and `JournalExport`**

- Mois : nom complet `Locale.FRENCH`, première lettre en majuscule. Semaine : `TemporalAdjusters.previousOrSame(MONDAY)`.
- CSV : séparateur virgule et décimales avec point, une décimale (`"%.1f".format(Locale.ROOT, x)`), cellules vides pour un facteur absent, commentaires de la période joints par ` | `, colonnes de facteurs dans l'ordre de `Vocabulary.moodFactors`, lignes jointes par `\r\n` comme `Exports.csv`.
- `JournalExport.lines` : en-tête `"CARNET SANTÉ — JOURNAL"`, nom du profil, `"Du 01/12/2026 au 31/12/2026 · par semaine"`, `"Notes personnelles : ce document n'est pas un avis médical."`, ligne vide ; puis section `"HUMEUR"`. Par période : `"<libellé> — humeur moyenne 3,5/5 (de 2 à 5), 2 notes"` (« 1 note » au singulier, sans la parenthèse quand il n'y a qu'une note), puis `"Stress 8/10 · Fatigue 6,5/10"` si des facteurs existent, puis chaque commentaire entre « ». Nombres à la française, arrondis à une décimale sans zéro final (`HealthData.number` n'est pas dans `core` : arrondir puis formater avec `Clinical.format`, soit « 3,5 » et « 4 »). Sans ligne : `"Aucune note d'humeur sur la période."`. Les plans Sommeil et Prises ajoutent leurs sections à la suite, dans l'ordre Humeur, Sommeil, Prises.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test`
Expected: PASS (dont `CoreTest.csvEscapesQuotesAndFormulaPrefixes`, qui couvre la fonction d'échappement extraite).

- [ ] **Step 5: Commit**

```bash
git add core
git commit -m "feat: summarise mood notes by day, week or month"
```

---

### Task 3: Onglet Journal et formulaire d'humeur

**Files:**
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt:34-39,82-87` (onglets, `PROFILE_TAB`)
- Create: `app/src/main/java/fr/carnetsante/ui/JournalData.kt`
- Create: `app/src/main/java/fr/carnetsante/ui/JournalScreen.kt`
- Create: `app/src/main/java/fr/carnetsante/ui/MoodForm.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/Theme.kt` (`moodIcon`)
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (`EntryDetails` : en-tête et carte de valeur d'une note du journal)
- Test: `app/src/test/java/fr/carnetsante/JournalDataTest.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/MoodFormTest.kt`

**Interfaces:**
- Consumes: `Journal.level`, `Vocabulary.moodLevels`, `Vocabulary.fields(Category.MOOD)`, `ScaleField`, `EntryDetails`, `Sparkline`, `Dates.dateTime`, `vm.saveEntry(input, prior)`.
- Produces:
  - `object JournalData { fun moods(snapshot: Snapshot, profileId: String): List<Entry>; fun moodsOn(snapshot: Snapshot, profileId: String, day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Entry>; fun moodPoints(entries: List<Entry>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<Double>>> }` — `moods` : actives, `MOOD`, plus récentes d'abord ; `moodPoints` : une moyenne par jour local, jours croissants, au format de `Sparkline`.
  - `fun moodIcon(level: Int): ImageVector` : 1 `SentimentVeryDissatisfied`, 2 `SentimentDissatisfied`, 3 `SentimentNeutral`, 4 `SentimentSatisfied`, 5 `SentimentVerySatisfied` (`Icons.Outlined`).
  - `@Composable fun MoodPicker(selected: Int?, onPick: (Int) -> Unit)` : une rangée de cinq boutons ronds de 52 dp répartis sur la largeur (`Arrangement.SpaceBetween`), icône seule de 28 dp, description d'accessibilité = libellé du niveau, rôle `RadioButton` et sémantique `selected`. Bouton non choisi : fond `surfaceContainerHigh`, icône `onSurfaceVariant`. Bouton choisi : fond et icône du ton `Category.MOOD.tone()` et bordure de 2 dp `primary`. Sous la rangée, centré : le libellé du niveau choisi (`titleMedium`) ou, sans choix, « Comment vous sentez-vous ? » (`bodyMedium`, `onSurfaceVariant`).
  - `fun JournalData.factorsLine(entry: Entry): String` → `"Stress 7/10 · Fatigue 3/10"` (ordre de `Vocabulary.moodFactors`, vide sans curseur).
  - `@Composable fun MoodForm(prior: Entry?, initialLevel: Int?, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit)`.
  - `@Composable fun JournalScreen(ui: UiState, vm: CarnetViewModel)` ; onglets dans l'ordre Carnet, Mesures, Journal (`Icons.Outlined.Today`), Suivis, Profil ; `PROFILE_TAB = 4`.

- [ ] **Step 1: Write the failing tests**

```kotlin
class JournalDataTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun mood(at: String, value: String) = Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", at, value = value))
    private val snapshot = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(
        mood("2026-11-30T08:00:00+01:00", "2"), mood("2026-11-30T21:00:00+01:00", "4"), mood("2026-12-01T09:00:00+01:00", "5"),
        Clinical.create("p1", ClinicalInput(Category.MEASURE, "Poids", "2026-12-01T07:00:00+01:00", value = "70"))))

    @Test fun moodsAreMostRecentFirstAndOnlyMoods() {
        assertEquals(listOf(5, 4, 2), JournalData.moods(snapshot, "p1").map { Journal.level(it) })
    }
    @Test fun moodsOfOneLocalDay() {
        assertEquals(2, JournalData.moodsOn(snapshot, "p1", LocalDate.parse("2026-11-30"), paris).size)
    }
    @Test fun factorsReadInVocabularyOrder() {
        val e = Clinical.create("p1", ClinicalInput(Category.MOOD, "Humeur", "2026-12-01T09:00:00+01:00", value = "3", details = mapOf("fatigue" to "3", "stress" to "7")))
        assertEquals("Stress 7/10 · Fatigue 3/10", JournalData.factorsLine(e))
    }
    @Test fun chartHasOneDailyMean() {
        assertEquals(listOf(LocalDate.parse("2026-11-30") to listOf(3.0), LocalDate.parse("2026-12-01") to listOf(5.0)),
            JournalData.moodPoints(JournalData.moods(snapshot, "p1"), paris))
    }
}
```

```kotlin
class MoodFormTest {
    @get:Rule val compose = createComposeRule()
    @Test fun pickingASmileyAndACommentProducesAMood() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { MoodForm(null, null, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithContentDescription("Content").performClick()
        compose.onNodeWithText("Commentaire").performScrollTo().performTextInput("Bonne journée")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val entry = Clinical.create("p1", saved!!)
            assertEquals(4, Journal.level(entry)); assertTrue(Journal.factors(entry).isEmpty()); assertEquals("Bonne journée", entry.notes)
        }
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests 'fr.carnetsante.JournalDataTest'`
Expected: FAIL at compilation, `Unresolved reference 'JournalData'`.

- [ ] **Step 3: Implement `JournalData`, `MoodPicker`, `MoodForm`, `JournalScreen` and the tab**

- `MoodForm` : `FullScreenDialog` (« Nouvelle humeur » / « Modifier l'humeur », bouton « Enregistrer ») ; `Notice` d'erreur en tête ; `MoodPicker` dans une `CarnetCard` ; `DateField` + `TimeField` côte à côte (maintenant par défaut, valeurs de `prior` sinon) ; `SectionLabel` « Ce qui pèse ou porte » puis une `CarnetCard` contenant un `ScaleField` par facteur, séparés par `RowDivider`, avec la phrase d'aide « Facultatif : ne réglez que ce qui compte aujourd'hui. » ; champ « Commentaire » (3 lignes). À l'enregistrement, valider avec `Clinical.create("preview", input)` (ou `Clinical.revise(prior, input)`) comme `EntryForm`. Sans smiley choisi : « Choisissez une humeur. ».
- `JournalScreen` : `LazyColumn` comme `MeasuresScreen` (voir « Design ») ; `ScreenTitle("Journal", "Humeur, sommeil et prises au quotidien")` avec l'action Exporter (tâche 4). Ordre stable des groupes, que les plans Sommeil et Prises complètent : `SectionLabel("Humeur")`, `SectionLabel("Sommeil")`, `SectionLabel("Médicaments")`, puis `SectionLabel("Historique")` qui réunit les `NavCard` d'historique.
  - Carte « Humeur » : titre de carte « Comment allez-vous aujourd'hui ? » (`titleMedium`), `MoodPicker(null)` qui ouvre `MoodForm` avec le niveau présélectionné ; sous un `RowDivider`, une `ListRow` par humeur du jour (en tête `IconBadge(moodIcon(niveau), Category.MOOD.tone())`, titre = libellé du niveau, complément = heure puis `factorsLine`), qui ouvre `EntryDetails` ; puis, quand il y a au moins deux points sur 30 jours, la ligne « 30 derniers jours » avec un `Sparkline` de 44 dp de haut dont la description de contenu est « Humeur moyenne par jour sur 30 jours, de <min> à <max> sur 5 ».
  - `NavCard` « Historique de l'humeur » (complément « N notes » ou « Aucune note pour l'instant », en tête `CategoryBadge(Category.MOOD)`) vers un sous-écran `SubHeader("Humeur", onBack)` : `EmptyState` sans note, sinon notes groupées par jour (`SectionLabel` = `Dates.display(…, short = true)` du jour) dans des `CarnetCard`, une `ListRow` par note comme ci-dessus ; chaque ligne ouvre `EntryDetails` ; « Modifier » y ouvre `MoodForm(prior = entry)` et la sauvegarde appelle `vm.saveEntry(input, entry)`. `BackHandler` pour revenir de l'historique, comme `MeasuresScreen`.
- `EntryDetails` (dans `CarnetApp.kt`), pour une entrée dont la catégorie est dans `Journal.categories` : l'en-tête montre `IconBadge` de 52 dp (icône `moodIcon(niveau)` pour une humeur, `category.icon` sinon, ton `category.tone()`), sans la ligne de catégorie au-dessus du titre quand elle le répète (humeur) ; la carte de valeur s'intitule « Ressenti » pour une humeur au lieu de « Valeur ». Les plans Sommeil et Prises complètent cette règle (« Qualité de la nuit », « Statut »).
- `CarnetApp` : insérer l'onglet Journal en index 2 et décaler Suivis (3) et Profil (4). Sans profil, l'onglet Journal montre le même écran d'accueil « Créer un profil » que les autres.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests 'fr.carnetsante.JournalDataTest' :app:assembleDebugAndroidTest`
Expected: PASS et compilation des tests instrumentés. Avec un émulateur : `./gradlew :app:connectedDebugAndroidTest` → `MoodFormTest` PASS.

- [ ] **Step 5: Commit**

```bash
git add app
git commit -m "feat: add a Journal tab with a mood note"
```

---

### Task 4: Export du journal (PDF et CSV)

**Files:**
- Modify: `app/src/main/java/fr/carnetsante/storage/Documents.kt:36-72` (extraire `textPdf`)
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt:183-207` (`exportJournal`, extraction de `publish`)
- Create: `app/src/main/java/fr/carnetsante/ui/JournalExportDialog.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/JournalScreen.kt` (action Exporter)
- Modify: `README.md` (section Fonctions), `docs/DEVICE-VALIDATION.md`, `docs/FHIR.md`

**Interfaces:**
- Consumes: `JournalExportRequest`, `JournalExport.csv`, `JournalExport.lines`, `zipFiles`, `OutputFile`, `ChipChoice`, `DateField`, `RadioRow`, `CheckRow`, `Notice`.
- Produces:
  - `fun Documents.textPdf(lines: List<String>): ByteArray` (mise en page actuelle de `summaryPdf`, que `summaryPdf` appelle désormais).
  - `fun CarnetViewModel.exportJournal(request: JournalExportRequest, format: String)` avec `format` `"pdf"` ou `"csv"` ; fichier `journal-<AAAA-MM-JJ>.pdf`, `.csv` (une seule catégorie) ou `.zip` (plusieurs).
  - `private suspend fun CarnetViewModel.publish(bytes: ByteArray, filename: String, mime: String)` : écriture dans `cache/exports/<id>/`, `pendingOutput`, `mutableOutput`, suppression après 10 minutes ; `export` l'utilise aussi.
  - `@Composable fun JournalExportDialog(profileName: String, available: Set<Category>, busy: Boolean, onDismiss: () -> Unit, onExport: (JournalExportRequest, String) -> Unit)`.

- [ ] **Step 1: Write the failing check**

Pas de test JVM possible sur `PdfDocument` ni sur le sélecteur de fichiers : la logique (contenu, périodes, CSV) est déjà testée en tâche 2. Le garde-fou de cette tâche est la compilation et le lint. Ajouter à `docs/DEVICE-VALIDATION.md` la ligne à cocher : « Journal → Exporter, humeur, par semaine, PDF puis CSV : fichiers enregistrés, contenu conforme à l'écran, période sans donnée signalée. ».

- [ ] **Step 2: Implement**

- `JournalExportDialog` : `AlertDialog` « Exporter le journal » ; `CheckRow` par catégorie de `available` (toutes cochées) ; `ChipChoice` « Regrouper par » Jour / Semaine / Mois (Semaine par défaut) ; `DateField` « Du » (aujourd'hui − 29 jours) et « Au » (aujourd'hui) ; `RadioRow` « PDF, pour un professionnel » / « CSV, pour un tableur » ; le même `Notice` que `ExportDialog` (« Ce fichier sera lisible hors du coffre… ») ; bouton « Choisir la destination » actif si une catégorie est cochée, `from <= to` et `!busy`.
- `exportJournal` : `runTask` ; PDF = `Documents.textPdf(JournalExport.lines(...))`, CSV = fichier unique ou `zipFiles` ; types MIME `application/pdf`, `text/csv`, `application/zip` ; `publish(...)`.
- `JournalScreen` : `available = setOf(Category.MOOD)` dans ce plan.
- `Documents.summaryPdf` (PDF de synthèse du Carnet) ignore les entrées dont `category in Journal.categories` ; FHIR, CSV, ZIP et sauvegarde les gardent.
- `README.md` : ajouter à « Fonctions » « Journal : humeur (smiley et curseurs), export PDF ou CSV par jour, semaine ou mois. » et remplacer « Quatre onglets » par « Cinq onglets » en y décrivant **Journal**.
- `docs/FHIR.md` : ajouter au tableau « Humeur, note de sommeil | Observation (`survey`, système `https://carnet.invalid/fhir/CodeSystem/journal`) ».
- L'action Exporter de `ScreenTitle` est un `IconButton` (`Icons.Outlined.IosShare`, description « Exporter le journal »), comme l'export du Carnet si celui-ci utilise une autre icône : reprendre la même.

- [ ] **Step 3: Verify**

Run: `git push` puis lire le check GitHub « Android checks and APK » (`:core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest`).
Expected: succès ; l'APK de test de la PR permet la vérification manuelle ci-dessus.

- [ ] **Step 4: Commit**

```bash
git add app README.md docs/DEVICE-VALIDATION.md docs/FHIR.md
git commit -m "feat: export the journal as PDF or CSV by period"
```
