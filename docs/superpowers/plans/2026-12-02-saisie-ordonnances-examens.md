# Saisie des ordonnances, examens et bilans — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Per-medication prescription lines, an aligned results editor, optional PDFs and a dossier picker on every Carnet record, free links between records and a grouped history.

**Architecture:** Core logic (FHIR building/reading, snapshot operations) lives in `core` and is unit-tested on the JVM; Compose screens in `app/ui` only call it. No Room schema change: new data lives in the JSON of existing rows (`Entry` payload). Delivered as three PRs from branch `claude/project-thread-o9fe9p` (restarted from `main` after each merge): Part 1 (Tasks 1–5), Part 2 (Tasks 6–9), Part 3 (Tasks 10–13).

**Tech Stack:** Kotlin 2, kotlinx.serialization JSON, Jetpack Compose Material 3, Room (unchanged), HAPI FHIR R4 validator in core tests, Compose UI tests on emulator in CI.

**Spec:** `docs/superpowers/specs/2026-12-02-saisie-ordonnances-examens-design.md` (mockup `/mnt/project-files/saisie-ordonnances/apercu-saisie.png`).

## Global Constraints

- No Room migration: `VaultDatabase` stays at version 2.
- A PDF is never required: no save path may fail or be disabled for lack of a PDF.
- Existing prescriptions, reports, dossier links read back unchanged (legacy prescription: old posology → Dose, old title → Intitulé).
- FHIR export stays valid R4 (`FhirConformanceTest` style validation).
- User-facing text in French, wording from the spec/mockup: « Médicaments · N », « Ajouter un médicament », « Dose », « Fréquence », « Durée », « Renouvellement », « Consigne (facultatif) », « Intitulé (facultatif) », « Valeur », « Unité », « Norme min », « Norme max », « Ajouter une analyse », « Ajouter une mesure », « Joindre un PDF », « Facultatif », « Ajouter à un dossier », « Nouveau dossier… », « Éléments liés · N », « Ajouter une ordonnance, un examen… », « Lier à un élément existant », « Même jour ».
- Cloud sessions cannot build Android: core logic is checked with a scratch `kotlin("jvm")` project when possible, everything through GitHub CI (`./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest` + emulator job).
- Do not modify `FullScreenDialog` (keyboard thread owns it), nor `CarnetApp()` tab logic, `summaryItems`, `AddRecordSheet` (Accueil thread, PR #31).
- Merge rule (Sam): merge when CI is green and the review has no remark.

## Review Focus

1. Editing a legacy prescription (title + extension names, one posology) must not lose a medication or rename it: test `legacyPrescriptionEditKeepsEveryMedicationAndTitle` (Task 1).
2. Deleting a record that others link to (dossier, related, attachments shared by hash with another record) must leave a valid snapshot: tests `deleteEntryDropsItsRelations` (Task 10) and `detachKeepsDocumentUsedElsewhere` (Task 6).
3. A value typed with a comparator and spaces or a dot (« <0.5 », « ≤ 0,5 ») must save the same as one chosen by menu: test `valueTextWithComparatorIsParsed` (Task 4).
4. Durations that cannot be read (« jusqu'à nouvel ordre ») must give no end date, never an error: test `unreadableDurationGivesNoEndDate` (Task 2).
5. Linking across profiles or to itself through import must be refused or dropped, not crash validation: test `relationsAcrossProfilesAreRefused` (Task 10) and `importDropsRelationToMissingRecord` (Task 11).

---

## Part 1 — Prescriptions with several lines, aligned results editor

### Task 1: Prescription lines in core

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/Prescriptions.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Clinical.kt` (`ClinicalInput`, `"MedicationRequest"` branch of `create`, `details`, `medications`, `prescribed`)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Vocabulary.kt` (`Category.PRESCRIPTION` fields: drop `posology`, `renewals`, `medications`; prescription title suggestions unchanged)
- Test: `core/src/test/kotlin/fr/carnetsante/core/PrescriptionLinesTest.kt`

**Interfaces:**
- Produces: `data class PrescriptionLine(val medication: String, val dose: String = "", val frequency: String = "", val duration: String = "", val renewals: Int = 0, val instructions: String = "") { fun isBlank(): Boolean }`
- Produces: `ClinicalInput.lines: List<PrescriptionLine> = emptyList()`
- Produces: `object Prescriptions { fun lines(entry: Entry): List<PrescriptionLine>; fun defaultTitle(lines: List<PrescriptionLine>): String; fun summary(line: PrescriptionLine): String }`
- `Clinical.medications(entry)` for a prescription = `Prescriptions.lines(entry).map { it.medication }`.

Storage: line 1 in the resource itself (`medicationCodeableConcept.text`, `dosageInstruction[0].text` = dose, `dosageInstruction[0].timing.code.text` = frequency, `dosageInstruction[0].patientInstruction` = instructions, `dispenseRequest.numberOfRepeatsAllowed` = renewals when > 0, duration in local extension `https://carnet.invalid/fhir/StructureDefinition/prescription-duration` `valueString` on the request); lines 2..n as `contained` `MedicationRequest` (ids `l2`, `l3`…, same fields, `status`/`intent`/`subject` copied). No more `PRESCRIBED_EXTENSION` written; it is still read.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun eachLineKeepsItsOwnRules() {
    val input = ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", practitioner = "Dr Martin", lines = listOf(
        PrescriptionLine("Lévothyrox 75 µg", "1 comprimé", "1 fois par jour", "3 mois", 2, "le matin à jeun"),
        PrescriptionLine("Paracétamol 1 g", "1 comprimé si douleur", "3 fois par jour maximum", "5 jours"),
        PrescriptionLine(""),
    ))
    val e = Clinical.create("p", input)
    assertEquals(listOf("Lévothyrox 75 µg", "Paracétamol 1 g"), Prescriptions.lines(e).map { it.medication })
    assertEquals(2, Prescriptions.lines(e)[0].renewals); assertEquals("5 jours", Prescriptions.lines(e)[1].duration)
    assertEquals("Ordonnance · Lévothyrox 75 µg, Paracétamol 1 g", e.title)
    assertEquals(listOf("Lévothyrox 75 µg", "Paracétamol 1 g"), Clinical.medications(e))
}
@Test fun prescriptionNeedsOneMedication() { assertFailsWith<IllegalArgumentException> { Clinical.create("p", ClinicalInput(Category.PRESCRIPTION, "", "2026-11-12", lines = listOf(PrescriptionLine("")))) } }
@Test fun legacyPrescriptionReadsAsLines() // resource built the old way: title "Lévothyrox", posology "1 cp le matin", renewals "2", extension names ["Vitamine D"] → lines [("Lévothyrox", dose "1 cp le matin", renewals 2), ("Vitamine D")]
@Test fun legacyPrescriptionEditKeepsEveryMedicationAndTitle() // revise(legacy, input built from Prescriptions.lines + title) → same medications, title "Lévothyrox"
@Test fun summaryJoinsTheLine() { assertEquals("1 comprimé · 1 fois par jour · 3 mois · 2 renouvellements · le matin à jeun", Prescriptions.summary(PrescriptionLine("L", "1 comprimé", "1 fois par jour", "3 mois", 2, "le matin à jeun"))) }
```
Summary wording: renewals 0 → « non renouvelable », 1 → « 1 renouvellement », n → « n renouvellements »; empty parts skipped.

- [ ] **Step 2: Run** the new test class (CI `:core:test` or scratch JVM project). Expected: FAIL (unresolved `PrescriptionLine`).
- [ ] **Step 3: Implement** `Prescriptions.kt` and the `MedicationRequest` branch. Blank lines dropped; `require(lines.isNotEmpty()) { "Ajoutez au moins un médicament." }`. When `input.lines` is empty (old callers, FHIR, tests), fall back to one line from `title` + `details["posology"]`/`["renewals"]`/`["medications"]` so existing tests keep passing. Title = `input.title.trim().ifEmpty { Prescriptions.defaultTitle(lines) }`; `defaultTitle` = « Ordonnance · » + names joined by « , », cut at 80 chars with « … ». Relax `require(input.title.isNotBlank())` for prescriptions only.
- [ ] **Step 4: Run** core tests. Expected: PASS, including `ClinicalTest`, `DirectoryTest`, `ReviewRegressionTest`.
- [ ] **Step 5: Commit** `feat(core): une ordonnance a une ligne par médicament`

### Task 2: Export and treatment prefill from lines

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Fhir.kt:234-245` (export of prescriptions)
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Prescriptions.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/PrescriptionLinesTest.kt`, `FhirConformanceTest.kt` (add a 3-line prescription to the validated bundle)

**Interfaces:**
- Consumes: Task 1.
- Produces: `Prescriptions.endDate(start: String, duration: String): String?` (ISO date or null); `Prescriptions.treatmentInput(entry: Entry, line: PrescriptionLine): ClinicalInput` (category TREATMENT, title = medication, date = prescription date, practitioner copied, details `dose`, `frequency`, `endDate`).

- [ ] **Step 1: Failing tests**: `exportWritesOneRequestPerLineInOneGroup` (bundle has 3 `MedicationRequest`, same `groupIdentifier.value` = entry id, no `contained` left, each with its own `dosageInstruction`/`dispenseRequest`; passes the R4 validator); `durationGivesEndDate` (`endDate("2026-11-12","3 mois") == "2027-02-12"`, `"10 jours"` → `"2026-11-22"`, `"2 semaines"` → `"2026-11-26"`, `"1 an"` → `"2027-11-12"`); `unreadableDurationGivesNoEndDate` (`"jusqu'à nouvel ordre"`, `""`, start `"2026-11"` → null); `treatmentInputCopiesTheLine`.
- [ ] **Step 2: Run**, expect FAIL.
- [ ] **Step 3: Implement.** Duration regex: number + `jour(s)|j|semaine(s)|sem|mois|an(s)|année(s)`, case/accents ignored; start must be a full day. Export: line 1 stays the main resource (contained removed), lines 2..n become `MedicationRequest` `"${e.id}-${n}"` with the group; legacy extension path kept for unrevised entries via `Prescriptions.lines`.
- [ ] **Step 4: Run** core tests, expect PASS.
- [ ] **Step 5: Commit** `feat(core): export FHIR et traitement prérempli par ligne d'ordonnance`

