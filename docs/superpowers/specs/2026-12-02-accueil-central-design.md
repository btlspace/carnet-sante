# Central home page and three places (Accueil, Suivi, Carnet): design

Date: 2026-12-02. Asked by Sam: « Les éléments de carnet journal et mesure sont toujours difficilement différenciable. Une page unique est-elle envisageable sans devenir trop complexe avec des éléments partout ? Comment faire ? J'aimerais une page d'accueil centrale comme point d'entrer avec les actions essentielles. »

Mockup: project files `accueil-central/apercu-accueil-central.png` (contents are examples; the layout and the order of the sections are what Sam saw).

## Intent

The three tabs (Carnet, Mesures, Journal) are sorted by kind of data, and the same subject sits in two of them: sleep is a duration in Mesures and a note in Journal, medications are treatments in Carnet and intakes in Journal. Sam has said since 2026-12-01 that he cannot tell the tabs apart.

The app gets one rule the user can say aloud:

- **Accueil**: today. What needs attention, what there is to do today, the most common additions.
- **Suivi**: over time. Everything with a curve or a day-by-day history, measured by a device or written by hand.
- **Carnet**: the record. What a carer established, or what is shown to a carer.

## Goals

- The app opens on Accueil. Every daily gesture is done there without changing tab: answer a dose, note the mood, note the night, add an intake, a measure, a document or any record.
- What needs attention is in one place, at the top of Accueil.
- Mesures and Journal become one tab, Suivi, with one card per subject. Sleep has one card.
- Nothing that can be reached or done today becomes unreachable.

## Non-goals

- No change to stored data, to the vault, to FHIR, to exports, to reminders or to Health Connect.
- No customisation of Accueil (choosing or ordering its sections, pinning measures).
- No family view (alerts of the other profiles): Accueil shows the selected profile only.
- No OCR or document reading (separate investigation); « Un document » keeps opening the PDF picker.
- « Dossiers de suivi » keeps its name, although it is close to « Suivi ».
- No navigation library.

## Anti-goals

- An Accueil that grows into a long page: each section is bounded (see Design) and a section with nothing to show is absent, not empty.
- An alert that leads nowhere, or one that stays for months with nothing to do about it.
- A reminder notification that opens a screen where its dose cannot be answered.

## Constraints

- Android Compose Material 3, no new dependency. UI strings in French, code and comments in English.
- No Android build in the cloud session: logic is checked on the JVM, the rest by the GitHub CI (unit tests, lint, emulator tests).
- The one top bar (`ShellBar.kt`) is kept as it is: profile switcher, search and lock on the three tab homes.
- Other threads work at the same time on a low-stock alert for Accueil, on profile icons and an « animal » kind of profile, and on the keyboard covering fields. See « Meeting the other work ».

## Approaches

1. **Accueil + Suivi + Carnet (chosen by Sam, 2026-12-02).** A home tab, and Mesures and Journal merged. Three tabs, one rule, each subject in one place.
2. **Accueil + the three current tabs.** Smallest change, but four tabs and the Mesures / Journal confusion stays.
3. **One page without tabs.** Accueil as a hub with a card towards each part. Everything is one more tap and one more back away, and the page gets long.

## Design

### Shell

- Tabs, in order: Accueil (`Icons.Outlined.Home`), Suivi (`Icons.Outlined.Insights`), Carnet (`Icons.Outlined.MedicalInformation`). The app starts on Accueil, as does a newly selected profile.
- On the home of Suivi or Carnet, the system back button goes to Accueil; on Accueil it leaves the app. Opened pages keep their current back behaviour.
- A tapped reminder notification selects Accueil (today the Journal tab); the existing `ReminderPromptDialog` is unchanged.
- Accueil can send the user to a page of another tab (a measure's series in Suivi). The shell holds a one-shot target that the destination tab consumes when it is shown; the tab then behaves as if the user had opened the page from its home (back returns to the tab home).
- The first-launch tour and every text that names « l'onglet Journal » or « l'onglet Mesures » are reworded for the new places.

### Accueil

A scrolling column, in this order. `HomeScreen.kt` draws it; what it shows is computed by pure functions in `HomeData.kt`, tested on the JVM.

1. **Greeting**: « Bonjour {first word of the profile name} », and the date in full under it.
2. **« À surveiller »**: absent when there is no alert. One card, one row per alert, each row opens its target. Order and targets:
   1. Low stock, one row per medication (`lowStocks`): « {name} bientôt épuisé », or « {name} épuisé » when nothing is left, with `stockLine` as supporting text. Opens the medication's directory card (`DirectoryDetails`).
   2. Latest lab report with out-of-range results (`HealthData.latestAbnormalReport`), only while the report is dated within the last 30 days. Opens the report.
   3. Vaccine boosters due soon or late (`Vaccines.soon`), text from `boosterText`. Opens the vaccine. A late booster stays until the dose is recorded: it is still to do.
   4. Reminders exist but notifications are off. Action « Autoriser ».
   5. Backup advice (`BackupPolicy.advice`): the existing `BackupCard` content with its « Plus tard ».
   At most four rows are shown; beyond that a last row « Voir les N autres » expands the card in place.
   No alert has a dismiss button except the backup's « Plus tard »; no new stored state.
   The backup card and the boosters leave the Carnet summary; the stock and notifications notices leave the Journal. Two things stay in Carnet because they describe the record rather than ask for something: the « out-of-range results » card of the summary (as today, without time limit) and the « Stock bas » tag on the Répertoire row.
3. **« Aujourd'hui »**, one card:
   - The doses of the day and the intakes written by hand today, as in today's `IntakeCard` and `DoseRow` (time, « Pris » / « Pas pris » as everywhere else in the app, state once answered; the mockup's « Sauté » is not a rename). Absent when the profile has neither a dose today nor an intake today; the sentence explaining how to get a reminder is not shown here.
   - « Comment allez-vous aujourd'hui ? » with the five faces (`MoodPicker`), then the notes already written today.
   - Last night: duration when known, and « Noter ma nuit » or the note with « Modifier ma note », as in `NightCard` but as rows of this card. The notice about where sleep comes from (`sleepSourceNotice`) is not shown on Accueil; it stays on the sleep page.
