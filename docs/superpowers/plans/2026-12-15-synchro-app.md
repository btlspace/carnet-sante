# Profile sync in the app (wiring) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Plug the merged `core` sync engine into the Android app: every vault write of a shared profile records its ops in the same SQLCipher transaction, a WebDAV adapter carries the encrypted files, a runner pushes and pulls while the vault is unlocked, and the user can share, join, follow and leave a shared profile from the screens of the mockup page `partage`.

**Architecture:** Each shared profile has one row in a new Room table `share` of the vault (`ShareState`: `ShareMeta`, space key, storage target, status). `VaultRepository` runs `ShareDiff.record` on every write and stores the new metas in the same transaction, so no screen knows about sync. A blocking `ShareRunner` in `core` drives `ShareEngine` against a `ShareVault` port (implemented over `VaultRepository`) with compare-and-set commits and one lock; the app's `ShareSync` only schedules it (on unlock, every 5 minutes, 10 s after a write, on « Synchroniser maintenant ») inside the unlocked session. The WebDAV adapter is OkHttp in the app; its XML and URL logic is pure `core` code. UI tasks come last and follow the mockup boards.

**Tech Stack:** Kotlin 2.x, Room 2.8.5 + SQLCipher (existing), OkHttp 5.5.1 (new, Maven Central), mockwebserver3 5.5.1 and kotlinx-coroutines-test 1.11.0 (tests only), ZXing + CameraX QR code (existing), Jetpack Compose (existing), JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-15-synchro-profil-design.md` (read it first), and plan 1 `docs/superpowers/plans/2026-12-15-synchro-moteur.md` (« After this plan »). Engine API: `core/src/main/kotlin/fr/carnetsante/core/Share*.kt`.

## Global Constraints

- **Mockup first (AGENTS.md).** Tasks 8 and 9 change the interface: they start only once the mockup page `partage` (boards Partage, PartageStockage, PartageInvitation, PartageRejoindre, PartageActif, PartageConflits, and the edits of Reglages, MenuProfil, SaisiePrise, QrApercu and the record detail) is validated by the maintainer. Every visible text, icon and layout comes from the board; where this plan and the board differ, the board wins. Tasks 1–7 change no screen.
- Code, identifiers and KDoc in English; user-visible messages in French.
- No change to `Snapshot`, `Entry`, `Profile`, `Document`, `Dossier`, `DirectoryItem` or their serialization. Sync state lives only in the `share` table; backups (`.csbk`), exports and restores never contain it (a restored vault has no share: rejoin with a new invitation).
- App sync code lives in package `fr.carnetsante.share` (`app/src/main/java/fr/carnetsante/share/`); pure logic the app needs lives in `core` (`fr.carnetsante.core`, files `Share*.kt`) so it is tested on the JVM.
- New dependencies, exactly: `implementation("com.squareup.okhttp3:okhttp:5.5.1")` in `app`; `testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")` and `testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")` in `app`. Nothing new in `core`. No WorkManager (see Task 6).
- Network: the app only reaches the address the user typed or scanned; no developer server; sync is off by default (no `share` row means no request). `android:usesCleartextTraffic="false"` stays: only `https://` works on the phone, even though `ShareInvite` accepts `http://` on the local network.
- Demo mode (mockup rule 29) never syncs: the demo `VaultRepository` refuses any share, and the runner never starts in the demo. Message: `DemoLimits.SHARE = "En démo, le partage est désactivé : ces données fictives ne quittent pas l'application."`
- Leaving a share deletes only the local `share` row: the profile stays on the phone and nothing is written to the store.
- Space root on the store: `ShareTarget.url` without trailing `/`, then `/{space}/`. Device names: file `appareils/{device}` (UTF-8, at most 60 chars) sealed with AAD `share/v1/{space}/appareil/{device}`.
- Blocking functions in `core`; the app calls them on `Dispatchers.IO`.
- Verification: Google Maven is unreachable from the cloud session. `core` tests run in the scratch harness: `cd /home/user/verify-core && gradle :core:test --tests 'fr.carnetsante.core.<TestClass>'`. App code (`:app:testDebugUnitTest`, `:app:lintDebug`, `connectedDebugAndroidTest`) is verified by pushing the branch and reading the GitHub CI jobs `build` and `device`; the PR says so in « Vérifications ».
- Changes to `app/build.gradle.kts` and `AndroidManifest.xml` are listed in the PR's « Risques et points d'attention » (AGENTS.md, build chain security).
- Commit after each task: `feat(partage): …` (`docs(partage): …` for Task 7, `fix(partage): …` for Task 3), ending with the attribution lines given by the controller.

## Review Focus

