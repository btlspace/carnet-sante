# Synchro Health Connect, noms des applications et premier lancement — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** La synchro Health Connect n'échoue plus sur un enregistrement de durée nulle, les imports affichent le nom d'affichage de l'application source, et un parcours de premier lancement explique et demande les droits, avec un « Tout autoriser » pour Health Connect.

**Architecture:** Chaque règle nouvelle est une fonction pure testée sur JVM, dans un fichier de `app` sans import Android (`health/TolerantRead.kt`, `health/SourceNames.kt`, `health/HealthChoices.kt`, `OnboardingFlow.kt`). `HealthSync`, `CarnetViewModel`, `MainActivity` et les écrans ne font que les appeler. Le modèle sérialisé (`Snapshot`, `Entry`, `SyncConfig`) ne change pas ; le drapeau du parcours vit dans les préférences `carnet_settings`, hors coffre.

**Tech Stack:** Kotlin 2.1.20, Compose Material 3 (BOM 2025.04.01), Health Connect `connect-client` 1.1.0, kotlinx.coroutines 1.10.2, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-01-health-connect-accueil-design.md`

## Global Constraints

- Textes de l'application en français, apostrophe droite `'`, guillemets « », pas de point final sur un bouton. Code, commentaires et messages de commit en anglais.
- Aucune nouvelle dépendance, aucune nouvelle permission Android (`QUERY_ALL_PACKAGES` interdit).
- `Snapshot`, `Entry`, `SyncConfig` et le schéma Room ne changent pas.
- Les fichiers purs n'importent ni `android.*` ni `androidx.*`.
- Fichiers partagés avec d'autres fils en cours : ne modifier que les zones nommées dans chaque tâche. Interdits : `HealthMapper.kt` (sauf le test), le début de la boucle `for (type in config.readTypes)` et le bloc des agrégats de `HealthSync.sync`, la signature de `CarnetApp` et de `SettingsScreen`, le `Scaffold` de `CarnetApp`, `Components.kt`, `Design.kt`, `VaultRepository.kt`, `VaultDatabase.kt`, `Documents.kt`.
- Le build Android ne tourne pas ici (Google Maven bloqué). Harnais JVM local pour les fichiers purs : `cd /home/user/verify && gradle --no-daemon -q :applogic:test --tests 'fr.carnetsante.NomDuTest'`. Les quatre fichiers purs et leurs tests y sont déjà déclarés. Le reste (classes Android, Compose) ne se compile qu'en CI : relire chaque signature appelée, chaque import, avant de valider.
- Ne pas pousser : l'orchestrateur pousse et lit la CI.
- Style du dépôt : lignes longues admises, composables publics dans `fr.carnetsante.ui`, pas de ressources `strings.xml` (textes en dur).

## Review Focus

1. **Enregistrement illisible au milieu de milliers de valides** : seuls les enregistrements de la fenêtre d'une milliseconde sont perdus, l'ordre chronologique est gardé. Test tâche 1 : `skipsOnlyTheUnreadableInstant`.
2. **Application qui n'écrit que des enregistrements illisibles** : la lecture s'arrête quand le budget de 400 échecs d'une synchro est épuisé, en gardant les données les plus récentes (fenêtre la plus récente lue d'abord) et en le disant ; sans désactivation de fiches, et le jeton enregistré évite de recommencer à chaque synchro. Test tâche 1 : `givesUpAfterTooManyFailures`.
3. **Refus d'autorisation pendant la lecture tolérante** : une `SecurityException` n'est pas avalée comme un enregistrement illisible. Test tâche 1 : `otherErrorsAreNotSwallowed`.
4. **Application source désinstallée ou inconnue** : le nom de paquet reste affiché, jamais un libellé vide ; une source déjà renommée ou saisie à la main n'est pas touchée. Tests tâche 2 : `unknownPackageKeepsItsName`, `relabelLeavesOtherSourcesAlone`.
5. **Parcours sans profil créé** (l'utilisateur passe l'étape) : l'étape Health Connect est sautée au lieu de proposer d'associer un profil vide. Test tâche 4 : `healthIsSkippedWithoutAProfile`.

---

### Task 1: Lecture tolérante aux enregistrements illisibles (point 1)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/health/TolerantRead.kt` (pur)
- Modify: `app/src/main/java/fr/carnetsante/health/HealthSync.kt` (bloc `if (token != null)`, bloc `if (fullRead)`, message de retour)
- Test: `app/src/test/java/fr/carnetsante/TolerantReadTest.kt`