### Task 3: Prescription form and detail

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/PrescriptionLines.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/Forms.kt` (`EntryForm`: lines state, title label « Intitulé (facultatif) » for prescriptions, `ClinicalInput.lines`)
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (`EntryDetails`: « Médicaments » section; `untreated` uses `Prescriptions.lines`; `newTreatment` uses `Prescriptions.treatmentInput`)
- Test: `app/src/androidTest/java/fr/carnetsante/PrescriptionFormTest.kt`

**Interfaces:**
- Consumes: Tasks 1–2.
- Produces: `@Composable fun PrescriptionLinesEditor(lines: List<PrescriptionLine>, medications: List<String>, onChange: (List<PrescriptionLine>) -> Unit)`. `EntryForm` gains optional `initialInput: ClinicalInput? = null` to prefill a treatment (replaces `initialTitle`/`initialPractitioner` call site in `EntryDetails`; keep those params).

Layout per mockup: one card per line; open line = Médicament (`SuggestField`, directory medications) full width; Dose | Fréquence (`SuggestField` with `Vocabulary.frequencies`); Durée | Renouvellement (`ChoiceField` with `Vocabulary.renewals`); Consigne. Closed line = name + `Prescriptions.summary`. Only one line open; a new prescription starts with one open blank line; « Ajouter un médicament » closes the open one and opens a new one; card menu « Supprimer ce médicament » (hidden when only one line).

- [ ] **Step 1: Failing emulator test** `threeLinePrescriptionSavesEachLine`: fill 3 medications with different doses, save, open detail, assert the three `Prescriptions.summary` texts are displayed.
- [ ] **Step 2–4: Implement, push, CI emulator job green.**
- [ ] **Step 5: Commit** `feat(ui): saisie d'une ordonnance médicament par médicament`