4. **« Ajouter »**, four buttons on one row: « Une prise » (`IntakeForm`), « Une mesure » (the measure type sheet), « Un document » (PDF picker), « Autre » (the existing add sheet of Carnet, without its PDF row and without its sentence about measures).
5. **« En un coup d'œil »**: up to four tiles, two per row, for the vital types, steps and exercise sessions of the profile (not sleep: last night is already in « Aujourd'hui ») that have a value in the last 30 days, most recently updated first; each shows the label, the last value with its date and the 30-day sparkline, and opens that series in Suivi. « Tout le suivi » on the section's label selects the Suivi tab. Absent when no type qualifies.

A profile with nothing yet shows the greeting, the mood and night rows, and « Ajouter »: that is the intended empty state.

### Suivi

`MeasuresScreen` and `JournalScreen` merge into `TrackingScreen` (title « Suivi », subtitle « Ce qui évolue dans le temps »).

- Title actions: add, which opens a sheet listing « Humeur », « Note de sommeil », « Prise de médicament », then the measure types as today; and export, labelled « Exporter l'humeur, le sommeil et les prises », which opens the existing journal export dialog with the same content as today (measures keep being exported from Carnet's export).
- **« Au quotidien »**:
  - Humeur: average label and sparkline over 30 days; opens the mood history.
  - Sommeil: last night's duration and the quality of its note; opens `SleepHistoryScreen`, which gains a first row « Durées et moyennes » opening the existing `SleepSession` series page. `SleepSession` no longer has its own card under activity.
  - Prises: « {answered taken} sur {planned} » over the last 7 days when the profile has reminders, otherwise the number of intakes noted over 7 days; opens the intake history.
- **« Signes vitaux »**, **« Autres mesures importées »**, **« Activité »** (steps, sessions), **« Autres observations »**: as in Mesures today, same cards, same pages.
- The note about weight and height living in the profile stays at the bottom.
- The « today » cards of the Journal (mood faces, night card, intake card) are not repeated here: they live on Accueil.

### Carnet

Unchanged, minus the backup card and the boosters card that moved to Accueil. The « Ajouter » button, export, Résumé / Historique, L'essentiel, Rubriques, Dossiers de suivi and Répertoire stay.

### Meeting the other work

- **Low-stock alert (other thread, PR #29).** That work adds `ui/StockAlertCard.kt` (`StockAlert.of`, `LowStockAlertCard`) at the top of Carnet › Résumé, meant to move here. If it is merged when this is built, its alert becomes the first rows of « À surveiller » (its wording and threshold win) and leaves the Carnet summary; otherwise Accueil lists low stocks from the existing `lowStocks`. Alerts are built as a list of one sealed type in `HomeData.kt`; the other thread refines the stock entry (threshold, wording, « bientôt à court ») there. Whichever merges second adapts to the first.
- **Profile icon and « animal » profiles (other thread).** Agreed with that thread on 2026-12-02: for an animal profile, Accueil hides the mood and the night in « Aujourd'hui » and Suivi hides the Humeur and Sommeil cards; alerts, intakes, additions and measures stay. Each section of Accueil and each card of « Au quotidien » is its own composable with a single condition deciding its presence, so that thread can switch sections off per kind of profile.

### Tests

- JVM: alert list (order, cap, each kind present or absent), tiles of « En un coup d'œil » (selection, order, 30-day limit), greeting name, intake count over 7 days.
- Emulator: Accueil answers a dose, notes a mood from a face, and opens a low-stock alert; back from the Suivi home returns to Accueil.
- `docs/DEVICE-VALIDATION.md` gets a section for what only a phone shows (a reminder notification opening Accueil).

## Calls made by the designer, not by Sam

The names « Suivi » and « À surveiller »; the order of the alerts and their cap at four; an out-of-range report shown on Accueil for 30 days only and kept in Carnet; sleep kept out of the tiles; the Suivi export limited to mood, sleep notes and intakes; up to four tiles chosen by recency rather than by the user; back from Suivi or Carnet returning to Accueil; the intake part of « Aujourd'hui » absent without doses; one Sommeil card leading to the history, with the curve one tap further.

## Left to the builder

File split, paddings, exact icons of the four add buttons, how the one-shot target is passed, and whether `MeasuresScreen.kt` / `JournalScreen.kt` are renamed or emptied into the new file.
