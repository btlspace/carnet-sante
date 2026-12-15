# Profile sync in the app (wiring) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Plug the merged `core` sync engine into the Android app: every vault write of a shared profile records its ops in the same SQLCipher transaction, a WebDAV adapter carries the encrypted files, a runner pushes and pulls while the vault is unlocked, and the user can share, join, follow and leave a shared profile from the screens of the mockup page `partage`.

**Architecture:** Each shared profile has one row in a new Room table `share` of the vault (`ShareState`: `ShareMeta`, space key, storage target, status). `VaultRepository` runs `ShareDiff.record` on every write and stores the new metas in the same transaction, so no screen knows about sync. A blocking `ShareRunner` in `core` drives `ShareEngine` against a `ShareVault` port (implemented over `VaultRepository`) with compare-and-set commits and one lock; the app's `ShareSync` only schedules it (on unlock, every 5 minutes, 10 s after a write, on « Synchroniser maintenant ») inside the unlocked session. The WebDAV adapter is OkHttp in the app; its XML and URL logic is pure `core` code. UI tasks come last and follow the mockup boards. Storage access has two modes: **turnkey** (default) — the sharing phone signs in to Nextcloud with Login Flow v2, keeps the app password in its `share` row, creates the share folder and a password-protected public link, and the invitation carries only that link; **advanced** — each person types their own WebDAV access and the invitation carries only the key. The Nextcloud JSON and URL rules are pure `core` code (`ShareNextcloud`); the HTTP calls are a thin OkHttp class in the app (`ShareNextcloudClient`).

**Tech Stack:** Kotlin 2.x, Room 2.8.5 + SQLCipher (existing), OkHttp 5.5.1 (new, Maven Central), mockwebserver3 5.5.1 and kotlinx-coroutines-test 1.11.0 (tests only), ZXing + CameraX QR code (existing), Jetpack Compose (existing), JUnit 4.

**Amendment (2026-12-16, ledger Ruling R3):** maintainer decision — the QR code never carries the owner's own WebDAV credentials. Tasks 1–3 are done as first written; Tasks 4b and 4c are new and change code of Task 1 (`ShareTarget`, `ShareState.invite`), of `ShareInvite` and of Task 2 (`ShareWebDav`); Tasks 4, 5, 6, 7 and 8 are updated. Numbering of the other tasks is unchanged.

**Spec:** `docs/superpowers/specs/2026-12-15-synchro-profil-design.md` (read it first; section « Partage » holds the access modes), and plan 1 `docs/superpowers/plans/2026-12-15-synchro-moteur.md` (« After this plan »). Engine API: `core/src/main/kotlin/fr/carnetsante/core/Share*.kt`.

## Global Constraints