**Interfaces:**
- Produces:

```kotlin
package fr.carnetsante.health
object TolerantRead {
    /** [skipped]: one-millisecond windows left out; [complete]: false when the read gave up; [failures]: failed reads spent; [readFrom]: everything from there to the end was processed. */
    data class Result<T>(val items: List<T>, val skipped: Int, val complete: Boolean, val failures: Int, val readFrom: Instant)
    const val MAX_FAILURES = 400 // shared by a whole sync
    /** Reads [start, end) with [read]; a window that throws IllegalArgumentException is halved and read again, down to one millisecond, which is skipped. */
    suspend fun <T> read(start: Instant, end: Instant, maxFailures: Int = MAX_FAILURES, read: suspend (Instant, Instant) -> List<T>): Result<T>
}
```

Règles : fenêtres traitées de la plus récente à la plus ancienne, `items` rendus en ordre chronologique (pile explicite, pas de récursion) ; seule `IllegalArgumentException` est rattrapée ; une fenêtre `start >= end` n'est jamais lue ; coupe au milieu, moitiés `[a, mid)` et `[mid, b)` ; une fenêtre de durée ≤ 1 ms qui échoue incrémente `skipped` ; dès que le nombre d'échecs dépasse `maxFailures`, retour immédiat avec `complete = false` et les éléments déjà lus.

- [ ] **Step 1: Write the failing tests** dans `TolerantReadTest` (package `fr.carnetsante`, `runBlocking`). Source factice : une liste d'`Instant` ; `read(a, b)` renvoie ceux de `[a, b)` et lève `IllegalArgumentException("startTime must be before endTime.")` si un instant « illisible » est dans `[a, b)`.

```kotlin
private val t0 = Instant.parse("2026-01-01T00:00:00Z")
@Test fun readsEverythingInOneCallWhenNothingFails() { /* 1000 items one minute apart; items == all, skipped == 0, complete, exactly 1 call */ }
@Test fun skipsOnlyTheUnreadableInstant() { /* 1000 items, the one at t0+500min unreadable: 999 items in chronological order, skipped == 1, complete */ }
@Test fun twoUnreadableInstantsAreBothSkipped() { /* skipped == 2, 998 items */ }
@Test fun itemInTheSameMillisecondIsLostButItsNeighbourIsKept() { /* unreadable at t, valid items at t and t+1ms: the one at t+1ms is returned */ }
@Test fun givesUpAfterTooManyFailures() { /* read always throws, maxFailures = 5: complete == false, items empty, calls == 6 */ }
@Test fun otherErrorsAreNotSwallowed() { /* read throws SecurityException: it propagates */ }
@Test fun emptyRangeIsNotRead() { /* start == end: 0 calls, complete, no items */ }
```

