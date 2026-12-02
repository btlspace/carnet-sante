# Enrichir l'affichage Health Connect — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Steps shown again, a per-type sync diagnostic, exercise sessions with name/type/icon/calories/distance and stats, a per-night sleep detail with hypnogram and sleep stats, a per-day heart-rate curve.

**Architecture:** Pure parsing and statistics in `core` (`Exercise.kt`, `Sleep.kt`), unit tested on the JVM. Health Connect reads in `app/health` (`HealthSync`, `HealthMapper`, new `ExerciseTypes`). Compose screens in `app/ui` (new `ExerciseViews.kt`, `NightScreen.kt`, `HeartDayScreen.kt`), reached from `SeriesScreen` in `MeasuresScreen.kt`.

**Tech Stack:** Kotlin, Jetpack Compose Material 3 (+ material-icons-extended), Health Connect `connect-client` 1.1.0, kotlinx.serialization, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-02-health-connect-affichage-design.md`

## Global Constraints

- All UI text in French, same tone as existing screens; numbers via `HealthData.number` / `HealthData.display` (French decimal comma, NBSP thousands).
- Long Health Connect work never goes through `runTask`/`busy` (see PR #24: the sync runs in `CarnetViewModel.sync()`'s background job).
- No new stored vault field except `SyncConfig.lastCounts: Map<String, Int> = emptyMap()` and new keys inside the existing `health-connect-record` extension JSON.
- Every `readRecords` stays behind `TolerantRead`; new reads here are `aggregate`/`aggregateGroupByDuration` only.
- Icons: `Icons.Outlined.*` from material-icons-extended; DirectionsRun/Walk/Bike use `Icons.AutoMirrored.Outlined.*`.
- Android build cannot run in the cloud session (Google Maven blocked): `core` tests run locally via a scratch Gradle project; `app` compiles and tests in GitHub CI (`./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`).

## Review Focus

- A session or night written by an app with no stages / no calories: screens show what exists, never "0 kcal" or an empty chart box.
- A night spanning midnight and DST change: bedtime averages computed around noon, not midnight (22:30 and 00:30 average to 23:30).
- Existing vaults: sessions titled « Séance d’activité » get their type label; no migration.
- Heart day screen opened while Health Connect is unavailable, unlinked, linked to another profile, or the day is older than allowed: a sentence, no crash, the stored daily summary still shown.
- `lastCounts` missing in an old backup must still decode (default value), and is reset on restore with `SyncPolicy.afterRestore` (it builds a fresh `SyncConfig`).

---

### Task 1: Core — exercise details and stats, sleep hypnogram and stats

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/Exercise.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Sleep.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ExerciseTest.kt`, `core/src/test/kotlin/fr/carnetsante/core/SleepTest.kt` (append)

**Interfaces — Produces:**
```kotlin
object Exercise {
    data class Details(val type: Int?, val title: String, val minutes: Long, val activeCalories: Double?, val totalCalories: Double?, val distanceMeters: Double?, val measured: Boolean) {
        val calories: Double? get() = activeCalories ?: totalCalories
    }
    /** From the entry's health-connect-record extension (keys exerciseType, activeCalories, totalCalories, distance, metrics) and its effectivePeriod; title = entry.title. */
    fun details(entry: Entry): Details
    /** Copy of [entry] whose extension JSON gets activeCalories/totalCalories/distance (null ones omitted) and "metrics": true; other keys kept. */
    fun withMetrics(entry: Entry, activeCalories: Double?, totalCalories: Double?, distanceMeters: Double?): Entry
    data class TypeShare(val type: Int?, val sessions: Int, val minutes: Long)
    data class Stats(val sessions: Int, val minutes: Long, val calories: Double?, val distanceMeters: Double?, val perWeek: Double, val byType: List<TypeShare>)
    /** Over [entries] already filtered to the period of [days] days (days ≥ 1); byType sorted by minutes desc; calories/distance null when no session has one. */
    fun stats(entries: List<Entry>, days: Long): Stats
}
// Sleep.kt additions
enum class SleepLevel { AWAKE, REM, LIGHT, DEEP, UNKNOWN }
data class SleepSegment(val start: Instant, val end: Instant, val level: SleepLevel)
data class SleepStats(val nights: Int, val asleepMinutes: Long, val bedtimeMinute: Int?, val wakeMinute: Int?, val deepPercent: Int?, val remPercent: Int?)
fun Sleep.hypnogram(night: Night): List<SleepSegment>   // member of object Sleep
fun Sleep.stats(nights: List<Night>, zone: ZoneId): SleepStats // member of object Sleep
```
Stage mapping (Health Connect ints, as `Sleep.build` uses): 1, 3, 7 → AWAKE; 6 → REM; 4 → LIGHT; 5 → DEEP; 2 (sleeping) and others → UNKNOWN. A session without stages yields one UNKNOWN segment. Segments clipped to their session, sorted by start.
`bedtimeMinute`/`wakeMinute` are minutes after local midnight (0–1439) of the average first session start / last session end, averaged on a clock shifted by 12 h so 22:30 and 00:30 give 23:30. `asleepMinutes` is the average of `night.asleepMinutes` over nights with sessions; percents over nights with stages (`deep*100 / (deep+light+rem)`).

