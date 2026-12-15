# Profile sync engine (core) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A pure-Kotlin engine in `core` that turns vault writes of a shared profile into encrypted per-field operations, exchanges them through any file store, and merges them on another phone with deterministic conflict rules and a full (eager) download of attachments.

**Architecture:** Each shared profile is flattened into rows of fields (`ShareRows`). A vault write is diffed field by field into `ShareOp`s stamped by a hybrid logical clock (`ShareDiff`). Ops travel in numbered packets sealed with AES-GCM (`ShareCrypto`) through a three-call file store (`ShareTransport`). The receiver merges them last-writer-wins per field, keeps losing values, lets an unseen edit beat a delete, and quarantines what the vault refuses (`ShareMerge`). `ShareEngine` drives push and pull. Nothing here touches Android, Room or the network: the app wiring (table, WebDAV adapter, QR screens) is plan 2, after the mockup.

**Tech Stack:** Kotlin 2.x JVM 17, kotlinx-serialization-json (already in `core`), `javax.crypto` through the existing `Crypto` object, `java.util.zip` for gzip, JUnit 4 + kotlin.test. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-15-synchro-profil-design.md` (read it first). Background study: Claude Doc « Synchroniser un profil entre deux utilisateurs ».

## Global Constraints

- Code, identifiers and KDoc in English; user-visible messages (exceptions shown to the user, conflict labels) in French, like the rest of `core`.
- Everything in package `fr.carnetsante.core`, files prefixed `Share` under `core/src/main/kotlin/fr/carnetsante/core/`; tests under `core/src/test/kotlin/fr/carnetsante/core/`. Do not reuse the names `SyncConfig`, `SyncPolicy`, `Snapshot.sync`: they belong to Health Connect.
- No change to `Snapshot`, `Entry`, `Profile`, `Document`, `Dossier`, `DirectoryItem`, their serialization, FHIR, CSV, backups or `validate()`. Sync metadata lives in `ShareMeta`, never in vault rows.
- No new dependency in `core/build.gradle.kts`. Blocking functions only (no coroutines in `core`); the app calls them on `Dispatchers.IO`.
- Ids: device id = 16 lowercase hex chars (`Crypto.randomBytes(8)`), space id = `newId()`. Space key = 32 bytes (`Crypto.randomKey()`).
- Encryption contexts (AAD), exactly: `share/v1/{space}/paquet/{device}/{number}`, `share/v1/{space}/piece/{sha256}`, `share/v1/{space}/instantane`.
- Store paths, exactly: `paquets/{device}/{number padded to 12 digits}`, `pieces/{sha256}`, `instantane`.
- Fields never synced: `Entry.publishedId`, `Entry.publishedVersion`; `Snapshot.sync`, `Snapshot.pendingDeletes`.
- Attachments: every `Document` row of the shared profile is downloaded during pull (decision of 2026-12-15: no on-demand download).
- Deleting the shared `Profile` row never produces an operation (leaving the share is local).
- Run tests with `./gradlew :core:test --tests 'fr.carnetsante.core.<TestClass>'`. If Google Maven is unreachable, use the scratch JVM project described in project memory (`carnet-sante-build-verification`) whose source set points at `core/src`, or push and read CI.
- Commit after each task: `feat(partage): …`, ending with the attribution lines given by the controller.

## Review Focus

1. **Clock skew.** One phone's clock runs two days ahead: both phones still converge, and the skewed phone's later local edits do not lose against older remote ones. Pinned by `ShareClockTest.observeNeverGoesBackwards` (Task 1) and `ShareMergeTest.convergesWithSkewedClock` (Task 4).
2. **Packets received twice, out of order, or with a gap.** Re-applying a packet changes nothing; packet 3 of a device is never applied before packet 2; a missing packet 2 stops that device's pull at 1. Pinned by `ShareEngineTest.pullIsIdempotentAndStopsAtGap` (Task 6).
3. **A tampered, renamed or wrong-key packet.** It is refused with « Paquet de synchronisation illisible. » and nothing is applied. Pinned by `ShareCryptoTest.renamedPacketIsRefused` and `wrongKeyIsRefused` (Task 5).
4. **First sync of a large profile** (20 000 Health Connect entries). Diff and merge are linear (maps keyed by row, no nested scans of the entry list). Pinned by `ShareDiffTest.largeProfileProducesOneCreateBatch` (Task 3) asserting the op count and finishing within the default test timeout.
5. **The shared profile deleted on one phone.** No delete is sent; the other phone keeps everything. Pinned by `ShareDiffTest.deletingTheSharedProfileSendsNothing` (Task 3).

---

### Task 1: Hybrid logical clock

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareClock.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareClockTest.kt`