- [ ] **Step 2: Run** `cd /home/user/verify && gradle --no-daemon -q :applogic:test --tests 'fr.carnetsante.TolerantReadTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `TolerantRead.kt`. **Run** — Expected: PASS.
- [ ] **Step 4: Wire `HealthSync.sync`.** Trois retouches, sans toucher le reste de la boucle :
  - Deux listes locales déclarées à côté de `val denied` : `val skippedTypes = mutableListOf<String>()` et `val partialTypes = mutableListOf<String>()`.
  - Bloc `if (token != null)` : `client.getChanges(token!!)` est appelé dans un `try` ; sur `IllegalArgumentException`, `fullRead = true; break` (même sortie que `changesTokenExpired`).
  - Bloc `if (fullRead)` : la boucle `do { … } while (page != null)` devient une fonction locale `suspend fun window(from: Instant, to: Instant): List<Record>` qui lit toutes les pages de `TimeRangeFilter.between(from, to)` (`pageSize = 500`, `ensureActive()` entre les pages) et renvoie leurs enregistrements. Appel : `TolerantRead.read(accessibleStart, now, read = ::window)` dans un `try` ; sur `SecurityException`, si `history || !accessibleStart.isBefore(now.minus(Duration.ofDays(29)))` relancer, sinon `accessibleStart = now.minus(Duration.ofDays(29))` et un second appel. `records = result.items.distinctBy { it.metadata.id }`, puis `require(records.size <= 100000) { "Historique trop volumineux ; réduisez les types sélectionnés." }` (après la lecture, hors de `window` : dedans, il serait pris pour un enregistrement illisible). Dans le `repo.update` qui suit : si `result.complete`, comportement actuel (désactivation des fiches absentes, jeton et `historyStart` enregistrés) ; sinon les `upsert`, le jeton et `historyStart`, sans désactivation. Quand la lecture complète vient d'un échec de `getChanges` (`recentOnly`), elle part de sept jours avant `config.lastSync` et ne modifie pas `historyStart`. Après : `if (!result.complete) partialTypes += type else if (result.skipped > 0) skippedTypes += type`.
  - Message de retour, après la ligne « Historique limité… » : pour chaque type de `skippedTypes`, `"<libellé> : des enregistrements illisibles d'une autre application ont été ignorés."` ; pour chaque type de `partialTypes`, `"<libellé> : trop d'enregistrements illisibles, l'historique le plus ancien n'a pas été lu."`. `<libellé>` = `measures.single { it.type == type }.label`.
- [ ] **Step 5: Verify by reading.** `HealthSync.kt` ne se compile pas ici : vérifier que `window` capture `recordType`, que `Record` et `ReadRecordsRequest` sont couverts par les imports existants, qu'aucun `require` ne reste dans `window`.
- [ ] **Step 6: Commit** `fix: keep syncing when another app wrote a zero-length Health Connect record`.

### Task 2: Nom d'affichage des applications sources (point 2)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/health/SourceNames.kt` (pur)
- Modify: `app/src/main/java/fr/carnetsante/health/HealthSync.kt` (`upsert`, une méthode privée, un `repo.update` avant le `repo.update` final de `sync`), `app/src/main/AndroidManifest.xml` (`<queries>`)
- Test: `app/src/test/java/fr/carnetsante/SourceNamesTest.kt`

**Interfaces:**
- Produces:

```kotlin
package fr.carnetsante.health
object SourceNames {
    val known: Map<String, String>
    /** Display name of the app [packageName]: [installed]'s answer when not blank, else [known], else the package name itself. */
    fun label(packageName: String, installed: (String) -> String?): String
    /** True for text shaped like an Android package name: dot-separated identifiers, at least two, no space. */
    fun looksLikePackage(text: String): Boolean
    /** Health Connect entries still labelled with a package name get its display name. Returns [state] itself when nothing changes; untouched entries keep their instance. */
    fun relabel(state: Snapshot, installed: (String) -> String?): Snapshot
}
```

`known` (exactement) : `com.google.android.apps.healthdata` et `com.google.android.healthconnect.controller` → `Health Connect` ; `com.sec.android.app.shealth` et `com.samsung.android.wear.shealth` → `Samsung Health` ; `com.google.android.apps.fitness` → `Google Fit` ; `com.fitbit.FitbitMobile` → `Fitbit` ; `com.withings.wiscale2` → `Withings` ; `com.garmin.android.apps.connectmobile` → `Garmin Connect` ; `com.xiaomi.wearable` → `Mi Fitness` ; `com.xiaomi.hm.health` → `Zepp Life` ; `com.huami.watch.hmwatchmanager` → `Zepp` ; `com.huawei.health` → `Huawei Health` ; `com.ouraring.oura` → `Oura` ; `fi.polar.polarflow` → `Polar Flow` ; `com.strava` → `Strava` ; `com.urbandroid.sleep` → `Sleep as Android` ; `com.myfitnesspal.android` → `MyFitnessPal` ; `com.whoop.android` → `WHOOP` ; `com.omronhealthcare.omronconnect` → `OMRON connect`.

`relabel` ne touche qu'une fiche `source == Source.HEALTH_CONNECT` dont `looksLikePackage(sourceLabel)` est vrai et dont `label(sourceLabel, installed) != sourceLabel` ; il ne change que `sourceLabel` (ni `version`, ni `id`).

- [ ] **Step 1: Write the failing tests** dans `SourceNamesTest` (fiches créées avec `Entry(profileId = "p1", category = Category.MEASURE, title = "Poids", source = …, sourceLabel = …, resource = buildJsonObject { })`) :