1. **A local write while a sync is in flight** (the user saves a dose while a pull or push waits on the network): neither the local op nor the received ops are lost. Pinned by `ShareLocalTest.afterPushKeepsOpsAddedDuringThePush` (Task 1), `ShareRunnerTest.writeDuringPushIsNotLost` and `ShareRunnerTest.writeDuringPullIsNotLost` (Task 5).
2. **A bad network answer** (no network, wrong app password, captive portal, body cut short, redirect): nothing is applied, the status carries a French message, the next sync retries. Pinned by `ShareWebDavTest.truncatedBodyFails`, `unauthorizedSaysSo`, `redirectIsNotFollowed` (Task 2) and `ShareRunnerTest.failedPullKeepsVaultAndRecordsError` (Task 5).
3. **A received document whose PDF this phone already has under another document id** (same hash: the pull does not download it): the new document still has its encrypted file and opens. Pinned by `ShareSyncDeviceTest.receivedDocumentWithKnownHashGetsItsFile` (Task 6).
4. **Demo mode**: no share row, no request, whatever the path (scanned invitation, Réglages). Pinned by `VaultShareTest.demoVaultRefusesShares` (Task 4).
5. **A large shared profile** (20 000 Health Connect entries): one ordinary write still stores its ops atomically and stays fast; ops survive closing and reopening the vault. Pinned by `VaultShareTest.writeInLargeSharedProfile` and `pendingOpsSurviveReopen` (Task 4).

---

### Task 1: Local share state in `core`

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareLocal.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareLocalTest.kt`

**Interfaces:**
- Consumes: `ShareMeta`, `ShareDiff.record(old, next, meta, clock)`, `ShareClock`, `Hlc.parse`, `ShareRows.of/into`, `ShareConflict`, `Crypto.encrypt/decrypt`, `ShareInvite`.
- Produces:
  - `@Serializable data class ShareTarget(val transport: String, val url: String, val user: String = "", val secret: String = "")` with `fun spaceRoot(space: String): String`.
  - `@Serializable data class ShareStatus(val lastSync: Long = 0, val lastCheckpoint: Long = 0, val checkpointPacket: Long = 0, val error: String = "", val unreadable: Int = 0, val clockAhead: Boolean = false, val namePublished: Boolean = false)`.
  - `@Serializable data class ShareState(val meta: ShareMeta, val key: String /* base64url, 32 bytes */, val target: ShareTarget, val status: ShareStatus = ShareStatus())` with `fun keyBytes(): ByteArray` and `fun invite(profileName: String): ShareInvite`.
  - `data class ShareView(val state: Snapshot, val share: ShareState)`.
  - `interface ShareVault` (blocking, implemented by the app in Task 4):
    `fun view(profileId: String): ShareView?`; `fun shared(): List<String>`; `fun hasPiece(sha256: String): Boolean`; `fun readDocument(doc: Document): ByteArray`;
    `fun commit(baseState: Snapshot, baseMeta: ShareMeta?, state: Snapshot, pieces: Map<String, ByteArray>, share: ShareState): Boolean` (compare-and-set: writes pieces, state WITHOUT `ShareDiff.record`, and share in one transaction only when the vault state is still `baseState` (same instance) and the stored meta is still `baseMeta`, null meaning no share yet; false otherwise);
    `fun updateShare(profileId: String, update: (ShareState) -> ShareState)`; `fun removeShare(profileId: String)`.
  - `object ShareLocal` with:
    `fun clock(meta: ShareMeta, now: () -> Long = System::currentTimeMillis): ShareClock`;
    `fun recordAll(old: Snapshot, next: Snapshot, shares: Map<String, ShareState>): Map<String, ShareState>` (shares whose profile is gone from `next` are dropped: leaving is local);
    `fun afterPush(before: ShareMeta, pushed: ShareMeta, current: ShareMeta): ShareMeta`;
    `fun checkpointDue(meta: ShareMeta, status: ShareStatus, now: Long): Boolean` (true when at least 50 packets were sent since `status.checkpointPacket`, or at least one and 7 days passed since `status.lastCheckpoint`);
    `fun clockAhead(meta: ShareMeta, now: Long): Boolean` (the share clock is more than 24 h ahead of `now`);
    `fun sealName(key: ByteArray, space: String, device: String, name: String): ByteArray`; `fun openName(key: ByteArray, space: String, device: String, bytes: ByteArray): String` (throws `IllegalArgumentException("Paquet de synchronisation illisible.")`);
    `fun restore(state: Snapshot, profileId: String, conflict: ShareConflict): Snapshot` (puts the lost value back in its field; `require(!conflict.restored)`);
    `fun dismiss(meta: ShareMeta, conflict: ShareConflict): ShareMeta`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun spaceRootHasOneSlash() {
    assertEquals("https://nc.example/remote.php/dav/files/a/Carnet/esp1/", ShareTarget("webdav", "https://nc.example/remote.php/dav/files/a/Carnet/").spaceRoot("esp1"))
    assertEquals("https://nc.example/dav/esp1/", ShareTarget("webdav", "https://nc.example/dav").spaceRoot("esp1"))
}
@Test fun recordAllAppendsOpsOnlyToTheEditedSharedProfile() {
    // shares for "a" and "o"; an edit of a record of "a" → pending of "a" grows, "o" unchanged (same instance), clocks saved
}
@Test fun deletingTheSharedProfileDropsItsShare() { assertFalse("a" in ShareLocal.recordAll(withA, withoutA, mapOf("a" to shareA))) }
@Test fun afterPushKeepsOpsAddedDuringThePush() {
    // before.pending = [op1, op2]; pushed = before.copy(pending = [], nextPacket = 2); current.pending = [op1, op2, op3]
    assertEquals(listOf(op3), ShareLocal.afterPush(before, pushed, current).pending); assertEquals(2, ShareLocal.afterPush(before, pushed, current).nextPacket)
}
@Test fun checkpointRule() {
    assertTrue(ShareLocal.checkpointDue(meta.copy(nextPacket = 51), ShareStatus(checkpointPacket = 0, lastCheckpoint = now), now))
    assertFalse(ShareLocal.checkpointDue(meta.copy(nextPacket = 50), ShareStatus(checkpointPacket = 0, lastCheckpoint = now), now))
    assertTrue(ShareLocal.checkpointDue(meta.copy(nextPacket = 3), ShareStatus(checkpointPacket = 1, lastCheckpoint = now - 7 * DAY), now))
    assertFalse(ShareLocal.checkpointDue(meta.copy(nextPacket = 2), ShareStatus(checkpointPacket = 1, lastCheckpoint = 0), now))
}
@Test fun clockAheadAfterOneDay() { assertTrue(ShareLocal.clockAhead(meta.copy(clock = Hlc(now + DAY + 1, 0, dev).toString()), now)); assertFalse(ShareLocal.clockAhead(meta.copy(clock = ""), now)) }
@Test fun deviceNameIsBoundToItsDevice() {
    val sealed = ShareLocal.sealName(key, "esp", "aaaaaaaaaaaaaaaa", "Téléphone de Léa")
    assertEquals("Téléphone de Léa", ShareLocal.openName(key, "esp", "aaaaaaaaaaaaaaaa", sealed))
    assertFailsWith<IllegalArgumentException> { ShareLocal.openName(key, "esp", "bbbbbbbbbbbbbbbb", sealed) }
}
@Test fun restorePutsTheLostValueBackAsAnOrdinaryEdit() {
    // conflict on ENTRY/e1#notes lost = "ancienne note"; restore → entry notes == "ancienne note"; recordAll on (state, restored) emits one op for that field
}
@Test fun stateRoundTripsThroughJson() { assertEquals(share, shareJson.decodeFromString<ShareState>(shareJson.encodeToString(share))) }
```

