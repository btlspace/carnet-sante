# Implementation ledger — 2026-11-17-carnet-sante

- Approved plan supplied by user; implementation authorized, no extra plan approval needed.
- Workspace had no Git repository or Android SDK. Created isolated new project directory and feature branch.
- Ruling: execute inline and obtain one fresh final review. The user has authorized implementation, not a new choice of workflow.
- Pre-flight: core Snapshot and profile ownership rules are shared by storage, FHIR, backup and HC; all adapters consume the same model. No conflicting interfaces.
- Tooling preparation in progress. Device-only checks will be reported separately from executed tests.

## Implementation and verification

- Core, encrypted Room repository, Keystore session, PDF viewer, Android UI, FHIR exchange, backup/restore and Health Connect adapter implemented.
- Gradle wrapper includes distribution checksum. Local SDK/JDK and signing materials live outside the repository.
- 29 core tests and 3 Android adapter JVM tests pass; generated FHIR Bundle passes HAPI R4 base validation.
- Android debug application and instrumented test APK compile. Lint has zero errors (dependency/API update and KTX warnings remain).
- Independent review continued on an available model after the first reviewer reached its quota. Four confirmed defects fixed: Binary patient ownership, type changes after HC publication, unknown FHIR shapes, loss of external DocumentReference content.
- Added regression coverage for incomplete observations, standalone Binary retention and editing classified PDF metadata.
- Ruling: compileSdk 36 / AGP 8.10.1 required by stable Health Connect 1.1.0; minSdk 31 and targetSdk 35 unchanged. Cost: SDK 36 required only for building.
- Ruling: patients contained inside resources are rejected with an explicit message until contextual contained-patient mapping is supported; ordinary separate Patient resources are supported. Cost: those files require conversion before import.
- Ruling: an already published measure retains its Health Connect type to avoid orphaning its previous publication. Cost: a type correction uses a new entry and explicit deletion of the old one.
- Ruling: unknown resource shapes and external document content are preserved rather than projected into invented clinical fields. Cost: unsupported resources are visible as raw FHIR.
- Ruling: generated release signing key and secret remain in a private sibling directory, never in Git. Cost: user must retain them for future release updates.
- Final review: device biometric/Health Connect timing, clinical terminology accuracy and accessibility remain runtime/specialist validation items; no claim of device verification is made from JVM tests.
- User explicitly authorized push to empty private repository btlspace/carnet-sante, default branch main. No additional publication approval is required.
- Full local verification completed: 32 JVM tests, zero lint errors, debug instrumented APK compilation, optimized signed release build, signature verification.
- Initial push completed on main. CI exposed obsolete default SDK package `tools` in setup-android; replaced with explicit platform-tools/platform 36/build-tools 35.0.0 and the locally verified command-line tools version.
- Remote verification: build/test/lint workflow 44139280140 passed; device job 134235702227 ran three Android 35 instrumentation tests successfully.
- User requested automatic APK generation on every new commit/merge to main. Workflow now publishes a dedicated installable debug APK artifact plus SHA-256, a summary download link and 30-day retention; distribution signing material remains private outside GitHub.

## Signed GitHub Releases

- User authorized signed release APKs published automatically from main. Added a dedicated release job after successful build checks, restricted to main and using repository secrets. GitHub prereleases carry the APK and SHA-256; versionCode increases with the workflow run number.
- Existing distribution certificate is pinned during verification so a misconfigured secret cannot silently publish an incompatible signing identity. The temporary keystore is removed on success or failure and never uploaded as an artifact.
- Local verification: actionlint and shell syntax pass; release compilation and release lint pass; injected versionCode/versionName are present in the resulting APK; signature and 16 KiB alignment pass. Missing secrets produce an explicit configuration error.
- External blocker: the available GitHub integration refuses repository-secret access (403), and direct release asset upload fails authentication (401). The failed release creation left no published release. No claim of an end-to-end signed CI publication is made.
- Added docs/RELEASES.md and a setup script for an authorized GitHub account. Private signing/configuration archive is outside Git and includes the Base64 keystore for manual secret setup. Once secrets are configured, launch the workflow on main to validate publication end to end.

## Signing environment correction — 2026-11-18

- User configured the four signing secrets in GitHub environment `dev`. Run 44187519239 failed with “Secrets de signature manquants” because the release job did not select an environment.
- Bound only the release job to `environment: dev`; main-only and successful-build guards remain in place. Updated the setup script and configuration documentation to use the same environment. No signing values were changed or read.

