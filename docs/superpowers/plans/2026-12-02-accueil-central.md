# Central home page (Accueil / Suivi / Carnet) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The app opens on a home tab for today's gestures and alerts, Mesures and Journal merge into one Suivi tab, Carnet keeps the record.

**Architecture:** What Accueil shows is computed by pure functions (`ui/HomeData.kt`, JVM-tested). `ui/HomeScreen.kt` splits a stateless `HomeContent` (emulator-tested with a hand-built model) from `HomeScreen`, which wires the view model, forms and dialogs. `ui/TrackingScreen.kt` takes the homes of `MeasuresScreen.kt` and `JournalScreen.kt`; their sub-pages stay where they are. `CarnetApp` only changes its tab list, start tab, back handling and a one-shot target.

**Tech Stack:** Kotlin 2.1, Jetpack Compose Material 3 (BOM 2025.04.01), JUnit 4, Compose UI tests. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-02-accueil-central-design.md` (read it first; mockup in project files `accueil-central/apercu-accueil-central.png`).

## Global Constraints

- UI strings in French, code and comments in English. One-line KDoc on every new public function, in the style of the neighbouring files (long lines, dense code).
- No change to stored data, vault, FHIR, exports, reminders, Health Connect. No new dependency, no navigation library.
- `ShellBar.kt`, `Theme.kt`, `Components.kt`, `Forms.kt`, `RecordFields.kt`, `EntryDetails`, the Carnet « Historique » and `ProfileSwitcher` / `ProfileSheet` are not edited: other threads are changing them.
- Dose buttons stay « Pris » / « Pas pris » (`DoseRow` reused as is).
- A section with nothing to show is absent. Each section of Accueil and each card of « Au quotidien » is its own composable behind one boolean.
- The Android build cannot run in this environment. Local check of pure files: `cd /home/user/verify && gradle test --console=plain` (file lists `appMain` / `appTests` at the top of its `build.gradle.kts`; add new pure files and tests there). Everything else is checked by CI on push (job « Android checks and APK », job `device` for emulator tests). Never import Android or Compose in a file listed in `appMain`.
- Gotcha: bind a property of a `core` class to a local `val` before a smart cast (the app and core are separate modules; the local harness does not catch it).
- Commit after each task; messages `feat(home): …`, `feat(suivi): …`, `refactor(shell): …`, ending with the two attribution lines given by the controller.

## Review Focus

1. A brand-new profile (no entry at all): Accueil shows greeting, mood, night, « Ajouter » and nothing else; no empty card, no crash on empty lists. Pinned by `HomeDataTest.emptyProfile` (Task 1) and `HomeContentTest.emptyProfileShowsOnlyGreetingTodayAndAdd` (Task 2).
2. More than four alerts (three low stocks + report + two boosters + backup): four rows then « Voir les 3 autres », which expands in place. Pinned by `HomeDataTest.alertsAreOrderedAndCapped` and `HomeContentTest.extraAlertsExpand`.
3. A profile name with one word, several words, or leading spaces (« Sam », « Jean-Marc Dupont », « » after trimming): greeting uses the first word, and falls back to « Bonjour » alone. Pinned by `HomeDataTest.greetingName`.
4. Midnight passes while Accueil is open: doses, mood notes and « last night » move to the new day (the minute ticker of `JournalScreen` is kept). Pinned by `HomeDataTest.todayFollowsTheClock`.
5. Tapping a tile, then the system back button: the series closes to the Suivi home, a second back returns to Accueil, a third leaves the app; coming back to Suivi later does not reopen the series. Pinned by `ShellTabsTest` (Task 4) and the device checklist (Task 5).

---

### Task 1: `HomeData`, what Accueil shows

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/HomeData.kt`
- Test: `app/src/test/java/fr/carnetsante/HomeDataTest.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/DirectoryScreen.kt` (move `lowStocks` to `HomeData.kt` unchanged, same package, so that it is pure-testable; callers keep compiling)

**Interfaces — Produces:**