- [ ] **Step 2: Run, expect FAIL** — `cd /home/user/verify-core && gradle :core:test --tests 'fr.carnetsante.core.ShareLocalTest'` → unresolved `ShareTarget`.
- [ ] **Step 3: Implement** `ShareLocal.kt`. `clock(meta)` = `ShareClock(meta.device, meta.clock.takeIf { it.isNotEmpty() }?.let(Hlc::parse), now)`. `afterPush` = `current.copy(pending = current.pending.drop(before.pending.size), nextPacket = pushed.nextPacket)` (pending only grows by appending, see `ShareEngine.push`). `restore` goes through `ShareRows.of` / `ShareRows.into` for the conflict's row.
- [ ] **Step 4: Run, expect PASS**, then the whole `Share*` suite: `gradle :core:test --tests 'fr.carnetsante.core.Share*'`.
- [ ] **Step 5: Commit** `feat(partage): état local d'un profil partagé`.

### Task 2: WebDAV transport

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareDav.kt`, `app/src/main/java/fr/carnetsante/share/ShareWebDav.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/ShareInvite.kt` (its private `secureEnough` / `isLocalHost` move to `ShareDav.isSecureUrl`), `app/build.gradle.kts` (OkHttp, mockwebserver3)
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareDavTest.kt`, `app/src/test/java/fr/carnetsante/ShareWebDavTest.kt`