## Interface et ergonomie — 2026-11-18

- User request: date picker for birth dates, a less constraining lock (no relock when switching apps or importing a document), and a general UI/UX overhaul.
- Lock: replaced the unconditional lock in `onStop` with a configurable grace period (immediate, 1, 5 or 15 min; 5 min by default, stored in plain preferences because it must be readable while locked). File pickers, export destination, Health Connect screens and the privacy page always get at least 5 min. Rotation no longer locks. Expiry is re-checked on return in case the timer was frozen; biometric prompt reopens automatically after an automatic lock.
- Dates: Material date and time pickers replace every typed ISO date (birth date, entries, PDF classification, journal filters). Measures build the FHIR dateTime from the local date, time and device offset; other entries choose day, month or year precision. Untouched dates keep their original text on edit. Decimal commas are accepted.
- UI: complete light/dark colour schemes (the Material defaults were lavender), category icons and colours, profile switcher in the top bar with a bottom sheet, “Ajouter” button with a category sheet, month-grouped journal with quick category chips, full-screen forms and details, Snackbar messages, regrouped settings, clearer trends and PDF viewer.
- Verification: the Android SDK and Google Maven are unreachable from this session. The UI sources were compiled against Compose Multiplatform 1.8.2 (same Material 3 API level as the BOM) and rendered to screenshots for visual review; date and lock logic are covered by new JVM tests (`DatesAndLockTest`). The authoritative Android build, lint and tests run in GitHub Actions on the pull request, which now also publishes a test APK.

## Organisation façon application santé — 2026-11-18