**Interfaces:**
- Produces:
  - `data class Hlc(val millis: Long, val counter: Int, val device: String) : Comparable<Hlc>`; `toString()` = `"%013d.%05d.%s"` (sortable as text); `companion fun parse(text: String): Hlc` (throws `IllegalArgumentException` on anything else).
  - `class ShareClock(val device: String, last: Hlc? = null, private val now: () -> Long = System::currentTimeMillis)` with `fun tick(): Hlc`, `fun observe(remote: Hlc)`, `val latest: Hlc?`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun textOrderIsClockOrder() {
    val a = Hlc(1_000, 0, "aaaaaaaaaaaaaaaa"); val b = Hlc(1_000, 1, "0000000000000000"); val c = Hlc(1_001, 0, "0000000000000000")
    assertTrue(a < b && b < c); assertTrue(a.toString() < b.toString() && b.toString() < c.toString())
    assertEquals(b, Hlc.parse(b.toString()))
}
@Test fun tickIsStrictlyIncreasingWhenTheWallClockStalls() {
    val clock = ShareClock("aaaaaaaaaaaaaaaa", now = { 5_000 })
    val t1 = clock.tick(); val t2 = clock.tick()
    assertEquals(Hlc(5_000, 0, "aaaaaaaaaaaaaaaa"), t1); assertEquals(Hlc(5_000, 1, "aaaaaaaaaaaaaaaa"), t2)
}
@Test fun observeNeverGoesBackwards() {
    val clock = ShareClock("aaaaaaaaaaaaaaaa", now = { 1_000 })
    clock.observe(Hlc(9_000_000, 4, "bbbbbbbbbbbbbbbb"))   // remote phone two hours ahead
    assertEquals(Hlc(9_000_000, 5, "aaaaaaaaaaaaaaaa"), clock.tick())
}
@Test fun parseRefusesGarbage() { assertFailsWith<IllegalArgumentException> { Hlc.parse("12.3") } }
```

- [ ] **Step 2: Run, expect FAIL** — `./gradlew :core:test --tests 'fr.carnetsante.core.ShareClockTest'` → unresolved `Hlc`.
- [ ] **Step 3: Implement** the standard HLC: `tick()` = `max(now(), last.millis)`, counter +1 when the millis did not move, else 0; `observe(remote)` sets `last` to the max of `last` and `remote` (keeping the local device id on the next tick). Comparison: millis, then counter, then device.
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `feat(partage): horloge logique hybride`.

### Task 2: Rows of a shared profile

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareRows.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareRowsTest.kt`

**Interfaces:**
- Consumes: `Directory.cards(snapshot, kind, profileId)`, `json`, model classes.
- Produces:
  - `enum class RowKind { PROFILE, ENTRY, DOCUMENT, DOSSIER, LINK, DIRECTORY }`
  - `data class RowKey(val kind: RowKind, val id: String)`; `toString()` = `"${kind.name}/$id"`; `companion fun parse(text: String): RowKey`.
  - `typealias Fields = Map<String, JsonElement>`
  - `object ShareRows { fun of(snapshot: Snapshot, profileId: String): Map<RowKey, Fields>; fun into(snapshot: Snapshot, profileId: String, rows: Map<RowKey, Fields>): Snapshot }`

Rules `of` must follow:
- A row's fields are the keys of `json.encodeToJsonElement(row).jsonObject`, minus `publishedId` and `publishedVersion` for entries.
- `DirectoryItem.stock` is not one field: each event becomes field `stock:{event.id}` holding the event's JSON (so two phones' stock movements merge as a set).
- A link becomes row `LINK/{dossierId}+{entryId}` with one field `present` = `true`.
- In scope: the profile, its entries, documents, dossiers, links whose dossier belongs to it, directory items with `profileId == profileId`, and shared items (`profileId == ""`) that `Directory.cards` returns with a non-null `item` for `PRACTITIONER` and `ORGANIZATION` of this profile.