```kotlin
/** One row of « À surveiller ». */
sealed interface HomeAlert {
    data class LowStock(val card: DirectoryCard, val stock: StockStatus) : HomeAlert
    data class AbnormalReport(val report: Entry, val count: Int) : HomeAlert
    data class Booster(val due: VaccineDue) : HomeAlert
    data object NotificationsOff : HomeAlert
    data class Backup(val advice: BackupAdvice) : HomeAlert
}
/** A tile of « En un coup d'œil ». [points] are the last 30 days, as `HealthData.chartPoints` returns them. */
data class HomeTile(val type: String, val value: String, val date: String, val points: List<Pair<LocalDate, List<Double>>>)
/** Planned doses answered « completed » over planned doses, or the number of intakes noted when nothing is planned. */
data class IntakeWeek(val taken: Int, val planned: Int, val noted: Int)

object HomeData {
    const val ALERT_ROWS = 4; const val TILES = 4; const val REPORT_DAYS = 30L; const val TILE_DAYS = 30L
    fun greeting(name: String): String                                  // « Bonjour Sam », « Bonjour »
    fun alerts(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId, notificationsOn: Boolean, backup: BackupAdvice): List<HomeAlert>
    fun tiles(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId): List<HomeTile>
    fun intakeWeek(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId): IntakeWeek
}
```

Rules the signatures do not say:
- `alerts` order: every `LowStock` (order of `lowStocks`), then `AbnormalReport` only when the report's local day is within `REPORT_DAYS` before `today` (inclusive of today, not in the future check: a future-dated report is shown), then every `Booster` from `Vaccines.soon`, then `NotificationsOff` when `!notificationsOn` and `Reminders.schedules(snapshot)` has a schedule of this profile, then `Backup` when `backup != BackupAdvice.NONE`. The cap is applied by the UI, not here.
- `tiles`: candidate types are `HealthData.vitalTypes + listOf("Steps", "ExerciseSession")`; a type qualifies when `HealthData.series` has an entry whose local day is within `TILE_DAYS` of `today`; sorted by the instant of the latest entry, most recent first, ties in candidate order; at most `TILES`. `value`: for `Steps` the day total of the last charted day, for `ExerciseSession` « name · minutes » of the last session, otherwise `HealthData.summary` of the latest entry (same choices as `latest()` in `MeasuresScreen.kt`, without the Health Connect aggregates). `date`: « Aujourd'hui » or `Dates.display(day, short = true)`.
- `intakeWeek`: the 7 local days ending `today`; `planned` and `taken` from `Reminders.dueOn` per day (`taken` = intake with status `completed`); `noted` = intakes of the profile whose local day is in the window.