```kotlin
@Test fun installedNameWins() { assertEquals("Santé Samsung", SourceNames.label("com.sec.android.app.shealth") { "Santé Samsung" }) }
@Test fun knownNameIsUsedWhenTheAppIsNotInstalled() { assertEquals("Samsung Health", SourceNames.label("com.sec.android.app.shealth") { null }) }
@Test fun blankInstalledNameFallsBack() { assertEquals("Withings", SourceNames.label("com.withings.wiscale2") { " " }) }
@Test fun unknownPackageKeepsItsName() { assertEquals("org.example.tracker", SourceNames.label("org.example.tracker") { null }) }
@Test fun packageShapes() { /* true: "com.strava", "fi.polar.polarflow", "com.fitbit.FitbitMobile"; false: "Samsung Health", "Health Connect", "", "Dr. Martin", "strava" */ }
@Test fun relabelRenamesPackageLabelledHealthConnectEntries() { /* sourceLabel "com.withings.wiscale2" -> "Withings", same id and version */ }
@Test fun relabelLeavesOtherSourcesAlone() { /* a FHIR entry labelled "com.strava", a MANUAL one, and a HEALTH_CONNECT one already labelled "Withings" are the same instances (assertSame) */ }
@Test fun relabelReturnsTheSameStateWhenNothingChanges() { /* assertSame(state, SourceNames.relabel(state) { null }) with only unknown packages */ }
```

