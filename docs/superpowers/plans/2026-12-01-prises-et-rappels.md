# Journal (3/3) : prises de médicaments et rappels quotidiens — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Enregistrer chaque prise de médicament, ponctuelle ou en réponse à un rappel quotidien programmé sur un traitement en cours, et l'exporter par jour, semaine ou mois.

**Architecture:** Les heures de prise et le mode de rappel s'ajoutent aux champs du traitement (`MedicationStatement`). Une nouvelle catégorie `INTAKE` (`MedicationAdministration`) rejoint `Journal`. Toute la logique de rappel est pure et testée dans `core/Reminders.kt` (calendriers, prochaine échéance avec changements d'heure, doses du jour, intégration des réponses). Côté Android, un petit paquet `fr.carnetsante.reminders` recopie les calendriers hors du coffre (sans nom en mode discret), programme les alarmes, affiche les notifications et met les réponses en attente jusqu'au prochain déverrouillage.

**Tech Stack:** Kotlin 2.1, Compose Material 3, `AlarmManager`, `NotificationCompat` (androidx.core, déjà présent par transitivité), `SharedPreferences`, kotlinx.serialization, JUnit 4, HAPI FHIR 7.6.1 (tests).

**Spec:** [../specs/2026-12-01-journal-sommeil-humeur-prises-design.md](../specs/2026-12-01-journal-sommeil-humeur-prises-design.md)

**Prérequis :** plan [Journal (1/3) : humeur](2026-12-01-journal-humeur.md) terminé. Indépendant du plan Sommeil ; si celui-ci est fait, `Category.INTAKE` se place après `SLEEP`.

## Global Constraints

- Mêmes contraintes globales que le plan 1/3 (base de branche, SDK, aucune dépendance nouvelle, coffre sans migration, CI GitHub, commits en anglais), y compris sa section « Design » et l'écriture des dates-heures par `fhirDateTime`.
- Ce qui est écrit hors du coffre peut être altéré ou périmé : sa lecture ne doit jamais empêcher d'ouvrir le coffre (réponse illisible ignorée, erreur d'intégration signalée par un message sans bloquer le déverrouillage).
- Un instant prévu se compare par sa valeur (`Instant`), jamais par son texte.
- Rappels uniquement quotidiens, 1 à 8 heures par jour au format `HH:MM`, pour un traitement actif (`Entry.active`) au statut `active` (« En cours »), du jour de début au jour de fin inclus (date partielle de fin : dernier jour du mois ou de l'année).
- Modes de rappel (`details["reminder"]`) : `off` « Pas de rappel » (défaut), `on` « Rappel discret », `named` « Rappel avec le nom du médicament ».
- Hors du coffre (`SharedPreferences` `carnet_reminders`, sauvegarde Android déjà désactivée) on n'écrit que : identifiant opaque du traitement et du profil, heures, dates de début et de fin, réponses en attente (identifiant, heure prévue, réponse, heure de réponse) et, en mode `named` seulement, le libellé `"Prénom · médicament · dose"`.
- Notification discrète : titre « Rappel de prise », texte « Prévue à 08:00 » ; version publique (écran verrouillé) « Carnet Santé · Rappel de médicament ». Actions « Pris », « Plus tard » (10 minutes), « Pas pris ».
- Une réponse depuis la notification n'ouvre pas le coffre : elle est mise en attente puis intégrée au déverrouillage suivant, une seule prise par traitement et par heure prévue.
- Statuts de prise : `completed` « Prise », `not-done` « Non prise ». Une prise répondant à un rappel est datée de l'heure de la réponse (`completed`) ou de l'heure prévue (`not-done`).
- Extensions locales : `https://carnet.invalid/fhir/StructureDefinition/reminder` (`valueCode`) sur le traitement, `https://carnet.invalid/fhir/StructureDefinition/scheduled-time` (`valueDateTime`) sur la prise.
- Les receveurs internes ne sont pas exportés ; seul le receveur des diffusions système (`BOOT_COMPLETED`…) l'est, et il ne fait que reprogrammer.

## Review Focus

1. **Changement d'heure** : un rappel de 02:30 le jour du passage à l'heure d'été sonne à 03:30, et une seule fois le jour du retour à l'heure d'hiver. Testé en tâche 3 (`springForwardFiresAfterTheGap`, `fallBackFiresOnce`).
2. **Traitement suspendu, terminé ou supprimé** : plus de rappel, et une réponse en attente pour un traitement supprimé est ignorée. Testé en tâche 3 (`schedulesComeFromActiveTreatmentsOnly`, `respectsStartAndEnd`, `mergeIsIdempotentAndDropsUnknownTreatments`).
3. **Double réponse** (« Pris » sur la notification puis dans l'appli, ou deux appuis) : une seule prise. Testé en tâche 3 (`mergeIsIdempotentAndDropsUnknownTreatments`, `dueOnMarksAnsweredDoses`).
4. **Coffre verrouillé au moment de la réponse** : rien n'est perdu, et en mode discret aucun nom de médicament ni de personne n'est écrit hors du coffre. Testé en tâche 3 (`discreetScheduleHasNoLabel`) et vérifié sur appareil en tâche 5.
5. **Redémarrage, changement de fuseau, mise à jour de l'appli, notifications ou alarmes exactes refusées** : les rappels reviennent, et un refus est visible dans les réglages. Vérifié sur appareil en tâche 5 (liste `docs/DEVICE-VALIDATION.md`).

---

### Task 1: Heures de prise et mode de rappel sur un traitement

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Vocabulary.kt` (`FieldKind.TIMES`, `reminderModes`, `fields(TREATMENT)`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Clinical.kt` (`detail` pour `TIMES`, branche `MedicationStatement`, `details`)
- Modify: `app/src/main/java/fr/carnetsante/ui/Components.kt` (nouveau `TimesField`)
- Modify: `app/src/main/java/fr/carnetsante/ui/RecordFields.kt` (`DetailFields` : `FieldKind.TIMES`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/TreatmentReminderTest.kt`
- Modify test: `core/src/test/kotlin/fr/carnetsante/core/FhirConformanceTest.kt`

**Interfaces:**
- Consumes: `Clinical.create`, `Clinical.details`, `TimeField` (sélecteur d'heure existant).
- Produces:
  - `FieldKind.TIMES` ; valeur normalisée `"08:00,20:00"` (triée, sans doublon) ; `FieldSpec.display("08:00,20:00") == "08:00 · 20:00"`.
  - `Vocabulary.reminderModes: List<Option>` ; `fields(TREATMENT)` se termine par `FieldSpec("times", "Heures de prise", FieldKind.TIMES, supporting = "Par exemple 08:00 et 20:00")` et `FieldSpec("reminder", "Rappel quotidien", FieldKind.CHOICE, reminderModes, "off")`.
  - `MedicationStatement.dosage[0].timing.repeat.timeOfDay = ["08:00:00", "20:00:00"]` ; extension racine `reminder` quand le mode n'est pas `off`.
  - `Clinical.details(treatment)` renvoie `"times"` et `"reminder"` (absent si `off`).
  - `@Composable fun TimesField(label: String, value: String, onChange: (String) -> Unit, supporting: String? = null)`.

- [ ] **Step 1: Write the failing tests**

```kotlin
class TreatmentReminderTest {
    private fun treatment(details: Map<String, String>) = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01",
        details = mapOf("status" to "active", "dose" to "1 comprimé") + details))

    @Test fun timesAreStoredAsTimeOfDay() {
        val e = treatment(mapOf("times" to "20:00, 08:00,08:00", "reminder" to "on"))
        val repeat = e.resource.array("dosage")[0].jsonObject.obj("timing").obj("repeat")
        assertEquals(listOf("08:00:00", "20:00:00"), repeat.array("timeOfDay").map { it.jsonPrimitive.content })
        assertEquals("08:00,20:00", Clinical.details(e)["times"]); assertEquals("on", Clinical.details(e)["reminder"])
        assertTrue(Clinical.detailLines(e).contains("Heures de prise" to "08:00 · 20:00"))
    }
    @Test fun noReminderByDefault() {
        val e = treatment(mapOf("times" to "08:00"))
        assertNull(Clinical.details(e)["reminder"]); assertFalse(e.resource.containsKey("extension"))
    }
    @Test fun invalidTimesAndReminderWithoutTimesAreRejected() {
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("times" to "8h")) }
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("times" to "25:00")) }
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("times" to (0..8).joinToString(",") { "0$it:00" })) }
        assertFailsWith<IllegalArgumentException> { treatment(mapOf("reminder" to "named")) }
    }
}
```

Dans `FhirConformanceTest`, le traitement « Lévothyroxine » de `detailed` passe au statut `active` sans date de fin et reçoit `"times" to "08:00"` et `"reminder" to "named"`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.TreatmentReminderTest'`
Expected: FAIL (`timeOfDay` absent, aucune erreur levée pour `8h`).