`into` replaces exactly the in-scope part: rows of `of(snapshot, profileId)` absent from `rows` are removed (shared directory items only if no other profile's card still uses them), the others are upserted, local-only fields are taken from the existing row with the same id (defaults otherwise), `stock:*` fields with `JsonNull` are dropped, and the result goes through `withoutDanglingRelations()`. Rows of other profiles are untouched and keep their order; new rows are appended.

- [ ] **Step 1: Write the failing tests** — `roundTripIsIdentity` (`into(s, p, of(s, p)) == s` on a snapshot with two profiles, a linked dossier, a medication with two stock events, a shared practitioner cited by profile `a`, and an entry with `publishedId = "hc-1"`); `publishedFieldsStayLocal` (`of` has no `publishedId` key; `into` keeps `"hc-1"` after the entry's `title` changes in `rows`); `stockEventsAreSeparateFields` (`setOf("stock:e1", "stock:e2") ⊂ of(...)[RowKey(DIRECTORY, "med")]!!.keys`); `otherProfileUntouched` (removing every row of `a` from the map leaves profile `b`'s entries identical and in order); `sharedPractitionerUsedByOtherProfileIsKept`.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement** `ShareRows.of` / `into` as above (`json.decodeFromJsonElement` to rebuild typed rows).
- [ ] **Step 4: Run, expect PASS**, plus the whole `core` suite (nothing else changes).
- [ ] **Step 5: Commit** `feat(partage): lignes d'un profil partagé`.

### Task 3: Metadata and diff of a vault write

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareMeta.kt`, `core/src/main/kotlin/fr/carnetsante/core/ShareDiff.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareDiffTest.kt`

**Interfaces:**
- Consumes: Task 1 `Hlc`, `ShareClock`; Task 2 `RowKey`, `Fields`, `ShareRows`.
- Produces (all `@Serializable`):
  - `data class ShareOp(val row: String, val field: String, val value: JsonElement?, val at: String, val prev: String = "")` — `field == "*"` means "delete the row"; then `value == null` and `prev` = the highest stamp of that row the author had seen (its *basis*).
  - `data class Stamp(val at: String, val prev: String = "")`
  - `data class Tombstone(val at: String, val basis: String, val fields: Map<String, JsonElement>)`
  - `data class ShareConflict(val row: String, val field: String, val lost: JsonElement?, val lostAt: String, val keptAt: String, val restored: Boolean = false)`
  - `data class ShareMeta(val space: String, val profileId: String, val device: String, val stamps: Map<String, Stamp> = emptyMap() /* "ROW#field" */, val tombstones: Map<String, Tombstone> = emptyMap(), val pending: List<ShareOp> = emptyList(), val nextPacket: Long = 1, val applied: Map<String, Long> = emptyMap(), val conflicts: List<ShareConflict> = emptyList(), val quarantine: List<ShareOp> = emptyList(), val creators: Map<String, String> = emptyMap() /* row -> device */, val devices: Map<String, String> = emptyMap() /* device -> display name */, val clock: String = "")`
  - `object ShareDiff { fun record(old: Snapshot, next: Snapshot, meta: ShareMeta, clock: ShareClock): ShareMeta }`

`record` compares `ShareRows.of(old)` and `ShareRows.of(next)`: a new row emits one op per field (`prev = ""`) and sets `creators[row] = meta.device`; a changed field emits one op with `prev` = its current stamp's `at`; a removed row emits `"*"` with `prev` = max stamp of the row and stores a `Tombstone(at, basis, oldFields)`; a removed `stock:*` field emits `value = JsonNull`. Stamps are updated to `Stamp(at, prev)`, ops appended to `pending`, `clock` saved as `clock.latest.toString()`. The `PROFILE` row of `meta.profileId` disappearing emits nothing.

- [ ] **Step 1: Write the failing tests** — `newEntryEmitsOneOpPerField`; `editEmitsOnlyChangedFieldWithPrev` (edit `notes`, assert one op, `prev` = the creation stamp); `deleteEmitsTombstoneWithBasis`; `stockEventRemovalEmitsNull`; `otherProfileChangesEmitNothing`; `deletingTheSharedProfileSendsNothing`; `largeProfileProducesOneCreateBatch` (20 000 Health Connect measure entries built like `SyncUpsertTest.hc`, `old` holds the profile alone, `next` adds the entries; assert `pending.size == 20 000 ×` the field count of one entry).
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement** `ShareMeta.kt` (data classes only) and `ShareDiff.record`.
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `feat(partage): journal des modifications d'un profil partagé`.

### Task 4: Merge of received operations

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareMerge.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareMergeTest.kt`

**Interfaces:**
- Consumes: Tasks 1–3.
- Produces: `data class ShareResult(val state: Snapshot, val meta: ShareMeta, val conflicts: List<ShareConflict>, val quarantined: List<ShareOp>)`; `object ShareMerge { fun apply(state: Snapshot, meta: ShareMeta, ops: List<ShareOp>, clock: ShareClock): ShareResult }`.

Rules (the tests pin them; this is the algorithm the implementer must not reinvent):

```text
for op in ops (in order), after clock.observe(Hlc.parse(op.at)):
  key = op.row + "#" + op.field
  if op.field == "*":                                    # delete
    if any stamp of op.row has at > op.prev:              # an edit the deleter never saw
      conflict(restored = true); keep the row
    else remove the row, tombstones[op.row] = Tombstone(op.at, op.prev, its fields)
  else if op.row in tombstones:
    if op.at > tombstones[op.row].basis:                  # edit unseen by the deleter wins
      restore the row from the tombstone, drop the tombstone, conflict(restored = true), then apply as below
    else ignore
  else:
    cur = stamps[key]
    if cur == null or op.at > cur.at:
      if cur != null and op.prev != cur.at and old value != op.value: conflict(lost = old value, lostAt = cur.at, keptAt = op.at)
      set the field, stamps[key] = Stamp(op.at, op.prev)
    else if op.at < cur.at and cur.prev != op.at and value differs:
      conflict(lost = op.value, lostAt = op.at, keptAt = cur.at)
creators[row] = device of the op's Hlc for rows the ops create
```

Then `ShareRows.into` and `validate()`. If `validate()` throws, re-apply row group by row group and move the ops of each group that makes it throw to `quarantine` (the rest stays applied). A conflict is recorded once (dedupe on `row`, `field`, `lostAt`).

- [ ] **Step 1: Write the failing tests** — two-device helpers that run `ShareDiff.record` on each side and cross-apply `pending`:
  - `concurrentCreatesAreBothKept`;
  - `differentFieldsMerge`;
  - `sameFieldLastWriterWinsAndLoserIsKept` (both sides end with the later value and one identical `ShareConflict`);
  - `editBeatsUnseenDelete` (both sides end with the row, `restored = true` on both);
  - `deleteAfterSeenEditDeletes`;
  - `stockEventsUnion`;
  - `quarantineKeepsTheRest` (an intake op pointing at a treatment of another profile is quarantined, a mood op in the same batch is applied);
  - `convergesInAnyOrder` (three devices, every permutation of their three op lists gives equal `ShareRows.of` and equal conflict sets);
  - `convergesWithSkewedClock` (device B's `now` = A's + 2 days).
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement** `ShareMerge.apply`.
- [ ] **Step 4: Run, expect PASS**, then the whole `core` suite.
- [ ] **Step 5: Commit** `feat(partage): fusion champ par champ et conflits`.

### Task 5: Packets, attachments and checkpoint, sealed

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareCrypto.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareCryptoTest.kt`

**Interfaces:**
- Consumes: `Crypto.encrypt` / `decrypt` / `sha256`, Task 3 types.
- Produces:
  - `@Serializable data class SharePacket(val format: Int = 1, val space: String, val device: String, val number: Long, val ops: List<ShareOp>)`
  - `@Serializable data class ShareCheckpoint(val format: Int = 1, val space: String, val rows: Map<String, Map<String, JsonElement>>, val stamps: Map<String, Stamp>, val tombstones: Map<String, Tombstone>, val applied: Map<String, Long>, val creators: Map<String, String>, val devices: Map<String, String>)`
  - `object ShareCrypto { fun seal(key: ByteArray, packet: SharePacket): ByteArray; fun open(key: ByteArray, bytes: ByteArray, space: String, device: String, number: Long): SharePacket; fun sealPiece(key: ByteArray, space: String, sha256: String, bytes: ByteArray): ByteArray; fun openPiece(key: ByteArray, space: String, sha256: String, bytes: ByteArray): ByteArray; fun sealCheckpoint(key: ByteArray, checkpoint: ShareCheckpoint): ByteArray; fun openCheckpoint(key: ByteArray, space: String, bytes: ByteArray): ShareCheckpoint }`

Plaintext = gzip of the JSON; AAD = the contexts of Global Constraints. `open` checks that the decoded `space`, `device`, `number` equal the arguments; `openPiece` checks `Crypto.sha256(clear) == sha256`. Any failure (GCM tag, gzip, JSON, mismatch) throws `IllegalArgumentException("Paquet de synchronisation illisible.")` (`"Pièce jointe de synchronisation illisible."` for pieces).

- [ ] **Step 1: Write the failing tests** — `packetRoundTrip`; `renamedPacketIsRefused` (sealed as number 3, opened as number 4); `wrongKeyIsRefused`; `pieceHashIsChecked`; `checkpointRoundTrip`; `sealedBytesHoldNoClearText` (the profile name does not appear in the sealed bytes).
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `feat(partage): paquets et pièces chiffrés`.

### Task 6: Transport and engine (push, pull with full download, join)

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareEngine.kt` (holds `ShareTransport` too)
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareEngineTest.kt` (holds `MemoryTransport`, a `HashMap<String, ByteArray>`)

**Interfaces:**
- Consumes: Tasks 1–5.
- Produces:
  - `interface ShareTransport { fun put(path: String, bytes: ByteArray, overwrite: Boolean); fun get(path: String): ByteArray?; fun list(prefix: String): List<String> }` — `put(…, overwrite = false)` on an existing path with different bytes throws `IllegalStateException("Ce paquet existe déjà sur le stockage.")`; same bytes is a no-op (retry after a lost reply). `list("paquets/")` returns full paths.
  - `data class Pulled(val result: ShareResult, val pieces: Map<String, ByteArray> /* document id -> clear bytes */)`
  - `class ShareEngine(private val transport: ShareTransport, private val key: ByteArray) { fun push(meta: ShareMeta, state: Snapshot, readDocument: (Document) -> ByteArray): ShareMeta; fun pull(state: Snapshot, meta: ShareMeta, clock: ShareClock, hasPiece: (String) -> Boolean): Pulled; fun start(state: Snapshot, profileId: String, device: String, clock: ShareClock): ShareMeta; fun checkpoint(state: Snapshot, meta: ShareMeta); fun join(state: Snapshot, space: String, profileId: String, device: String, clock: ShareClock): Pulled }`

Behaviour:
- `push`: nothing pending → unchanged meta. Otherwise upload `pieces/{sha}` for every `DOCUMENT` row created in `pending` (skip when `transport.get` already has it), then the packet `paquets/{device}/{nextPacket}`; return meta with `pending = []`, `nextPacket + 1`. Pieces always go first, so a packet never points at a missing piece.
- `pull`: for each other device under `paquets/`, apply packets `applied[device] + 1, + 2, …` in order and stop at the first missing number; then download **every** piece of a `Document` row of the shared profile for which `hasPiece(sha)` is false (decision 2026-12-15: full copy). A missing piece → `IllegalStateException("Pièce jointe absente du stockage.")` and nothing of that pull is returned.
- `start`: first phone of a space. New `space` id, stamps every current field of the profile with one `clock.tick()` each (no ops: the checkpoint carries the initial state), uploads every piece of the profile, then `checkpoint`.
- `checkpoint`: writes `instantane` (overwrite) from `ShareRows.of`, stamps, tombstones, applied, creators, devices.
- `join`: reads `instantane` (may be absent: start empty), rebuilds the profile in `state` with `ShareRows.into`, then runs `pull` so the newest packets and all pieces arrive.

- [ ] **Step 1: Write the failing tests** — `twoPhonesExchangeAnEntryAndItsPdf` (A `start`s on a profile holding a PDF, then creates an entry, pushes; B joins and receives the profile, the entry and both PDF bytes); `pullIsIdempotentAndStopsAtGap` (packets 1 and 3 present: only 1 applied; pulling twice changes nothing); `piecesAreUploadedBeforeThePacket` (a transport that fails on the packet put leaves the piece stored and `pending` intact); `pullDownloadsEveryMissingPiece` (B already has one of two PDFs: exactly one `get("pieces/…")`); `checkpointThenJoinEqualsReplay` (joining from checkpoint + later packets gives the same rows as replaying all packets); `existingPacketWithOtherBytesIsRefused`.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `feat(partage): moteur d'envoi et de réception`.

### Task 7: Invitation code and double-dose alert

**Files:**
- Create: `core/src/main/kotlin/fr/carnetsante/core/ShareInvite.kt`, `core/src/main/kotlin/fr/carnetsante/core/ShareAlerts.kt`
- Test: `core/src/test/kotlin/fr/carnetsante/core/ShareInviteTest.kt`, `core/src/test/kotlin/fr/carnetsante/core/ShareAlertsTest.kt`

**Interfaces:**
- Consumes: `Journal.treatmentId(entry)`, Task 3 `ShareMeta.creators` / `devices`.
- Produces:
  - `@Serializable data class ShareInvite(val transport: String /* "webdav" | "serveur" | "dossier" */, val url: String, val space: String, val key: String /* base64url, no padding */, val user: String = "", val secret: String = "", val profileName: String)` with `fun encode(): String` (= `"carnetsante-partage:1:" + base64url(JSON)`) and `companion fun decode(text: String): ShareInvite`. `decode` refuses another prefix or version with `IllegalArgumentException("Ce QR code n'est pas une invitation Carnet Santé.")`, a key that is not 32 bytes, a `transport` outside the three values, and a `url` that is not `https://` unless its host is `localhost`, an IPv4 private address or ends in `.ts.net`.
  - `object ShareAlerts { fun intakeByOtherNear(state: Snapshot, meta: ShareMeta, intake: Entry, minutes: Long = 60): Pair<Entry, String>? }` — the closest other intake of the same treatment (`Journal.treatmentId`), created by another device (`meta.creators`), within `minutes` of `intake.date`, with that device's display name (`meta.devices`, « l'autre téléphone » if unknown).

