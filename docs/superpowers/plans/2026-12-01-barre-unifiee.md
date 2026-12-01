# Single top bar with built-in search — implementation plan

> **Amendment (Sam, 2026-12-01 22:45Z):** the profile stays whole (avatar + name) on the left of a tab home and is not shown on an opened page. Wherever this plan mentions `ProfileChip`, a `trailing` slot of `ShellTopBar` or « pastille », read: no such thing — `ShellTopBar(state, home, homeActions)`, `ProfileSwitcher` unchanged.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the stacked bars (shell bar + per-page `SubHeader` + search field) with one top bar whose content follows the current page, search included.

**Architecture:** `SubHeader` keeps its signature but registers the page in a `ShellBarState` provided by `CarnetApp` through `LocalShellBar`; the shell's single `TopAppBar` draws the last registered page, or the profile switcher when none is registered. The ordering rule is a pure Kotlin class (`BarStack`) tested on the JVM; the bar itself is tested with Compose tests on the CI emulator.

**Tech Stack:** Kotlin 2.1.20, Compose Material 3 (BOM 2025.04.01), JUnit 4, `androidx.compose.ui:ui-test-junit4`.

**Spec:** [../specs/2026-12-01-barre-unifiee-design.md](../specs/2026-12-01-barre-unifiee-design.md). Mockup: `/mnt/project-files/barre-unifiee/apercu-barre-unifiee.png`.

## Global Constraints