- [ ] **Step 2: Run** `cd /home/user/verify && gradle --no-daemon -q :applogic:test --tests 'fr.carnetsante.SourceNamesTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `SourceNames.kt`. **Run** — Expected: PASS.
- [ ] **Step 4: Wire `HealthSync`.**
  - Méthode privée `appLabel(packageName: String): String?`, mémorisée dans une `mutableMapOf<String, String?>()` de l'instance : `context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(packageName, 0)).toString()`, `null` sur `PackageManager.NameNotFoundException`. Import `android.content.pm.PackageManager`.
  - `upsert` : la fiche construite reçoit `sourceLabel = SourceNames.label(record.metadata.dataOrigin.packageName, ::appLabel)` dans le même `copy` que `id`.
  - `sync` : juste avant le dernier `repo.update { it.copy(sync = it.sync.copy(lastSync = …)) }`, ajouter `repo.update { SourceNames.relabel(it, ::appLabel) }`.
- [ ] **Step 5: `AndroidManifest.xml`.** Le bloc `<queries>` garde son `<package>` et gagne deux intentions : `<intent><action android:name="androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE" /></intent>` et `<intent><action android:name="android.intent.action.VIEW_PERMISSION_USAGE" /><category android:name="android.intent.category.HEALTH_PERMISSIONS" /></intent>`.
- [ ] **Step 6: Commit** `feat: show the display name of the source app on Health Connect imports`.

### Task 3: « Tout autoriser » — réglages en un geste et synchro après la réponse (point 4, socle)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/health/HealthChoices.kt` (pur)
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt` (`configureHealth`, nouveaux membres), `app/src/main/java/fr/carnetsante/MainActivity.kt` (résultat de `healthPermissions`, un collecteur), `app/src/main/java/fr/carnetsante/ui/SettingsScreen.kt` (intérieur de `Section("Health Connect")` seulement)
- Test: `app/src/test/java/fr/carnetsante/HealthChoicesTest.kt`, `app/src/test/java/fr/carnetsante/HealthMapperTest.kt` (un test ajouté)

**Interfaces:**
- Produces:

```kotlin
package fr.carnetsante.health
object HealthChoices {
    /** Every Health Connect type the app exchanges: the types of [measures]. */
    val allTypes: Set<String>
    /** [prior] linked to [profileId], reading and writing every type, with extended history when [history]. Other fields of [prior] are kept. */
    fun everything(prior: SyncConfig, profileId: String, history: Boolean): SyncConfig
    /** Checks or unchecks every type of the read column ([read] true) or of the write column. */
    fun setAll(config: SyncConfig, read: Boolean, checked: Boolean): SyncConfig
    fun allSelected(config: SyncConfig, read: Boolean): Boolean
}
```

```kotlin
// CarnetViewModel
val healthRequest: StateFlow<Set<String>?>          // Health Connect permissions to ask for, collected by the activity
fun healthRequestLaunched()                          // sets healthRequest back to null
fun configureHealth(config: SyncConfig, askPermission: Boolean = false)
fun healthPermissionsAnswered()
```

Comportement :
- `configureHealth(config, askPermission = true)` : même écriture qu'aujourd'hui ; puis, si `config.profileId` n'est pas vide, `healthRequest` reçoit `health.permissions(<config enregistrée>)` et aucun message n'est affiché ; si cet ensemble est vide, message `"Choisissez au moins un type de donnée."` et pas de demande. Avec `askPermission = false`, comportement et message actuels.
- `healthPermissionsAnswered()` : carnet ouvert et profil associé → `sync()` ; sinon le message actuel `"Autorisations mises à jour. Déverrouillez le carnet pour synchroniser."`.
- `MainActivity` : le résultat de `healthPermissions` devient `{ systemFlow = false; vm.healthPermissionsAnswered() }`. Un collecteur sur `vm.healthRequest`, bâti comme celui de `vm.output` (`repeatOnLifecycle(Lifecycle.State.RESUMED)`) : pour un ensemble non nul, `vm.healthRequestLaunched()`, `systemFlow = true`, `healthPermissions.launch(it)` dans un `runCatching` dont l'échec remet `systemFlow = false` et affiche `"Health Connect n'est pas disponible sur cet appareil."`. Le lambda `onHealthPermission` existant ne change pas.
- `SettingsScreen`, section Health Connect : entre la ligne d'en-têtes (« Type de donnée / Lire / Écrire ») et `measures.forEach`, une ligne de même gabarit, libellé `"Tout sélectionner"` en `labelLarge`, avec une `Checkbox` par colonne : `checked = HealthChoices.allSelected(config, read)`, au changement `config = HealthChoices.setAll(config, read, it)`. Le bouton `"Enregistrer ces réglages"` devient `"Enregistrer et autoriser"` quand `config.profileId` n'est pas vide (il garde `"Enregistrer ces réglages"` pour « Connexion désactivée ») et appelle `vm.configureHealth(…, askPermission = config.profileId.isNotEmpty())`. La ligne « Autoriser les types enregistrés » reste.

- [ ] **Step 1: Write the failing tests** dans `HealthChoicesTest` :

```kotlin
@Test fun allTypesAreTheTenMeasures() { assertEquals(10, HealthChoices.allTypes.size); assertTrue("SleepSession" in HealthChoices.allTypes) }
@Test fun everythingReadsAndWritesEveryType() { /* profileId "p1", readTypes == writeTypes == allTypes, readHistory == true */ }
@Test fun everythingKeepsTheRestOfTheConfig() { /* prior with tokens and lastSync: both unchanged in the result */ }
@Test fun everythingWithoutHistory() { /* history = false -> readHistory false */ }
@Test fun setAllOnlyTouchesItsColumn() { /* setAll(read = true, checked = true) on writeTypes {"Weight"}: readTypes == allTypes, writeTypes still {"Weight"}; then setAll(read = false, checked = false): writeTypes empty, readTypes unchanged */ }
@Test fun allSelectedFollowsTheColumn() { /* false with one type missing, true with all */ }
```

Dans `HealthMapperTest`, ajouter `@Test fun choicesCoverExactlyTheMappedTypes() { assertEquals(HealthMapper.types.keys, HealthChoices.allTypes) }` (ne tourne qu'en CI).

- [ ] **Step 2: Run** `cd /home/user/verify && gradle --no-daemon -q :applogic:test --tests 'fr.carnetsante.HealthChoicesTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `HealthChoices.kt`. **Run** — Expected: PASS.
- [ ] **Step 4: Implement** les membres de `CarnetViewModel`, le collecteur et le résultat dans `MainActivity`, la section de `SettingsScreen`.
- [ ] **Step 5: Verify by reading.** `sync()` est appelé depuis `healthPermissionsAnswered` hors de tout `runTask` (un `runTask` imbriqué est ignoré quand `busy`). `healthRequest` est remis à `null` par `lock()`.
- [ ] **Step 6: Commit** `feat: select every Health Connect type at once, ask right after saving and sync after the answer`.

### Task 4: Parcours de premier lancement (point 4)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/OnboardingFlow.kt` (pur), `app/src/main/java/fr/carnetsante/OnboardingSettings.kt`, `app/src/main/java/fr/carnetsante/ui/Onboarding.kt`
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt` (un membre `val onboarding = OnboardingSettings(application)`), `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (deux lignes après le `LockScreen`), `app/src/main/java/fr/carnetsante/ui/SettingsScreen.kt` (une ligne dans `Section("À propos")`)
- Test: `app/src/test/java/fr/carnetsante/OnboardingFlowTest.kt`, `app/src/androidTest/java/fr/carnetsante/OnboardingTest.kt`