- User request: view data of the same type together (like Health Connect medical records or OpenVitals), keep sport sessions out of the medical record, stop showing Health Connect duplicates, and move weight and height to the profile. "Une véritable app fonctionnelle et pas un fouillis fourre-tout."
- Navigation was then Carnet / Mesures / Suivis / Profil (since 2026-12-01 it is Carnet / Mesures / Journal, with the follow-up folders reached from a card in Carnet, and the profile page opens from the name at the top of the screen, then « Profil et réglages »). The single mixed journal, the floating "Ajouter" button and the Tendances tab are gone.
- Carnet: one card per medical category (care, then results and documents) with count and last date; each opens a list grouped by year. Lab results also get a per-analyte view with a chart. Search covers medical records only. Measures, activity and sport never appear there.
- Mesures: vital signs by type (tension, fréquence cardiaque, glycémie, SpO₂, température) with last value and 30-day sparkline, then imported numeric observations, then activity and sleep. Each type opens a screen with last value and change, period selector (30 days, 6 months, 1 year, all), daily chart, min/mean/max and history. Steps are shown as daily totals (and Health Connect's own totals for today, 7 and 30 days); nights count for the wake-up day.
- Profil (now the « Profil et réglages » page, no longer a tab): identity, weight, height and BMI (each opening its history), family members, settings, privacy, lock, profile deletion. Settings became a sub-screen of the profile.
- Duplicates (`HealthData`): point readings of one type at the same minute with the same value are shown once (manual entry, then FHIR, then Health Connect); period readings (steps, sleep, exercise) that mostly overlap a longer one are dropped. Display only: the vault keeps every record, so sync and export are unchanged. Linking to a follow-up folder now lists medical records only.
- Verification: same approach as above (Compose Multiplatform compile and rendered screenshots, JVM tests). New `HealthDataTest` covers duplicate readings, overlapping sessions, daily sums, blood-pressure means, LOINC recognition, BMI and formatting.


## Catégories, types de données et listes — 2026-11-19

- User request: review categories, data types and drop-down lists, and allow several measurements of different kinds on one record (a blood test with many results).
- Lab reports are now FHIR `DiagnosticReport`s with contained `Observation`s: number (unit, comparator), qualitative or text, lab reference range, automatic or chosen flag. Catalogue of common analytes with LOINC codes and synonyms (`Vocabulary`), ten panel templates, per-analyte follow-up across reports. LOINC is only set when the unit matches the analyte's kind.
- Each record category has its own fields with drop-down lists or suggestions (`Vocabulary.fields`), mapped to standard R4 elements. Older single-value lab observations and Procedure exams stay readable and convert on edit; no migration.
- Carnet reorganised: medical profile, consultations and results, documents. Treatments, allergies and history listed current first.
- A lab/exam PDF becomes a structured report when results or details are added; exported as `presentedForm` and re-imported as the attachment.
- Verification: 49 JVM tests including HAPI R4 validation of every category with its new fields; Android build, lint and unit tests green in GitHub Actions; desktop Compose renders reviewed.

## Actions de l'audit — 2026-12-01

Plan : [superpowers/plans/2026-12-01-audit-actions.md](superpowers/plans/2026-12-01-audit-actions.md) ; audit : [superpowers/specs/2026-12-01-audit-carnet-sante.md](superpowers/specs/2026-12-01-audit-carnet-sante.md).

Faites :
- Exports : pièces jointes sélectionnées, choix des rubriques et de la période dans une boîte plein écran.
- Écritures ciblées dans le coffre (seules les lignes modifiées) ; test instrumenté `targetedWritesSurviveReopen`.
- Sauvegarde en flux `CSBK0002` (`CSBK0001` toujours restaurable) ; carte de rappel de sauvegarde dans le Carnet et date de la dernière sauvegarde dans les réglages.
- Health Connect : un résumé par jour pour les pas et la fréquence cardiaque, relecture de l'historique autorisé à la mise à jour, pas de l'application elle-même soustraits.
- Synthèse PDF structurée pour le médecin, limitée au dossier lorsqu'elle en vient ; test instrumenté `summaryPdfRendersEverySection`.
- Export du Journal « humeur-prises » : humeur et observance côte à côte.
- Navigation à trois onglets (Carnet, Mesures, Journal), devenus depuis Accueil, Suivi et Carnet (2026-12-02) ; les dossiers de suivi s'ouvrent depuis une carte du Carnet.
- CI : Dependabot mensuel (Gradle et GitHub Actions) et tests sur émulateur à chaque pull request.
- Validation sur appareil : cases à cocher ajoutées à `docs/DEVICE-VALIDATION.md` (« Audit du 1er décembre »), à exécuter par Sam.

Reportées :
- Reformatage automatique du code : après la fusion des PR #5 et #6, pour ne pas les mettre en conflit.
- Rappels de vaccins : touchent le formulaire des vaccins, que la PR #6 modifie ; après sa fusion.
- `targetSdk` 36 : fait le 2026-12-06 (exigence Google Play), avec la mise à jour groupée des dépendances ; à valider sur téléphone (`docs/DEVICE-VALIDATION.md`).
- Fiche urgence : « à discuter » dans l'audit.
- Limites Health Connect connues, à valider sur appareil : premier import d'un long historique, historique refusé, écart de pas et de fréquence cardiaque avec l'application Health Connect, relecture complète d'un type sans donnée à chaque synchronisation, verrouillage pendant une copie de sauvegarde.

## Nouveau système de design et vue Historique — 2026-12-01

- User request: implement the validated design mockup, and add a timeline view for vaccinations, consultations, reports and the rest.
- Design system (`Theme.kt`, `Fonts.kt`, `Design.kt`): pale green-grey ground, white bordered cards, pine green accent, rust for out-of-range values (always with a word and an icon), Figtree variable font with tabular figures (OFL licence in `docs/licenses`), 12 and 20 dp radii. Shared pieces: `CarnetCard`, `SectionLabel`, `ListRow`, `StatusTag`, `FlagTag`, `RangeBar`.
- Carnet: Résumé / Historique switch. Résumé shows "L'essentiel" (current allergies, treatments, history), an alert when the latest lab report has out-of-range results, and a grid of categories. Historique is a timeline of every medical record by year, most recent first, with category filter chips.
- Biology: "Par analyse / Par bilan", out-of-range analytes first with their position against the lab range. Analyte screen with latest value, change since the previous result, chart with the normal band, history. Report details list out-of-range results first.
- Forms: filled "Enregistrer" button, chips for short choice lists, compact result rows that expand for details, exact date by default with "Je ne connais que le mois ou l'année".
- Verification: 4 new JVM tests in `RecordOrganisationTest` (range position, timeline, summary, change between results); 13 screens rendered with desktop Compose and reviewed against the mockup; Android build, lint and tests run in GitHub Actions on the pull request.

## Health Connect et premier lancement — 2026-12-01

- Sync error « startTime must be before endTime »: Health Connect's connect-client 1.1.0 throws `IllegalArgumentException` when it converts a zero-length record (steps, sleep session or stage, exercise session) written by another app, in `readRecords` and `getChanges`. One such record made the whole sync fail. `health/TolerantRead.kt` now halves the time range around an unreadable record and skips a one-millisecond window; budget of 400 failed reads shared by a whole sync, the most recent data read first (a capped read leaves out the oldest history and says so); after a `getChanges` failure only the 7 days before the last sync are re-read.
- Source names: `health/SourceNames.kt` gives the display name (Android's label if the app is installed, else a table of known apps, else the package name). `<queries>` added to the manifest; already-imported entries are relabelled at each sync.
- First launch: four-step tour (`OnboardingFlow.kt`, `ui/Onboarding.kt`, flag in `OnboardingSettings.kt`) that explains why each permission is needed. « Tout autoriser » for Health Connect (`health/HealthChoices.kt`); « Tout sélectionner » and « Enregistrer et autoriser » in Réglages; automatic sync after the permission answer.
- Device validation pending: the sync fix, source names and first-launch tour are listed in `docs/DEVICE-VALIDATION.md`, section « Synchro Health Connect et premier lancement (1er décembre) ».

## Barre unique — 2026-12-01

- Single top bar: opened pages (`SubHeader`) show their back arrow, title, subtitle and actions in the shell's one bar instead of a second bar under it, with a short fade between the tab home, a page and the search; the search is a field in that bar, reachable from every tab (records of the current profile, as before), closed by back, by choosing a tab or by changing profile.
- Debug channel for the private F-Droid repository (#27): debug builds use package `fr.carnetsante.debug` and the versioned public debug key `app/debug.keystore`; `main` republishes the rolling `debug-latest` prerelease. Ruling: separate package rather than shared signature, so a debug build never replaces the signed release or its vault.

## Accueil, Suivi, Carnet — 2026-12-02

- User request: a central home page as the entry point with the essential actions, because the Carnet, Mesures and Journal tabs were hard to tell apart. Spec: [superpowers/specs/2026-12-02-accueil-central-design.md](superpowers/specs/2026-12-02-accueil-central-design.md).
- Three tabs, Accueil, Suivi and Carnet; the app opens on Accueil, as does a newly selected profile or a tapped reminder. Back on the home of Suivi or Carnet returns to Accueil (`ui/ShellTabs.kt`).
- Accueil (`HomeScreen.kt`, computed in `HomeData.kt`): « À surveiller » (low stocks, recent out-of-range report, vaccine boosters, notifications off, backup), « Aujourd'hui » (doses, mood, last night), four add buttons, and up to four tiles that open their series in Suivi.
- Suivi (`TrackingScreen.kt`) merges Mesures and Journal: mood, sleep and intakes « Au quotidien », then the measure cards as before; sleep's « Durées et moyennes » opens the duration curve. The backup and booster cards leave the Carnet summary.
- Verification: JVM tests `HomeDataTest` and `ShellTabsTest`; Android build, lint and emulator tests in GitHub Actions. Device checks in `docs/DEVICE-VALIDATION.md`, section « Accueil, Suivi, Carnet (2 décembre) ».

## Export, résumé de santé, antécédents familiaux, NIR — 2026-12-07

- User request: family history, optional social security number printed in the summary, a reworked export menu, and PDFs that look alike and can be read and used. Mockup boards Exporter, ExporterResume, ResumePdf, SaisieAntecedentFamilial; rules 36 and 37.
- One PDF engine: documents are lists of `PdfBlock` (`PdfDoc.kt`: header, headings, tables with repeated header, notes, figures) drawn by `Documents.blocksPdf` in Figtree with the theme's colours and a numbered footer. `SummaryDoc.summary` is the one-page health summary (allergies, current treatments, medical history, family history, vaccines), `SummaryDoc.blocks` the detailed carnet, `JournalDoc.blocks` the mood, sleep and intakes export.
- « Exporter » page (`ExportMenu` in `ui/ExchangeDialogs.kt`), sorted by who reads the file; every export icon opens it. The health summary has its own options (`SummaryExportDialog`) and a preview in the in-app viewer.
- `Category.FAMILY` (FHIR `FamilyMemberHistory`), not dated on screen: disease, family member, age at diagnosis. `Profile.nir`, checked by `Nir` (key, Corsica), humans only, masked on screen, printed only in the health summary; never written to FHIR, CSV, ZIP or QR exports.
- Vault format: `Profile.nir` and `Category.FAMILY` are new, so a backup made by this version is not read by an older one.
- Verification: `:core:test` (`FamilyHistoryTest`, `NirTest`, FHIR conformance) and the JVM tests `SummaryDocTest`, `JournalDocTest`, `ExportChoiceTest`; Android build, lint and emulator tests in GitHub Actions. Device checks in `docs/DEVICE-VALIDATION.md`, section « Export, résumé de santé, antécédents familiaux et NIR ».