- [ ] **Step 3: Implement**

- `detail()` de `Clinical.create` : pour `TIMES`, découper sur `,`, `trim`, `LocalTime.parse` au format `HH:mm` (« Heures de prise : format HH:MM. »), dédupliquer, trier, au plus 8 (« 8 heures de prise au maximum. »).
- Branche `MedicationStatement` : le `dosage` est écrit dès que dose, fréquence, voie ou heures existent ; `timing` peut porter `code` et `repeat`. Mode différent de `off` sans heure : « Ajoutez au moins une heure de prise pour activer le rappel. ».
- `TimesField` : même mise en page que `ChipChoice` (libellé `labelLarge`, puis `FlowRow`) : une `InputChip` par heure (« 08:00 », icône de suppression avec description « Retirer 08:00 »), une `AssistChip` « Ajouter une heure » (`Icons.Outlined.Add`) qui ouvre le même sélecteur d'heure que `TimeField` (extraire le dialogue en `TimePickerDialog` privé partagé) ; texte d'aide `supporting` dessous en `bodySmall`. `DetailFields` : `FieldKind.TIMES -> TimesField(...)`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core app/src/main/java/fr/carnetsante/ui/Components.kt app/src/main/java/fr/carnetsante/ui/RecordFields.kt
git commit -m "feat: record intake times and a reminder mode on treatments"
```

---

### Task 2: Catégorie « Prises de médicaments »

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (`Category.INTAKE`, `Snapshot.validate`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Vocabulary.kt` (`FieldKind.HIDDEN`, `intakeStatuses`, `fields(INTAKE)`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Journal.kt` (branche `INTAKE`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Clinical.kt` (`when` exhaustif : `Category.INTAKE -> "MedicationAdministration"`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Fhir.kt` (`category`, liste des types dont `subject` est réécrit dans `export`, `known`, `validateRequiredFields`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Clinical.kt` (`detailLines` ignore les champs `HIDDEN`)
- Modify: `docs/FHIR.md`
- Modify: `app/src/main/java/fr/carnetsante/ui/Theme.kt` (`INTAKE` → `Hue.VIOLET`, `Icons.Outlined.TaskAlt`, « Prise de médicament »)
- Modify: `app/src/main/java/fr/carnetsante/ui/RecordFields.kt` (`FieldKind.HIDDEN -> Unit`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/IntakeTest.kt`
- Modify test: `core/src/test/kotlin/fr/carnetsante/core/FhirConformanceTest.kt`

**Interfaces:**
- Consumes: `Journal.create`, `Journal.details`, `Journal.summary`, `Fhir.export` (inclusion des ressources référencées).
- Produces:
  - `Category.INTAKE` (label `"Prises de médicaments"`) ; `Journal.categories` la contient.
  - `Vocabulary.intakeStatuses` ; `fields(INTAKE)` = `dose` (TEXT), `intakeStatus` (CHOICE, défaut `completed`), `treatment` (HIDDEN), `scheduled` (HIDDEN).
  - Saisie : `ClinicalInput(Category.INTAKE, "<médicament>", "<date-heure avec décalage>", notes, details = mapOf("dose" to …, "intakeStatus" to …, "treatment" to "<id>", "scheduled" to "<date-heure>"))`.
  - `Journal.details(intake)` relit ces quatre clés ; `Journal.summary(intake)` = `"Prise · 1 comprimé"` ou `"Non prise"`.
  - `Snapshot.validate()` refuse une prise **saisie dans l'application** (`Source.MANUAL`) liée à un traitement d'un autre profil (« Prise liée au traitement d'un autre profil. ») ; une référence vers un traitement supprimé reste permise (l'historique est conservé). Une prise importée (`Source.FHIR`) garde la référence de son fichier, qui peut par hasard désigner une entrée d'un autre profil du coffre (export d'un profil réimporté dans un autre) : elle n'est pas refusée.
  - `fun Journal.treatment(snapshot: Snapshot, intake: Entry): Entry?` : le traitement lié, cherché par identifiant **dans le même profil** uniquement ; c'est le seul chemin utilisé par les rapports, les écrans et les rappels pour suivre le lien.
  - Dose : FHIR R4 impose `dosage.dose` ou `dosage.rate[x]` dès que `dosage` existe (invariant `mad-1`). La dose saisie est donc toujours gardée telle quelle dans l'extension `https://carnet.invalid/fhir/StructureDefinition/intake-dose` (`valueString`), seule source relue par `Journal.details` ; et quand elle commence par un nombre (« 1 comprimé », « 2,5 mL »), `dosage` est aussi écrit avec `text` et `dose` (`value`, `unit` = le reste du texte, omis s'il est vide).
  - `Clinical.detailLines` et la recherche n'affichent pas les champs `HIDDEN` (identifiant du traitement, heure prévue brute).
  - `Fhir.known` contient `MedicationAdministration` ; `validateRequiredFields` exige pour ce type `status`, un médicament et `effectiveDateTime` ou `effectivePeriod`.

- [ ] **Step 1: Write the failing tests**

```kotlin
class IntakeTest {
    private val treatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01", details = mapOf("status" to "active")))
    private fun intake(profileId: String = "p1", details: Map<String, String> = mapOf("dose" to "1 comprimé", "treatment" to treatment.id, "scheduled" to "2026-12-01T08:00:00+01:00")) =
        Clinical.create(profileId, ClinicalInput(Category.INTAKE, "Lévothyroxine 75 µg", "2026-12-01T08:04:00+01:00", details = details))

    @Test fun intakeIsAMedicationAdministration() {
        val r = intake().resource
        assertEquals("MedicationAdministration", r.text("resourceType")); assertEquals("completed", r.text("status"))
        assertEquals("MedicationStatement/${treatment.id}", r.array("supportingInformation")[0].jsonObject.text("reference"))
        assertEquals("1 comprimé", r.obj("dosage").text("text"))
        assertEquals("Prise · 1 comprimé", Clinical.summary(intake()))
        assertEquals("2026-12-01T08:00:00+01:00", Clinical.details(intake())["scheduled"])
    }
    @Test fun skippedDoseAndOneOffIntake() {
        assertEquals("not-done", intake(details = mapOf("intakeStatus" to "not-done")).resource.text("status"))
        assertFalse(intake(details = emptyMap()).resource.containsKey("supportingInformation"))
        assertFailsWith<IllegalArgumentException> { Clinical.create("p1", ClinicalInput(Category.INTAKE, "Paracétamol", "2026-12-01")) }
    }
    @Test fun intakeCannotPointToAnotherProfilesTreatment() {
        val profiles = listOf(Profile("p1", "Sam"), Profile("p2", "Lou"))
        assertFailsWith<IllegalArgumentException> { Snapshot(profiles = profiles, entries = listOf(treatment, intake("p2"))).validate() }
        // An imported intake keeps the reference of its file: it is not followed across profiles, and not refused.
        val imported = intake("p2").copy(source = Source.FHIR, sourceKey = "MedicationAdministration/x")
        val state = Snapshot(profiles = profiles, entries = listOf(treatment, imported)).validate()
        assertNull(Journal.treatment(state, imported))
        assertEquals(treatment.id, Journal.treatment(Snapshot(profiles = profiles, entries = listOf(treatment, intake())), intake())?.id)
    }
    @Test fun doseIsKeptAsTypedAndStructuredWhenItStartsWithANumber() {
        val counted = intake(details = mapOf("dose" to "2,5 mL")).resource
        assertEquals("2,5 mL", counted.obj("dosage").text("text")); assertEquals("mL", counted.obj("dosage").obj("dose").text("unit"))
        assertEquals(2.5, counted.obj("dosage").obj("dose")["value"]!!.jsonPrimitive.double, 0.001)
        val worded = intake(details = mapOf("dose" to "une cuillère"))
        assertFalse(worded.resource.containsKey("dosage")); assertEquals("une cuillère", Clinical.details(worded)["dose"])
        assertEquals("Prise · une cuillère", Clinical.summary(worded))
    }
    @Test fun hiddenFieldsAreNotShown() {
        assertEquals(listOf("Dose" to "1 comprimé", "Statut" to "Prise"), Clinical.detailLines(intake()))
    }
    @Test fun exportingIntakesBringsTheirTreatmentAndRoundTrips() {
        val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(treatment, intake()))
        val bundle = Fhir.export(state, Selection("p1", category = Category.INTAKE))
        val types = bundle.array("entry").map { it.jsonObject.obj("resource").text("resourceType") }
        assertTrue("MedicationStatement" in types && "MedicationAdministration" in types)
        assertEquals(Category.INTAKE, Fhir.category(intake().resource))
    }
}
```

Dans `FhirConformanceTest`, exclure aussi `INTAKE` de la boucle générique (déjà fait via `Journal.categories`) et ajouter une prise liée au traitement « Lévothyroxine » de `detailed` (même `id` réutilisé via `Clinical.create(..., id = "levothyrox")`).

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.IntakeTest'`
Expected: FAIL at compilation, `Unresolved reference 'INTAKE'`.

- [ ] **Step 3: Implement**

Branche `INTAKE` de `Journal.create` : date lisible par `OffsetDateTime.parse` (« Indiquez l'heure de la prise. ») ; `intakeStatus` dans `intakeStatuses` ; `treatment` vide ou conforme à `[A-Za-z0-9.-]{1,64}` ; `scheduled` vide ou `OffsetDateTime` valide. Ressource : `status`, `medicationCodeableConcept.text`, `subject`, `effectiveDateTime`, extension `intake-dose` si dose (et `dosage` avec `text` et `dose` quand la dose commence par un nombre), `supportingInformation` si traitement, extension `scheduled-time` si heure prévue, `note` si commentaire. `fields(INTAKE)` : `intakeStatus` porte le libellé « Statut ». `docs/FHIR.md` : ajouter « Prise de médicament | MedicationAdministration » et les extensions `reminder`, `scheduled-time`, `intake-dose`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core docs/FHIR.md app/src/main/java/fr/carnetsante/ui/Theme.kt app/src/main/java/fr/carnetsante/ui/RecordFields.kt
git commit -m "feat: store medication intakes as MedicationAdministration"
```

---

### Task 3: Logique des rappels (calendriers, échéances, doses du jour, réponses)

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/Reminders.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/RemindersTest.kt`

**Interfaces:**
- Consumes: `Clinical.details`, `Clinical.create`, `Category.INTAKE`, `Category.TREATMENT`.
- Produces:
  - `@Serializable data class ReminderSchedule(val id: String, val profileId: String, val times: List<String>, val start: String = "", val end: String = "", val label: String = "")` — `id` = id du traitement ; `start`/`end` en `AAAA-MM-JJ` ou vides.
  - `@Serializable data class PendingIntake(val treatmentId: String, val scheduled: String, val status: String, val recordedAt: String)`
  - `data class Dose(val treatment: Entry, val scheduled: ZonedDateTime, val intake: Entry?)`
  - `object Reminders { const val SNOOZE_MINUTES = 10L; fun schedules(snapshot: Snapshot): List<ReminderSchedule>; fun next(schedule: ReminderSchedule, after: ZonedDateTime): ZonedDateTime?; fun dueOn(snapshot: Snapshot, profileId: String, day: LocalDate, zone: ZoneId): List<Dose>; fun merge(snapshot: Snapshot, pending: List<PendingIntake>): Snapshot }`
  - `schedules` : triés par `id` ; `label` = `"<prénom> · <titre> · <dose>"` (dose omise si vide) en mode `named`, `""` sinon.
  - `next` : première occurrence strictement après `after`, dans le fuseau de `after`, construite avec `ZonedDateTime.of(jour, heure, zone)` (un trou d'heure d'été décale vers l'avant, un recouvrement garde le premier décalage) ; `null` après `end`.
  - `schedules` : `start` = jour de début du traitement (date partielle : premier jour du mois ou de l'année) ; `end` = jour de fin (date partielle : dernier jour du mois ou de l'année).
  - `dueOn` : doses du jour pour les traitements qui ont un rappel (mode `on` ou `named`) et couvrent ce jour, triées par heure puis titre ; `intake` = prise active du même traitement (`Journal.treatment`) dont `scheduled` désigne le même instant.
  - `merge` : ignore un traitement inconnu, un statut inconnu, une date illisible (`scheduled` ou `recordedAt`) et une réponse déjà intégrée (même traitement, même instant prévu, y compris deux fois dans `pending`) ; ne lève jamais d'exception pour une réponse invalide ; crée la prise avec `notes = "Réponse au rappel"`, la dose actuelle du traitement et la date décrite dans les contraintes globales (écrite par `fhirDateTime`).

- [ ] **Step 1: Write the failing tests**

```kotlin
class RemindersTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun z(s: String) = ZonedDateTime.parse(s).withZoneSameInstant(paris)
    private fun treatment(id: String, times: String = "08:00,20:00", reminder: String = "on", status: String = "active", start: String = "2026-11-01", end: String = "") =
        Clinical.create("p2", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", start,
            details = mapOf("status" to status, "dose" to "1 comprimé", "times" to times, "reminder" to reminder, "endDate" to end)), id = id)
    private fun state(vararg e: Entry) = Snapshot(profiles = listOf(Profile("p2", "Lou")), entries = e.toList())
    private fun schedule(times: List<String>, start: String = "", end: String = "") = ReminderSchedule("t", "p2", times, start, end)

    @Test fun schedulesComeFromActiveTreatmentsOnly() {
        val s = state(treatment("a"), treatment("b", status = "on-hold"), treatment("c", reminder = "off"), treatment("d").copy(active = false))
        assertEquals(listOf("a"), Reminders.schedules(s).map { it.id })
        assertEquals(listOf("08:00", "20:00"), Reminders.schedules(s).single().times)
    }
    @Test fun discreetScheduleHasNoLabel() {
        assertEquals("", Reminders.schedules(state(treatment("a"))).single().label)
        assertEquals("Lou · Lévothyroxine 75 µg · 1 comprimé", Reminders.schedules(state(treatment("a", reminder = "named"))).single().label)
    }
    @Test fun nextIsTheFollowingTime() {
        assertEquals(z("2026-12-01T20:00:00+01:00"), Reminders.next(schedule(listOf("08:00", "20:00")), z("2026-12-01T09:00:00+01:00")))
        assertEquals(z("2026-12-02T08:00:00+01:00"), Reminders.next(schedule(listOf("08:00", "20:00")), z("2026-12-01T20:00:00+01:00")))
    }
    @Test fun respectsStartAndEnd() {
        assertEquals(z("2026-12-05T08:00:00+01:00"), Reminders.next(schedule(listOf("08:00"), start = "2026-12-05"), z("2026-12-01T09:00:00+01:00")))
        assertNull(Reminders.next(schedule(listOf("08:00"), end = "2026-12-02"), z("2026-12-02T21:00:00+01:00")))
        assertEquals("2027-01-31", Reminders.schedules(state(treatment("a", end = "2027-01"))).single().end)
    }
    @Test fun springForwardFiresAfterTheGap() {
        assertEquals(ZonedDateTime.of(2027, 3, 28, 3, 30, 0, 0, paris), Reminders.next(schedule(listOf("02:30")), ZonedDateTime.of(2027, 3, 28, 1, 0, 0, 0, paris)))
    }
    @Test fun fallBackFiresOnce() {
        val first = Reminders.next(schedule(listOf("02:30")), ZonedDateTime.of(2026, 10, 25, 1, 0, 0, 0, paris))!!
        assertEquals(ZoneOffset.ofHours(2), first.offset)
        assertEquals(LocalDate.parse("2026-10-26"), Reminders.next(schedule(listOf("02:30")), first)!!.toLocalDate())
    }
    @Test fun mergeIsIdempotentAndDropsUnknownTreatments() {
        val p = PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:07:00+01:00")
        val merged = Reminders.merge(state(treatment("a")), listOf(p, p, p.copy(treatmentId = "gone")))
        val intake = merged.entries.single { it.category == Category.INTAKE }
        assertEquals("2026-12-01T08:07:00+01:00", intake.date); assertEquals("a", Clinical.details(intake)["treatment"])
        assertEquals(merged, Reminders.merge(merged, listOf(p)))
        val skipped = Reminders.merge(state(treatment("a")), listOf(p.copy(status = "not-done"))).entries.single { it.category == Category.INTAKE }
        assertEquals("2026-12-01T08:00:00+01:00", skipped.date)
    }
    @Test fun unreadableAnswersAreDroppedWithoutFailing() {
        val bad = listOf(PendingIntake("a", "demain", "completed", "2026-12-01T08:07:00+01:00"), PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", ""),
            PendingIntake("a", "2026-12-01T08:00:00+01:00", "peut-être", "2026-12-01T08:07:00+01:00"))
        assertEquals(state(treatment("a")), Reminders.merge(state(treatment("a")), bad))
    }
    @Test fun sameInstantWrittenDifferentlyIsOneDose() {
        val p = PendingIntake("a", "2026-12-01T08:00+01:00", "completed", "2026-12-01T08:07:00+01:00")
        val merged = Reminders.merge(state(treatment("a")), listOf(p, p.copy(scheduled = "2026-12-01T07:00:00Z")))
        assertEquals(1, merged.entries.count { it.category == Category.INTAKE })
        assertNotNull(Reminders.dueOn(merged, "p2", LocalDate.parse("2026-12-01"), paris)[0].intake)
    }
    @Test fun dueOnMarksAnsweredDoses() {
        val p = PendingIntake("a", "2026-12-01T08:00:00+01:00", "completed", "2026-12-01T08:07:00+01:00")
        val doses = Reminders.dueOn(Reminders.merge(state(treatment("a")), listOf(p)), "p2", LocalDate.parse("2026-12-01"), paris)
        assertEquals(listOf("08:00", "20:00"), doses.map { it.scheduled.toLocalTime().toString() })
        assertNotNull(doses[0].intake); assertNull(doses[1].intake)
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.RemindersTest'`
Expected: FAIL at compilation, `Unresolved reference 'Reminders'`.

- [ ] **Step 3: Implement `Reminders`**

`next` parcourt les jours à partir de `premier = max(after.toLocalDate(), start)` jusqu'à `premier + 2` (ou `end` s'il est plus proche) et renvoie le premier candidat `> after` (un début dans le futur donne donc la première heure de ce jour-là). `merge` traite les réponses une à une sur l'instantané en cours de construction, puis appelle `validate()`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core
git commit -m "feat: compute daily reminder schedules and merge reminder answers"
```

---

### Task 4: Rapport des prises par période

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/JournalReport.kt` (`IntakeRow`, `JournalReport.intakes`, sections de `JournalExport`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/IntakeReportTest.kt`

**Interfaces:**
- Consumes: `Periods`, `Journal.details`, `csvLine`.
- Produces:
  - `data class IntakeRow(val period: Period, val medication: String, val taken: Int, val skipped: Int)` — `medication` = titre actuel du traitement lié s'il existe encore, sinon titre de la prise ; lignes triées par période puis médicament.
  - `fun JournalReport.intakes(snapshot: Snapshot, profileId: String, granularity: Granularity, from: LocalDate, to: LocalDate, zone: ZoneId): List<IntakeRow>`
  - `JournalExport.csv` : `prises-<jour|semaine|mois>.csv`, en-tête `periode,debut,fin,medicament,prises,non_prises`.
  - `JournalExport.lines` : section `"PRISES DE MÉDICAMENTS"` en dernier ; `"<libellé> — Lévothyroxine 75 µg : 6 prises, 1 non prise"` ; sans ligne : `"Aucune prise sur la période."`.

- [ ] **Step 1: Write the failing tests**

```kotlin
class IntakeReportTest {
    private val paris = ZoneId.of("Europe/Paris")
    private fun d(s: String) = LocalDate.parse(s)
    private val treatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine 75 µg", "2026-11-01", details = mapOf("status" to "active")), id = "levo")
    private fun intake(at: String, status: String = "completed", title: String = "Lévothyroxine", treatmentId: String = "levo") =
        Clinical.create("p1", ClinicalInput(Category.INTAKE, title, at, details = mapOf("intakeStatus" to status, "treatment" to treatmentId)))
    private val state = Snapshot(profiles = listOf(Profile("p1", "Sam")), entries = listOf(treatment,
        intake("2026-12-01T08:00:00+01:00"), intake("2026-12-02T08:00:00+01:00", "not-done"),
        intake("2026-12-02T14:00:00+01:00", title = "Paracétamol 1 g", treatmentId = "")))

    @Test fun weekCountsTakenAndSkippedPerMedication() {
        val rows = JournalReport.intakes(state, "p1", Granularity.WEEK, d("2026-11-30"), d("2026-12-06"), paris)
        assertEquals(listOf("Lévothyroxine 75 µg" to (1 to 1), "Paracétamol 1 g" to (1 to 0)), rows.map { it.medication to (it.taken to it.skipped) })
    }
    @Test fun exportAddsAnIntakeFileAndSection() {
        val request = JournalExportRequest("p1", setOf(Category.INTAKE), Granularity.DAY, d("2026-12-02"), d("2026-12-02"))
        assertEquals("periode,debut,fin,medicament,prises,non_prises", JournalExport.csv(state, request, paris).getValue("prises-jour.csv").lines()[0])
        assertTrue(JournalExport.lines(state, request, paris).contains("02/12/2026 — Lévothyroxine 75 µg : 0 prise, 1 non prise"))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :core:test --tests 'fr.carnetsante.core.IntakeReportTest'`
Expected: FAIL at compilation, `Unresolved reference 'intakes'`.

- [ ] **Step 3: Implement `JournalReport.intakes` and the export section**

Accords : « 0 prise », « 1 prise », « 2 prises » ; idem « non prise(s) ».

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core
git commit -m "feat: summarise medication intakes by day, week or month"
```

---

### Task 5: Rappels Android (alarmes, notifications, réponses en attente)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/reminders/ReminderStore.kt`
- Create: `app/src/main/java/fr/carnetsante/reminders/ReminderScheduler.kt`
- Create: `app/src/main/java/fr/carnetsante/reminders/ReminderNotifications.kt`
- Create: `app/src/main/java/fr/carnetsante/reminders/ReminderReceiver.kt`
- Create: `app/src/main/java/fr/carnetsante/reminders/ReminderBootReceiver.kt`
- Create: `app/src/main/res/drawable/ic_notification.xml` (vecteur monochrome 24 dp)
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt` (`UiState.reminderPrompt`, synchronisation, intégration des réponses)
- Modify: `app/src/main/java/fr/carnetsante/MainActivity.kt` (intention de rappel, permission de notification, réglage des alarmes exactes)
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt`, `ProfileScreen.kt`, `SettingsScreen.kt` (paramètres `onAllowNotifications` et `onAllowExactAlarms`, section « Rappels de médicaments »)
- Modify: `docs/DEVICE-VALIDATION.md`

**Interfaces:**
- Consumes: `Reminders.schedules`, `Reminders.next`, `Reminders.merge`, `Reminders.SNOOZE_MINUTES`, `ReminderSchedule`, `PendingIntake`.
- Produces:
  - `class ReminderStore(context: Context) { fun schedules(): List<ReminderSchedule>; fun replace(schedules: List<ReminderSchedule>): Boolean; fun pending(): List<PendingIntake>; fun addPending(p: PendingIntake); fun removePending(done: List<PendingIntake>) }` — `SharedPreferences("carnet_reminders")`, JSON kotlinx, `commit()`, toutes les méthodes sous un verrou d'objet commun au processus ; `replace` renvoie `true` si la liste a changé.
  - `class ReminderScheduler(context: Context, store: ReminderStore) { fun apply(now: ZonedDateTime = ZonedDateTime.now()); fun scheduleNext(id: String, after: ZonedDateTime); fun snooze(id: String, occurrence: String); fun canExact(): Boolean }` — une alarme par traitement (donnée d'intention `carnet-reminder://<id>`), une alarme de report distincte (`carnet-reminder://<id>/snooze`) ; `apply` annule les alarmes des identifiants disparus (liste gardée par le store) ; `setExactAndAllowWhileIdle` si `canScheduleExactAlarms()`, sinon `setAndAllowWhileIdle`, en `RTC_WAKEUP`.
  - `object ReminderNotifications { const val CHANNEL = "rappels-medicaments"; fun ensureChannel(context: Context); fun show(context: Context, schedule: ReminderSchedule, occurrence: ZonedDateTime); fun cancel(context: Context, id: String, occurrence: String); fun enabled(context: Context): Boolean }` — identifiant de notification `(id + occurrence).hashCode()`.
  - `ReminderReceiver` (non exporté) : actions `fr.carnetsante.reminder.FIRE`, `.TAKEN`, `.SKIPPED`, `.SNOOZE` ; extras `id`, `occurrence` (ISO), `snoozed`.
  - `ReminderBootReceiver` (exporté) : `BOOT_COMPLETED`, `TIME_SET`, `TIMEZONE_CHANGED`, `MY_PACKAGE_REPLACED`, `AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` → `ReminderScheduler.apply()`.
  - `const val ACTION_OPEN_REMINDER = "fr.carnetsante.OPEN_REMINDER"` (intention d'activité de la notification).
  - Dans `CarnetViewModel.kt`, à côté de `UiState` : `data class ReminderPrompt(val treatmentId: String, val occurrence: String)` et `data class ReminderAccess(val notifications: Boolean = true, val exactAlarms: Boolean = true)` ; `UiState.reminderPrompt: ReminderPrompt? = null`, `UiState.reminderAccess: ReminderAccess = ReminderAccess()` (relu à chaque `resumed()` et au déverrouillage ; les écrans ne lisent jamais eux-mêmes les permissions) ; `CarnetViewModel.openReminder(treatmentId: String, occurrence: String)`, `dismissReminderPrompt()`, `resumed()` ; `val reminders: ReminderStore`, `val scheduler: ReminderScheduler`.
  - `CarnetApp(…, onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit)`, transmis à `ProfileScreen` puis `SettingsScreen` (et à `JournalScreen` en tâche 6).
  - Identifiant de notification : `(id + Instant de l'occurrence en secondes).hashCode()`, pour qu'une même échéance écrite différemment désigne la même notification.

- [ ] **Step 1: Write the device checklist (the failing check for this task)**

Les classes de cette tâche n'ont pas de logique propre testable sur la JVM : la logique est dans `Reminders` (tâche 3). Ajouter à `docs/DEVICE-VALIDATION.md`, section « Rappels de médicaments », ces cases, qui échouent tant que la tâche n'est pas faite :
- Traitement en cours, rappel discret à H+2 min, écran éteint : notification « Rappel de prise · Prévue à HH:MM », aucun nom visible sur l'écran verrouillé.
- `adb shell dumpsys deviceidle force-idle` puis attente de l'heure : la notification arrive (heure exacte autorisée) ou à quelques minutes près (refusée, avis dans Réglages).
- « Pris » sur la notification, coffre verrouillé, puis déverrouillage : une prise apparaît dans « Prises du jour », une seule même après un second « Pris ».
- « Plus tard » : la notification revient 10 minutes après.
- Redémarrage du téléphone, puis changement manuel de fuseau horaire : le rappel suivant sonne à l'heure locale prévue.
- Traitement passé à « Suspendu » ou supprimé : plus de notification.
- Notifications refusées : Réglages → « Rappels de médicaments » l'indique avec un bouton pour corriger.
- `adb shell run-as fr.carnetsante cat shared_prefs/carnet_reminders.xml` en mode discret : ni nom de médicament ni prénom.

- [ ] **Step 2: Implement the Android pieces**

- Manifeste : `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED` ; `<receiver android:name=".reminders.ReminderReceiver" android:exported="false" />` ; `ReminderBootReceiver` exporté avec un `intent-filter` pour chacune de ses actions.
- `ReminderReceiver.onReceive` : `FIRE` → retrouver le calendrier ; s'il existe encore, afficher la notification ; si `snoozed` est faux, `scheduleNext(id, occurrence)`. `TAKEN`/`SKIPPED` → `addPending(PendingIntake(id, occurrence, "completed"|"not-done", maintenant ISO avec décalage))` puis `cancel`. `SNOOZE` → `snooze(id, occurrence)` puis `cancel`.
- Notification : `NotificationCompat`, catégorie `CATEGORY_REMINDER`, priorité haute, `setAutoCancel(true)`, `VISIBILITY_PRIVATE` avec version publique ; titre = `label` ou « Rappel de prise » ; texte « Prévue à HH:MM » ; trois actions en `PendingIntent.getBroadcast` vers `ReminderReceiver` ; toucher = `PendingIntent.getActivity` vers `MainActivity` avec `ACTION_OPEN_REMINDER` (pas de trampoline par un receveur) ; toutes les `PendingIntent` en `FLAG_IMMUTABLE`, données d'intention distinctes par action. Ne rien poster si `enabled()` est faux.
- `CarnetViewModel` :
  - Dans `unlock()`, sous `sessionMutex` juste après `repo.open()` : intégrer `reminders.pending()` avec `repo.update { Reminders.merge(it, pending) }` puis `removePending(pending)` (pas de `runTask`, qui serait ignoré pendant la synchronisation Health Connect qui suit). Cette intégration est enveloppée : si elle échoue, le coffre s'ouvre quand même, les réponses restent en attente et un message le dit (« Les réponses aux rappels n'ont pas pu être enregistrées. »).
  - Dans `saveEntry`, après l'écriture d'une prise liée à un traitement avec une heure prévue : `ReminderNotifications.cancel(...)` de cette échéance, pour qu'une réponse donnée dans l'appli retire la notification encore affichée.
  - Dans le collecteur de `observe(repo)` : `if (reminders.replace(Reminders.schedules(snapshot))) scheduler.apply()` hors du thread principal. Le verrouillage ne modifie pas les calendriers ; une restauration ou une suppression de profil les recalcule par ce même chemin.
  - `resumed()` : si le coffre est ouvert et que des réponses attendent, les intégrer par `runTask`.
  - `openReminder` : mémorise l'invite comme `input` l'est pour un fichier ; appliquée immédiatement si le coffre est ouvert, sinon après le déverrouillage (après la réinitialisation de `UiState`), en sélectionnant le profil du traitement.
- `MainActivity` : `ReminderNotifications.ensureChannel(this)` et `vm.scheduler.apply()` dans `onCreate` (couvre un arrêt forcé) ; `handleReminder(intent)` dans `onCreate` et `onNewIntent` ; `vm.resumed()` dans `onResume` ; lanceur `ActivityResultContracts.RequestPermission()` pour `POST_NOTIFICATIONS` (Android 13+) et intention `Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM` (`package:` + nom du paquet) ; `systemFlow = true` avant chaque lancement, comme pour Health Connect.
- `SettingsScreen`, `Section("Rappels de médicaments")`, construite comme les sections voisines à partir de `ui.reminderAccess` : une `ListRow` « Notifications » (complément « Autorisées » ou « Refusées : les rappels ne s'affichent pas ») et une `ListRow` « Heure exacte » (« Autorisée » ou « Approximative : quelques minutes de décalage possibles »), chacune avec un `TextButton` « Autoriser » en fin de ligne quand l'accès manque, séparées par `RowDivider` ; puis le texte en `bodySmall` « Les rappels sont discrets par défaut. Choisissez « Rappel avec le nom du médicament » sur un traitement pour afficher son nom ; ce nom est alors conservé hors du coffre. ».

- [ ] **Step 3: Verify**

Run: `./gradlew :app:lintDebug :app:assembleDebug` via le check GitHub « Android checks and APK » après `git push`.
Expected: succès, sans avertissement lint `ScheduleExactAlarm`, `MissingPermission` ni `UnspecifiedImmutableFlag` ; puis la liste de l'étape 1 cochée sur un téléphone avec l'APK de la PR.

- [ ] **Step 4: Commit**

```bash
git add app docs/DEVICE-VALIDATION.md
git commit -m "feat: daily medication reminders with notification answers"
```

---

### Task 6: Prises du jour, prise ponctuelle et historique

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/IntakeViews.kt` (`IntakeForm`, `DoseRow`, `ReminderPromptDialog`, `IntakeHistoryScreen`)
- Modify: `app/src/main/java/fr/carnetsante/ui/JournalData.kt` (`intakes`, `intakesOf`, `DoseState`, `doseState`)
- Modify: `app/src/main/java/fr/carnetsante/ui/JournalScreen.kt` (carte « Prises du jour », historique, `available` de l'export)
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (`EntryDetails` d'un traitement : section « Prises » ; invite de rappel → onglet Journal)
- Modify: `app/src/main/java/fr/carnetsante/ui/HealthData.kt:256-272` (`subtitle` d'un traitement : « Rappel 08:00 · 20:00 »)
- Test: `app/src/test/java/fr/carnetsante/JournalDataTest.kt`, `app/src/test/java/fr/carnetsante/HealthDataTest.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/IntakeFormTest.kt`
- Modify: `README.md`

**Interfaces:**
- Consumes: `Reminders.dueOn`, `Dose`, `Vocabulary.intakeStatuses`, `HealthData.current(snapshot, profileId, Category.TREATMENT)`, `SuggestField`, `ChipChoice`, `DateField`, `TimeField`, `vm.saveEntry`, `UiState.reminderPrompt`.
- Produces:
  - `enum class DoseState { TAKEN, SKIPPED, LATE, UPCOMING }` ; `fun JournalData.doseState(dose: Dose, now: ZonedDateTime): DoseState` (`LATE` = sans réponse et heure passée).
  - `fun JournalData.intakes(snapshot: Snapshot, profileId: String): List<Entry>` (actives, plus récentes d'abord) ; `fun JournalData.intakesOf(snapshot: Snapshot, treatment: Entry): List<Entry>` (prises actives du même profil liées à ce traitement, plus récentes d'abord).
  - `fun JournalData.doseInput(dose: Dose, status: String, at: String): ClinicalInput` — saisie d'une réponse depuis l'appli, mêmes champs que `Reminders.merge` (datée de `at` pour `completed`, de l'heure prévue pour `not-done`).
  - `@Composable fun IntakeForm(prior: Entry?, treatments: List<Entry>, preset: Entry?, onDismiss: () -> Unit, onSave: (ClinicalInput) -> Unit)`.
  - `@Composable fun ReminderPromptDialog(prompt: ReminderPrompt, ui: UiState, vm: CarnetViewModel)`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// JournalDataTest
@Test fun doseStatesFollowAnswersAndTime() {
    val t = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "times" to "08:00", "reminder" to "on")))
    val at = ZonedDateTime.parse("2026-12-01T08:00:00+01:00[Europe/Paris]")
    val taken = Clinical.create("p1", JournalData.doseInput(Dose(t, at, null), "completed", "2026-12-01T08:03:00+01:00"))
    assertEquals(DoseState.UPCOMING, JournalData.doseState(Dose(t, at, null), at.minusMinutes(1)))
    assertEquals(DoseState.LATE, JournalData.doseState(Dose(t, at, null), at.plusMinutes(1)))
    assertEquals(DoseState.TAKEN, JournalData.doseState(Dose(t, at, taken), at.plusHours(1)))
    assertEquals(t.id, Clinical.details(taken)["treatment"])
}
```

```kotlin
// HealthDataTest
@Test fun treatmentSubtitleShowsReminderTimes() {
    val t = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Lévothyroxine", "2026-11-01", details = mapOf("status" to "active", "times" to "08:00,20:00", "reminder" to "on")))
    assertTrue(HealthData.subtitle(t).contains("Rappel 08:00 · 20:00"))
}
```

```kotlin
class IntakeFormTest {
    @get:Rule val compose = createComposeRule()
    @Test fun oneOffIntakeWithoutTreatment() {
        var saved: ClinicalInput? = null
        compose.setContent { CarnetTheme { IntakeForm(null, emptyList(), null, onDismiss = {}, onSave = { saved = it }) } }
        compose.onNodeWithText("Médicament").performTextInput("Paracétamol 1 g")
        compose.onNodeWithText("Dose").performTextInput("1 comprimé")
        compose.onNodeWithText("Enregistrer").performClick()
        compose.runOnIdle {
            val e = Clinical.create("p1", saved!!)
            assertEquals("Paracétamol 1 g", e.title); assertEquals("completed", e.resource.text("status")); assertNull(Clinical.details(e)["treatment"])
        }
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests 'fr.carnetsante.JournalDataTest' --tests 'fr.carnetsante.HealthDataTest'`
Expected: FAIL at compilation, `Unresolved reference 'doseState'`.

- [ ] **Step 3: Implement**

- Sous `SectionLabel("Médicaments")`, carte « Prises du jour » de `JournalScreen` : une `DoseRow` par `Reminders.dueOn(…, aujourd'hui)`, séparées par `RowDivider` : heure en tête (`titleMedium`, chiffres tabulaires), médicament et dose, état en `StatusTag` (« Prise à 08:03 » ton actif avec `Icons.Outlined.Check`, « Non prise » ton neutre, « À confirmer » ton d'alerte avec `Icons.Outlined.PriorityHigh`, « À venir » ton neutre) et, sans réponse et une fois l'heure passée ou à moins d'une heure, une ligne d'actions `Button` « Pris » et `OutlinedButton` « Pas pris » qui appellent `vm.saveEntry(JournalData.doseInput(...))` ; en pied de carte, `TextButton` « Noter une prise ponctuelle » (`Icons.Outlined.Add`) qui ouvre `IntakeForm` ; sans traitement à rappel, texte « Ajoutez des heures de prise à un traitement en cours pour recevoir un rappel. » en `bodyMedium` `onSurfaceVariant`. Quand des rappels existent et que `ui.reminderAccess.notifications` est faux, un `Notice` au-dessus de la carte : « Les notifications sont désactivées : les rappels ne s'afficheront pas. » avec un `TextButton` « Autoriser » (`onAllowNotifications`).
- `IntakeForm` : `SuggestField` « Médicament » proposant les traitements en cours (en choisir un remplit la dose et lie la prise) ; `Field` « Dose » ; `ChipChoice` « Statut » ; `DateField` + `TimeField` (maintenant par défaut) ; « Commentaire » ; `preset` pré-remplit à partir d'un traitement ; validation par `Clinical.create("preview", …)`.
- `ReminderPromptDialog` : titre « Prise de HH:MM », texte « <médicament> · <dose> » ; boutons « Pris maintenant », « Pas pris », « Plus tard » (ferme) ; « Ce traitement n'existe plus. » si l'id est inconnu. `CarnetApp` bascule sur l'onglet Journal quand `ui.reminderPrompt` n'est pas nul.
- `EntryDetails` d'un traitement : `Section("Prises")` (5 dernières, `JournalData.intakesOf`, une `ListRow` par prise : date et heure, état) et `ActionItem` « Noter une prise » qui ouvre `IntakeForm(preset = entry)`. `EntryDetails` d'une prise : carte de valeur intitulée « Statut ».
- `IntakeHistoryScreen` : prises groupées par jour, `FilterChip` par médicament ; un toucher ouvre `EntryDetails`, « Modifier » ouvre `IntakeForm(prior)`. `NavCard` « Historique des prises » sur l'écran Journal.
- `JournalExportDialog` : `available` contient `INTAKE`.
- `README.md` : « Prises de médicaments ponctuelles ou en réponse à un rappel quotidien discret ; export par période. ».

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebugAndroidTest`, puis `git push` et le check GitHub « Android checks and APK ».
Expected: PASS ; avec un émulateur, `IntakeFormTest` PASS.

- [ ] **Step 5: Commit**

```bash
git add app README.md
git commit -m "feat: today's doses, one-off intakes and intake history in the Journal"
```