**Interfaces:**
- Consumes: `HealthChoices.everything`, `CarnetViewModel.configureHealth(config, askPermission = true)` (tâche 3) ; `ProfileForm(prior, onDismiss, onSave)`, `RestoreDialog(busy, onDismiss, onRestore)`, `Notice`, `ListRow`, `RowDivider`, `cardBorder`, `ReminderAccess`, `UiState` (existants).
- Produces:

```kotlin
package fr.carnetsante
enum class OnboardingStep { WELCOME, PROFILE, REMINDERS, HEALTH }
object OnboardingFlow {
    /** Steps of a run, fixed when it starts: PROFILE only without a profile, HEALTH only when Health Connect is available. */
    fun steps(hasProfile: Boolean, healthAvailable: Boolean): List<OnboardingStep>
    /** The step after [current], or null when the run is over. HEALTH is skipped while there is no profile to link. */
    fun next(steps: List<OnboardingStep>, current: OnboardingStep, hasProfile: Boolean): OnboardingStep?
    /** The step before [current], or null on the first one. */
    fun previous(steps: List<OnboardingStep>, current: OnboardingStep): OnboardingStep?
}

/** Whether the first-launch tour was seen. Kept outside the vault, like [LockSettings]: it says nothing about health. */
class OnboardingSettings(context: Context) {   // prefs "carnet_settings", key "onboarding_done"
    val done: StateFlow<Boolean>
    fun finish()
    fun restart()
}
```

```kotlin
package fr.carnetsante.ui
/** Stateful: owns the current step, the profile form and the restore dialog. */
@Composable fun Onboarding(ui: UiState, vm: CarnetViewModel, onPick: (String) -> Unit, onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit)
/** Stateless page of one step. */
@Composable fun OnboardingScreen(
    step: OnboardingStep, index: Int, count: Int, profileName: String, access: ReminderAccess, healthAsked: Boolean, busy: Boolean, message: String?,
    onNext: () -> Unit, onSkip: () -> Unit, onCreateProfile: () -> Unit, onRestore: () -> Unit,
    onAllowNotifications: () -> Unit, onAllowExactAlarms: () -> Unit, onAllowAllHealth: () -> Unit,
)
```

**Mise en page** (`OnboardingScreen`), reprise de `LockScreen` dans `CarnetApp.kt` : `Surface(Modifier.fillMaxSize())`, colonne `safeDrawingPadding()`, défilante, `padding(horizontal = 28.dp, vertical = 24.dp)`, espacement 20 dp. De haut en bas :
1. Une rangée : `LinearProgressIndicator(progress = { (index + 1f) / count }, Modifier.weight(1f))`, puis `TextButton("Passer", onSkip)`.
2. Pastille 72 dp, `RoundedCornerShape(24.dp)`, fond `primaryContainer`, icône 40 dp `onPrimaryContainer`.
3. Titre `headlineMedium`, `FontWeight.SemiBold`. Texte `bodyLarge`, `onSurfaceVariant`.
4. `Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder())` contenant les lignes de l'étape : un `ListItem` transparent par ligne (icône `primary`, titre `titleSmall`, texte), comme `LockFeature`.
5. `message?.let { Notice(it) }`, puis `if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())`.
6. Bouton principal `Button(Modifier.fillMaxWidth().heightIn(min = 56.dp))`, texte `titleMedium` ; sous lui, action secondaire en `TextButton` centré quand l'étape en a une. Boutons désactivés quand `busy`.

**Contenu des étapes** (textes exacts) :

| Étape | Icône | Titre | Texte |
|---|---|---|---|
| WELCOME | `HealthAndSafety` | `Bienvenue dans votre carnet` | `Quelques étapes pour le préparer. Tout reste modifiable ensuite dans Profil et réglages.` |
| PROFILE | `FamilyRestroom` | `Créez votre profil` | `Chaque membre de la famille a son profil. Commencez par le vôtre : un nom suffit.` |
| REMINDERS | `Notifications` | `Rappels de médicaments` | `Le carnet peut vous rappeler vos prises à l'heure prévue. Les rappels sont discrets : le nom du médicament n'apparaît pas, sauf si vous le demandez.` |
| HEALTH | `MonitorHeart` | `Health Connect` | `Récupérez automatiquement les mesures de vos applications de santé et de vos objets connectés : poids, tension, pas, sommeil…` |