- [ ] **Step 1: Write the failing tests** — `inviteRoundTrip`; `foreignQrIsRefused` (`shc:/…` and `carnetsante-partage:2:…`); `plainHttpIsRefusedExceptLocal` (`http://nas.example.org` refused, `http://192.168.1.20` accepted); `shortKeyIsRefused`; `alertsOnOtherPhoneIntakeWithinAnHour`; `noAlertForOwnIntakeOrOtherTreatment`; `noAlertAfterTheWindow`.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS**, then the whole `core` suite.
- [ ] **Step 5: Commit** `feat(partage): invitation par QR code et alerte de double prise`, then push the branch and open a draft PR (template of `.github/pull_request_template.md`, `Closes` none, « Vérifications » says which suites ran where).

---

## After this plan

- **Plan 2 (app), after the mockup boards are validated:** Room table `share` (one row per shared profile: `ShareMeta` JSON + space key, in the vault), hook `ShareDiff.record` into every `db.write(old, next)` of `VaultRepository`, WebDAV adapter of `ShareTransport` (OkHttp, `PROPFIND` depth 1 for `list`, `If-None-Match: *` for `overwrite = false`), Storage Access Framework adapter, WorkManager pull while unlocked + apply on unlock, invitation QR (reuse the existing scanner), conflict banner, double-dose alert in the intake form, `INTERNET` permission, README / PRIVACY.md / Confidentialité screen.
- **Plan 3:** `carnet-sync` server (separate repository, Docker, per-device tokens, long poll, optional UnifiedPush).