### Task 4: Comparator read from the value text

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Clinical.kt` (`ResultInput`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/StructuredRecordTest.kt`

**Interfaces:**
- Produces: `fun ResultInput.normalized(): ResultInput` — moves a leading `<`, `<=`, `≤`, `>`, `>=`, `≥` (spaces allowed) from `value` into `comparator` (`≤`→`<=`, `≥`→`>=`) for NUMBER results; `Clinical.create` calls it on every result.

- [ ] **Step 1: Failing test** `valueTextWithComparatorIsParsed`: `ResultInput("CRP", "<0.5", "mg/L")`, `("CRP", "≤ 0,5")`, `("X", "> 1000")` save to `comparator` `<`, `<=`, `>` and value 0.5 / 0.5 / 1000; a value already with comparator field set is unchanged.
- [ ] **Step 2–4: Implement, run core tests, PASS.**
- [ ] **Step 5: Commit** `feat(core): le comparateur se lit dans la valeur saisie`

### Task 5: Aligned results editor

**Files:**
- Modify: `app/src/main/java/fr/carnetsante/ui/RecordFields.kt:92-260` (replace `ResultsEditor`/`ResultRow`)
- Modify: `app/src/main/java/fr/carnetsante/ui/HealthData.kt` (exam measure names)
- Test: `app/src/test/java/fr/carnetsante/HealthDataTest.kt`, `app/src/androidTest/java/fr/carnetsante/ResultsEditorTest.kt`