**Interfaces:**
- Consumes: `ShareTransport`, `ShareTarget.spaceRoot` (Task 1), `ShareEngine` (for the round-trip test).
- Produces:
  - `object ShareDav { fun isSecureUrl(url: String): Boolean; fun propfindBody(): String; fun children(multistatus: ByteArray, rootPath: String, prefix: String): List<String>; fun encodePath(path: String): String }`. `children` returns paths relative to the space root in exactly the form `ShareEngine` expects (`paquets/0123456789abcdef/`, `appareils/0123456789abcdef`), folders ending with `/`, the listed folder itself left out, hrefs outside the root ignored; unreadable XML or a DOCTYPE throws `IllegalArgumentException("Réponse du stockage illisible.")`.
  - `class ShareWebDav(target: ShareTarget, space: String, client: OkHttpClient = ShareWebDav.client()) : ShareTransport`; the constructor throws `IllegalArgumentException("L'adresse du partage doit commencer par https:// (sauf sur le réseau local).")` when `!ShareDav.isSecureUrl(root)`.

- [ ] **Step 1: Write the failing core tests** (`ShareDavTest`): `childrenAreRelativeToTheSpaceRoot` (a Nextcloud multistatus for `/remote.php/dav/files/a/Carnet/esp/paquets/` whose hrefs are absolute paths, one full URL and one percent-encoded, gives `listOf("paquets/0123456789abcdef/", "paquets/fedcba9876543210/")`), `filesHaveNoTrailingSlash` (`appareils/` listing gives `appareils/0123456789abcdef`), `doctypeIsRefused` (an XXE payload throws), `urlRule` (the cases of `ShareInviteTest` for https, `http://192.168.1.5`, `http://x.ts.net`, `http://example.org` → false), and `ShareInviteTest` still passes.
- [ ] **Step 2: Run, expect FAIL** — `gradle :core:test --tests 'fr.carnetsante.core.ShareDavTest'`.
- [ ] **Step 3: Implement `ShareDav`** with `DocumentBuilderFactory` namespace-aware, `disallow-doctype-decl` on, external entities off; `ShareInvite.decode` calls `ShareDav.isSecureUrl`.
- [ ] **Step 4: Run core tests, expect PASS** — `gradle :core:test --tests 'fr.carnetsante.core.ShareDavTest' --tests 'fr.carnetsante.core.ShareInviteTest'`.
- [ ] **Step 5: Write the failing app tests** (`ShareWebDavTest`, mockwebserver3 on `http://localhost`): `putWithoutOverwriteSendsIfNoneMatch` (request has `If-None-Match: *` and `Authorization: Basic …`), `existingSameBytesIsNoOp` (412 then GET with the same bytes → no throw), `existingOtherBytesThrows` (412 then other bytes → `IllegalStateException("Ce paquet existe déjà sur le stockage.")`), `missingParentCreatesFolders` (409 → `MKCOL` of root, `paquets/`, `paquets/<dev>/` with 201 or 405 → PUT retried once), `getMissingIsNull` (404), `truncatedBodyFails` (Content-Length 100, 10 bytes then disconnect → `IOException`), `listSendsPropfindDepthOne` (method `PROPFIND`, header `Depth: 1`, 207 parsed; 404 → empty), `unauthorizedSaysSo` (401 → `IOException("Le stockage refuse l'identifiant ou le mot de passe d'application.")`), `redirectIsNotFollowed` (302 → `IOException("Le stockage redirige vers une autre adresse : vérifiez l'adresse du partage.")`), `refusesPlainHttpToPublicHost`, and `engineRoundTripOverWebDav`: a `Dispatcher` acting as a tiny in-memory WebDAV server (PUT with If-None-Match, GET, PROPFIND depth 1, MKCOL), phone A `ShareEngine.start` + push of a record with a PDF, phone B `ShareEngine.join` gets the record and the PDF bytes.
- [ ] **Step 6: Implement `ShareWebDav`** with OkHttp: `client()` = `followRedirects(false)`, `followSslRedirects(false)`, connect/read/write timeouts 30 s; Basic auth when `user` is not empty; paths through `ShareDav.encodePath`; other codes → `IOException("Le stockage a répondu $code.")`; OkHttp's cleartext refusal (`UnknownServiceException`) → `IOException("L'adresse du partage doit commencer par https://.")`. No Android import in this file (so it can also be compiled in a scratch JVM module with only this file as source).
- [ ] **Step 7: Verify** — push and read CI `build` (`:app:testDebugUnitTest --tests 'fr.carnetsante.ShareWebDavTest'` must pass).
- [ ] **Step 8: Commit** `feat(partage): transport WebDAV`.

### Task 3: Health Connect republishes received revisions

Plan-1 finding: Health Connect ignores an upsert whose `clientRecordVersion` is not higher than the stored one, and a received revision can carry the same or a lower `Entry.version` than what this phone already published.

**Files:**
- Modify: `core/src/main/kotlin/fr/carnetsante/core/SyncPolicy.kt`, `app/src/main/java/fr/carnetsante/health/HealthMapper.kt`, `app/src/main/java/fr/carnetsante/health/HealthSync.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/SyncPolicyTest.kt` (create if absent), `app/src/test/java/fr/carnetsante/HealthMapperTest.kt`