- Branch `claude/project-thread-kt1ywb`, started from PR #7's branch (`claude/project-thread-u28p6q`). PR opened against `main` (the CI only runs for PRs to `main`).
- **Do not edit the `SubHeader` call sites** (11 today, more arriving from PR #6 and PR #7), nor `ui/Forms.kt`, `ui/RecordFields.kt`, `ui/IntakeViews.kt`, `ui/DossiersScreen.kt`, `ui/JournalScreen.kt`, `ui/MeasuresScreen.kt`, `ui/SleepViews.kt`, `ui/SettingsScreen.kt`, `ui/ProfileScreen.kt`. Files this plan may touch: `ui/Components.kt` (the `SubHeader` function only), `ui/CarnetApp.kt`, `ui/RecordsScreen.kt`, and the new files below.
- In `ui/CarnetApp.kt`, never touch the `tabs` list, `JOURNAL_TAB`, nor the `when (tab)` branches: PR #7 is changing them.
- No new dependency. `FullScreenDialog` is not modified.
- UI strings in French (vouvoiement, same wording as the existing ones); code, comments and commit messages in English (`feat:`, `test:`, `docs:`).
- Only colours from `MaterialTheme.colorScheme` and components from `ui/Components.kt` / `ui/Design.kt`. Every `IconButton` keeps a French content description.
- `./gradlew` cannot run in the cloud session (no Android SDK). Do not try. Checks are: reading the code against the imports, and the GitHub CI after the push (done by the orchestrator, not by the task's implementer). Commit after each task; do not push.

## Review Focus

1. **Going from page A to page B in one recomposition** (category → analyte series, profile → settings): the bar shows B, whatever the order in which A is disposed and B registered. Test task 1: `removingAnOlderPageKeepsTheNewerOneOnTop`.
2. **Going back**: the bar shows the previous page or the profile again, never the left page's title or actions. Tests task 1 `removingTheTopPageRevealsThePreviousOne`, task 2 `leavingAPageRestoresTheProfile`.
3. **A page whose subtitle or actions change while open** (a record is added: « 4 bilans » → « 5 bilans »): the bar follows. Tests task 1 `updatingAPageKeepsItsPosition`, task 2 `subtitleFollowsThePage`.
4. **`SubHeader` used outside the shell** (existing Compose tests, previews): it still draws its own row and does not crash. Test task 2 `subHeaderWithoutShellDrawsInline`.
5. **Search left open while the profile or the tab changes**: the search closes and the query is not applied to another profile. Test task 3 `choosingATabClosesTheSearch`.

---

### Task 1: `BarStack`, the ordering rule of the bar

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/BarStack.kt` (pure Kotlin, no Android or Compose import)
- Test: `app/src/test/java/fr/carnetsante/BarStackTest.kt`

**Interfaces:**
- Produces:

```kotlin
package fr.carnetsante.ui
/** Pages registered in the top bar, oldest first; the bar shows [top]. Immutable: each change returns a new stack. */
data class BarStack<T>(val entries: List<Pair<Any, T>> = emptyList()) {
    val top: T?                                   // value of the last entry, null when empty
    fun put(owner: Any, value: T): BarStack<T>    // replaces the value in place when owner is present (compared with ===), else appends
    fun remove(owner: Any): BarStack<T>           // drops owner's entry (===); returns this when absent
}
```

- [ ] **Step 1: Write the failing tests** in `BarStackTest` (JUnit 4, owners are `Any()` instances):
  - `emptyStackHasNoTop`: `BarStack<String>().top == null`.
  - `lastRegisteredPageIsOnTop`: put(a,"A").put(b,"B") → top `"B"`.
  - `updatingAPageKeepsItsPosition`: put(a,"A").put(b,"B").put(a,"A2") → top `"B"`, entries values `["A2","B"]`.
  - `removingAnOlderPageKeepsTheNewerOneOnTop`: put(a,"A").put(b,"B").remove(a) → top `"B"`.
  - `removingTheTopPageRevealsThePreviousOne`: put(a,"A").put(b,"B").remove(b) → top `"A"`.
  - `removingAnUnknownOwnerChangesNothing`: `stack.remove(Any()) === stack`.
  - `ownersAreComparedByIdentity`: two owners that are `equals` (two `data class Key(val n: Int)` with the same `n`) give two entries.
- [ ] **Step 2: Implement `BarStack`.**
- [ ] **Step 3: Check** by reading that the test file compiles against the class (the orchestrator runs it on a JVM harness and on CI).
- [ ] **Step 4: Commit** `feat: add the ordering rule of the single top bar`.

### Task 2: the single bar, and `SubHeader` registering in it

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/ShellBar.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/Components.kt` (`SubHeader` only)
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (`Scaffold` `topBar`, `ProfileSwitcher`)
- Test: `app/src/androidTest/java/fr/carnetsante/ShellBarTest.kt`

**Interfaces:**
- Consumes: `BarStack<T>` from task 1.
- Produces, in `ShellBar.kt`:

```kotlin
/** What an opened page shows in the top bar. */
sealed interface BarPage { val onBack: () -> Unit }
class TitledPage(val title: String, val subtitle: String?, override val onBack: () -> Unit, val actions: @Composable RowScope.() -> Unit) : BarPage
class SearchPage(val query: String, val onQueryChange: (String) -> Unit, val placeholder: String, override val onBack: () -> Unit) : BarPage

@Stable class ShellBarState { var pages by mutableStateOf(BarStack<BarPage>()); val page: BarPage? get() = pages.top }
val LocalShellBar = staticCompositionLocalOf<ShellBarState?> { null }

/** Registers [page] in the shell bar while the caller is in the composition. Returns false when there is no shell. */
@Composable fun rememberBarPage(page: BarPage): Boolean

/** Turns the top bar into a search field. Draws an inline field when there is no shell. */
@Composable fun SearchHeader(query: String, onQueryChange: (String) -> Unit, onBack: () -> Unit, placeholder: String = "Titre, note, médecin…")

/** The one top bar of the shell. [home] is the title area of a tab's home, [homeActions] its icons, [trailing] the last item of the bar on a home and on a titled page alike (the profile chip, always at the same place); not shown in search. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ShellTopBar(state: ShellBarState, home: @Composable () -> Unit, homeActions: @Composable RowScope.() -> Unit, trailing: @Composable () -> Unit = {})
```

- [ ] **Step 1: Write the failing Compose tests** in `ShellBarTest` (`createComposeRule`, content wrapped in `CarnetTheme`). The harness composable: a `ShellBarState` provided through `LocalShellBar`, a `Column` with `ShellTopBar(state, home = { Text("Sam") }, homeActions = { IconButton({}) { Icon(Icons.Outlined.Lock, "Verrouiller le carnet") } }, trailing = { Text("pastille") })` and below it the content under test, driven by a `mutableStateOf`.
  - `homeShowsTheProfileAndItsActions`: no page → « Sam », « Verrouiller le carnet » and « pastille » exist, « Retour » does not.
  - `aPageReplacesTheProfile`: content calls `SubHeader("Biologie", {}, subtitle = "4 bilans") { IconButton({}) { Icon(Icons.Outlined.Add, "Ajouter") } }` → « Biologie », « 4 bilans », « Retour », « Ajouter », « pastille » exist once each (`onAllNodesWithText("Biologie").assertCountEquals(1)`); « Sam » and « Verrouiller le carnet » do not.
  - `backArrowCallsThePage`: clicking « Retour » calls the page's `onBack`.
  - `subtitleFollowsThePage`: subtitle state goes « 4 bilans » → « 5 bilans »; the bar shows « 5 bilans ».
  - `leavingAPageRestoresTheProfile`: the `SubHeader` leaves the composition → « Sam » is back, « Biologie » is gone.
  - `aNestedPageWinsThenGivesBack`: page A (`SubHeader("Biologie", …)`) replaced in the same frame by page B (`SubHeader("Glycémie", …)`) with `if (b) B() else A()` → « Glycémie » only; back to A → « Biologie » only.
  - `subHeaderWithoutShellDrawsInline`: `SubHeader("Biologie", {})` with no `LocalShellBar` → « Biologie » and « Retour » exist.
  - `searchPageShowsAFocusedField`: `SearchHeader(query, { query = it }, {})` → node with text « Titre, note, médecin… » is focused; `performTextInput("bilan")` updates `query`; « Effacer la recherche » appears and empties it; « pastille » does not exist.
- [ ] **Step 2: Implement `ShellBar.kt`.**
  - `rememberBarPage`: `val owner = remember { Any() }`; publish with `SideEffect { state.pages = state.pages.put(owner, page) }` only when `page` differs from the registered one in what the bar shows; remove in `DisposableEffect(state) { onDispose { state.pages = state.pages.remove(owner) } }`. The callbacks and `actions` are read through `rememberUpdatedState`, so the registered `TitledPage` is rebuilt only when `title` or `subtitle` change (otherwise every recomposition of a page would recompose the bar).
  - `ShellTopBar`: one Material 3 `TopAppBar`. `null` page → `title = home`, `actions = { homeActions(); trailing() }`. `TitledPage` → `navigationIcon` back arrow (`Icons.AutoMirrored.Outlined.ArrowBack`, « Retour »), title `titleLarge` one line with ellipsis, subtitle `bodySmall` in `onSurfaceVariant` one line, `actions = { page.actions(); trailing() }`. `SearchPage` → back arrow, and as title a `TextField` filling the width: `singleLine`, shape `RoundedCornerShape(28.dp)`, container `surfaceContainerHigh`, both indicators transparent, placeholder, `KeyboardOptions(imeAction = ImeAction.Search)`, trailing « Effacer la recherche » (`Icons.Outlined.Close`) when the query is not empty, a `FocusRequester` requested in a `LaunchedEffect(Unit)`; no actions.
  - `SearchHeader`: `rememberBarPage(SearchPage(…))`; when it returns false, draw the `OutlinedTextField` that `RecordSearch` has today.
- [ ] **Step 3: Rewrite `SubHeader` in `Components.kt`**: `if (rememberBarPage(TitledPage(title, subtitle, onBack, actions))) return`, then the existing `Row` unchanged as the fallback. Signature unchanged.
- [ ] **Step 4: Wire `CarnetApp`.**
  - `val bar = remember { ShellBarState() }`; wrap the `Scaffold` in `CompositionLocalProvider(LocalShellBar provides bar)`.
  - `topBar`: `Column { ShellTopBar(bar, home = { profile switcher or « Carnet Santé » }, homeActions = { lock button }, trailing = { if (profile != null) ProfileChip(profile) { profileSheet = true } }); busy line or 4 dp spacer as today }`. The `if (profilePage)` branch of `topBar` disappears: the profile page is a page like the others.
  - `ProfileSwitcher` loses its leading `ProfileAvatar` and the spacer after it (the avatar is now the chip at the right end, at the same place on every screen); name, age line and chevron stay.
  - Add `@Composable private fun ProfileChip(profile: Profile, onClick: () -> Unit)`: `ProfileAvatar(profile.name, 30.dp)` in a 48 dp clickable box (`Role.Button`, `onClickLabel = "Changer de profil"`, content description `"Profil affiché : ${profile.name}"`), 4 dp end padding.
- [ ] **Step 5: Check** every changed file against its imports, and that no `SubHeader` call site was edited: `git diff --stat` lists only the files of this task.
- [ ] **Step 6: Commit** `feat: show opened pages in the single top bar`.

### Task 3: search in the bar, from every tab

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/SearchScreen.kt` (`RecordSearch` moved from `RecordsScreen.kt`, made internal to the module instead of private)
- Modify: `app/src/main/java/fr/carnetsante/ui/RecordsScreen.kt` (remove `RecordSearch`, the `searching` state, its `BackHandler` branch and the search icon of the title row)
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/ShellBarTest.kt` (two tests added)

**Interfaces:**
- Consumes: `SearchHeader`, `ShellTopBar`, `ShellBarState` from task 2.
- Produces: `@Composable fun RecordSearch(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit, onBack: () -> Unit)` in `SearchScreen.kt`, same behaviour as today except that its `SubHeader("Rechercher", …)` and `OutlinedTextField` are replaced by one `SearchHeader(query, { query = it }, onBack)`, and the chip row gets a 4 dp top padding. And, in `CarnetApp.kt`, `internal fun closesSearch(…)` is **not** needed: the rule below is inline.

- [ ] **Step 1: Write the failing tests** (same harness as task 2, with `homeActions` holding a « Rechercher dans le carnet » icon that sets `searching = true`, a row of two buttons « Carnet » / « Mesures » standing for the tabs whose click sets `searching = false`, and the content `if (searching) SearchHeader(query, { query = it }, { searching = false })`):
  - `searchIconTurnsTheBarIntoAField`: click « Rechercher dans le carnet » → the placeholder « Titre, note, médecin… » exists and is focused, « Sam » does not exist; click « Retour » → « Sam » is back.
  - `choosingATabClosesTheSearch`: open the search, type « bilan », click « Mesures » → the field is gone and « Sam » is back; reopen → the field is empty (the query lives in the search page, declared with `remember` inside the `if`).
- [ ] **Step 2: Move `RecordSearch`** to `SearchScreen.kt` with the changes above. In `RecordsScreen`, the title row keeps only the export icon.
- [ ] **Step 3: Wire `CarnetApp`.**
  - `var searching by rememberSaveable { mutableStateOf(false) }`; `BackHandler(enabled = searching) { searching = false }` declared **after** the profile-page `BackHandler` so it wins.
  - `homeActions`: before the lock, `if (profile != null) IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, "Rechercher dans le carnet") }`.
  - Content: inside the existing `else key(ui.selectedProfile, tab)` branch, `if (searching) RecordSearch(ui, vm, onAllowNotifications, onBack = { searching = false }) else when (tab) { … }` (the `when` itself untouched).
  - `searching = false` in: each `NavigationBarItem`'s `onClick`, the profile sheet's `onSelect` and `onOpenProfile`, and the `LaunchedEffect(ui.reminderPrompt)`.
- [ ] **Step 4: Check** imports and that `git grep -n "searching" app/src/main/java/fr/carnetsante/ui/RecordsScreen.kt` returns nothing.
- [ ] **Step 5: Update `docs/PROGRESS.md`** with one line for the single top bar, in the style of the existing entries, and commit `feat: search from the top bar on every tab`.