**Interfaces:**
- Consumes: Task 4.
- Produces: same signature `ResultsEditor(category: Category, results: List<ResultInput>, onChange: (List<ResultInput>) -> Unit, suggestions: List<String> = emptyList())`; `HealthData.examMeasureNames(snapshot: Snapshot, profileId: String): List<String>` (result names of the profile's EXAM entries, most used first, distinct by `Vocabulary.key`).

Layout per mockup: header row once (Valeur · Unité · Norme min · Norme max, `labelSmall`); each result: row 1 = name (tap to rename inline with `SuggestField`), flag tag (`FlagTag`, only when flag non-blank), ⋮ menu; row 2 = four `OutlinedTextField`s, `Modifier.weight(1f)` each, identical height (no label, `singleLine`), value/min/max `KeyboardType.Decimal`, unit `KeyboardType.Text`, all `ImeAction.Next`. Focus: `FocusRequester` per box; Next goes value→unit→min→max→next row value; on the last box of the last row, Next appends `ResultInput("")` and focuses its name. QUALITATIVE/TEXT: row 2 = one full-width value box. Comparator prefix shown in the value box (`prefix`). Menu ⋮: « Renommer », « Valeur inférieure à… / supérieure à… / exacte » (sets comparator), « Nombre / Positif-négatif / Texte », « Interprétation » (for non-numbers), « Supprimer ». Lab keeps « Bilan type ». Exam passes `HealthData.examMeasureNames` as suggestions from `EntryForm`.

- [ ] **Step 1: Failing tests**: unit `examMeasureNamesAreTheProfilesMostUsed`; emulator `nextChainsBoxesAndAddsARow` (type value, press IME Next 4 times, assert focus on second row value; on last box Next adds a row) and `boxesHaveTheSameHeight` (bounds of the four boxes of a row equal height and width ±1 dp).
- [ ] **Step 2–4: Implement, push, CI green** (unit + emulator).
- [ ] **Step 5: Commit** `feat(ui): résultats saisis dans un tableau aligné`

Part 1 ends: open/refresh PR (#32), request review, merge per Sam's rule, restart branch from `main`.

## Part 2 — Optional PDFs and dossier picker

### Task 6: Attach and detach PDFs in core and storage

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (snapshot helpers)
- Modify: `app/src/main/java/fr/carnetsante/storage/VaultRepository.kt` (`saveEntry`)
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt` (`saveEntry`, pending attachments, `detach`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/AttachmentTest.kt`

**Interfaces:**
- Produces (core): `fun Snapshot.detach(entryId: String, documentId: String): Snapshot` (removes id from `attachmentIds` and `attachmentReferences`, drops the `Document` when no entry uses it); `data class EntryExtras(val pdfs: List<PendingPdf> = emptyList(), val dossierIds: Set<String> = emptySet(), val relatedTo: String? = null)` lives in app (`CarnetViewModel.kt`).
- Produces (repo): `suspend fun saveEntry(entry: Entry, pdfs: List<Pair<String, ByteArray>>, dossierIds: Set<String>, relatedTo: String?)` — one transaction: writes new encrypted documents (dedup by sha256 as `addPdf`), appends their ids to `entry.attachmentIds`, upserts the entry, replaces its dossier links by `dossierIds` (only for the entry's profile), adds the relation (Part 3; ignored until Task 10).
- Produces (VM): `fun pickAttachment(uri: Uri)` (reads with `Documents.read(..., 25 MB)` + `checkPdf`, appends to `UiState.formPdfs: List<PendingPdf>`), `fun dropAttachment(index: Int)`, `fun saveEntry(input: ClinicalInput, prior: Entry? = null, extras: EntryExtras = EntryExtras())`, `fun attachTo(entryId: String, uri: Uri)`, `fun detach(entryId: String, documentId: String)`. Bytes are zeroed after save or dismissal.

- [ ] **Step 1: Failing tests** `detachKeepsDocumentUsedElsewhere`, `detachDropsUnusedDocument`, `detachClearsAttachmentReference`.
- [ ] **Step 2–4: Implement, run core tests, PASS; CI compiles app.**
- [ ] **Step 5: Commit** `feat: joindre et retirer des PDF sur un élément`

### Task 7: PDF section in forms and details

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/AttachmentSection.kt`
- Modify: `Forms.kt` (`EntryForm` gains `pdfs: List<PendingPdf>`, `onPickPdf: () -> Unit`, `onDropPdf: (Int) -> Unit`, all defaulted), `CarnetApp.kt` (`EntryDetails` « Documents » always shown for `HealthData.isRecord`, with « Joindre un PDF » and ✕ + confirm), `MainActivity.kt` (picker target `"attach"` / `"attach:<entryId>"` routed to VM)
- Test: `app/src/androidTest/java/fr/carnetsante/EntryFormTest.kt` (`savesWithoutPdf`, `pdfRowShowsChosenFile`)

**Interfaces:**
- Produces: `@Composable fun AttachmentSection(files: List<Pair<String, Long>>, onAdd: () -> Unit, onRemove: (Int) -> Unit, label: String = "Joindre un PDF")` — dashed row « Joindre un PDF / Facultatif » when empty, one row per file (name, size « 1,2 Mo », ✕).

Shown in every `EntryForm` where `HealthData.isRecord(category)` and not `quick`.

- [ ] Steps: failing emulator tests → implement → CI green → commit `feat(ui): PDF facultatif à la saisie et dans le détail`

### Task 8: FHIR export/import of attachments on any record

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Fhir.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/FhirConformanceTest.kt`, `ExportSelectionTest.kt`

**Interfaces:**
- Export: for a non-`DiagnosticReport`, non-`DocumentReference` entry with attachments, one `DocumentReference` per PDF, id `"${e.id}-doc-${n}"`, `status current`, `subject`, `content[0].attachment` (`contentType application/pdf`, `url Binary/<docId>`, `title`, `size`), `context.related[0].reference = "<Type>/<e.id>"`.
- Import: a `DocumentReference` whose `context.related` targets a resource imported in the same file and whose id ends `-doc-<n>` (or any such DocumentReference) attaches its Binary to that entry instead of creating a document entry.

- [ ] Steps: failing tests `consultationPdfExportsAsRelatedDocumentReference` (validator passes) and `roundTripReattachesPdfWithoutDuplicate` → implement → PASS → commit `feat(fhir): PDF d'un élément exporté et réimporté avec lui`

### Task 9: Dossier picker

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/DossierPicker.kt`
- Modify: `Forms.kt` (`EntryForm` gains `dossierIds`, `dossiers`, `onDossiers`, `onNewDossier`), `CarnetApp.kt` (`EntryDetails` replaces the `CheckRow` list), `DossiersScreen.kt` (new record created from a dossier is preselected in it)
- Test: `app/src/androidTest/java/fr/carnetsante/DossierPickerTest.kt`

**Interfaces:**
- Produces: `@Composable fun DossierPicker(all: List<Dossier>, selected: Set<String>, enabled: Boolean, onChange: (Set<String>) -> Unit, onCreate: (String) -> Unit)` — selected as `InputChip`s with ✕, then « + Ajouter à un dossier » opening a `ModalBottomSheet` (search field when > 5 dossiers, list of unselected, « + Nouveau dossier… » → title field → creates and selects).
- VM: `fun createDossier(title: String, profileId: String): String` (returns id), `fun setDossiers(entryId: String, ids: Set<String>)`.

- [ ] Steps: failing emulator tests `addsToDossierFromSheet`, `createsDossierInline`, `removesChip` → implement → CI green → commit `feat(ui): rattacher à un dossier par puces`

Part 2 ends like Part 1.

## Part 3 — Links between records, grouped history

### Task 10: `Entry.related` in core

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (`Entry.related: List<String> = emptyList()`, `validate`, `deleteEntry`, `deleteProfile`)
- Create: `core/src/main/kotlin/fr/carnetsante/core/Relations.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/RelationsTest.kt`, `VaultChangesTest.kt`

**Interfaces:**
- Produces: `fun Snapshot.relate(a: String, b: String): Snapshot` (stored on `a`; no-op if already linked either way), `fun Snapshot.unrelate(a: String, b: String): Snapshot`, `fun Snapshot.relatedTo(id: String): List<Entry>` (both directions, active ones, date desc).
- Validation message: « Lien entre éléments invalide. » (unknown id, other profile, self, duplicate either way).

- [ ] Steps: failing tests `relateIsReadBothWays`, `relationsAcrossProfilesAreRefused`, `selfRelationIsRefused`, `deleteEntryDropsItsRelations` (other entry rewritten, `changesFrom` lists it as upsert), `oldEntryJsonWithoutRelatedStillDecodes` → implement → PASS → commit `feat(core): liens libres entre deux éléments`

### Task 11: FHIR for links

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Fhir.kt`
- Test: `FhirConformanceTest.kt`, `RelationsTest.kt`

**Interfaces:**
- Export: when one side is `Encounter`, the other gets `encounter` (MedicationRequest, DiagnosticReport, Observation, MedicationStatement, Immunization, Condition… where R4 allows) or `context.encounter[0]` (DocumentReference); otherwise extension `https://carnet.invalid/fhir/StructureDefinition/related-record` `valueReference` on the storing side. Only links whose both ends are exported.
- Import: those references become `related` on the importing entry when the target is imported in the same file; otherwise dropped.

- [ ] Steps: failing tests `consultationLinkExportsAsEncounterReference` (validator), `otherLinksExportAsExtension`, `importDropsRelationToMissingRecord`, `linkRoundTrips` → implement → PASS → commit `feat(fhir): liens exportés en références FHIR`

### Task 12: Linked records in the detail

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/RelatedSection.kt`
- Modify: `CarnetApp.kt` (`EntryDetails`), `CarnetViewModel.kt` (`relate`, `unrelate`; `saveEntry` extras `relatedTo` handled in repo `saveEntry`)
- Test: `app/src/androidTest/java/fr/carnetsante/RelatedRecordsTest.kt`

**Interfaces:**
- Produces: `@Composable fun RelatedSection(entry: Entry, related: List<Entry>, onOpen: (Entry) -> Unit, onUnlink: (Entry) -> Unit, onAddNew: (Category) -> Unit, onLinkExisting: () -> Unit)`; `@Composable fun RelatedPicker(candidates: List<Entry>, onPick: (Entry) -> Unit, onDismiss: () -> Unit)` with search; `HealthData.relatedCandidates(snapshot, entry): List<Entry>` (same profile, records, not itself or already linked; same day first, then by distance in days).
- « + Ajouter une ordonnance, un examen… » opens a sheet of `HealthData.recordCategories`; the `EntryForm` opens with `initialInput` date and practitioner of the entry, `extras.relatedTo = entry.id`. Unlink via row menu « Retirer le lien ». Row supporting text « Même jour » when same day.

- [ ] Steps: failing emulator tests `createsLinkedPrescriptionFromConsultation`, `linksExistingAndUnlinks` and unit `relatedCandidatesSameDayFirst` → implement → CI green → commit `feat(ui): éléments liés dans le détail`

### Task 13: Grouped history

**Files:**
- Modify: `app/src/main/java/fr/carnetsante/ui/HealthData.kt` (`timelineBlocks`), `RecordsScreen.kt` (history items, `TimelineRow` → `TimelineBlock`)
- Test: `app/src/test/java/fr/carnetsante/HealthDataTest.kt`

**Interfaces:**
- Produces: `fun HealthData.timelineBlocks(snapshot: Snapshot, profileId: String, category: Category? = null): List<Pair<String, List<List<Entry>>>>` — per year, blocks; a block = entries of one day connected through `related` (connected component restricted to that day); head first: CONSULTATION, else earliest time, then `Category.ordinal`, then id; others after in the same order. With `category != null`, every block is a single entry.

UI: a block with one entry renders as today. A multi-entry block: one rail badge (head category), one `CarnetCard` with rows separated by `HorizontalDivider(thickness = 0.5.dp)`, no padding between rows, head row as today, following rows with a 22 dp category icon, title, short detail; each row clickable on its own.

- [ ] Steps: failing unit tests `linkedSameDayEntriesFormOneBlock`, `unlinkedSameDayEntriesStaySeparate`, `linkAcrossDaysDoesNotGroup`, `consultationLeadsTheBlock`, `categoryFilterUngroups` → implement → PASS → render check on emulator screenshot test optional → commit `feat(ui): historique regroupé pour les éléments liés du même jour`

Part 3 ends like Part 1; update `docs/DEVICE-VALIDATION.md` with a « Saisie des ordonnances » section (legacy prescription on a real vault, PDF attach, HeliBoard « Suivant ») in the last PR.