- **Mockup first (AGENTS.md).** Tasks 8 and 9 change the interface: they start only once the mockup page `partage` (boards Partage, PartageStockage, PartageInvitation, PartageRejoindre, PartageActif, PartageConflits, and the edits of Reglages, MenuProfil, SaisiePrise, QrApercu and the record detail) is validated by the maintainer. Every visible text, icon and layout comes from the board; where this plan and the board differ, the board wins. Tasks 1–7 (with 4b and 4c) change no screen. Boards PartageStockage (« Se connecter à Nextcloud », waiting state with « Annuler », « Configuration avancée ») and PartageRejoindre (key-only invitation asks for one's own access, « Configuration avancée ») are redrawn for the amendment before Task 8 starts.
- Code, identifiers and KDoc in English; user-visible messages in French.
- No change to `Snapshot`, `Entry`, `Profile`, `Document`, `Dossier`, `DirectoryItem` or their serialization. Sync state lives only in the `share` table; backups (`.csbk`), exports and restores never contain it (a restored vault has no share: rejoin with a new invitation).
- App sync code lives in package `fr.carnetsante.share` (`app/src/main/java/fr/carnetsante/share/`); pure logic the app needs lives in `core` (`fr.carnetsante.core`, files `Share*.kt`) so it is tested on the JVM.
- New dependencies, exactly: `implementation("com.squareup.okhttp3:okhttp:5.5.1")` in `app`; `testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")` and `testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")` in `app`. Nothing new in `core`. No WorkManager (see Task 6).
- **Never the owner's personal credentials in a QR code** (maintainer decision 2026-12-16, spec « Partage »). `ShareInvite` has no user or password field of a WebDAV account: a turnkey invitation carries only the Nextcloud public link and the link's password, an advanced one only key, space, profile id and name. The app password from Login Flow lives only in the owner's `share` row (encrypted vault) and, while sharing is being set up, in a private `CarnetViewModel` field: never in `UiState`, a log, an exception message, `toString()`, a QR code, a backup or an export.
- **Nextcloud public link access (verified rule).** WebDAV root `{server}/public.php/dav/files/{token}/` (Nextcloud 29 or later); a password-protected link needs `Authorization: Basic` with user `anonymous` and the link password; non-GET requests (PROPFIND, PUT, MKCOL) also need `X-Requested-With: XMLHttpRequest`, else Nextcloud answers 401 — the transport sends it on every request in link mode. Source: https://docs.nextcloud.com/server/stable/developer_manual/client_apis/WebDAV/basic.html (section on public shares; the server 32 page adds « available since Nextcloud 29 »).
- **Login Flow v2** (https://docs.nextcloud.com/server/stable/developer_manual/client_apis/LoginFlow/index.html): `POST {server}/index.php/login/v2` gives `login` (opened in the browser) and `poll.endpoint` + `poll.token`; `POST` the endpoint with form `token=…` answers 404 until the user grants access, then 200 once with `server`, `loginName`, `appPassword`. The app polls every 2 s and stops after 20 minutes (the token's validity), on « Annuler », at `lock()` and on `switchVault`. `login`, `poll.endpoint` and the returned `server` must be on the host the user typed, else refused.
- **Public link created by the app** (OCS Share API, https://docs.nextcloud.com/server/stable/developer_manual/client_apis/OCS/ocs-share-api.html): `POST {server}/ocs/v2.php/apps/files_sharing/api/v1/shares?format=json`, headers `OCS-APIRequest: true` and `Accept: application/json`, form `path=/Carnet santé/{space}`, `shareType=3`, `permissions=15` (read, update, create, delete — never share, never 31), `password` = a fresh random 24-character password; a link answered with fewer than these permissions is refused. Revocation is deleting the link in Nextcloud.
- Network: the app only reaches the address the user typed or scanned (and, for turnkey sharing, the Nextcloud server the user typed; its login page opens in the user's browser); no developer server; sync is off by default (no `share` row means no request). `android:usesCleartextTraffic="false"` stays: only `https://` works on the phone, even though `ShareInvite` accepts `http://` on the local network.
- Demo mode (mockup rule 29) never syncs: the demo `VaultRepository` refuses any share, and the runner never starts in the demo. Message: `DemoLimits.SHARE = "En démo, le partage est désactivé : ces données fictives ne quittent pas l'application."`
- Leaving a share deletes only the local `share` row: the profile stays on the phone and nothing is written to the store.
- Space root on the store: `ShareTarget.url` without trailing `/`, then `/{space}/`. Device names: file `appareils/{device}` (UTF-8, at most 60 chars) sealed with AAD `share/v1/{space}/appareil/{device}`.
- Blocking functions in `core`; the app calls them on `Dispatchers.IO`.
- Verification: Google Maven is unreachable from the cloud session. `core` tests run in the scratch harness: `cd /home/user/verify-core && gradle :core:test --tests 'fr.carnetsante.core.<TestClass>'`. App code (`:app:testDebugUnitTest`, `:app:lintDebug`, `connectedDebugAndroidTest`) is verified by pushing the branch and reading the GitHub CI jobs `build` and `device`; the PR says so in « Vérifications ».
- Changes to `app/build.gradle.kts` and `AndroidManifest.xml` are listed in the PR's « Risques et points d'attention » (AGENTS.md, build chain security).
- Commit after each task: `feat(partage): …` (`docs(partage): …` for Task 7, `fix(partage): …` for Task 3; Tasks 4b and 4c are `feat`), ending with the attribution lines given by the controller.

## Review Focus

1. **A local write while a sync is in flight** (the user saves a dose while a pull or push waits on the network): neither the local op nor the received ops are lost. Pinned by `ShareLocalTest.afterPushKeepsOpsAddedDuringThePush` (Task 1), `ShareRunnerTest.writeDuringPushIsNotLost` and `ShareRunnerTest.writeDuringPullIsNotLost` (Task 5).
2. **A bad network answer** (no network, wrong app password, captive portal, body cut short, redirect): nothing is applied, the status carries a French message, the next sync retries. Pinned by `ShareWebDavTest.truncatedBodyFails`, `unauthorizedSaysSo`, `redirectIsNotFollowed` (Task 2) and `ShareRunnerTest.failedPullKeepsVaultAndRecordsError` (Task 5).
3. **A received document whose PDF this phone already has under another document id** (same hash: the pull does not download it): the new document still has its encrypted file and opens. Pinned by `ShareSyncDeviceTest.receivedDocumentWithKnownHashGetsItsFile` (Task 6).
4. **Demo mode**: no share row, no request, whatever the path (scanned invitation, Réglages). Pinned by `VaultShareTest.demoVaultRefusesShares` (Task 4).
5. **A large shared profile** (20 000 Health Connect entries): one ordinary write still stores its ops atomically and stays fast; ops survive closing and reopening the vault. Pinned by `VaultShareTest.writeInLargeSharedProfile` and `pendingOpsSurviveReopen` (Task 4).
6. **The owner's personal credentials never reach a QR code**: neither the login name nor the app password of a turnkey owner, nor the typed login and password of an advanced share; a version-1 invitation (which carried credentials) is refused. Pinned by `ShareLocalTest.inviteNeverCarriesTheOwnersCredentials`, `ShareInviteTest.versionOneInviteIsRefused` (Task 4b), `ShareNextcloudTest.loginResultHidesItsPassword` (Task 4b).
7. **Login Flow polling ends**: after 20 minutes, on « Annuler » and on lock, with no poll after the end; a login or poll URL on another host is refused before any poll. Pinned by `ShareNextcloudClientTest.loginTimesOut`, `loginCancelStopsPolling`, `loginOnOtherHostIsRefused` (Task 4c).
8. **Public link permissions**: the link is created with `shareType=3`, `permissions=15` and a password, and a link Nextcloud answers with less than 15 is refused (no half-working share); the joiner reaches only the space folder. Pinned by `ShareNextcloudClientTest.createLinkSendsPermissionsAndPassword`, `linkWithoutWriteIsRefused` (Task 4c) and `ShareNextcloudTest.shareErrorsAreFrench` (Task 4b).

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
  - `@Entity(tableName = "share") data class ShareRow(@PrimaryKey val profileId: String, val payload: String /* ShareState JSON */)`; the payload's `ShareTarget` carries the transport config of Task 4b (`access` own/owner/link, `url`, `user`, `secret` — the owner's app password, the typed password or the public link's password —, `server`, `link`, `linkId`), so the table needs no other column; DAO `shares()`, `upsertShares(rows)`, `deleteShares(ids)`; database `version = 3`, migration `ADD_SHARE` (2→3): ``CREATE TABLE IF NOT EXISTS `share` (`profileId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`profileId`))``.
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

### Task 4b: Access modes and key-only invitations in `core`

Maintainer decision 2026-12-16 (spec « Partage »). Changes code of Task 1 and `ShareInvite`; nothing is stored yet (Task 4's table holds whatever `ShareState` serializes), so no stored data needs migrating.

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareNextcloud.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/ShareLocal.kt` (`ShareTarget`, `ShareLink`, `ShareAccess`, `ShareState.invite`), `core/src/main/kotlin/fr/carnetsante/core/ShareInvite.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareNextcloudTest.kt`, `core/src/test/kotlin/fr/carnetsante/core/ShareInviteTest.kt`, `core/src/test/kotlin/fr/carnetsante/core/ShareLocalTest.kt` (its invite test)

**Interfaces:**
- Consumes: `ShareTarget`, `ShareState` (Task 1), `ShareDav.isSecureUrl/encodePath` (Task 2), `Crypto.randomBytes`, `shareJson`.
- Produces:
  - `@Serializable data class ShareLink(val url: String, val password: String)` — a Nextcloud public link: its WebDAV root `{server}/public.php/dav/files/{token}/` and its password. `toString()` hides `password`.
  - `object ShareAccess { const val OWN = "own"; const val OWNER = "owner"; const val LINK = "link" }`.
  - `@Serializable data class ShareTarget(val transport: String, val url: String, val user: String = "", val secret: String = "", val access: String = ShareAccess.OWN, val server: String = "", val link: ShareLink? = null, val linkId: String = "")`, `toString()` hiding `secret` and `link`:
    - `OWN` (« Configuration avancée »): `url` = the WebDAV folder that holds the space folder, `user` / `secret` typed by the user.
    - `OWNER` (turnkey, sharing phone): `url` = `ShareNextcloud.davFolder(server, loginName)`, `user` = login name, `secret` = Login Flow app password, `server` = Nextcloud base URL, `link` = the public link this phone created, `linkId` = its OCS share id.
    - `LINK` (turnkey, joined phone): `url` = the link's WebDAV root (it IS the space folder), `user = "anonymous"`, `secret` = link password.
    - `spaceRoot(space)`: `LINK` → `url.trimEnd('/') + "/"`; otherwise unchanged (`{url}/{space}/`).
    - `fun publicLink(): ShareLink?` = `OWNER` → `link`; `LINK` → `ShareLink(url, secret)`; `OWN` → null.
  - `ShareState.invite(profileName)` = `ShareInvite(target.transport, meta.space, meta.profileId, key, profileName, target.publicLink())`: never `target.user`, never an `OWN` or `OWNER` secret.
  - `@Serializable data class ShareInvite(val transport: String, val space: String, val profileId: String, val key: String, val profileName: String, val link: ShareLink? = null)` (fields `url`, `user`, `secret` removed); `fun hasAccess(): Boolean = link != null`. `encode()` uses prefix `carnetsante-partage:2:`. `decode`: prefix `carnetsante-partage:1:` → `IllegalArgumentException("Cette invitation vient d'une version précédente de Carnet Santé : demandez-en une nouvelle.")` (version 1 carried credentials and was never released); other prefixes → the existing « n'est pas une invitation » message; existing checks on space, profile id, key and transport kept; when `link != null`, `ShareNextcloud.isPublicRoot(link.url)` and a non-blank password are required, else `IllegalArgumentException("Le lien de l'invitation est invalide.")`; `link == null` (key-only) is valid.
  - `object ShareNextcloud` (pure, blocking-free):
    - `const val FOLDER = "Carnet santé"`, `const val PERMISSIONS = 15`, `const val LOGIN_TIMEOUT_MS = 1_200_000L`, `const val POLL_INTERVAL_MS = 2_000L`.
    - `fun server(input: String): String` — trims, adds `https://` when there is no scheme, cuts `/index.php` and what follows, drops the trailing `/`; refuses a query, a fragment or `!ShareDav.isSecureUrl` with `IllegalArgumentException("Adresse Nextcloud invalide : elle doit commencer par https://.")`.
    - `fun loginStartUrl(server: String): String` = `"$server/index.php/login/v2"`.
    - `data class LoginStart(val login: String, val endpoint: String, val token: String)`; `fun parseLoginStart(body: ByteArray, server: String): LoginStart` — JSON `{"poll":{"token","endpoint"},"login"}`; missing field or bad JSON → `IllegalArgumentException("Réponse de Nextcloud illisible.")`; `login` or `endpoint` not a secure URL on the host and port of `server` → `IllegalArgumentException("Nextcloud renvoie vers une autre adresse : vérifiez l'adresse du serveur.")`.
    - `data class LoginResult(val server: String, val loginName: String, val appPassword: String)` with `toString()` hiding `appPassword`; `fun parseLoginResult(body: ByteArray, server: String): LoginResult` — fields `server`, `loginName`, `appPassword` (all non-blank); `server` normalized by `server()` and on the asked host, else the « autre adresse » message.
    - `fun davFolder(server: String, loginName: String): String` = `"$server/remote.php/dav/files/" + ShareDav.encodePath(loginName) + "/" + ShareDav.encodePath(FOLDER)`; a login name holding `/` → `IllegalArgumentException("Réponse de Nextcloud illisible.")`.
    - `fun sharesUrl(server: String): String` = `"$server/ocs/v2.php/apps/files_sharing/api/v1/shares?format=json"`; `fun shareForm(space: String, password: String): List<Pair<String, String>>` = `path=/Carnet santé/{space}`, `shareType=3`, `permissions=15`, `password`.
    - `data class LinkShare(val id: String, val token: String, val permissions: Int)`; `fun parseShare(body: ByteArray): LinkShare` — OCS JSON `ocs.meta.statuscode` 100 (v1) or 200 (v2) is success; `ocs.data.id` (number or string), `ocs.data.token` (`[A-Za-z0-9]+`), `ocs.data.permissions`. Errors: statuscode 403 → `IOException("Nextcloud refuse de créer le lien public : l'administrateur limite peut-être les liens publics ou leur mot de passe.")`; 404 → `IOException("Le dossier du partage est introuvable sur Nextcloud.")`; other → `IOException("Nextcloud a répondu $code.")`; `permissions and 15 != 15` → `IOException("Nextcloud n'a pas accordé l'écriture au lien public : l'administrateur limite peut-être les liens publics.")`; unreadable → `IllegalArgumentException("Réponse de Nextcloud illisible.")`.
    - `fun publicRoot(server: String, token: String): String` = `"$server/public.php/dav/files/$token/"`; `fun isPublicRoot(url: String): Boolean` — `ShareDav.isSecureUrl(url)`, no query or fragment, path ends with `/public.php/dav/files/{token}/` (or without the last `/`), token `[A-Za-z0-9]+`.
    - `fun linkPassword(random: (Int) -> ByteArray = Crypto::randomBytes): String` — 24 characters from `ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789-_.!` by rejection sampling (no modulo bias), redrawn until it holds an upper-case letter, a lower-case letter, a digit and a symbol (Nextcloud password policies with character classes accept it).
    - `fun ownerTarget(login: LoginResult, share: LinkShare, password: String): ShareTarget` = access `OWNER`, transport `"webdav"`, `url = davFolder(login.server, login.loginName)`, `user = login.loginName`, `secret = login.appPassword`, `server = login.server`, `link = ShareLink(publicRoot(login.server, share.token), password)`, `linkId = share.id`.
    - `fun linkTarget(transport: String, link: ShareLink): ShareTarget` = access `LINK`, `url = link.url`, `user = "anonymous"`, `secret = link.password`.

- [ ] **Step 1: Write the failing tests**
  - `ShareNextcloudTest`: `serverAddressIsNormalized` (`"cloud.example.org"` → `"https://cloud.example.org"`; `"https://cloud.example.org/nextcloud/index.php/apps/files/"` → `"https://cloud.example.org/nextcloud"`; `"http://cloud.example.org"` refused), `loginStartIsParsed` (the documented JSON with escaped slashes `"https:\/\/cloud.example.org\/login\/v2\/poll"`), `loginOnOtherHostIsRefused` (endpoint `https://evil.example/login/v2/poll` → the « autre adresse » message), `loginResultHidesItsPassword` (`"app-password-xyz" !in result.toString()`, same for `ShareTarget` and `ShareLink`), `davFolderIsEncoded` (`davFolder("https://cloud.example.org", "léa@example.org") == "https://cloud.example.org/remote.php/dav/files/l%C3%A9a%40example.org/Carnet%20sant%C3%A9"`), `shareFormIsAWritablePasswordLink` (exactly `path=/Carnet santé/esp1`, `shareType=3`, `permissions=15`, `password=…`), `shareIsParsed` (v2 `{"ocs":{"meta":{"status":"ok","statuscode":200,"message":"OK"},"data":{"id":42,"token":"aB3dE5fG7hJ9kL1","permissions":15}}}` and the v1 form with statuscode 100 and `"id":"42"`), `shareErrorsAreFrench` (403, 404, permissions 1, bad token `"a/b"`), `publicRootRule` (true for `publicRoot(...)`; false for a `remote.php` URL, a token with `/`, a public host over `http://`, a query), `linkPasswordHasEveryClass` (1 000 draws: length 24, alphabet only, every class present).
  - `ShareInviteTest` (rewritten for the new shape): `turnkeyInviteRoundTrip`, `keyOnlyInviteRoundTrip` (`link == null`, `hasAccess()` false), `versionOneInviteIsRefused`, `badLinkIsRefused` (`remote.php` URL, blank password, `http://` public host), `plainHttpLinkOnlyOnLocalNetwork` (`http://192.168.1.20/public.php/dav/files/abc/` accepted, `http://nas.example.org/public.php/dav/files/abc/` refused), and the existing profile, foreign QR, short key and unknown transport cases.
  - `ShareLocalTest`: `inviteNeverCarriesTheOwnersCredentials` (an `OWNER` target with `user = "lea"`, `secret = "app-password-xyz"` and a link → the base64-decoded JSON of `invite("Sam").encode()` contains neither `"lea"` nor `"app-password-xyz"` and contains the link password; an `OWN` target with `user = "lea"`, `secret = "pw-typed"` → `link == null` and neither string appears), `linkSpaceRootIsTheLinkItself` (`linkTarget("webdav", ShareLink("https://nc.example/public.php/dav/files/tok", "p")).spaceRoot("esp1") == "https://nc.example/public.php/dav/files/tok/"`), `joinedPhoneInvitesWithTheSameLink` (`LINK` target → `publicLink()` equals the link), and the existing invite test adapted.
- [ ] **Step 2: Run, expect FAIL** — `cd /home/user/verify-core && gradle :core:test --tests 'fr.carnetsante.core.ShareNextcloudTest' --tests 'fr.carnetsante.core.ShareInviteTest' --tests 'fr.carnetsante.core.ShareLocalTest'` → unresolved `ShareNextcloud`, `ShareLink`.
- [ ] **Step 3: Implement** `ShareNextcloud.kt` (JSON through `shareJson.parseToJsonElement`), the new `ShareTarget` fields and `ShareInvite` v2.
- [ ] **Step 4: Run, expect PASS**, then `gradle :core:test --tests 'fr.carnetsante.core.Share*'`.
- [ ] **Step 5: Commit** `feat(partage): accès clé en main et invitation sans identifiants`.

### Task 4c: Nextcloud turnkey client and public link transport in the app

**Files:**
- Create: `app/src/main/java/fr/carnetsante/share/ShareNextcloudClient.kt`
- Modify: `app/src/main/java/fr/carnetsante/share/ShareWebDav.kt` (link mode)
- Test: `app/src/test/java/fr/carnetsante/ShareNextcloudClientTest.kt`, `app/src/test/java/fr/carnetsante/ShareWebDavTest.kt`

**Interfaces:**
- Consumes: `ShareNextcloud`, `ShareTarget`, `ShareAccess`, `ShareLink` (Task 4b), `ShareWebDav.client()` (Task 2), `ShareEngine` (round trip).
- Produces:
  - `class ShareNextcloudClient(private val client: OkHttpClient = ShareWebDav.client())` — blocking, no Android import (same rule as `ShareWebDav`), redirects never followed:
    - `fun startLogin(server: String): ShareNextcloud.LoginStart` — `POST loginStartUrl(server)` with an empty body and `User-Agent: Carnet Santé (Android)` (Nextcloud names the app password after it); non-200 → `IOException("Nextcloud a répondu $code : vérifiez l'adresse du serveur.")`.
    - `fun pollLogin(start: ShareNextcloud.LoginStart, server: String): ShareNextcloud.LoginResult?` — `POST start.endpoint` with form `token=…`; 404 → null; 200 → `parseLoginResult`; other → `IOException("Nextcloud a répondu $code.")`.
    - `fun awaitLogin(start, server, timeoutMs: Long = LOGIN_TIMEOUT_MS, intervalMs: Long = POLL_INTERVAL_MS, sleep: (Long) -> Unit = Thread::sleep, now: () -> Long = System::currentTimeMillis): ShareNextcloud.LoginResult` — polls, sleeping `intervalMs` between polls; a connection `IOException` while polling is retried until the deadline, an HTTP error other than 404 is thrown; past `timeoutMs` → `IOException("La connexion à Nextcloud a expiré : recommencez.")`, with no poll after the deadline; `InterruptedException` from `sleep` propagates (cancel = interrupt: the ViewModel calls it inside `runInterruptible(Dispatchers.IO)`).
    - `fun createLink(login: ShareNextcloud.LoginResult, space: String): ShareTarget` — Basic auth `loginName` / `appPassword`; `MKCOL davFolder/` then `MKCOL davFolder/{space}/` (201 or 405 accepted; 401 → `IOException("Nextcloud refuse le mot de passe d'application : reconnectez-vous.")`); `password = ShareNextcloud.linkPassword()`; `POST sharesUrl(server)` with `OCS-APIRequest: true`, `Accept: application/json` and form `shareForm(space, password)`; `parseShare` (its exceptions pass through); returns `ShareNextcloud.ownerTarget(login, share, password)`. The app password and the link password never appear in an exception message.
  - `ShareWebDav` in link mode (`target.access == ShareAccess.LINK`): every request carries `X-Requested-With: XMLHttpRequest` and `Authorization: Basic` of `anonymous` / link password (from `target.user` / `target.secret`); 401 → `IOException("Le lien de partage n'existe plus ou son mot de passe a changé : demandez une nouvelle invitation.")`; `list` answered 404 sends a depth-0 PROPFIND of the space root and, when the root is 404 too, throws that message (else returns empty as before). Other modes are unchanged.

- [ ] **Step 1: Write the failing tests** (mockwebserver3 on `http://localhost`, like Task 2):
  - `ShareNextcloudClientTest`: `loginFlowHappyPath` (`POST /index.php/login/v2` answers JSON whose `login` and `endpoint` are on the mock server; polls answer 404, 404, then 200 with `server` = the mock server URL → `LoginResult` returned, each poll body is `token=<token>`, the fake `sleep` got `[2000, 2000]`), `loginTimesOut` (polls always 404, fake clock advanced by `sleep` → `IOException` with the « expiré » message after `timeoutMs`, no request after the deadline), `loginCancelStopsPolling` (the fake `sleep` throws `InterruptedException` on its 3rd call → `awaitLogin` throws `InterruptedException`, exactly 3 polls sent), `loginOnOtherHostIsRefused` (start answers an endpoint on `https://evil.example` → `IllegalArgumentException`, only one request sent), `createLinkSendsPermissionsAndPassword` (two `MKCOL` with `Authorization: Basic base64(lea:app-pw)` on `/remote.php/dav/files/lea/Carnet%20sant%C3%A9/` and `/…/Carnet%20sant%C3%A9/esp1/`, then `POST /ocs/v2.php/apps/files_sharing/api/v1/shares?format=json` with `OCS-APIRequest: true` and form `path=/Carnet santé/esp1&shareType=3&permissions=15&password=<24 chars>`; returned target: access `OWNER`, `link.url == "<mock>/public.php/dav/files/<token>/"`, `link.password` = the posted password, `linkId == "42"`), `linkWithoutWriteIsRefused` (OCS answers permissions 1 → `IOException` with the « écriture » message), `wrongAppPasswordSaysSo` (MKCOL 401), `secretsStayOutOfErrors` (every failure's message contains neither the app password nor the link password).
  - `ShareWebDavTest`: `publicLinkSendsAnonymousAuthAndRequestedWith` (`LINK` target → PUT, GET and PROPFIND carry `Authorization: Basic base64(anonymous:pw)` and `X-Requested-With: XMLHttpRequest`, paths start with `/public.php/dav/files/tok/` with no space segment), `deletedLinkSaysSo` (401 → the « lien » message; PROPFIND of `paquets/` 404 then root 404 → the same message; root 207 → empty list), `engineRoundTripThroughPublicLink` (the in-memory WebDAV `Dispatcher` of Task 2 maps `/remote.php/dav/files/lea/Carnet%20sant%C3%A9/esp1/` and `/public.php/dav/files/tok/` to the same folder and requires `X-Requested-With` on non-GET for the public path; phone A `ShareEngine.start` with an `OWNER` target pushes a record with a PDF, phone B `ShareEngine.join` with `ShareNextcloud.linkTarget` gets the record and the PDF bytes).
- [ ] **Step 2: Implement** `ShareNextcloudClient` and the link mode of `ShareWebDav`.
- [ ] **Step 3: Verify** — push and read CI `build` (`:app:testDebugUnitTest --tests 'fr.carnetsante.ShareNextcloudClientTest' --tests 'fr.carnetsante.ShareWebDavTest'` must pass). Optionally compile both files with their tests in a scratch JVM module (no Android import) before pushing.
- [ ] **Step 4: Commit** `feat(partage): connexion Nextcloud et lien de partage public`.

### Task 5: Sync runner in `core`

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareRunner.kt`
- Modify: `core/src/main/kotlin/fr/carnetsante/core/ShareEngine.kt` (`start` gains `space: String = newId()`)
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareRunnerTest.kt` (uses `MemoryTransport` from `ShareEngineTest.kt` and a test `MemoryVault : ShareVault` with hooks)

**Interfaces:**
- Consumes: everything of Task 1, `ShareEngine.push/pull/start/join/checkpoint`, `ShareInvite` v2, `ShareAccess`, `ShareNextcloud.linkTarget` (Task 4b).
- Produces: `class ShareRunner(vault: ShareVault, transportFor: (ShareTarget, String) -> ShareTransport, now: () -> Long = System::currentTimeMillis)`, every public method under one `ReentrantLock`:
  - `fun sync(profileId: String): ShareStatus` — push (stored with `ShareLocal.afterPush` through `updateShare`), pull and `commit` (retried up to 3 times when the compare-and-set fails, then the error « Le carnet a changé pendant la synchronisation, nouvel essai plus tard. »), push again when the merge added ops of this phone, read unknown device names from `appareils/` into `meta.devices`, publish this phone's name once, checkpoint when `ShareLocal.checkpointDue`, set `clockAhead`. Never throws: an exception's French message goes to `status.error` (stored), the vault and meta stay as they were; success clears `error` and sets `lastSync`.
  - `fun create(profileId: String, target: ShareTarget, deviceName: String, space: String = newId()): ShareState` — `target` is `OWNER` (turnkey: `space` is the one whose folder and public link Task 4c created) or `OWN` (advanced); random 32-byte key, `ShareEngine.start` with `space`, `meta.devices` holding this phone's name, own name published, stored with `commit(state, null, state, emptyMap(), share)`.
  - `fun join(invite: ShareInvite, deviceName: String, own: ShareTarget? = null): ShareState` — device id `Crypto.randomBytes(8)` as hex; refuses a profile id already in the vault with `IllegalArgumentException("Ce profil est déjà sur ce téléphone.")`; target = `own` (« Configuration avancée », `require(own.access == ShareAccess.OWN)`) ?: `invite.link?.let { ShareNextcloud.linkTarget(invite.transport, it) }` ?: `throw IllegalArgumentException("Cette invitation ne contient pas d'accès au stockage : saisissez le vôtre (Configuration avancée).")`; `ShareEngine.join`, own name added to `meta.devices` and published, then `commit`.
  - `fun rename(profileId: String, deviceName: String)`, `fun leave(profileId: String)` (only `vault.removeShare`).

- [ ] **Step 1: Write the failing tests**: `createThenJoinBringsTheProfileAndNames` (B joins from `ShareInvite.decode(shareA.invite("Sam").encode())`; B gets A's records and PDF, and after one `sync` each, `meta.devices` on both phones holds both names), `writeDuringPushIsNotLost` (the transport writes to the vault while A's packet is being put → stored pending holds only the new op, `nextPacket == 2`), `writeDuringPullIsNotLost` (vault write during `list` → both the local record and the received one are in the vault, the local op is pending), `failedPullKeepsVaultAndRecordsError` (`get` throws `IOException("Réseau indisponible.")` → same state instance, `status.error == "Réseau indisponible."`, `lastSync` unchanged; next good sync clears it), `leaveSendsNothing` (store files identical before and after, profile still in the vault), `joinRefusesAProfileAlreadyHere`, `createUsesTheGivenSpace` (`create(..., space = "esp1").meta.space == "esp1"`), `joinWithLinkUsesThePublicLink` (an invite with a link → stored target access `LINK`, `user == "anonymous"`, `url` = the link), `joinWithKeyOnlyInviteNeedsOwnAccess` (no `own` → the « Configuration avancée » message and nothing stored; with an `OWN` target → joined with that target), `checkpointIsRewrittenWhenDue` (`lastCheckpoint` 8 days old and one packet sent → `instantane` bytes change, `status.checkpointPacket` updated).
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
- Consumes: `ShareRunner` (Task 5), `VaultSharePort`, `VaultRepository.shareWrites` (Task 4), `ShareWebDav` (Task 2, link mode from Task 4c), `ShareNextcloudClient` (Task 4c), `ShareNextcloud` (Task 4b).
- Produces:
  - `class ShareSync(scope: CoroutineScope, profiles: suspend () -> List<String>, run: suspend (String) -> ShareStatus, writes: Flow<String>, period: Duration = 5.minutes, debounce: Duration = 10.seconds)` with `fun start()`, `suspend fun syncNow(profileId: String): ShareStatus`, `val status: StateFlow<Map<String, ShareStatus>>`; runs never overlap (they go through the runner's lock), `run` is called on `Dispatchers.IO`.
  - `CarnetViewModel`: builds the runner at unlock when `!demo` with `transportFor = { target, space -> if (target.transport == "webdav") ShareWebDav(target, space) else throw IllegalArgumentException("Ce type de partage n'est pas encore pris en charge.") }`, starts `ShareSync`, cancels it at `lock()` and on `switchVault`; methods `createShare(profileId, target, deviceName)` (advanced, `OWN` target), `joinShare(invite, deviceName, own: ShareTarget? = null)`, `leaveShare(profileId)`, `syncShareNow(profileId)`, `renameShareDevice(profileId, name)`, `restoreConflict(profileId, conflict)` (through `repo.update` + `ShareLocal.restore`, so it is sent), `dismissConflict(profileId, conflict)`; `UiState.shares: Map<String, ShareStatus>` and `UiState.invite: ShareInvite?`.
  - Turnkey sharing in `CarnetViewModel`: `sealed interface NextcloudLogin { Idle; Waiting(val loginUrl: String); Connected(val server: String, val loginName: String); Failed(val message: String) }` and `UiState.nextcloudLogin: NextcloudLogin = Idle`. `nextcloudLogin(server: String)` — `ShareNextcloud.server(server)`, `startLogin` on IO, state `Waiting(start.login)` (the screen opens it with `Intent.ACTION_VIEW`), then `runInterruptible(Dispatchers.IO) { client.awaitLogin(start, server) }`; the `LoginResult` is kept in a private ViewModel field only, state `Connected(server, loginName)`; any failure → `Failed(message)`. `cancelNextcloudLogin()` cancels the polling job (interrupting the poll) and returns to `Idle`; `lock()`, `switchVault` and leaving the sharing pages do the same and drop the `LoginResult`. `createShareNextcloud(profileId, deviceName)` — requires `Connected`; `space = newId()`; `client.createLink(login, space)` on IO; `runner.create(profileId, target, deviceName, space)`; drops the `LoginResult` afterwards (the app password now lives only in the `share` row). `scannedQr` sends a text starting with `carnetsante-partage:` to `ShareInvite.decode` and sets `invite` (French error message otherwise); in the demo every one of these says `DemoLimits.SHARE` and does nothing.

- [ ] **Step 1: Failing JVM tests** (`ShareSyncTest`, `runTest` virtual time): `syncsAllSharesAtStart`, `pullsEveryPeriod` (3 runs per profile after 10 virtual minutes), `writesAreDebounced` (three writes 2 s apart → one run 10 s after the last), `cancelledScopeStopsEverything` (no run after cancel). The Login Flow timeout and cancel are pinned in Task 4c; the ViewModel only wires them.
- [ ] **Step 2: Failing device test** (`ShareSyncDeviceTest`, two `VaultRepository` in temp folders, an in-memory `ShareTransport` defined in the test file): `twoPhonesExchangeARecordAndItsPdf` (A `create`, B `join` from `share.invite(name).encode()` decoded, A saves a record with a PDF, `sync` A then B → B's record and PDF bytes equal A's), `receivedDocumentWithKnownHashGetsItsFile` (B already holds the same PDF in another document), `keyOnlyInviteJoinsWithOwnAccess` (A creates with an `OWN` target, the invitation has no link, B `joinShare(invite, name, own = ShareTarget("webdav", …))` and receives A's record).
- [ ] **Step 3: Implement** `ShareSync` and the ViewModel wiring.
- [ ] **Step 4: Verify** — push; CI `build` (`ShareSyncTest`) and `device` (`ShareSyncDeviceTest`) green.
- [ ] **Step 5: Commit** `feat(partage): synchronisation pendant que le carnet est ouvert`.

### Task 7: Network permission and privacy texts

**Files:**
- Modify: `app/src/main/AndroidManifest.xml`, `README.md`, `PRIVACY.md`, `app/src/main/java/fr/carnetsante/PrivacyActivity.kt` (the Confidentialité screen, not a mockup board), `docs/DEVICE-VALIDATION.md`

- [ ] **Step 1:** Add `<uses-permission android:name="android.permission.INTERNET" />` with the comment `<!-- Profile sharing only: reaches the storage the user chose; off until a profile is shared. -->`; keep `android:usesCleartextTraffic="false"`.
- [ ] **Step 2:** Rewrite every claim that the app has no network access: README (tagline, « Vos données restent chez vous » with a « Partage d'un profil » paragraph, the SMART Health Link line), PRIVACY.md (« En résumé », « Permissions demandées », the SMART Health Card signature sentence, a new section « Partage d'un profil » saying what is sent, where, encrypted end to end, the key passed by QR code in person; turnkey: the Nextcloud app password stays in the vault of the sharing phone only, the QR code carries the public link and its password, never anyone's account credentials, deleting the link in Nextcloud revokes it; advanced: each person keeps their own access; what the storage sees (spec « Partage »); leaving keeps the local copy), and the two `PrivacyActivity` texts. Fixed wording, in each of the three: « Aucun serveur du développeur : le réseau ne sert qu'à joindre le stockage que vous choisissez. La synchronisation est désactivée par défaut. »
- [ ] **Step 3:** Add to `docs/DEVICE-VALIDATION.md` the next numbered scenarios: two phones and one Nextcloud account (29 or later) — turnkey: « Se connecter à Nextcloud », sign in in the browser, back to the app, share, join by scanning only, edit on both, conflict, airplane mode then return, check in Nextcloud that the folder `Carnet santé/{espace}` has a password-protected link with read/write rights and no re-share, delete the link (joiner shows the « lien » message, keeps its copy), revoke the app password (owner shows its message); Login Flow cancelled with « Annuler » and left 20 minutes (stops, message); advanced: a key-only QR code, the joiner types their own access to a folder shared with their account; leave; demo mode never shows a network request.
- [ ] **Step 4: Verify** — `grep -rn "pas accès à Internet\|ne demande pas l'accès à Internet\|ne se connecte pas à Internet" README.md PRIVACY.md app/src/main/java/fr/carnetsante/PrivacyActivity.kt` prints nothing; CI `build` (lint) green.
- [ ] **Step 5: Commit** `docs(partage): permission réseau et textes de confidentialité`.

### Task 8: Sharing pages (UI — after mockup validation)

**Files:**
- Create: `app/src/main/java/fr/carnetsante/ui/ShareScreens.kt`
- Modify: `app/src/main/java/fr/carnetsante/ui/SettingsScreen.kt`, `app/src/main/java/fr/carnetsante/ui/CarnetApp.kt`, `app/src/main/java/fr/carnetsante/ui/QrScreens.kt` (scanner reused for PartageRejoindre)
- Test: `app/src/androidTest/java/fr/carnetsante/ShareScreensTest.kt`

**Interfaces:**
- Consumes: the ViewModel methods and `UiState.shares` / `UiState.invite` / `UiState.nextcloudLogin` of Task 6, `ShareInvite.hasAccess()`, `QrCodes.encode(text)`, `QrScannerDialog`, `ShareDav.isSecureUrl`.

- [ ] **Step 1:** Follow mockup board **Reglages** (row « Partage du profil ») and boards **Partage**, **PartageStockage** (default: address of the Nextcloud, nom de ce téléphone, « Se connecter à Nextcloud » → `nextcloudLogin`, the browser opens `Waiting.loginUrl`, a waiting state with « Annuler » → `cancelNextcloudLogin`, `Failed` shows its message, `Connected` shows the account and creates the share with `createShareNextcloud`; a small « Configuration avancée » button opens the form URL, identifiant, mot de passe → `createShare` with an `OWN` target, its button disabled until `ShareDav.isSecureUrl(url)` and the URL starts with `https://`), **PartageInvitation** (the QR code from `QrCodes.encode(share.invite(profile.name).encode())`, shown on screen only, never saved or sent; for a key-only invitation the board's notice that the other person needs their own access), **PartageRejoindre** (scanner, then the invitation summary and the device name; a key-only invitation (`!invite.hasAccess()`) shows the own-access form (URL, identifiant, mot de passe) before joining, with `joinShare(invite, name, own)`; an invitation with a link joins with no other input, and a small « Configuration avancée » button lets the person use their own access instead), **PartageActif** (status from `ShareStatus`: last sync, error, clock warning, « Synchroniser maintenant », device name, « Quitter le partage » with the board's confirmation). Copy, icons and layout exactly as on the boards.
- [ ] **Step 2: Tests** (`ShareScreensTest`): `advancedStorageFormNeedsHttps` (« Configuration avancée » open; button disabled for `http://example.org`, enabled for `https://nc.example/dav`), `nextcloudLoginCanBeCancelled` (state `Waiting` shows « Annuler »; tapping it calls `cancelNextcloudLogin`), `invitationShowsAQrCode`, `keyOnlyInviteAsksForOwnAccess` (no join button until URL, identifiant, mot de passe are filled), `linkInviteNeedsNoAccess` (join enabled with only the device name), `leaveAsksForConfirmation`, `demoShowsTheDemoLimit`.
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

- **Turnkey follow-ups**: a « Révoquer le lien » / « Nouveau lien » action of the owner (the OCS id is stored as `ShareTarget.linkId`; `DELETE …/shares/{id}`), and removing the link left behind when `createShareNextcloud` fails after `createLink`; a Nextcloud admin policy that forces an expiry date on links makes the link stop at that date (the joiner then sees the « lien » message). Nextcloud older than 29 has no `public.php/dav`: use « Configuration avancée ».
- **Storage Access Framework (« dossier ») transport** and the **`carnet-sync` server** (plan 3) are adapters of `ShareTransport`; `transportFor` refuses them until then.
- Plain `http://` on the local network stays refused on the phone (cleartext off); allowing it needs a network security config decision.
- A wall clock set backwards can still make Health Connect ignore one republish (`clientVersion` uses the current time); acceptable until seen.
