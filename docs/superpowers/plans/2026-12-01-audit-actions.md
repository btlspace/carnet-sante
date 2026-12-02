# Actions de l'audit du 1er décembre 2026 — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mettre en œuvre les actions de l'audit qui ne dépendent pas d'un choix d'Sam ni de la PR #6 : rappel de sauvegarde, écritures ciblées dans le coffre, exports et sauvegarde économes en mémoire, résumés quotidiens Health Connect, synthèse PDF pour le médecin, lien humeur ↔ médicaments, Dependabot et tests sur émulateur dans la CI.

**Architecture:** Toute règle métier nouvelle est une fonction pure testée sur JVM (`core`, ou fichier Kotlin sans import Android dans `app`) ; les classes Android (`VaultDatabase`, `VaultRepository`, `CarnetViewModel`, `HealthSync`, `Documents`) ne font qu'appeler ces fonctions. Le modèle sérialisé (`Snapshot`, `Entry`) et le schéma Room ne changent pas. La sauvegarde passe à un format par blocs chiffrés (`CSBK0002`) écrit et lu en flux ; l'ancien format reste lisible.

**Tech Stack:** Kotlin 2.1.20, Compose Material 3, Room 2.7.1 + SQLCipher, Health Connect `connect-client` 1.1.0, kotlinx.serialization 1.8.1, BouncyCastle (Argon2id), JUnit 4.