**Interfaces:**
- Produces: `SyncPolicy.clientVersion(entry: Entry, nowMillis: Long): Long = maxOf(nowMillis, entry.version)`; `HealthMapper.toRecord(e: Entry, clientVersion: Long): Record`. `publishedVersion` keeps tracking `Entry.version` (unchanged).

- [ ] **Step 1: Failing tests** — `SyncPolicyTest.clientVersionAlwaysExceedsEarlierPublishes`: `clientVersion(entry(version = 3), 1_765_000_000_000) == 1_765_000_000_000` and is greater than any version published before (3); `HealthMapperTest.weightWriteKeepsUnitsTimeAndStableClientId` now calls `toRecord(entry, 1_765_000_000_000)` and asserts `metadata.clientRecordVersion == 1_765_000_000_000L`; the other `toRecord` calls pass a version.
- [ ] **Step 2: Run core test, expect FAIL** — `gradle :core:test --tests 'fr.carnetsante.core.SyncPolicyTest'`.
- [ ] **Step 3: Implement**; `HealthSync` publishes with `HealthMapper.toRecord(entry, SyncPolicy.clientVersion(entry, System.currentTimeMillis()))`.
- [ ] **Step 4: Run, expect PASS** (core locally; `HealthMapperTest` in CI `build`).
- [ ] **Step 5: Commit** `fix(partage): une révision reçue est toujours republiée dans Health Connect`.

### Task 4: `share` table and the write hook

**Files:**
- Modify: `app/src/main/java/fr/carnetsante/storage/VaultDatabase.kt`, `app/src/main/java/fr/carnetsante/storage/VaultRepository.kt`, `app/src/main/java/fr/carnetsante/DemoSettings.kt` (`DemoLimits.SHARE`)
- Create: `app/src/main/java/fr/carnetsante/share/VaultSharePort.kt`
- Test: `app/src/androidTest/java/fr/carnetsante/VaultShareTest.kt`