- [ ] **Step 1: Write failing tests** — `ExerciseTest`: `detailsReadTypeAndMetrics` (extension `{"exerciseType":56,"activeCalories":312.4,"distance":5230.0,"metrics":true}` → type 56, calories 312.4, distance 5230.0, measured true, minutes from period 45); `detailsWithoutExtensionAreEmpty` (manual session → type null, calories null, measured false); `withMetricsKeepsStagesAndType`; `statsCountAndShare` (3 sessions: 2 running 30+40 min, 1 swimming 50 → sessions 3, minutes 120, byType first = running with 70 min, then swimming 50; perWeek over 14 days = 1.5); `statsWithoutCaloriesIsNull`. `SleepTest`: `hypnogramFollowsStages`, `hypnogramWithoutStagesIsUnknown`, `statsAverageBedtimeAcrossMidnight` (22:30 and 00:30 → 23*60+30), `statsPercentsOnlyFromStagedNights`.
- [ ] **Step 2: Run** the core tests (scratch Gradle project, see memory `carnet-sante-synchro-arriere-plan`) — expect compile failure.
- [ ] **Step 3: Implement** `Exercise.kt` and the `Sleep` additions.
- [ ] **Step 4: Run** — all core tests pass.
- [ ] **Step 5: Commit** `feat(core): exercise details and stats, sleep hypnogram and stats`.

### Task 2: Sync — steps fix, per-type diagnostic, exercise names/metrics, heart day read