**Spec:** [../specs/2026-12-01-audit-carnet-sante.md](../specs/2026-12-01-audit-carnet-sante.md) (rapport d'audit ; les numéros « audit n° » ci-dessous renvoient à son tableau).

## Périmètre

| Audit n° | Action | Dans ce plan |
|---|---|---|
| 1 | Rappel de sauvegarde | Tâche 4 |
| 2 | Validation sur téléphone | Revient à Sam ; la tâche 8 lance les tests sur émulateur à chaque PR et complète `docs/DEVICE-VALIDATION.md` |
| 3 | Écritures ciblées | Tâche 2 |
| 4 | Onglets Mesures / Journal / Suivis | Tâche 9 (choix d'Sam du 1er décembre : 3 onglets, les dossiers dans Carnet) ; à exécuter avant la tâche 8 |
| 5 | Synthèse PDF pour le médecin | Tâche 6, avec le choix des rubriques et de la période demandé par Sam le 1er décembre |
| 6 | Volume Health Connect | Tâche 5 |
| 7 | Exports : pièces jointes sélectionnées | Tâche 1 |
| 8 | Sauvegarde en flux | Tâche 3 |
| 9 | Dependabot (+ targetSdk 36) | Tâche 8 pour Dependabot ; targetSdk 36 **non** (sans effet hors Google Play, à valider sur téléphone) |
| 10 | Formatage automatique | **Non** : reformater tout le code maintenant mettrait la PR #6 en conflit partout ; à faire après la fusion des PR #5 et #6 |
| 11 | Rappels de vaccins | **Non** : touche le formulaire des vaccins, que la PR #6 modifie ; après sa fusion |
| 12 | Humeur ↔ médicaments à l'export | Tâche 7 |
| — | Fiche urgence | **Non** : « à discuter » dans l'audit |

## Global Constraints

- Branche `claude/project-thread-u28p6q`, partie de la tête de la PR #5 (`claude/project-thread-d0b5bq`, commit `b1e5947`). PR ouverte contre `main` (la CI ne tourne que pour les PR vers `main`).
- **PR #6 en cours dans un autre fil.** Ne pas modifier `ui/Forms.kt`, `ui/RecordFields.kt`, `ui/IntakeViews.kt`, `core/Clinical.kt`, `core/Fhir.kt`. Dans `ui/RecordsScreen.kt`, `ui/CarnetApp.kt`, `ui/JournalScreen.kt`, `core/Model.kt` et `storage/VaultDatabase.kt`, que la PR #6 touche aussi, n'ajouter que les lignes nécessaires, sans reformater ni déplacer l'existant.
- Aucun champ ajouté ni retiré dans `Snapshot`, `Entry`, `Profile`, `Document`, `Dossier`, `Link`, `SyncConfig` ; `@Database(version = 1)` et les tables Room inchangés (la PR #6 ajoute la migration 1→2).
- Aucune dépendance nouvelle. `minSdk 31`, `targetSdk 35`, `compileSdk 36` inchangés.
- Textes d'interface en français, vouvoiement, mêmes tournures que l'existant. Code, commentaires et messages de commit en anglais (`feat:`, `fix:`, `perf:`, `ci:`, `docs:`, `test:`).
- **Design cohérent :** n'utiliser que les composants de `ui/Components.kt` et `ui/Design.kt` (`CarnetCard`, `Section`, `SectionLabel`, `ListRow`, `RowDivider`, `ActionItem`, `Notice`, `StatusTag`, `IconBadge`, `RadioRow`, `CheckRow`) et les couleurs de `MaterialTheme.colorScheme`. Aucune couleur, forme ni taille de texte nouvelle dans Compose. Icônes `Icons.Outlined.*`. Cibles tactiles d'au moins 48 dp, `contentDescription` sur toute icône porteuse de sens, `null` sur les icônes décoratives.
- Le SDK Android n'est pas disponible dans le cloud : `./gradlew` ne tourne pas ici. Vérification locale par le harnais JVM `/home/user/verify` (voir ci-dessous) ; la compilation Android, lint et les tests de `app` sont vérifiés par la CI GitHub après chaque `git push`.
- Harnais local : `cd /home/user/verify && gradle --no-daemon -q :core:test` pour `core`, `:applogic:test` pour les fichiers purs de `app`. Un seul test : `--tests 'fr.carnetsante.core.NomDeClasse'`. Tout nouveau fichier pur de `app` doit être ajouté à `pureMain` dans `/home/user/verify/applogic/build.gradle.kts` (déjà listés : `BackupPolicy.kt`, `SummaryDoc.kt`, `health/DailySummary.kt`). Le harnais compile `core` et ces fichiers séparément, comme le vrai build ; lier une propriété d'un type de `core` à une `val` locale avant un smart cast.
- Secrets : tout `ByteArray` de document en clair et toute clé sont remis à zéro (`fill(0)`) dès qu'ils ne servent plus ; aucun contenu du coffre dans un message d'erreur, un log ou les préférences.

## Review Focus

1. **Sauvegarde tronquée, blocs réordonnés ou fichier coupé pendant l'écriture** : la restauration refuse le fichier et le coffre actuel reste intact. Tests tâche 3 : `truncatedBackupIsRejected`, `reorderedFramesAreRejected`, `dataAfterFinalFrameIsRejected`.
2. **Ancienne sauvegarde `.csbk` (format `CSBK0001`)** faite avant cette version : elle se restaure toujours. Test tâche 3 : `legacyBackupStillRestores`.
3. **Modification sans effet ou synchronisation qui renvoie les mêmes données** : rien n'est écrit en base ; et l'état relu après une suite de modifications est celui en mémoire. Tests tâche 2 : `unchangedSnapshotHasNoChanges`, `equalButRebuiltEntriesAreNotRewritten`, `changesReproduceTheNewSnapshot`.
4. **Export « sauvegarde » lancé puis sélecteur de fichier annulé** : la date de dernière sauvegarde ne change pas et la carte reste. Test tâche 4 : `cancelledExportDoesNotCountAsBackup`.
5. **Journée dont les pas ont été supprimés dans Health Connect, et anciennes fiches par tranche** : le résumé du jour disparaît, les anciennes fiches Health Connect par tranche sont retirées une fois, les saisies manuelles ne sont jamais touchées. Tests tâche 5 : `dayWithoutDataLosesItsSummary`, `legacyPerRecordEntriesAreRemoved`, `manualEntriesAreKept`.

---

### Task 1: Exports — ne déchiffrer que les pièces jointes sélectionnées (audit n° 7)

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (une fonction ajoutée après `Snapshot.select`)
- Modify: `app/src/main/java/fr/carnetsante/storage/VaultRepository.kt` (`allDocuments`)
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt` (`export`, branches `"json"` et `"zip"`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/ExportSelectionTest.kt`

**Interfaces:**
- Produces: `fun Snapshot.attachmentIds(selection: Selection): Set<String>` ; `suspend fun VaultRepository.documents(ids: Set<String>): Map<String, ByteArray>`. `allDocuments()` reste jusqu'à la tâche 3.

- [ ] **Step 1: Write the failing tests** — état : profil `a` avec une entrée `LAB` portant la pièce `doc-a`, une entrée `MEASURE` sans pièce ; profil `b` avec une entrée portant `doc-b`.

```kotlin
@Test fun onlyAttachmentsOfTheSelectionAreListed() {
    assertEquals(setOf("doc-a"), state.attachmentIds(Selection("a")))
    assertEquals(emptySet<String>(), state.attachmentIds(Selection("a", category = Category.MEASURE)))
}
@Test fun fhirAndZipExportsNeedOnlyTheSelectedDocuments() {
    val documents = mapOf("doc-a" to pdfA)          // doc-b is deliberately absent
    Fhir.export(state, Selection("a"), documents)   // must not throw
    val zip = Exports.zip(state, Selection("a"), documents)
    assertTrue(zip.isNotEmpty())
}
```

- [ ] **Step 2: Run** `cd /home/user/verify && gradle --no-daemon -q :core:test --tests 'fr.carnetsante.core.ExportSelectionTest'` — Expected: FAIL (compilation : `attachmentIds` inconnu). Si le second test échoue ensuite parce que `Fhir.export` lit un document hors sélection, le signaler au lieu de modifier `Fhir.kt`.
- [ ] **Step 3: Implement** `Snapshot.attachmentIds` (les `attachmentIds` de `select(selection)`), puis `VaultRepository.documents(ids)` : lit avec `readDocument` les seuls documents de `state.value.documents` dont l'id est dans `ids`. Dans `CarnetViewModel.export`, `"json"` et `"zip"` passent `repo.documents(state.attachmentIds(selection))`.
- [ ] **Step 4: Run** la même commande, puis `:core:test` entier — Expected: PASS.
- [ ] **Step 5: Commit** `perf: decrypt only the attachments of the exported selection`

### Task 2: Écrire en base seulement ce qui change (audit n° 3)

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/VaultChanges.kt`
- Modify: `app/src/main/java/fr/carnetsante/storage/VaultDatabase.kt` (DAO + `write(old, next)`)
- Modify: `app/src/main/java/fr/carnetsante/storage/VaultRepository.kt` (`update`, `import`, `addPdf`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/VaultChangesTest.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/VaultIntegrationTest.kt` (un test ajouté)

**Interfaces:**
- Produces:

```kotlin
data class RowChanges<T>(val upserts: List<T>, val deletes: List<String>) { val isEmpty get() = upserts.isEmpty() && deletes.isEmpty() }
data class SnapshotChanges(
    val profiles: RowChanges<Profile>, val entries: RowChanges<Entry>, val documents: RowChanges<Document>, val dossiers: RowChanges<Dossier>,
    val addedLinks: List<Link>, val removedLinks: List<Link>, val settings: Boolean,
) { val isEmpty: Boolean }
/** What must be written to turn the stored [old] into this snapshot. */
fun Snapshot.changesFrom(old: Snapshot): SnapshotChanges
```

  `settings` est vrai quand `sync` ou `pendingDeletes` diffère. Une ligne est « upsert » quand son id est nouveau ou que sa valeur diffère (`!==` puis `!=`, pour ne pas comparer en profondeur les fiches partagées entre les deux listes).
- Produces (app): `suspend fun VaultDatabase.write(old: Snapshot, next: Snapshot)` ; `write(state)` (réécriture complète) reste pour `stage`.

- [ ] **Step 1: Write the failing tests** dans `VaultChangesTest`. Le test porte sa propre fonction `Snapshot.applying(c: SnapshotChanges, target: Snapshot)` qui applique les changements à des tables en mémoire (maps par id, ensemble de liens ; `sync`/`pendingDeletes` pris dans `target` si `c.settings`).

```kotlin
@Test fun unchangedSnapshotHasNoChanges() { assertTrue(state.changesFrom(state).isEmpty) }
@Test fun equalButRebuiltEntriesAreNotRewritten() {
    val rebuilt = state.copy(entries = state.entries.map { it.copy() })
    assertTrue(rebuilt.changesFrom(state).isEmpty)
}
@Test fun oneNewNoteWritesOneRow() {
    val next = state.copy(entries = state.entries + mood)
    val c = next.changesFrom(state)
    assertEquals(listOf(mood), c.entries.upserts); assertTrue(c.entries.deletes.isEmpty())
    assertTrue(c.profiles.isEmpty && c.documents.isEmpty && c.dossiers.isEmpty && c.addedLinks.isEmpty() && c.removedLinks.isEmpty() && !c.settings)
}
@Test fun changesReproduceTheNewSnapshot() {
    // next: one entry revised, one deleted with its link, one added, a dossier renamed, a profile deleted with all it owns, sync.lastSync changed
    val result = state.applying(next.changesFrom(state), next)
    assertEquals(next.entries.toSet(), result.entries.toSet()); assertEquals(next.links.toSet(), result.links.toSet())
    assertEquals(next.profiles.toSet(), result.profiles.toSet()); assertEquals(next.documents.toSet(), result.documents.toSet())
    assertEquals(next.dossiers.toSet(), result.dossiers.toSet()); assertEquals(next.sync, result.sync); assertEquals(next.pendingDeletes, result.pendingDeletes)
}
```

- [ ] **Step 2: Run** `gradle --no-daemon -q :core:test --tests 'fr.carnetsante.core.VaultChangesTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `VaultChanges.kt`. Une seule passe par table, avec `old.x.associateBy { it.id }`.
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Implement the targeted write.** Dans `VaultDao` : un `@Upsert` par type de ligne (`profiles`, `entries`, `documents`, `dossiers`), `@Insert(onConflict = OnConflictStrategy.IGNORE)` pour les liens ajoutés, `@Delete` pour les liens retirés, et `@Query("DELETE FROM <table> WHERE id IN (:ids)")` par table. Les noms des méthodes d'insertion existantes ne changent pas. `VaultDatabase.write(old, next)` : dans `withTransaction`, calcule `next.changesFrom(old)`, ne fait rien si vide, supprime (ids par paquets de 500), puis upsert, puis `settings` si `c.settings`. Elle ne revalide pas : `VaultRepository.update`, `import` et `addPdf` valident déjà `next` et appellent désormais `db.write(mutableState.value, next)`. `stage` garde `write(snapshot)`.
- [ ] **Step 6: Add the instrumented test** `targetedWritesSurviveReopen` dans `VaultIntegrationTest`, sur le modèle de `encryptedRepositoryRoundTripAndProfileIsolation` : après des `update` qui ajoutent une entrée, en révisent une, en suppriment une liée à un dossier et changent `sync.lastSync`, fermer, rouvrir, et comparer `entries`, `links`, `dossiers`, `profiles` en ensembles et `sync` à l'état en mémoire d'avant la fermeture. (Compilé par la CI, exécuté par le job `device`.)
- [ ] **Step 7: Check order independence.** L'ordre de `snapshot.entries` relu après réouverture peut différer de l'ordre en mémoire (une fiche révisée garde sa ligne). Chercher dans `core` et `app` les usages de `snapshot.entries`/`state.entries` qui dépendent de l'ordre (`first`, `find`, `last`, `distinctBy` sans tri préalable) et vérifier qu'aucun ne change de résultat ; lister ce qui a été vérifié dans le rapport de tâche.
- [ ] **Step 8: Run** `:core:test` entier — Expected: PASS. **Commit** `perf: write only the changed rows of the vault instead of rewriting it`

### Task 3: Sauvegarde et restauration en flux, format `CSBK0002` (audit n° 8)

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Archive.kt` (`Archives`)
- Modify: `app/src/main/java/fr/carnetsante/storage/VaultRepository.kt` (`backupTo`, `stageFrom` ; retirer `allDocuments` et `stage`)
- Modify: `app/src/main/java/fr/carnetsante/storage/Documents.kt` (`copy`)
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt` (`UiState.restoreBytes` → `restoreFile`, `consumeInput`, `discardImport`, `lock`, `export`, `publish`, `restore`)
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (la seule ligne `ui.restoreBytes != null`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/ArchiveStreamTest.kt` ; adapter les tests existants qui appellent `Archives.backup`/`restore`

**Interfaces:**
- Produces (core):

```kotlin
object Archives {
    const val FRAME = 1 shl 20                          // plaintext bytes per frame
    const val MAX_DOCUMENTS = 4L * 1024 * 1024 * 1024    // total declared size of the documents
    const val MAX_FILE = MAX_DOCUMENTS + 256L * 1024 * 1024
    /** Writes a CSBK0002 backup to [out] (not closed). [document] returns the clear bytes of one document; they are wiped after use. */
    fun backup(snapshot: Snapshot, document: (Document) -> ByteArray, password: CharArray, out: OutputStream)
    /** Reads CSBK0002 or CSBK0001. [onDocument] receives each verified document once; the caller owns and wipes the bytes. */
    fun restore(input: InputStream, password: CharArray, onDocument: (Document, ByteArray) -> Unit): Snapshot
}
```

- Produces (app): `suspend fun VaultRepository.backupTo(out: OutputStream, password: CharArray)` ; `suspend fun VaultRepository.stageFrom(load: (onDocument: (Document, ByteArray) -> Unit) -> Snapshot)` ; `fun Documents.copy(context: Context, uri: Uri, target: File, limit: Long)` ; `UiState.restoreFile: File?`.

**Format `CSBK0002`** (à documenter en KDoc sur `Archives`) :
- En-tête : 8 octets ASCII `CSBK0002`, puis 16 octets de sel. Clé : `Crypto.passwordKey(password, salt)` (Argon2id inchangé). Phrase d'au moins 12 caractères, même message qu'aujourd'hui.
- Puis des blocs : longueur du bloc chiffré sur 4 octets gros-boutiste, puis `Crypto.encrypt(key, clair, "CSBK0002:<sel en hexadécimal>:<index>:<dernier>")`, `index` décimal à partir de 0, `dernier` valant `1` pour le dernier bloc et `0` sinon. Clair d'au plus `FRAME` octets ; le dernier bloc peut être vide. Longueur chiffrée acceptée : de 28 à `FRAME + 28`.
- Le clair, mis bout à bout, est un ZIP : `snapshot.json` en premier, puis `documents/<id>.pdf` dans l'ordre de `snapshot.documents`.
- Lecture : un bloc `dernier = 1` doit avoir été lu et la fin du fichier doit le suivre immédiatement, y compris quand le lecteur ZIP s'arrête avant (vider le flux de blocs après la dernière entrée). `snapshot.json` d'au plus 64 Mio, décodé puis `validate()`. Chaque document : nom attendu, présent une seule fois, lu au plus à sa taille déclarée + 1 octet, taille et SHA-256 vérifiés, `checkPdf`, puis `onDocument`. Somme des tailles déclarées ≤ `MAX_DOCUMENTS`. À la fin, tout document de `snapshot.documents` a été reçu, sinon `"Pièce jointe manquante."`. Aucune autre entrée n'est admise (`"Archive invalide."`).
- `CSBK0001` : lu en entier (au plus `MAX_ARCHIVE + 52` octets) par le code actuel, puis `onDocument` pour chaque document. Les fonctions actuelles `restore(bytes, …)`, `unzipFiles`, `zipFiles` restent ; l'ancienne `backup(snapshot, Map, password)` est retirée de `main` et recopiée dans le test (`legacyBackup`) pour fabriquer un fichier `CSBK0001`.
- Autre en-tête : `"Sauvegarde invalide ou version incompatible."`.

- [ ] **Step 1: Write the failing tests** dans `ArchiveStreamTest` (phrase `"correct horse battery"` ; deux documents PDF valides, dont un de 2,5 Mio pour couvrir plusieurs blocs ; `restoreAll(bytes)` = `Archives.restore` qui range les documents dans une map).

```kotlin
@Test fun roundTripKeepsSnapshotAndDocuments() { /* snapshot equal, both documents byte-identical */ }
@Test fun backupStartsWithTheNewMagicAndNeverHoldsClearText() { /* first 8 bytes "CSBK0002"; profile name absent from the bytes */ }
@Test(expected = javax.crypto.AEADBadTagException::class) fun wrongPassphraseIsRejected() { }
@Test fun truncatedBackupIsRejected() { /* drop the final frame; also cut 10 bytes inside a frame: both throw */ }
@Test fun reorderedFramesAreRejected() { /* swap frames 1 and 2: throws */ }
@Test fun dataAfterFinalFrameIsRejected() { /* append one byte: throws */ }
@Test fun documentMissingFromTheArchiveIsRejected() { /* backup made with a snapshot listing a document the zip lacks: built by hand with the frame writer */ }
@Test fun legacyBackupStillRestores() { /* legacyBackup(...) bytes restore to the same snapshot and documents */ }
@Test fun shortPassphraseIsRefused() { /* 11 chars: IllegalArgumentException "Utilisez une phrase secrète d'au moins 12 caractères." */ }
```

- [ ] **Step 2: Run** `gradle --no-daemon -q :core:test --tests 'fr.carnetsante.core.ArchiveStreamTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** dans `Archive.kt` un `OutputStream` et un `InputStream` privés de blocs (tampon de `FRAME` octets remis à zéro à la fermeture), puis `backup` et `restore` au-dessus de `ZipOutputStream`/`ZipInputStream`. La clé est remise à zéro dans un `finally`. Pour pouvoir écrire le test `documentMissingFromTheArchiveIsRejected`, exposer l'écrivain de blocs en `internal`.
- [ ] **Step 4: Run** le test, puis `:core:test` entier après adaptation des tests existants — Expected: PASS.
- [ ] **Step 5: Wire the repository.** `backupTo` : sous le `mutex`, sur `Dispatchers.IO`, `Archives.backup(mutableState.value, { d -> clair du document d }, password, out)`. `stageFrom` remplace `stage` : sous le `mutex`, `val snapshot = load { d, bytes -> try { writeDocument(d.id, bytes) } finally { bytes.fill(0) } }`, puis `snapshot.validate()`, `database!!.write(snapshot)`, mise à jour de l'état. Retirer `allDocuments`.
- [ ] **Step 6: Wire the view model.** `"restore"` dans `consumeInput` : `Documents.copy` vers `cacheDir/restore/<newId()>.csbk` (limite `Archives.MAX_FILE`, sinon `"Fichier trop volumineux."`), puis `restoreFile`. `discardImport`, `lock` et la fin de `restore` suppriment ce fichier ; l'ouverture du coffre vide `cacheDir/restore` comme `keys.cleanStaging()`. `restore` : `staged.stageFrom { onDocument -> restoreFile.inputStream().buffered().use { SyncPolicy.afterRestore(Archives.restore(it, password, onDocument)) } }`, le reste de la séquence (pointeur, remplacement du dépôt, message) inchangé. `export("backup")` écrit directement dans le fichier de cache : `publish` reçoit `write: suspend (File) -> Unit` (surcharge `ByteArray` conservée pour les autres formats), avec la même suppression au bout de 10 minutes et en cas d'échec.
- [ ] **Step 7: Commit** `feat: stream encrypted backups and restores in chunks (CSBK0002), keep reading CSBK0001`, pousser, lire la CI.

### Task 4: Rappel de sauvegarde et date de la dernière sauvegarde (audit n° 1)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/BackupPolicy.kt` (pur), `app/src/main/java/fr/carnetsante/BackupStore.kt`, `app/src/main/java/fr/carnetsante/ui/BackupCard.kt`
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt`, `ui/RecordsScreen.kt` (un `item` en tête du résumé + l'état du dialogue), `ui/SettingsScreen.kt` (section « Données »), `ui/ExchangeDialogs.kt` (`ExportDialog`)
- Test: `app/src/test/java/fr/carnetsante/BackupPolicyTest.kt`

**Interfaces:**
- Consumes: `OutputFile`, `publish`, `saveOutput`, `restore` de la tâche 3.
- Produces:

```kotlin
/** Days are epoch days of the local date. Nothing here comes from the vault. */
data class BackupState(val lastDay: Long? = null, val changes: Int = 0, val snoozedUntilDay: Long? = null)
enum class BackupAdvice { NONE, SUGGEST, URGE }
object BackupPolicy {
    const val MAX_DAYS = 30; const val MAX_CHANGES = 20; const val SNOOZE_DAYS = 7
    fun advice(state: BackupState, today: LocalDate, hasProfile: Boolean): BackupAdvice
    fun changed(state: BackupState): BackupState                                   // changes + 1
    fun snoozed(state: BackupState, today: LocalDate): BackupState                 // snoozedUntilDay = today + 7
    fun afterOutput(state: BackupState, backup: Boolean, saved: Boolean, today: LocalDate): BackupState
    fun lastLabel(state: BackupState, today: LocalDate): String
    fun title(state: BackupState, advice: BackupAdvice, today: LocalDate): String
    fun text(state: BackupState, advice: BackupAdvice): String
}
class BackupStore(context: Context) { val state: StateFlow<BackupState>; fun update(transform: (BackupState) -> BackupState) }
@Composable fun BackupCard(state: BackupState, advice: BackupAdvice, today: LocalDate, onBackup: () -> Unit, onLater: () -> Unit)
```

  `ExportDialog(..., initialFormat: String = "pdf")` ; `OutputFile(file, mime, backup: Boolean = false)` ; `CarnetViewModel.backups: BackupStore`, `fun snoozeBackup()`.

**Règles** (`advice`) :
- Pas de profil, ou `today` avant `snoozedUntilDay` : `NONE`.
- Jamais sauvegardé (`lastDay == null`) : `SUGGEST` tant que `changes < 20`, `URGE` à partir de 20.
- Déjà sauvegardé : `NONE` si `changes == 0` ; `URGE` si 30 jours ou plus se sont écoulés ou si `changes >= 20` ; sinon `NONE`.
- `afterOutput` : si `backup && saved`, `BackupState(lastDay = today, changes = 0, snoozedUntilDay = null)` ; sinon l'état reçu, inchangé.

**Textes :**
- `lastLabel` : `"Aucune sauvegarde"`, `"Dernière sauvegarde aujourd'hui"`, `"Dernière sauvegarde hier"`, `"Dernière sauvegarde il y a 47 jours"`.
- Carte `SUGGEST` : titre `"Protégez votre carnet"`, texte `"Vos données n'existent que sur ce téléphone. Une sauvegarde chiffrée permet de les retrouver s'il est perdu, cassé ou réinitialisé."`
- Carte `URGE` jamais sauvegardé : titre `"Aucune sauvegarde"`, texte `"20 modifications ne sont protégées par aucune sauvegarde."` (nombre réel).
- Carte `URGE` déjà sauvegardé : titre = `lastLabel`, texte `"3 modifications depuis."` / `"1 modification depuis."`
- Boutons : `"Sauvegarder"` (bouton principal) et `"Plus tard"` (bouton texte).

- [ ] **Step 1: Write the failing tests** (`today = LocalDate.of(2026, 12, 1)`, `d(n)` = epoch day de `today - n jours`) :

```kotlin
@Test fun noProfileNoCard() { assertEquals(BackupAdvice.NONE, advice(BackupState(changes = 50), today, hasProfile = false)) }
@Test fun neverBackedUpSuggestsThenUrges() {
    assertEquals(BackupAdvice.SUGGEST, advice(BackupState(changes = 0), today, true))
    assertEquals(BackupAdvice.SUGGEST, advice(BackupState(changes = 19), today, true))
    assertEquals(BackupAdvice.URGE, advice(BackupState(changes = 20), today, true))
}
@Test fun upToDateBackupStaysQuiet() { assertEquals(BackupAdvice.NONE, advice(BackupState(d(400), changes = 0), today, true)) }
@Test fun oldBackupWithChangesUrges() {
    assertEquals(BackupAdvice.NONE, advice(BackupState(d(29), changes = 1), today, true))
    assertEquals(BackupAdvice.URGE, advice(BackupState(d(30), changes = 1), today, true))
    assertEquals(BackupAdvice.URGE, advice(BackupState(d(2), changes = 20), today, true))
}
@Test fun laterHidesTheCardForSevenDays() {
    val s = snoozed(BackupState(changes = 25), today)
    assertEquals(BackupAdvice.NONE, advice(s, today.plusDays(6), true)); assertEquals(BackupAdvice.URGE, advice(s, today.plusDays(7), true))
}
@Test fun cancelledExportDoesNotCountAsBackup() {
    val s = BackupState(d(40), changes = 3)
    assertEquals(s, afterOutput(s, backup = true, saved = false, today)); assertEquals(s, afterOutput(s, backup = false, saved = true, today))
    assertEquals(BackupState(d(0), 0, null), afterOutput(s.copy(snoozedUntilDay = d(-3)), backup = true, saved = true, today))
}
@Test fun labels() {
    assertEquals("Aucune sauvegarde", lastLabel(BackupState(), today)); assertEquals("Dernière sauvegarde aujourd'hui", lastLabel(BackupState(d(0)), today))
    assertEquals("Dernière sauvegarde hier", lastLabel(BackupState(d(1)), today)); assertEquals("Dernière sauvegarde il y a 47 jours", lastLabel(BackupState(d(47)), today))
    assertEquals("1 modification depuis.", text(BackupState(d(31), 1), BackupAdvice.URGE)); assertEquals("3 modifications depuis.", text(BackupState(d(31), 3), BackupAdvice.URGE))
}
```

- [ ] **Step 2: Run** `gradle --no-daemon -q :applogic:test --tests 'fr.carnetsante.BackupPolicyTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `BackupPolicy.kt` (aucun import Android). **Run** — Expected: PASS.
- [ ] **Step 4: Implement `BackupStore`** sur le modèle de `LockSettings` : préférences `carnet_settings`, clés `backup_last_day` (Long, absente = jamais), `backup_changes` (Int), `backup_snooze_day` (Long, absente = aucune) ; `update` écrit avec `apply()` et publie le nouvel état.
- [ ] **Step 5: Wire the view model.** `backups.update(BackupPolicy::changed)` après un `repo.update` réussi dans `saveProfile`, `saveEntry`, `deleteEntry`, `saveDossier`, `savePdf`, `importFhir` (ni `sync`, ni `toggleLink`, ni les réponses aux rappels). `export("backup")` publie avec `backup = true`. `saveOutput` : après l'écriture, `backups.update { BackupPolicy.afterOutput(it, output.backup, saved = uri != null && l'écriture a réussi, LocalDate.now()) }`. `restore` réussi : `afterOutput(it, backup = true, saved = true, …)` (le fichier restauré est une sauvegarde de ce contenu). `snoozeBackup()` appelle `BackupPolicy.snoozed`.
- [ ] **Step 6: Build the UI.**
  - `BackupCard` : un `CarnetCard` ; ligne du haut : `IconBadge(Icons.Outlined.Shield, …)` dans le ton déjà utilisé pour une information (`SUGGEST`) ou pour une alerte (`URGE`, le même que `StatusTag(…, TagTone.ALERT)`), puis titre en `titleMedium` et texte en `bodyMedium` / `onSurfaceVariant` ; ligne du bas alignée à droite : `TextButton("Plus tard")`, `Button("Sauvegarder")`.
  - `RecordsScreen` : premier `item("backup")` de `summaryItems` quand `advice != NONE` ; `Sauvegarder` ouvre `ExportDialog(Selection(ui.selectedProfile), …, initialFormat = "backup")`, branché sur `vm.export` comme dans `SettingsScreen` ; `Plus tard` appelle `vm.snoozeBackup()`.
  - `SettingsScreen`, section « Données », avant « Exporter ou sauvegarder » : `ListRow("Sauvegarde chiffrée", supporting = BackupPolicy.lastLabel(...))` avec la même icône de tête que les lignes de la section « Rappels de médicaments », puis `RowDivider()`.
- [ ] **Step 7: Run** `:applogic:test` entier — Expected: PASS. **Commit** `feat: remind to back up the vault and show the date of the last backup`, pousser, lire la CI.

### Task 5: Health Connect — un résumé par jour pour les pas et la fréquence cardiaque (audit n° 6)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/health/DailySummary.kt` (pur : aucun import `androidx.health`)
- Modify: `app/src/main/java/fr/carnetsante/health/HealthSync.kt`, `app/src/main/java/fr/carnetsante/health/HealthMapper.kt` (retirer l'écriture de `"samples"`)
- Test: `app/src/test/java/fr/carnetsante/DailySummaryTest.kt`

**Interfaces:**
- Produces:

```kotlin
data class DailyValue(val type: String, val day: LocalDate, val value: Double, val min: Double? = null, val max: Double? = null)
object DailySummary {
    val types = setOf("Steps", "HeartRate")
    const val MAX_HISTORY_DAYS = 3650L
    fun sourceKey(type: String, day: LocalDate) = "daily:$type:$day"
    fun entry(v: DailyValue, profileId: String, zone: ZoneId, now: Instant, id: String = newId()): Entry
    /** First day to read again: the day before the last sync, or the first allowed day on a first read. */
    fun firstDay(lastSync: String, start: Instant, now: Instant, zone: ZoneId): LocalDate
    /** Replaces the Health Connect entries of [type] for the days [from]..[to] by [values], and removes the per-record entries of that type. */
    fun merge(state: Snapshot, profileId: String, type: String, from: LocalDate, to: LocalDate, values: List<DailyValue>, zone: ZoneId, now: Instant): Snapshot
}
```

**Règles :**
- `entry` : même forme que `HealthMapper.fromRecord` (Observation, code LOINC et unité pris dans `measures`, catégorie FHIR `activity` et `Category.ACTIVITY` pour `Steps`, `vital-signs` et `Category.MEASURE` pour `HeartRate`), `effectivePeriod` du début du jour local au début du lendemain, borné à `now` pour le jour courant ; `date` = début du jour en `Instant` ; `source = HEALTH_CONNECT`, `sourceKey = sourceKey(type, day)`, `sourceLabel = "Health Connect"`, `healthType = type` ; titre `"Fréquence cardiaque (moyenne)"` pour `HeartRate`, le libellé de `measures` pour `Steps` ; extension `health-connect-record` dont `valueString` est le JSON `{"daily":true}` complété de `"min"` et `"max"` quand ils existent.
- `merge` ne touche que les fiches `source == HEALTH_CONNECT`, du profil, de `healthType == type`. Il retire celles dont le `sourceKey` ne commence pas par `daily:` (anciennes fiches par tranche), et les résumés des jours `from..to` absents de `values`. Un résumé dont le contenu est identique garde son instance (rien à réécrire, cf. tâche 2) ; un résumé modifié garde son `id`. Les résumés hors de `from..to` sont conservés.
- `firstDay` : `lastSync` vide ou illisible → jour local de `start`, au plus tôt `now − MAX_HISTORY_DAYS` ; sinon le jour local de `lastSync` moins un jour.

- [ ] **Step 1: Write the failing tests** (`zone = Europe/Paris`, `now = 2026-12-01T10:00:00Z`) :

```kotlin
@Test fun stepsOfADayBecomeOneActivityEntry() { /* category ACTIVITY, healthType "Steps", Clinical.value == 8421.0, sourceKey "daily:Steps:2026-11-30", period 2026-11-29T23:00:00Z..2026-11-30T23:00:00Z */ }
@Test fun todayEndsNow() { /* effectivePeriod.end == "2026-12-01T10:00:00Z" for day 2026-12-01 */ }
@Test fun heartRateKeepsAverageMinAndMaxButNoSamples() { /* value 64.0; extension valueString contains "min":48.0 and "max":131.0; resource.toString() has no "samples" */ }
@Test fun secondMergeWithSameValuesChangesNothing() { /* merge(merge(s)) === same entry instances; changesFrom(...).isEmpty */ }
@Test fun changedDayKeepsItsId() { }
@Test fun dayWithoutDataLosesItsSummary() { /* day in from..to absent from values is removed; a day before `from` is kept */ }
@Test fun legacyPerRecordEntriesAreRemoved() { /* HEALTH_CONNECT Steps entry with sourceKey "abc-123" is removed; a HEALTH_CONNECT Weight entry is kept */ }
@Test fun manualEntriesAreKept() { /* MANUAL Steps entry and another profile's Health Connect Steps entry are kept */ }
@Test fun firstReadStartsAtTheAllowedDayAndLaterReadsADayBeforeTheLastSync() {
    assertEquals(LocalDate.of(2026, 11, 2), firstDay("", Instant.parse("2026-11-02T10:00:00Z"), now, zone))
    assertEquals(LocalDate.of(2016, 12, 3), firstDay("", Instant.EPOCH, now, zone))
    assertEquals(LocalDate.of(2026, 11, 29), firstDay("2026-11-30T08:00:00Z", Instant.EPOCH, now, zone))
}
```

- [ ] **Step 2: Run** `gradle --no-daemon -q :applogic:test --tests 'fr.carnetsante.DailySummaryTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `DailySummary.kt`. **Run** — Expected: PASS.
- [ ] **Step 4: Wire `HealthSync`.** Dans la boucle de lecture, pour `type in DailySummary.types` (permission de lecture accordée) : ne plus utiliser les jetons de changement ni `readRecords` ; lire `client.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(metrics, TimeRangeFilter.between(from.atStartOfDay(), LocalDateTime.now(zone)), Period.ofDays(1)))` avec `StepsRecord.COUNT_TOTAL`, ou `HeartRateRecord.BPM_AVG`, `BPM_MIN`, `BPM_MAX` ; un `DailyValue` par tranche dont la valeur principale n'est pas nulle (jour = `startTime.toLocalDate()`). `from = DailySummary.firstDay(config.lastSync, start, now, zone)`. Sur `SecurityException` sans permission d'historique, réessayer une fois depuis `now − 29 jours`, comme la lecture existante. Puis un seul `repo.update { DailySummary.merge(…).let { il retire aussi `type` de `sync.tokens` } }`, avec le même `require(initial.sync.profileId == config.profileId)`. Les autres types gardent le chemin actuel.
- [ ] **Step 5: `HealthMapper.fromRecord`** : retirer la ligne qui écrit `"samples"` ; mettre à jour le commentaire au-dessus de l'extension.
- [ ] **Step 6: Commit** `perf: keep one daily summary for steps and heart rate instead of every Health Connect record`, pousser, lire la CI (`HealthMapperTest` y tourne).

### Task 6: Synthèse PDF « pour le médecin » (audit n° 5)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/SummaryDoc.kt` (pur)
- Modify: `app/src/main/java/fr/carnetsante/storage/Documents.kt` (`summaryPdf`, nouveau `blocksPdf`)
- Test: `app/src/test/java/fr/carnetsante/SummaryDocTest.kt` ; `app/src/androidTest/java/fr/carnetsante/VaultIntegrationTest.kt` (un test de rendu)

**Interfaces:**
- Consumes: `HealthData.current`, `HealthData.records`, `HealthData.subtitle`, `HealthData.referencedResults`, `Dates.display`, `Dates.age`, `Clinical.results`, `Clinical.formatResult`, `Clinical.formatRange`, `Clinical.summaryLines`.
- Produces:

```kotlin
sealed interface PdfBlock {
    data class Title(val text: String) : PdfBlock
    data class Heading(val text: String) : PdfBlock
    data class Text(val text: String, val bold: Boolean = false, val muted: Boolean = false) : PdfBlock
    data class Row(val label: String, val value: String, val bold: Boolean = false) : PdfBlock
    data object Space : PdfBlock
}
object SummaryDoc { fun blocks(state: Snapshot, selection: Selection, today: LocalDate): List<PdfBlock> }
// Documents
fun blocksPdf(blocks: List<PdfBlock>): ByteArray
```

**Contenu, dans cet ordre fixe** (fiches actives du profil de la sélection ; les sections ne suivent pas les filtres de catégorie ou de date, le détail les suit) :
1. `Title("CARNET SANTÉ — SYNTHÈSE")`, `Text(nom, bold = true)`, `Text("Né(e) le 12/03/1980 · 46 ans")` si la date de naissance existe, `Text("Synthèse du 01/12/2026. Informations saisies par le patient ou importées ; ce document n'est pas un avis médical.", muted = true)`.
2. `Heading("ALLERGIES")` : une `Row(titre, HealthData.subtitle)` par fiche de `current(ALLERGY)`, en gras ; sinon `Text("Aucune allergie renseignée.", muted = true)`.
3. `Heading("TRAITEMENTS EN COURS")` : `current(TREATMENT)`, `Row(titre, subtitle)` ; sinon `"Aucun traitement en cours renseigné."`.
4. `Heading("ANTÉCÉDENTS")` : `records(CONDITION)`, `Row(titre, date courte et subtitle séparés par " · ")` ; sinon `"Aucun antécédent renseigné."`.
5. `Heading("DERNIER BILAN BIOLOGIQUE")` : le bilan le plus récent de `records(LAB)` qui a des résultats (résultats propres et référencés, comme `HealthData.latestAbnormalReport`) : `Text("<titre> · <date courte>")`, puis une `Row(nom, "<résultat> (normes : <intervalle>)", bold = true)` par résultat hors normes, l'intervalle omis s'il est vide ; `Text("Aucun résultat hors normes.", muted = true)` s'il n'y en a pas ; `"Aucun bilan renseigné."` sans bilan.
6. `Heading("VACCINATIONS")` : `records(VACCINE)`, `Row(titre, date courte)` ; sinon `"Aucune vaccination renseignée."`.
7. `Heading("DÉTAIL")` : pour chaque fiche de `state.select(selection)` hors `Journal.categories`, les mêmes lignes que l'actuel `summaryPdf` (date · catégorie en gras, `Clinical.summaryLines`, notes, professionnel, source, pièces jointes), séparées par `Space`.

**Rendu** (`blocksPdf`, A4 595 × 842, marges 40) : `Title` 16 pt gras ; `Heading` 11 pt gras couleur `#0B6B58` (le `primary` du thème clair) précédé de 10 pt d'espace et suivi d'un filet gris d'un demi-point ; `Text` 11 pt, replié sur 515 pt, gris `#5F6368` si `muted` ; `Row` : libellé à x = 40 replié sur 170 pt, valeur à x = 220 repliée sur 335 pt, les deux en gras si `bold` ; interligne 17 pt ; saut de page quand la ligne suivante dépasserait y = 790 (une `Heading` n'est jamais la dernière ligne d'une page) ; pied `"Carnet Santé · <n>"` comme `textPdf`. `textPdf` reste pour l'export du Journal. `summaryPdf(state, selection)` devient `blocksPdf(SummaryDoc.blocks(state, selection, LocalDate.now()))`.

- [ ] **Step 1: Write the failing tests** dans `SummaryDocTest` (fiches créées avec `Clinical.create`, comme dans `HealthDataTest`) :

```kotlin
@Test fun sectionsComeInTheFixedOrderEvenWhenEmpty() {
    assertEquals(listOf("ALLERGIES", "TRAITEMENTS EN COURS", "ANTÉCÉDENTS", "DERNIER BILAN BIOLOGIQUE", "VACCINATIONS", "DÉTAIL"), headings(blocks(emptyProfile)))
    assertTrue(PdfBlock.Text("Aucune allergie renseignée.", muted = true) in blocks(emptyProfile))
}
@Test fun allergiesAndAbnormalResultsAreBold() { /* Row for the allergy has bold = true; the out-of-range result Row is bold and holds "normes :"; the in-range result has no Row before the DÉTAIL heading */ }
@Test fun stoppedTreatmentIsNotListedAsCurrent() { }
@Test fun olderAbnormalReportIsNotShownOnceANewerReportExists() { /* newer report all normal → "Aucun résultat hors normes." */ }
@Test fun journalNotesAndOtherProfilesStayOut() { /* a MOOD note and another profile's allergy appear nowhere */ }
@Test fun inactiveEntriesStayOut() { }
```

- [ ] **Step 2: Run** `gradle --no-daemon -q :applogic:test --tests 'fr.carnetsante.SummaryDocTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement** `SummaryDoc.kt`. **Run** — Expected: PASS.
- [ ] **Step 4: Implement `blocksPdf`** et brancher `summaryPdf`. Ajouter le test instrumenté `summaryPdfRendersEverySection` : `Documents.summaryPdf` sur un profil de 60 fiches commence par `%PDF` et fait plus d'une page (`PdfRenderer.pageCount >= 2`).
- [ ] **Step 5:** dans `ui/ExchangeDialogs.kt`, le détail du format `pdf` devient `"Une page pour le médecin : allergies, traitements, antécédents, biologie hors normes, vaccins, puis le détail."`
- [ ] **Step 6: Commit** `feat: structured summary PDF for the doctor, with fixed sections and out-of-range results in bold`.

**Complément demandé par Sam le 1er décembre (« l'utilisateur ne peut pas choisir les données à exporter ni la période ») — étapes 7 à 10.**

**Files (complément):**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/Model.kt` (`Selection`, `Snapshot.select` : une ligne chacun), `app/src/main/java/fr/carnetsante/SummaryDoc.kt`, `app/src/main/java/fr/carnetsante/ui/ExchangeDialogs.kt` (`ExportDialog`), ses deux appelants `ui/SettingsScreen.kt` et `ui/RecordsScreen.kt`
- Create: `app/src/main/java/fr/carnetsante/ExportChoice.kt` (pur ; à ajouter à `pureMain` du harnais)
- Test: `core/src/test/kotlin/fr/carnetsante/core/ExportSelectionTest.kt`, `app/src/test/java/fr/carnetsante/ExportChoiceTest.kt`, `app/src/test/java/fr/carnetsante/SummaryDocTest.kt`

**Interfaces (complément):**
- `Selection` reçoit un dernier champ `val categories: Set<Category>? = null` (`null` = toutes) ; `select` garde une fiche si `categories == null || e.category in categories`, en plus du filtre `category` existant.
- Produces:

```kotlin
enum class ExportPeriod(val label: String) { ALL("Toute la période"), MONTHS_3("3 derniers mois"), MONTHS_12("12 derniers mois"), CUSTOM("Dates personnalisées") }
object ExportChoice {
    /** Categories the profile has active entries in, in the order of the Carnet screen; journal categories excluded for the PDF only. */
    fun available(state: Snapshot, profileId: String, format: String): List<Category>
    /** from/to (ISO days, "" = open) of a period; CUSTOM uses [from]/[to]; null when CUSTOM dates are missing or reversed. */
    fun bounds(period: ExportPeriod, today: LocalDate, from: LocalDate?, to: LocalDate?): Pair<String, String>?
    fun selection(profileId: String, chosen: Set<Category>, available: List<Category>, bounds: Pair<String, String>): Selection
    fun periodLine(bounds: Pair<String, String>): String
}
```

  `ExportDialog(profileId: String, snapshot: Snapshot, busy: Boolean, onDismiss: () -> Unit, initialFormat: String = "pdf", onExport: (format: String, selection: Selection, password: CharArray) -> Unit)` : le dialogue construit la sélection ; les deux appelants passent `vm.export(format, selection, password)`.

**Règles :**
- `bounds` : `ALL` → `"" to ""` ; `MONTHS_3` → `today.minusMonths(3)` à `today` ; `MONTHS_12` → `today.minusMonths(12)` à `today` ; `CUSTOM` → les deux dates, l'une pouvant manquer (borne ouverte) ; `null` si `from > to`.
- `selection` : `categories = null` quand tout ce qui est disponible est coché (les fiches d'une catégorie apparue entre-temps restent incluses), sinon l'ensemble coché.
- `periodLine` : `"Toute la période"`, `"Du 01/09/2026 au 01/12/2026"`, `"Depuis le 01/09/2026"`, `"Jusqu'au 01/12/2026"`.
- `SummaryDoc.blocks` : une section de la première page (allergies, traitements, antécédents, biologie, vaccinations) n'apparaît que si sa catégorie est dans la sélection ; son contenu ne suit pas la période (c'est l'état actuel), sauf le dernier bilan biologique, pris dans la période. Le détail suit catégories et période. Sous la ligne « Synthèse du … », ajouter `Text("Détail : " + periodLine(...), muted = true)` quand une période est choisie, et `Text("Rubriques : Allergies, Traitements", muted = true)` (libellés `Category.label`, dans l'ordre) quand tout n'est pas coché.
- La sauvegarde chiffrée ignore ces choix (tout le coffre) : les contrôles « Données » et « Période » sont masqués pour ce format.

**Dialogue** (même fichier, mêmes composants) : `ExportDialog` devient un `FullScreenDialog("Exporter", onDismiss, confirmLabel = "Choisir la destination", confirmEnabled = valide, onConfirm = …)` avec trois `Section` : « Format » (les `RadioRow` actuels), « Données » (une `CheckRow` « Tout sélectionner » puis une `CheckRow` par catégorie de `available`, avec en `supporting` le nombre d'éléments, par exemple `"12 éléments"`), « Période » (`ChoiceField` sur `ExportPeriod`, et deux `DateField` « Du » / « Au » seulement pour `CUSTOM`). En bas, le compteur existant (`"<nom> · N élément(s) sélectionné(s)"`, recalculé sur la sélection), puis la `Notice` ou les champs de phrase secrète actuels. `valide` exige en plus au moins une catégorie cochée et des bornes non nulles ; sinon afficher `Notice("Choisissez au moins une rubrique et une période valide.", error = true)`.

- [ ] **Step 7: Write the failing tests.**

```kotlin
// ExportSelectionTest (core)
@Test fun categoriesSetNarrowsTheSelection() {
    assertEquals(setOf(Category.LAB), state.select(Selection("a", categories = setOf(Category.LAB))).map { it.category }.toSet())
    assertEquals(state.select(Selection("a")), state.select(Selection("a", categories = null)))
}
// ExportChoiceTest (today = 2026-12-01)
@Test fun presetPeriods() {
    assertEquals("" to "", bounds(ExportPeriod.ALL, today, null, null))
    assertEquals("2026-09-01" to "2026-12-01", bounds(ExportPeriod.MONTHS_3, today, null, null))
    assertEquals("2025-12-01" to "2026-12-01", bounds(ExportPeriod.MONTHS_12, today, null, null))
}
@Test fun customPeriodMayBeOpenButNotReversed() {
    assertEquals("2026-01-10" to "", bounds(ExportPeriod.CUSTOM, today, LocalDate.of(2026, 1, 10), null))
    assertNull(bounds(ExportPeriod.CUSTOM, today, LocalDate.of(2026, 5, 1), LocalDate.of(2026, 4, 1)))
}
@Test fun everythingCheckedMeansNoCategoryFilter() { /* selection(...).categories == null; one unchecked → the checked set */ }
@Test fun pdfOffersNoJournalCategory() { /* available(state, "a", "pdf") has no MOOD/SLEEP/INTAKE; available(state, "a", "csv") has MOOD when a mood note exists; categories without active entry are absent */ }
@Test fun periodLines() { /* the four strings above */ }
// SummaryDocTest
@Test fun uncheckedCategoryHasNoSectionAndNoDetail() { /* categories = {ALLERGY, TREATMENT}: headings are ALLERGIES, TRAITEMENTS EN COURS, DÉTAIL; a "Rubriques : Allergies, Traitements" line exists */ }
@Test fun periodLimitsTheDetailButNotCurrentTreatments() { /* a treatment started in 2020 stays under TRAITEMENTS EN COURS with from = 2026-09-01 but is absent from DÉTAIL; "Détail : Du 01/09/2026 au 01/12/2026" present */ }
```

- [ ] **Step 8: Run** `:core:test --tests 'fr.carnetsante.core.ExportSelectionTest'` et `:applogic:test` — Expected: FAIL (compilation). **Implement** `Selection.categories`, `ExportChoice.kt`, les règles de `SummaryDoc`. **Run** — Expected: PASS, suites entières comprises.
- [ ] **Step 9: Rebuild `ExportDialog`** comme décrit, et adapter ses deux appelants (`SettingsScreen`, et `RecordsScreen` où il s'ouvre depuis le bouton d'export et depuis la carte de sauvegarde de la tâche 4).
- [ ] **Step 10: Commit** `feat: choose the categories and the period of an export`, pousser, lire la CI.

### Task 7: Humeur ↔ médicaments dans l'export du Journal (audit n° 12)

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/JournalReport.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/JournalExportDialog.kt` (une ligne d'aide)
- Test: `core/src/test/kotlin/fr/carnetsante/core/MoodIntakeReportTest.kt`

**Interfaces:**
- Consumes: `JournalReport.mood`, `JournalReport.intakes`, `Periods`, `csvLine`.
- Produces:

```kotlin
/** One period of one medication beside the mood of the same period. [moodAverage] is null when the period has no mood note. */
data class MoodIntakeRow(val period: Period, val medication: String, val taken: Int, val skipped: Int, val moodAverage: Double?, val moodCount: Int) {
    val adherence: Int get() = Math.round(100.0 * taken / (taken + skipped)).toInt()
}
// JournalReport
fun moodAndIntakes(snapshot: Snapshot, profileId: String, granularity: Granularity, from: LocalDate, to: LocalDate, zone: ZoneId): List<MoodIntakeRow>
```

**Règles :** une ligne par ligne de `intakes(...)` (donc par période et par médicament, même ordre), complétée par la moyenne et le nombre de notes d'humeur de la même période. Une période avec humeur mais sans prise n'a pas de ligne. Le tableau n'apparaît dans l'export que si `MOOD` et `INTAKE` sont tous deux dans `request.kinds` et qu'il a au moins une ligne.
- PDF (`JournalExport.lines`), après la section des prises : ligne vide, `"HUMEUR ET MÉDICAMENTS"`, puis par ligne `"<période> — <médicament> : 6 prises sur 7 (86 %) · humeur moyenne 3,4/5 (5 notes)"`, la fin remplacée par `"· pas de note d'humeur"` sans note, singulier `"1 prise sur 1"` et `"(1 note)"` ; dernière ligne : `"Lecture côte à côte : ce tableau ne prouve aucun lien de cause à effet."`
- CSV (`JournalExport.csv`) : fichier `humeur-prises-<jour|semaine|mois>.csv`, en-tête `periode,debut,fin,medicament,prises,non_prises,observance_pct,humeur_moyenne,notes_humeur`, moyenne à une décimale avec un point, vide sans note.

- [ ] **Step 1: Write the failing tests** (fabriques d'entrées reprises de `IntakeReportTest` et `JournalReportTest`) :

```kotlin
@Test fun eachMedicationOfAWeekGetsTheWeeksMood() { /* week 1: A taken 6 skipped 1, B taken 2; moods 3 and 4 → two rows, both moodAverage 3.5, moodCount 2; A adherence 86 */ }
@Test fun weekWithoutMoodKeepsItsIntakes() { /* moodAverage null, moodCount 0 */ }
@Test fun weekWithMoodButNoIntakeHasNoRow() { }
@Test fun pdfSectionOnlyWhenBothKindsAreAsked() { /* kinds {MOOD}: no "HUMEUR ET MÉDICAMENTS"; kinds {MOOD, INTAKE}: line "… — A : 6 prises sur 7 (86 %) · humeur moyenne 3,5/5 (2 notes)" and the closing sentence */ }
@Test fun csvHasOneLinePerMedicationAndPeriod() { /* file "humeur-prises-semaine.csv"; exact header; a row ending with "\"86\",\"3.5\",\"2\"" */ }
```

- [ ] **Step 2: Run** `gradle --no-daemon -q :core:test --tests 'fr.carnetsante.core.MoodIntakeReportTest'` — Expected: FAIL (compilation).
- [ ] **Step 3: Implement.** **Run** le test puis `:core:test` entier — Expected: PASS (les tests d'export existants ne changent pas : ils ne demandent pas les deux catégories ensemble, ou sont mis à jour pour la nouvelle section).
- [ ] **Step 4:** dans `JournalExportDialog`, quand « Humeur » et « Prises de médicaments » sont cochées ensemble, afficher sous les cases, dans le style des autres textes d'aide du dialogue : `"L'export ajoute un tableau humeur et médicaments, période par période."`
- [ ] **Step 5: Commit** `feat: put mood beside medication adherence in the journal export`

### Task 8: CI — Dependabot, tests sur émulateur à chaque PR, documentation (audit n° 9 et 2)

**Files:**
- Create: `.github/dependabot.yml`
- Modify: `.github/workflows/android.yml` (condition du job `device`), `docs/DEVICE-VALIDATION.md`, `docs/PROGRESS.md`

- [ ] **Step 1:** `.github/dependabot.yml`, version 2, deux écosystèmes `gradle` (répertoire `/`) et `github-actions` (répertoire `/`), `schedule.interval: monthly`, `open-pull-requests-limit: 5`, un groupe par écosystème qui réunit toutes les mises à jour mineures et correctives (`update-types: [minor, patch]`), messages de commit préfixés `build`.
- [ ] **Step 2:** job `device` : `if: github.event_name == 'pull_request' || (github.event_name == 'workflow_dispatch' && inputs.device_tests)`. Rien d'autre ne change dans le workflow.
- [ ] **Step 3:** `docs/DEVICE-VALIDATION.md`, nouvelle section « Audit du 1er décembre » avec des cases à cocher : carte de sauvegarde (apparition sur un carnet neuf, « Plus tard », disparition après une sauvegarde enregistrée, maintien si le sélecteur est annulé) ; sauvegarde puis restauration d'un carnet avec plusieurs PDF ; restauration d'un `.csbk` fait avec une version précédente ; saisie d'une humeur avec plusieurs milliers de mesures (réponse immédiate) ; première synchronisation Health Connect après mise à jour (une fiche de pas et une de fréquence cardiaque par jour, anciennes fiches retirées) ; synthèse PDF ouverte dans un lecteur ; export du Journal humeur + prises.
- [ ] **Step 4:** `docs/PROGRESS.md` : une entrée datée du 1er décembre 2026 qui liste les actions faites et celles reportées (onglets, vaccins, formatage, targetSdk 36), avec le lien vers ce plan.
- [ ] **Step 5: Commit** `ci: add Dependabot and run emulator tests on every pull request; docs: device checklist for the audit actions`, pousser, lire la CI, y compris le job `device`. Si un test sur émulateur échoue, le diagnostiquer (superpowers:systematic-debugging) ; ne jamais désactiver un test pour obtenir une CI verte.

### Task 9: Trois onglets — les dossiers de suivi dans Carnet (audit n° 4)

Choix d'Sam (1er décembre 2026) : trois onglets `Carnet`, `Mesures`, `Journal`. Les dossiers de suivi deviennent une carte dans Carnet, comme le Répertoire de la PR #6. Mesures = ce qui se mesure ; Journal = ce que l'on ressent et ce que l'on prend. **À exécuter avant la tâche 8**, dont la documentation la mentionne.

**Files:**
- Modify: `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (liste `tabs`, `when (tab)`, texte de `EntryDetails`), `ui/RecordsScreen.kt`, `ui/DossiersScreen.kt` (signature + en-tête), `ui/MeasuresScreen.kt` et `ui/JournalScreen.kt` (sous-titre de `ScreenTitle` uniquement)

**Interfaces:**
- Produces: `@Composable fun DossiersScreen(ui: UiState, vm: CarnetViewModel, onAllowNotifications: () -> Unit = {}, onBack: () -> Unit)`.

- [ ] **Step 1: `CarnetApp`.** `tabs` = `Carnet`, `Mesures`, `Journal` (icônes inchangées) ; `JOURNAL_TAB` reste `2` ; retirer la branche `3 -> DossiersScreen(...)`. Un index d'onglet restauré hors de `tabs.indices` affiche déjà Carnet : ne rien ajouter. Dans `EntryDetails`, le texte devient `"Créez un dossier depuis Carnet, carte « Dossiers de suivi », pour y regrouper cet élément."`
- [ ] **Step 2: `RecordsScreen`.** Un état `var dossiers by rememberSaveable { mutableStateOf(false) }` ; `BackHandler` activé aussi quand `dossiers` (ordre : recherche, puis dossiers, puis catégorie) ; branche `dossiers -> DossiersScreen(ui, vm, onAllowNotifications, onBack = { dossiers = false })` dans le `when`. `summaryItems` reçoit un paramètre `onDossiers: () -> Unit` placé juste après `onCategory`, et se termine par deux éléments : `item("dossiers-label") { SectionLabel("Dossiers de suivi") }` puis `item("dossiers") { CarnetCard { ListRow("Dossiers de suivi", supporting = <texte>, onClick = onDossiers, leading = { IconBadge(Icons.Outlined.FolderOpen, <ton>) }) } }`. Texte : `"Aucun dossier"`, `"1 dossier"`, `"3 dossiers"` (dossiers du profil affiché). Ton : celui que `DossiersScreen` utilise pour ses pastilles de dossier (tertiaire) s'il existe en `Tone`, sinon le ton neutre de `IconBadge`.
- [ ] **Step 3: `DossiersScreen`.** Nouveau paramètre `onBack`. À la liste des dossiers (aucun dossier ouvert), l'en-tête « Suivis » est remplacé par `SubHeader("Dossiers de suivi", onBack, subtitle = "Reliez les étapes d'un même suivi : rendez-vous, documents et résultats.")`, placé au-dessus de la liste comme dans `SettingsScreen` ; `BackHandler` : un dossier ouvert se referme d'abord, sinon `onBack`. Le reste de l'écran ne change pas.
- [ ] **Step 4: Sous-titres.** `MeasuresScreen` : `ScreenTitle("Mesures", "Ce qui se mesure : tension, poids, activité, sommeil")`. `JournalScreen` : `ScreenTitle("Journal", "Ce que vous ressentez et ce que vous prenez")`. Ne toucher à aucune autre ligne de ces deux fichiers.
- [ ] **Step 5: Verify by reading.** Aucun texte de l'application ne mentionne plus « onglet Suivis » (`grep -rn "Suivis" app/src/main`), et chaque appel de `DossiersScreen` et de `summaryItems` passe ses nouveaux paramètres. Ces fichiers ne se compilent pas ici : relire chaque signature appelée.
- [ ] **Step 6: Commit** `feat: three tabs, with follow-up folders reached from a card in Carnet`, pousser, lire la CI.