- [ ] **Step 1: Write the failing tests** in `HomeDataTest.kt` (build snapshots with `Clinical.create`, as `JournalDataTest` and `core/src/test/.../DirectoryTest`, `RemindersTest`, `VaccinesTest` do; zone `Europe/Paris`, today `2026-12-02`):
  - `greetingName`: `"Sam"` → `"Bonjour Sam"`, `"Jean-Marc Dupont"` → `"Bonjour Jean-Marc"`, `"  "` → `"Bonjour"`.
  - `emptyProfile`: `alerts(...)` with `notificationsOn = false`, `BackupAdvice.NONE` is empty; `tiles` is empty; `intakeWeek == IntakeWeek(0, 0, 0)`.
  - `alertsAreOrderedAndCapped`: a snapshot with two low-stock medications, a lab report of `2026-11-20` with one abnormal result, one overdue booster, a treatment with a reminder, `notificationsOn = false`, `BackupAdvice.URGE` → classes in order `LowStock, LowStock, AbnormalReport, Booster, NotificationsOff, Backup`.
  - `oldReportIsNoLongerAnAlert`: same report dated `2026-10-20` → no `AbnormalReport`; dated `2026-11-02` (30 days) → present.
  - `notificationsAlertNeedsAReminderOfThisProfile`: reminders only on another profile → no `NotificationsOff`; `notificationsOn = true` → none.
  - `tilesKeepRecentTypesMostRecentFirst`: blood pressure on `2026-12-01`, steps on `2026-12-02`, glucose on `2026-10-01`, a sleep session on `2026-12-02` → types `["Steps", "BloodPressure"]`; with six recent types → size 4.
  - `intakeWeekCountsAnsweredDoses`: a treatment with two daily times and three `completed` answers plus one `not-done` in the window, one hand-written intake → `IntakeWeek(taken = 3, planned = 14, noted = 5)`.
  - `todayFollowsTheClock`: the same snapshot asked for `2026-12-03` gives tiles dated relative to that day (« Aujourd'hui » becomes a date) and an `intakeWeek` window shifted by one day.
- [ ] **Step 2:** add `"HomeDataTest.kt"` / `"ui/HomeData.kt"` if missing from `/home/user/verify/build.gradle.kts`, run `cd /home/user/verify && gradle test --console=plain`. Expected: compilation fails on `HomeData`.
- [ ] **Step 3: Implement** `HomeData.kt` and move `lowStocks`.
- [ ] **Step 4:** run the same command. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 5: Commit** `feat(home): what the home page shows, computed from the vault`.

### Task 2: `HomeScreen`, the Accueil tab

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/HomeScreen.kt`
- Create: `app/src/androidTest/java/fr/carnetsante/HomeContentTest.kt`
- Modify: `ui/JournalScreen.kt` (make `MoodRow` internal), `ui/RecordsScreen.kt` (`AddRecordSheet` becomes `internal` with `showPdf: Boolean = true`; when false, no PDF card and no sentence about measures; `boosterText` is already internal), `ui/MeasuresScreen.kt` (`AddMeasureSheet` becomes `internal`).

**Interfaces:**
- Consumes: Task 1.
- Produces:

```kotlin
/** Everything the page draws, built once per snapshot and minute. */
data class HomeModel(val greeting: String, val date: String, val alerts: List<HomeAlert>, val doses: List<Dose>, val oneOffs: List<Entry>,
    val moods: List<Entry>, val night: Night?, val wakeDate: LocalDate, val tiles: List<HomeTile>, val now: ZonedDateTime,
    val showMood: Boolean = true, val showNight: Boolean = true)
/** What the page asks for; every callback is a plain lambda so the content can be tested without a view model. */
class HomeActions(val onAlert: (HomeAlert) -> Unit, val onAllowNotifications: () -> Unit, val onBackupLater: () -> Unit,
    val onAnswer: (Dose, String) -> Unit, val onOpenEntry: (String) -> Unit, val onMood: (Int) -> Unit, val onNightNote: () -> Unit,
    val onAddIntake: () -> Unit, val onAddMeasure: () -> Unit, val onAddDocument: () -> Unit, val onAddOther: () -> Unit,
    val onTile: (String) -> Unit, val onAllTracking: () -> Unit)
@Composable fun HomeContent(model: HomeModel, busy: Boolean, actions: HomeActions)
@Composable fun HomeScreen(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onAllowNotifications: () -> Unit, onOpenSeries: (String) -> Unit, onTracking: () -> Unit)
```

Decisions:
- `HomeContent` is a `LazyColumn` (padding 20 dp sides, 10 dp spacing, as `JournalScreen`) with the spec's five sections in order: greeting (`headlineMedium`, date in `bodyMedium` `onSurfaceVariant`, date text `Dates.display(today.toString())` capitalised weekday form if `Dates` has one, else that), `HomeAlerts`, `HomeToday`, `HomeAdd`, `HomeTiles`.
- `HomeAlerts`: `SectionLabel("À surveiller")`, one `CarnetCard(color = errorContainer, border = false)`, rows `ListRow(..., chevron = true)` separated by `RowDivider`. Texts: low stock title « {name} bientôt à court » or « {name} épuisé » when `stock.remaining <= 0.0`, supporting `stockLine(card, stock)`; report « N résultat(s) hors normes » with « {title} · {day} » as in `RecordsScreen`; booster title = vaccine title, supporting `boosterText`; notifications « Les notifications sont désactivées » / « Les rappels ne s'afficheront pas » with a trailing `TextButton("Autoriser")`; backup: title and text from `BackupCard`'s wording, trailing `TextButton("Plus tard")`, row tap = `onAlert`. More than `HomeData.ALERT_ROWS` rows: show the first four, then a row « Voir les N autres » (« Voir l'autre » for one) that sets a `rememberSaveable` flag showing all.
- `HomeToday`: `SectionLabel("Aujourd'hui")`, one `CarnetCard`. Doses and one-offs sorted by time, drawn with the existing `DoseRow` / `IntakeRow` (the block is absent when both lists are empty). Then, when `showMood`, « Comment allez-vous aujourd'hui ? » + `MoodPicker(null, onMood, showPrompt = false)` and one `MoodRow` per note of today. Then, when `showNight`, one row: title « Nuit dernière · {duration} » when the night has a duration else « Nuit dernière », supporting the note's quality and text when a note exists else « Noter ma nuit », tap = `onNightNote` without a note, `onOpenEntry(note.id)` with one. The whole section is absent when the three blocks are.
- `HomeAdd`: `SectionLabel("Ajouter")`, a `Row` of four equal `CarnetCard`s (icon in a 40 dp primary circle, label under it, `Role.Button`): « Une prise » (`Icons.Outlined.Medication`), « Une mesure » (`MonitorHeart`), « Un document » (`UploadFile`), « Autre » (`Add`). Disabled while `busy`.
- `HomeTiles`: label row « En un coup d'œil » with a trailing `TextButton("Tout le suivi")`; tiles two per row: label + date (`bodySmall`), value (`titleLarge`), `Sparkline` 28 dp high in `measureTone(type).content` when at least two points. Content description of a tile: « {label}, {value}, {date} ».
- `HomeScreen` builds the model inside `remember(ui.snapshot, ui.selectedProfile, now)` with the minute ticker copied from `JournalScreen` (`produceState`), `vm.backups.state`, `ui.reminderAccess.notifications`; `showMood` / `showNight` are `true` (a later change for animal profiles flips them). It owns the forms and dialogs exactly as `JournalScreen` and `RecordsScreen` do today: `MoodForm`, `SleepNoteForm`, `IntakeForm`, `AddMeasureSheet` + `EntryForm(fixedMeasure)`, `AddRecordSheet(showPdf = false)` + `EntryForm`, `EntryDetails` (+ edit form by category, same branches as `JournalScreen`), `DirectoryDetails` for a `LowStock` alert, `ExportDialog(initialFormat = "backup")` for the backup alert. `onAddDocument` = `onPick("pdf")`; `onTile` = `onOpenSeries`; `onAllTracking` = `onTracking`.

- [ ] **Step 1: Write the failing emulator tests** in `HomeContentTest.kt` (`createComposeRule`, `CarnetTheme { HomeContent(model, false, actions) }`, a helper building a `HomeModel` and recording callbacks):
  - `emptyProfileShowsOnlyGreetingTodayAndAdd`: empty model → « Bonjour Sam », « Comment allez-vous aujourd'hui ? », « Une prise » exist; « À surveiller » and « En un coup d'œil » do not.
  - `answeringADoseCallsBack`: one late dose → click « Pris » → `onAnswer` got that dose and `"completed"`.
  - `pickingAFaceCallsBack`: click the node with the content description of level 4 used by `MoodPicker` (read it in `MoodForm.kt`) → `onMood(4)`.
  - `lowStockAlertOpens`: a `LowStock` alert for « Lévothyrox » → « Lévothyrox bientôt à court » shown, click → `onAlert` got it.
  - `extraAlertsExpand`: seven alerts → four rows + « Voir les 3 autres »; click → the seventh is displayed.
  - `tileOpensItsSeries`: a tile for `"BloodPressure"` → click → `onTile("BloodPressure")`; click « Tout le suivi » → `onAllTracking`.
- [ ] **Step 2: Implement** `HomeScreen.kt` and the three visibility changes. The screen is not reachable yet (Task 4 adds the tab).
- [ ] **Step 3:** `cd /home/user/verify && gradle test --console=plain` still passes (nothing pure changed); re-read every new call against the real signatures (`grep -n "fun DoseRow\|fun IntakeRow\|fun MoodPicker\|fun ListRow\|fun CarnetCard\|fun Sparkline\|fun DirectoryDetails\|fun ExportDialog" app/src/main/java/fr/carnetsante/ui/*.kt`), since nothing compiles Compose locally.
- [ ] **Step 4: Commit** `feat(home): the home page, alerts, today and quick additions`.

### Task 3: `TrackingScreen`, the Suivi tab

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/TrackingScreen.kt`
- Modify: `ui/MeasuresScreen.kt` (delete `MeasuresScreen`, keep `MeasureCard`, `SeriesScreen`, `AddMeasureSheet`, helpers; make `linkedTotals` internal), `ui/JournalScreen.kt` (delete `JournalScreen`, `MoodCard`, `IntakeCard`; keep `MoodHistory` as internal, `MoodRow`), `ui/SleepViews.kt` (`SleepHistoryScreen` gains `onDurations: (() -> Unit)? = null`: when set, a first `NavCard("Durées et moyennes", "Courbe des nuits mesurées", …)` above the nights; `NightCard` is deleted if nothing uses it any more), `ui/IntakeViews.kt` and `ui/SleepViews.kt` and `ui/JournalScreen.kt` empty-state texts.
- Modify: `app/src/test/java/fr/carnetsante/HomeDataTest.kt` only if a helper moves.

**Interfaces:**
- Consumes: `HomeData.intakeWeek`.
- Produces: `@Composable fun TrackingScreen(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit = {}, target: String? = null, onTargetConsumed: () -> Unit = {})`. `target` is a measure type; when non-null on composition the screen opens that series (`opened = target`) and calls `onTargetConsumed()`.

Decisions:
- State and sub-pages: `opened` (`rememberSaveable String?`) with the union of today's values: a measure type, `"other:<key>"`, `"mood"`, `"sleep"`, `"sleep-series"`, `"intake"`. Back from `"sleep-series"` goes to `"sleep"`; every other page goes home.
- Home list, in order: `ScreenTitle("Suivi", "Ce qui évolue dans le temps")` with two actions, add (`Icons.Outlined.Add`, « Ajouter au suivi ») and export (`Icons.Outlined.IosShare`, « Exporter l'humeur, le sommeil et les prises », the existing `JournalExportDialog` call); « Au quotidien » with three `NavCard`-like cards built on `MeasureCard`'s layout (badge, small title, value, sparkline where there is one): Humeur (value = `JournalData.levelLabel` of the rounded mean of the last 30 days, « Aucune note » without notes; sparkline of `moodPoints`), Sommeil (value = last night's duration from `Sleep.night`, else the quality of its note, else « Aucune nuit »; supporting = the note's quality when both exist), Prises (« {taken} sur {planned} » with supporting « 7 derniers jours » when `planned > 0`, else « {noted} prise(s) notée(s) » / « Aucune prise », same supporting); then « Signes vitaux », « Autres mesures importées », « Activité » (`Steps`, `ExerciseSession` only), « Autres observations » and the closing note, copied from `MeasuresScreen`.
- Add sheet: a `ModalBottomSheet` titled « Ajouter au suivi » with three rows « Humeur » (opens `MoodForm(null, null, …)`), « Note de sommeil » (opens `SleepNoteForm` for today, as the Journal did), « Prise de médicament » (`IntakeForm`), then the grid of `AddMeasureSheet` (extract its grid into `internal fun MeasureTypeGrid(onType: (String) -> Unit)` used by both sheets).
- Texts: « depuis l'onglet Journal » becomes « depuis l'Accueil » in the three empty states (`IntakeViews.kt:199`, `SleepViews.kt:132`, `JournalScreen.kt:175`, which becomes « Choisissez un visage sur l'Accueil pour noter votre humeur du jour. »); `RecordsScreen.kt:351` « dans l'onglet Mesures » becomes « dans l'onglet Suivi ».
- `sleepSourceNotice` moves into `SleepHistoryScreen`, under the header, as a `Notice`.

- [ ] **Step 1: Write** `TrackingScreen.kt` and apply the edits above. No new pure logic: no new JVM test.
- [ ] **Step 2:** `grep -rn "JournalScreen(\|MeasuresScreen(\|NightCard(\|MoodCard(\|IntakeCard(" app/src` shows only `CarnetApp.kt` call sites (fixed in Task 4) and no dangling reference; `cd /home/user/verify && gradle test --console=plain` passes.
- [ ] **Step 3: Commit** `feat(suivi): measures and journal in one tab`.

### Task 4: Shell, three tabs starting on Accueil

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/ShellTabs.kt`, `app/src/test/java/fr/carnetsante/ShellTabsTest.kt`
- Modify: `ui/CarnetApp.kt` (function `CarnetApp` only), `ui/RecordsScreen.kt` (`summaryItems`: remove the `backup` and `boosters` items and the now-unused parameters; keep the `alert` item), `ui/Onboarding.kt` (feature lines), `/home/user/verify/build.gradle.kts` lists.

**Interfaces — Produces:**

```kotlin
/** The three places of the shell and what the system back button does on a tab home. Pure. */
object ShellTabs {
    const val HOME = 0; const val TRACKING = 1; const val RECORD = 2
    val titles = listOf("Accueil", "Suivi", "Carnet")
    /** The tab to show after back on the home of [tab], or null to leave the app. */
    fun back(tab: Int): Int? = if (tab == HOME) null else HOME
    /** Any stored index outside the tabs falls back to Accueil. */
    fun valid(tab: Int): Int = if (tab in titles.indices) tab else HOME
}
```

Decisions:
- Icons: `Icons.Outlined.Home`, `Icons.Outlined.Insights`, `Icons.Outlined.MedicalInformation`.
- `tab` starts at `ShellTabs.HOME`; `vm.selectProfile` from the sheet also sets `tab = HOME`. `LaunchedEffect(ui.reminderPrompt)` selects `HOME`.
- `BackHandler(enabled = !profilePage && !searching && tab != ShellTabs.HOME) { tab = ShellTabs.HOME }`, declared **before** the profile-page and search handlers (the last enabled handler wins in Compose) and above the tab content, so that a page opened inside a tab, which registers its own handler later in composition, still wins.
- One-shot target: `var seriesTarget by remember { mutableStateOf<String?>(null) }`; `HomeScreen(onOpenSeries = { seriesTarget = it; tab = TRACKING }, onTracking = { tab = TRACKING })`; `TrackingScreen(target = seriesTarget, onTargetConsumed = { seriesTarget = null })`.
- `when (tab)`: `HOME -> HomeScreen`, `TRACKING -> TrackingScreen`, else `RecordsScreen`.
- Onboarding features: replace the « Mesures » and « Journal » lines by « Accueil » (« Ce qui presse, les prises du jour, l'humeur et les ajouts courants. », `Icons.Outlined.Home`) and « Suivi » (« Tension, glycémie, activité, sommeil, humeur et prises au fil des jours. », `Icons.Outlined.Insights`); keep the Carnet line. Update `OnboardingTest` if it asserts the old labels.

- [ ] **Step 1: Write the failing test** `ShellTabsTest`: `back(HOME) == null`, `back(TRACKING) == HOME`, `back(RECORD) == HOME`, `valid(7) == HOME`, `valid(2) == 2`, `titles == listOf("Accueil", "Suivi", "Carnet")`. Add both files to the verify lists.
- [ ] **Step 2:** `cd /home/user/verify && gradle test --console=plain` fails on `ShellTabs`.
- [ ] **Step 3: Implement** `ShellTabs.kt` and the `CarnetApp`, `summaryItems`, `Onboarding` edits.
- [ ] **Step 4:** the same command passes; `grep -rn "JOURNAL_TAB\|onglet Journal\|onglet Mesures\|\"Mesures\"\|\"Journal\"" app/src/main` returns nothing but strings that are not tab names (check each hit).
- [ ] **Step 5: Commit** `refactor(shell): Accueil, Suivi and Carnet tabs, the app opens on Accueil`.

### Task 5: Docs, push, CI

**Files:**
- Modify: `docs/DEVICE-VALIDATION.md` (new section « Accueil, Suivi, Carnet (2 décembre) »), `docs/PROGRESS.md` (one entry in the file's existing form), `README.md` only if it describes the tabs.

Device checklist lines: the app opens on Accueil after unlock; a reminder notification opens Accueil with its prompt; « Pris » on Accueil updates the row and the stock; a face opens the mood form with that level; « Un document » opens the PDF picker; a tile opens its series, back returns to Suivi then Accueil then leaves; alerts open their target; « Plus tard » hides the backup row; Suivi › Sommeil › « Durées et moyennes » shows the curve; search works from the three tabs; dark theme and large font size keep the four add buttons readable.

- [ ] **Step 1:** write the docs; commit `docs: device checks and progress for the home page`.
- [ ] **Step 2:** `git push -u origin claude/project-thread-feadyp`, then read the checks of the head commit (`gh api repos/btlspace/carnet-sante/commits/<sha>/check-runs`). Expected: build, unit tests, lint and `device` green. Fix what fails (re-run only what failed), push again.

### Task 6: Meet PR #29 (stock alert) and PR #30 (animal profiles) once they are on `main`

Run only for the PRs that are merged when Task 5 is done; `git fetch origin main && git merge origin/main` first (no rebase), resolve conflicts keeping both sides' intent.

- PR #29: `HomeData.alerts` takes its low stocks from `StockAlert.of(snapshot, profileId, today)` (pure, JVM-tested in `StockAlertTest`) instead of `lowStocks`; the `LowStock` alert carries what `StockAlert.of` returns and its row uses that thread's wording. Remove `LowStockAlertCard` from Carnet › Résumé (`summaryItems`) and delete what becomes unused; keep `StockAlertTest` green. Update `HomeDataTest` to the new source.
- PR #30: in `HomeScreen`, `showMood` and `showNight` are `!ui.snapshot.isAnimal(ui.selectedProfile)`; in `TrackingScreen` the Humeur and Sommeil cards and the two matching rows of the add sheet are absent for an animal. `HomeModel` test: `showMood = false, showNight = false` with no dose → no « Aujourd'hui » section. Keep `ProfileAvatar(profile, …)` call sites as merged.
- [ ] Merge, adapt, run `cd /home/user/verify && gradle test --console=plain`, commit `feat(home): stock alert and animal profiles on the home page`, push, read CI.