Lignes de la carte :
- WELCOME : (`Description`) `Documents et bilans` / `Ordonnances, analyses et comptes rendus, classés par profil.` ; (`MonitorHeart`) `Mesures` / `Poids, tension, glycémie, activité et sommeil.` ; (`Today`) `Journal` / `Humeur, sommeil et prises de médicaments au fil des jours.`
- PROFILE : (`EnhancedEncryption`) `Chiffré sur ce téléphone` / `Sans compte ni serveur.` ; (`Groups`) `Toute la famille` / `Ajoutez les autres profils quand vous voulez.`
- REMINDERS : (`Notifications`) `Notifications` / `Autorisées` ou `Pour afficher les rappels` ; (`Alarm`) `Heure exacte` / `Autorisée` ou `Sinon, un rappel peut arriver en retard`. Chaque ligne non accordée porte en `trailingContent` un `TextButton("Autoriser")` (`onAllowNotifications`, `onAllowExactAlarms`) ; une ligne accordée porte `Icon(Icons.Outlined.CheckCircle, "Autorisé", tint = primary)`.
- HEALTH : (`Download`) `Lecture` / `Les mesures des autres applications s'ajoutent au profil de <profileName>.` ; (`Upload`) `Écriture` / `Vos saisies sont partagées avec Health Connect.` ; (`Lock`) `Sous votre contrôle` / `Seulement quand le carnet est ouvert. Modifiable dans les réglages.` Sous la carte, en `bodySmall` `onSurfaceVariant` : `Android affiche ensuite son écran de confirmation : « Tout autoriser » y accorde l'ensemble en une fois.`

Boutons :
- WELCOME : `Commencer` → `onNext`.
- PROFILE : `Créer mon profil` → `onCreateProfile` ; secondaire `Restaurer une sauvegarde` → `onRestore`.
- REMINDERS : si `!access.notifications`, principal `Autoriser les notifications` → `onAllowNotifications` et secondaire `Plus tard` → `onNext` ; sinon principal `Continuer` → `onNext`, pas de secondaire.
- HEALTH : si `!healthAsked`, principal `Tout autoriser` → `onAllowAllHealth` et secondaire `Plus tard` → `onNext` ; sinon principal `Terminer` → `onNext`.