**Files:**
- Modify: `app/src/main/java/fr/carnetsante/health/HealthSync.kt`, `HealthMapper.kt`, `DailySummary.kt`, `HealthChoices.kt`
- Create: `app/src/main/java/fr/carnetsante/health/ExerciseTypes.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (`SyncConfig.lastCounts`), `app/src/main/AndroidManifest.xml`, `app/src/main/java/fr/carnetsante/CarnetViewModel.kt`
- Test: `app/src/test/java/fr/carnetsante/DailySummaryTest.kt`, `HealthMapperTest.kt`, `HealthChoicesTest.kt`, new `ExerciseTypesTest.kt`

**Interfaces — Consumes:** `Exercise.withMetrics`, `Exercise.details` (Task 1). **Produces:**
```kotlin
fun DailySummary.hasOwnSteps(state: Snapshot, profileId: String): Boolean // MANUAL Steps entry of profile with publishedVersion > 0, or a PendingDelete of type Steps for profile
object ExerciseTypes { fun label(type: Int?): String /* French; null or unknown → "Séance d’activité" */ ; val labels: Map<Int, String> }
fun HealthChoices.countLines(config: SyncConfig): List<String> // "SpO₂ : 12 mesures lues", "Pas : 30 jours lus", "Sommeil : non autorisé" ; in measures order ; empty when lastCounts empty
data class HeartPoint(val start: Instant, val avg: Double, val min: Double, val max: Double) // in fr.carnetsante.health
suspend fun HealthSync.heartRateDay(day: LocalDate, zone: ZoneId): List<HeartPoint> // aggregateGroupByDuration(BPM_AVG/MIN/MAX, 10 min) over the local day (capped at now)
suspend fun CarnetViewModel.heartRateDay(day: LocalDate): Result<List<HeartPoint>> // fails with a French message when HC unavailable, not linked to ui.selectedProfile, or permission missing
```
- `readDaily`: own-steps aggregate and `withoutOwn` only when `hasOwnSteps(repo.state.value, config.profileId)`; otherwise `values = all`, `cleared = ∅`.
- `lastCounts`: in `sync`, for each read type: -1 if read permission not granted; records read (changes upserts + full-read records) or days with a value for daily types. Saved with `lastSync`.
- `HealthMapper.fromRecord`: ExerciseSession title = `record.title` if not blank else `ExerciseTypes.label(record.exerciseType)`.
- `ExerciseTypes.labels`: every `ExerciseSessionRecord.EXERCISE_TYPE_*` constant of connect-client 1.1.0 → French label (e.g. RUNNING « Course à pied », WALKING « Marche », BIKING « Vélo », BIKING_STATIONARY « Vélo d’appartement », SWIMMING_POOL « Natation en piscine », STRENGTH_TRAINING « Renforcement musculaire », YOGA « Yoga », HIKING « Randonnée », OTHER_WORKOUT « Séance d’activité »).
- Calories/distance: permissions `READ_ACTIVE_CALORIES_BURNED`, `READ_TOTAL_CALORIES_BURNED`, `READ_DISTANCE` in manifest; `HealthSync.permissions` adds their read permissions when `"ExerciseSession" in config.readTypes`. After the read loop, `enrichSessions`: active HEALTH_CONNECT ExerciseSession entries of the profile with `!Exercise.details(e).measured`, most recent first, at most 120 per sync; one `client.aggregate(AggregateRequest(setOf(ACTIVE_CALORIES_TOTAL, ENERGY_TOTAL, DISTANCE_TOTAL) filtered to granted metrics, TimeRangeFilter.between(start, end), setOf(DataOrigin(origin))))` per session, `origin` = extension `"origin"`; write back with `Exercise.withMetrics` in one `repo.update`. A failure on one session marks it measured with nulls (no endless retry). Skip entirely when none of the three permissions is granted.
- The "not all granted" message must not count the three auxiliary permissions as types.

- [ ] **Step 1: Failing tests** — `DailySummaryTest.ownStepsOnlyWhenPublished` (no manual steps → false; manual Steps with publishedVersion 1 → true; other profile → false; pending delete → true). `ExerciseTypesTest`: RUNNING → « Course à pied », null → « Séance d’activité », unknown 9999 → « Séance d’activité », every value in `labels` non-blank. `HealthMapperTest`: a titled session keeps its title; an untitled RUNNING session is « Course à pied ». `HealthChoicesTest.countLines` (`{"OxygenSaturation":12,"Steps":0,"SleepSession":-1}` → `["SpO₂ : 12 mesures lues","Pas : 0 jour lu","Sommeil : non autorisé"]`, singular for 1).
- [ ] **Step 2: Implement** as above.
- [ ] **Step 3: Run core tests locally**; app tests run in CI after push (Task 6).
- [ ] **Step 4: Commit** `fix(sync): keep steps when the app never published any; per-type diagnostic; exercise names, calories, distance; heart rate of a day`.

### Task 3: UI — exercise sessions

**Files:** Create `app/src/main/java/fr/carnetsante/ui/ExerciseViews.kt`; modify `MeasuresScreen.kt`, `HealthData.kt`.

**Interfaces — Consumes:** `Exercise.details/stats`, `ExerciseTypes.label`. **Produces:** `fun exerciseIcon(type: Int?): ImageVector`; `@Composable fun ExerciseRow(entry: Entry, onClick: () -> Unit)`; `@Composable fun ExerciseStatsCard(stats: Exercise.Stats)`; `HealthData.exerciseName(entry): String` (title unless blank or the generic « Séance d’activité » label, then `ExerciseTypes.label(type)`); `HealthData.summary` for ExerciseSession = « 45 min · 312 kcal · 5,2 km » (missing parts left out).

- In `SeriesScreen`, when `measureType == "ExerciseSession"`: after the period chips, `ExerciseStatsCard(Exercise.stats(inPeriod, days))` (days = period or span of data for « Tout »): tiles Séances, Durée totale, Calories (if any), Par semaine; then « Par activité » rows (icon badge, label, « 3 séances · 2 h 10 »). History rows use `ExerciseRow` (icon badge tinted with `measureTone("ExerciseSession")`, name, « date · source », trailing summary).
- `MeasureCard` for ExerciseSession: latest value line shows « Course à pied · 45 min ».
- `exerciseIcon` covers at least: running/treadmill → DirectionsRun, walking → DirectionsWalk, biking/stationary → DirectionsBike, swimming → Pool, strength/weightlifting/calisthenics/HIIT/bootcamp → FitnessCenter, yoga/pilates/stretching/breathing → SelfImprovement, hiking → Hiking, tennis/badminton/squash/table tennis/racquetball → SportsTennis, soccer → SportsSoccer, basketball → SportsBasketball, skiing → DownhillSkiing, paddling → Kayaking, rowing → Rowing, martial arts → SportsMartialArts, boxing → SportsMma, else → Sports.
- [ ] Implement; add `HealthDataTest.exerciseNameFallsBackToType` and `summaryOfASession`; commit `feat(ui): exercise sessions show their activity, icon, calories, distance and statistics`.

### Task 4: UI — sleep nights

**Files:** Create `app/src/main/java/fr/carnetsante/ui/NightScreen.kt`; modify `MeasuresScreen.kt`, `Charts.kt` (new `Hypnogram`).

**Interfaces — Consumes:** `Sleep.nights/hypnogram/stats`, existing `NightSummary`, `SleepStagesBar`. **Produces:** `@Composable fun Hypnogram(segments: List<SleepSegment>, modifier: Modifier = Modifier)` (step chart, four rows labelled Éveil/Paradoxal/Léger/Profond top to bottom, UNKNOWN drawn as a neutral band, colours from `sleepStageColors()`, start and end times under the axis, contentDescription summarising); `@Composable fun NightScreen(night: Night, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit)`.

- In `SeriesScreen` for SleepSession: history lists nights (`Sleep.nights` over the period, most recent first) as rows « Nuit du 30 nov. » · coucher–lever · asleep duration; a tap opens `NightScreen` (SubHeader « Nuit du … », `NightSummary`, Hypnogram card when stages exist, « Coucher 23:10 · Lever 07:05 », list of sessions with source, each opening `EntryDetails`). Stats row above history: « Moy. endormi », « Coucher moyen », « Lever moyen », and « Profond x % · Paradoxal y % » when available.
- [ ] Implement; commit `feat(ui): a night opens on its hypnogram; sleep statistics`.

### Task 5: UI — heart-rate day

**Files:** Create `app/src/main/java/fr/carnetsante/ui/HeartDayScreen.kt`; modify `MeasuresScreen.kt`, `Charts.kt` (new `TimeChart`).

**Interfaces — Consumes:** `CarnetViewModel.heartRateDay`, `HeartPoint`. **Produces:** `@Composable fun TimeChart(points: List<HeartPoint>, from: Instant, to: Instant, zone: ZoneId, modifier: Modifier = Modifier)` (avg line + shaded min–max band, y labels in bpm, x labels 00:00 / 12:00 / 24:00); `@Composable fun HeartDayScreen(day: LocalDate, summary: Entry?, ui: UiState, vm: CarnetViewModel, onBack: () -> Unit)`.

- In `SeriesScreen` for HeartRate: a daily-summary row (sourceKey starts with `daily:`) shows « moy. 72 · 54–131 bpm » and opens `HeartDayScreen`; manual readings still open `EntryDetails`. `HeartDayScreen` loads with `LaunchedEffect(day) { vm.heartRateDay(day) }`, shows a progress indicator, then the chart and tiles Moyenne / Min. / Max. (from the points, else from the summary), or the failure message in a sentence.
- [ ] Implement; commit `feat(ui): heart rate of a day as a curve read from Health Connect`.

### Task 6: Settings diagnostic, docs, push and CI

**Files:** modify `app/src/main/java/fr/carnetsante/ui/SettingsScreen.kt`, `docs/DEVICE-VALIDATION.md`.

- Under « Synchroniser maintenant », when `HealthChoices.countLines(ui.snapshot.sync)` is non-empty, a « Dernière synchronisation » block lists those lines (bodySmall, onSurfaceVariant).
- DEVICE-VALIDATION: steps appear after a sync; diagnostic lines; session names/icons/calories; night hypnogram; heart day curve; calories permission asked.
- [ ] Push, open draft PR against `main`, read CI (`build`, `device`), fix failures.