**Interfaces:**
- Consumes: `ShareState`, `ShareView`, `ShareVault`, `ShareLocal.recordAll` (Task 1).
- Produces:
  - `@Entity(tableName = "share") data class ShareRow(@PrimaryKey val profileId: String, val payload: String /* ShareState JSON */)`; DAO `shares()`, `upsertShares(rows)`, `deleteShares(ids)`; database `version = 3`, migration `ADD_SHARE` (2→3): ``CREATE TABLE IF NOT EXISTS `share` (`profileId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`profileId`))``.
  - `VaultDatabase.write(old: Snapshot, next: Snapshot, shareUpserts: List<ShareState>, shareDeletes: List<String>)` in one `withTransaction` (the existing two-argument `write` delegates with empty lists).
  - `VaultRepository`: shares loaded at `open()`; every existing write path (`update`, `import`, `addPdf`, `saveEntry`, `savePaper`) goes through one private `commit(old, next)` that runs `ShareLocal.recordAll` and writes rows and changed shares together; `val shareWrites: SharedFlow<String>` emits the profile id whose share gained pending ops; suspend methods `shareView(profileId): ShareView?`, `sharedProfiles(): List<String>`, `hasPiece(sha256): Boolean`, `readDocument(doc: Document): ByteArray`, `commitShare(baseState, baseMeta, state, pieces, share): Boolean`, `updateShare(profileId, update)`, `removeShare(profileId)`. In the demo (`demo = true`), `commitShare` throws `IllegalStateException(DemoLimits.SHARE)` and `recordAll` is never called.
  - `class VaultSharePort(repo: VaultRepository) : ShareVault` (each method `runBlocking` on the calling IO thread).

- [ ] **Step 1: Write the failing device tests** (`VaultShareTest`, temp vault folders like `VaultIntegrationTest`):
  - `writeOfASharedProfileRecordsItsOps`: `commitShare` a new share for profile `a`, then `update` adds a record to `a` → `shareView("a")!!.share.meta.pending` is not empty; a record added to profile `o` leaves it unchanged; `shareWrites` emitted `"a"` once.
  - `pendingOpsSurviveReopen`: close, reopen with the same key → same pending.
  - `commitShareIsCompareAndSet`: a `commitShare` with a stale `baseState` returns false and changes nothing.
  - `commitShareWritesPiecesAndSkipsTheHook`: pieces readable through `readDocument`; pending unchanged.
  - `receivedDocumentWithKnownHashGetsItsFile` (here at repo level): state with a new document whose hash an existing document has, no piece given → its file exists and decrypts.
  - `deletingTheSharedProfileRemovesTheShare`: `update` removing profile `a` → `shareView("a") == null`, no op.
  - `demoVaultRefusesShares`: demo repository → `commitShare` throws with `DemoLimits.SHARE`, `sharedProfiles()` empty.
  - `migrationFromVersion2KeepsTheVault`: a version-2 file (raw SQLCipher, the version-2 `CREATE` statements copied from the generated `VaultDatabase_Impl` of the previous commit, `PRAGMA user_version = 2`, one profile row) opens with `VaultDatabase.create`; the profile is read and `dao().shares()` is empty.
  - `writeInLargeSharedProfile`: profile `a` with 20 000 Health Connect entries, shared; one `update` editing one entry takes under 2 s and appends exactly the ops of that entry.
- [ ] **Step 2: Implement** the table, migration (`addMigrations(ADD_DIRECTORY, ADD_SHARE)`), `commit`, the share methods and `VaultSharePort`. Pieces are written with `writeDocument` before the transaction; missing document files are filled by re-encrypting the bytes of a same-hash document; `cleanOrphans` after the write.
- [ ] **Step 3: Verify** — push; CI `build` compiles and lints, CI `device` runs `VaultShareTest` green.
- [ ] **Step 4: Commit** `feat(partage): table des partages et enregistrement des opérations à chaque écriture`.

### Task 5: Sync runner in `core`

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareRunner.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/ShareEngine.kt` (`start` gains `space: String = newId()`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareRunnerTest.kt` (uses `MemoryTransport` from `ShareEngineTest.kt` and a test `MemoryVault : ShareVault` with hooks)

**Interfaces:**
- Consumes: everything of Task 1, `ShareEngine.push/pull/start/join/checkpoint`, `ShareInvite`.
- Produces: `class ShareRunner(vault: ShareVault, transportFor: (ShareTarget, String) -> ShareTransport, now: () -> Long = System::currentTimeMillis)`, every public method under one `ReentrantLock`:
  - `fun sync(profileId: String): ShareStatus` — push (stored with `ShareLocal.afterPush` through `updateShare`), pull and `commit` (retried up to 3 times when the compare-and-set fails, then the error « Le carnet a changé pendant la synchronisation, nouvel essai plus tard. »), push again when the merge added ops of this phone, read unknown device names from `appareils/` into `meta.devices`, publish this phone's name once, checkpoint when `ShareLocal.checkpointDue`, set `clockAhead`. Never throws: an exception's French message goes to `status.error` (stored), the vault and meta stay as they were; success clears `error` and sets `lastSync`.
  - `fun create(profileId: String, target: ShareTarget, deviceName: String): ShareState` — random 32-byte key, `ShareEngine.start` with a fresh space, `meta.devices` holding this phone's name, own name published, stored with `commit(state, null, state, emptyMap(), share)`.
  - `fun join(invite: ShareInvite, deviceName: String): ShareState` — device id `Crypto.randomBytes(8)` as hex; refuses a profile id already in the vault with `IllegalArgumentException("Ce profil est déjà sur ce téléphone.")`; `ShareEngine.join`, target `ShareTarget(invite.transport, invite.url, invite.user, invite.secret)`, own name added to `meta.devices` and published, then `commit`.
  - `fun rename(profileId: String, deviceName: String)`, `fun leave(profileId: String)` (only `vault.removeShare`).

- [ ] **Step 1: Write the failing tests**: `createThenJoinBringsTheProfileAndNames` (B gets A's records and PDF, and after one `sync` each, `meta.devices` on both phones holds both names), `writeDuringPushIsNotLost` (the transport writes to the vault while A's packet is being put → stored pending holds only the new op, `nextPacket == 2`), `writeDuringPullIsNotLost` (vault write during `list` → both the local record and the received one are in the vault, the local op is pending), `failedPullKeepsVaultAndRecordsError` (`get` throws `IOException("Réseau indisponible.")` → same state instance, `status.error == "Réseau indisponible."`, `lastSync` unchanged; next good sync clears it), `leaveSendsNothing` (store files identical before and after, profile still in the vault), `joinRefusesAProfileAlreadyHere`, `checkpointIsRewrittenWhenDue` (`lastCheckpoint` 8 days old and one packet sent → `instantane` bytes change, `status.checkpointPacket` updated).
- [ ] **Step 2: Run, expect FAIL** — `gradle :core:test --tests 'fr.carnetsante.core.ShareRunnerTest'`.
- [ ] **Step 3: Implement** `ShareRunner` and the `space` parameter of `ShareEngine.start`.
- [ ] **Step 4: Run, expect PASS**, then `gradle :core:test --tests 'fr.carnetsante.core.Share*'`.
- [ ] **Step 5: Commit** `feat(partage): exécution d'une synchronisation`.

### Task 6: Scheduling in the unlocked session

No WorkManager: the vault key needs the user's authentication, the repository lives in the unlocked `CarnetViewModel` session and the vault locks at most 15 minutes after leaving the app, while WorkManager's shortest period is 15 minutes. Sync runs in the session's coroutine scope only.

**Files:**
- Create: `app/src/main/java/fr/carnetsante/share/ShareSync.kt`
- Modify: `app/src/main/java/fr/carnetsante/CarnetViewModel.kt`, `app/build.gradle.kts` (kotlinx-coroutines-test)
- Test: `app/src/test/java/fr/carnetsante/ShareSyncTest.kt`, `app/src/androidTest/java/fr/carnetsante/ShareSyncDeviceTest.kt`

**Interfaces:**
- Consumes: `ShareRunner` (Task 5), `VaultSharePort`, `VaultRepository.shareWrites` (Task 4), `ShareWebDav` (Task 2).
- Produces:
  - `class ShareSync(scope: CoroutineScope, profiles: suspend () -> List<String>, run: suspend (String) -> ShareStatus, writes: Flow<String>, period: Duration = 5.minutes, debounce: Duration = 10.seconds)` with `fun start()`, `suspend fun syncNow(profileId: String): ShareStatus`, `val status: StateFlow<Map<String, ShareStatus>>`; runs never overlap (they go through the runner's lock), `run` is called on `Dispatchers.IO`.
  - `CarnetViewModel`: builds the runner at unlock when `!demo` with `transportFor = { target, space -> if (target.transport == "webdav") ShareWebDav(target, space) else throw IllegalArgumentException("Ce type de partage n'est pas encore pris en charge.") }`, starts `ShareSync`, cancels it at `lock()` and on `switchVault`; methods `createShare(profileId, target, deviceName)`, `joinShare(invite, deviceName)`, `leaveShare(profileId)`, `syncShareNow(profileId)`, `renameShareDevice(profileId, name)`, `restoreConflict(profileId, conflict)` (through `repo.update` + `ShareLocal.restore`, so it is sent), `dismissConflict(profileId, conflict)`; `UiState.shares: Map<String, ShareStatus>` and `UiState.invite: ShareInvite?`. `scannedQr` sends a text starting with `carnetsante-partage:` to `ShareInvite.decode` and sets `invite` (French error message otherwise); in the demo every one of these says `DemoLimits.SHARE` and does nothing.

- [ ] **Step 1: Failing JVM tests** (`ShareSyncTest`, `runTest` virtual time): `syncsAllSharesAtStart`, `pullsEveryPeriod` (3 runs per profile after 10 virtual minutes), `writesAreDebounced` (three writes 2 s apart → one run 10 s after the last), `cancelledScopeStopsEverything` (no run after cancel).
- [ ] **Step 2: Failing device test** (`ShareSyncDeviceTest`, two `VaultRepository` in temp folders, an in-memory `ShareTransport` defined in the test file): `twoPhonesExchangeARecordAndItsPdf` (A `create`, B `join` from `share.invite(name).encode()` decoded, A saves a record with a PDF, `sync` A then B → B's record and PDF bytes equal A's), `receivedDocumentWithKnownHashGetsItsFile` (B already holds the same PDF in another document).
- [ ] **Step 3: Implement** `ShareSync` and the ViewModel wiring.
- [ ] **Step 4: Verify** — push; CI `build` (`ShareSyncTest`) and `device` (`ShareSyncDeviceTest`) green.
- [ ] **Step 5: Commit** `feat(partage): synchronisation pendant que le carnet est ouvert`.

### Task 7: Network permission and privacy texts

**Files:**
- Modify: `app/src/main/AndroidManifest.xml`, `README.md`, `PRIVACY.md`, `app/src/main/java/fr/carnetsante/PrivacyActivity.kt` (the Confidentialité screen, not a mockup board), `docs/DEVICE-VALIDATION.md`

- [ ] **Step 1:** Add `<uses-permission android:name="android.permission.INTERNET" />` with the comment `<!-- Profile sharing only: reaches the storage the user chose; off until a profile is shared. -->`; keep `android:usesCleartextTraffic="false"`.
- [ ] **Step 2:** Rewrite every claim that the app has no network access: README (tagline, « Vos données restent chez vous » with a « Partage d'un profil » paragraph, the SMART Health Link line), PRIVACY.md (« En résumé », « Permissions demandées », the SMART Health Card signature sentence, a new section « Partage d'un profil » saying what is sent, where, encrypted end to end, the key passed by QR code in person, the app password kept in the vault, leaving keeps the local copy), and the two `PrivacyActivity` texts. Fixed wording, in each of the three: « Aucun serveur du développeur : le réseau ne sert qu'à joindre le stockage que vous choisissez. La synchronisation est désactivée par défaut. »
- [ ] **Step 3:** Add to `docs/DEVICE-VALIDATION.md` the next numbered scenarios: two phones and a Nextcloud account (app password) — share, join by QR code, edit on both, conflict, airplane mode then return, wrong password, leave; demo mode never shows a network request.
- [ ] **Step 4: Verify** — `grep -rn "pas accès à Internet\|ne demande pas l'accès à Internet\|ne se connecte pas à Internet" README.md PRIVACY.md app/src/main/java/fr/carnetsante/PrivacyActivity.kt` prints nothing; CI `build` (lint) green.
- [ ] **Step 5: Commit** `docs(partage): permission réseau et textes de confidentialité`.

### Task 8: Sharing pages (UI — after mockup validation)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/ShareScreens.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/SettingsScreen.kt`, `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt`, `app/src/main/java/fr/carnetsante/ui/QrScreens.kt` (scanner reused for PartageRejoindre)
- Test: `app/src/androidTest/java/fr/carnetsante/ShareScreensTest.kt`

**Interfaces:**
- Consumes: the ViewModel methods and `UiState.shares` / `UiState.invite` of Task 6, `QrCodes.encode(text)`, `QrScannerDialog`, `ShareDav.isSecureUrl`.

- [ ] **Step 1:** Follow mockup board **Reglages** (row « Partage du profil ») and boards **Partage**, **PartageStockage** (URL, identifiant, mot de passe d'application, nom de ce téléphone; the button stays disabled until `ShareDav.isSecureUrl(url)` and the URL starts with `https://`), **PartageInvitation** (the QR code from `QrCodes.encode(share.invite(profile.name).encode())`, shown on screen only, never saved or sent), **PartageRejoindre** (scanner, then the invitation summary and the device name), **PartageActif** (status from `ShareStatus`: last sync, error, clock warning, « Synchroniser maintenant », device name, « Quitter le partage » with the board's confirmation). Copy, icons and layout exactly as on the boards.
- [ ] **Step 2: Tests** (`ShareScreensTest`): `storageFormNeedsHttps` (button disabled for `http://example.org`, enabled for `https://nc.example/dav`), `invitationShowsAQrCode`, `leaveAsksForConfirmation`, `demoShowsTheDemoLimit`.
- [ ] **Step 3: Verify** — push; CI `build` and `device` green; the PR cites the boards.
- [ ] **Step 4: Commit** `feat(partage): écrans de partage d'un profil`.

### Task 9: Conflicts, shared marks and double-dose alert (UI — after mockup validation)

**Files:**
- Modify: `app/src/main/java/fr/carnetsante/ui/ShareScreens.kt` (PartageConflits), `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt` (`EntryDetails` banner, profile menu), `app/src/main/java/fr/carnetsante/ui/IntakeViews.kt` (`IntakeForm`), `app/src/main/java/fr/carnetsante/ui/QrScreens.kt` (QrApercu notice), `app/src/main/java/fr/carnetsante/CarnetViewModel.kt` (`intakeWarning`)
- Test: `app/src/androidTest/java/fr/carnetsante/IntakeFormTest.kt`, `app/src/androidTest/java/fr/carnetsante/ShareScreensTest.kt`

**Interfaces:**
- Consumes: `ShareMeta.conflicts`, `restoreConflict` / `dismissConflict` (Task 6), `ShareAlerts.intakeByOtherNear(state, meta, intake)`.
- Produces: `CarnetViewModel.intakeWarning(input: ClinicalInput, priorId: String?): String?` (builds the intake entry, returns the board's sentence with the other phone's name and time, or null); `IntakeForm(..., warning: (ClinicalInput) -> String? = { null })`.

- [ ] **Step 1:** Follow mockup board **PartageConflits** (list of `meta.conflicts`, « Rétablir » through `restoreConflict` for `!restored`, « Ignorer » through `dismissConflict`), the conflict banner of the record detail as drawn on the `partage` page (shown when `meta.conflicts` has the entry's row), the shared icon of board **MenuProfil**, the double-dose alert of board **SaisiePrise**, and the new notice text of board **QrApercu** (the app now has network access: the sentence no longer says it never connects).
- [ ] **Step 2: Tests**: `IntakeFormTest.doubleDoseAlertShowsOtherPhoneName` (a `warning` returning the text → it is displayed before saving, saving still allowed), `ShareScreensTest.restoringAConflictSendsIt` (restore → the field holds the lost value and the conflict leaves the list).
- [ ] **Step 3: Verify** — push; CI `build` and `device` green; the PR cites the boards.
- [ ] **Step 4: Commit** `feat(partage): conflits, profil partagé et alerte de double prise`.

## After this plan

- **Storage Access Framework (« dossier ») transport** and the **`carnet-sync` server** (plan 3) are adapters of `ShareTransport`; `transportFor` refuses them until then.
- Plain `http://` on the local network stays refused on the phone (cleartext off); allowing it needs a network security config decision.
- A wall clock set backwards can still make Health Connect ignore one republish (`clientVersion` uses the current time); acceptable until seen.