**`Onboarding` (avec état)** :
- `steps` calculé une fois (`remember`) par `OnboardingFlow.steps(ui.snapshot.profiles.isNotEmpty(), vm.health.available())` ; étape courante en `rememberSaveable` (nom de l'enum) ; `healthAsked` en `rememberSaveable`.
- `advance()` : `vm.message(null)`, puis `OnboardingFlow.next(steps, step, ui.snapshot.profiles.isNotEmpty())` ; `null` → `vm.onboarding.finish()`.
- `onSkip` → `vm.onboarding.finish()`. `BackHandler(enabled = OnboardingFlow.previous(steps, step) != null)` revient à l'étape précédente.
- PROFILE : `onCreateProfile` affiche `ProfileForm(null, …) { vm.saveProfile(it) }` ; `onRestore` → `onPick("restore")` ; `if (ui.restoreBytes != null) RestoreDialog(ui.busy, vm::discardImport, vm::restore)`. Un `LaunchedEffect(ui.snapshot.profiles.isNotEmpty())` appelle `advance()` quand l'étape courante est PROFILE et qu'un profil existe.
- HEALTH : `onAllowAllHealth` → `healthAsked = true; vm.configureHealth(HealthChoices.everything(ui.snapshot.sync, ui.selectedProfile, vm.health.historyAvailable()), askPermission = true)`. `profileName` = nom du profil `ui.selectedProfile`.
- `message` = `ui.message`.

**`CarnetApp`** : juste après `if (!ui.unlocked) { LockScreen(ui, onUnlock); return }` :

```kotlin
val onboarded by vm.onboarding.done.collectAsStateWithLifecycle()
if (!onboarded && ui.pendingPdf == null && ui.preview == null && ui.reminderPrompt == null) { Onboarding(ui, vm, onPick, onAllowNotifications, onAllowExactAlarms); return }
```

**`SettingsScreen`**, `Section("À propos")`, avant la ligne de version : `ActionItem(Icons.Outlined.Explore, "Revoir la présentation", "Bienvenue, rappels et Health Connect") { vm.onboarding.restart() }`.

- [ ] **Step 1: Write the failing tests** dans `OnboardingFlowTest` :

```kotlin
@Test fun firstLaunchHasFourSteps() { assertEquals(listOf(WELCOME, PROFILE, REMINDERS, HEALTH), OnboardingFlow.steps(hasProfile = false, healthAvailable = true)) }
@Test fun existingVaultSkipsTheProfileStep() { assertEquals(listOf(WELCOME, REMINDERS, HEALTH), OnboardingFlow.steps(true, true)) }
@Test fun noHealthStepWithoutHealthConnect() { assertEquals(listOf(WELCOME, PROFILE, REMINDERS), OnboardingFlow.steps(false, false)) }
@Test fun nextWalksTheStepsThenEnds() { /* WELCOME -> PROFILE -> REMINDERS -> HEALTH -> null, hasProfile = true */ }
@Test fun healthIsSkippedWithoutAProfile() { assertNull(OnboardingFlow.next(steps(false, true), REMINDERS, hasProfile = false)) }
@Test fun previousStopsAtTheFirstStep() { /* previous(HEALTH) == REMINDERS, previous(WELCOME) == null */ }
```

- [ ] **Step 2: Run** `cd /home/user/verify && gradle --no-daemon -q :applogic:test --tests 'fr.carnetsante.OnboardingFlowTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `OnboardingFlow.kt`. **Run** — Expected: PASS.
- [ ] **Step 4: Implement** `OnboardingSettings.kt` (calqué sur `LockSettings.kt`), `ui/Onboarding.kt`, le membre du view model, les deux retouches d'écran.
- [ ] **Step 5: Write `OnboardingTest`** (instrumenté, compilé en CI ; style de `MoodFormTest`) sur `OnboardingScreen` :

```kotlin
@Test fun welcomeStartsOrSkips() { /* step WELCOME: click "Commencer" -> onNext called once; click "Passer" -> onSkip called once */ }
@Test fun healthStepOffersEverythingAtOnce() { /* step HEALTH, healthAsked = false, profileName "Sam": "Tout autoriser" calls onAllowAllHealth; the text "au profil de Sam" is displayed (substring = true) */ }
@Test fun healthStepEndsOnceAsked() { /* healthAsked = true: "Terminer" exists, "Tout autoriser" does not */ }
@Test fun remindersStepShowsWhatIsGranted() { /* access = ReminderAccess(notifications = true, exactAlarms = false): "Continuer" exists, exactly one "Autoriser" button */ }
```

- [ ] **Step 6: Verify by reading.** Chaque icône citée existe dans `androidx.compose.material.icons.outlined` (`Download`, `Upload`, `Explore`, `Groups`, `Description`…) ; chaque composable appelé reçoit ses paramètres dans l'ordre de sa déclaration ; `Onboarding.kt` n'utilise aucun composable `private` d'un autre fichier (`LockFeature` est privé : le réécrire localement).
- [ ] **Step 7: Commit** `feat: first-launch tour that explains and asks for reminders and Health Connect access`.

### Task 5: Documentation de validation

**Files:**
- Modify: `docs/DEVICE-VALIDATION.md`, `docs/PROGRESS.md`

- [ ] **Step 1:** `docs/DEVICE-VALIDATION.md`, nouvelle section « Synchro Health Connect et premier lancement (1er décembre) », cases à cocher : synchro sans erreur sur le téléphone où « startTime must be before endTime » apparaissait, et message final lisible ; une fiche importée affiche le nom de l'application (« Source ») et les anciennes fiches sont renommées après une synchro ; installation neuve : les quatre étapes dans l'ordre, « Passer » ferme le parcours, il ne revient pas au lancement suivant ; « Tout autoriser » ouvre l'écran Health Connect d'Android puis lance la synchro ; refus de tout dans l'écran d'Android : pas de plantage, message clair ; « Revoir la présentation » relance le parcours sans l'étape profil ; Réglages : « Tout sélectionner » coche chaque colonne, « Enregistrer et autoriser » ouvre l'écran d'Android ; retour arrière pendant le parcours ; rotation de l'écran sur chaque étape.
- [ ] **Step 2:** `docs/PROGRESS.md` : une entrée datée dans le style des précédentes, qui nomme la cause de l'erreur et les trois changements.
- [ ] **Step 3: Commit** `docs: device checks for the Health Connect fixes and the first-launch tour`.
