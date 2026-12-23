package fr.carnetsante

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.core.*
import fr.carnetsante.storage.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import java.io.File
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** The `share` table of the vault and the write hook: every local write of a shared profile records its ops in the same transaction. */
@RunWith(AndroidJUnit4::class)
class VaultShareTest {
    /** A hang fails the test that hangs, with its stack, instead of stalling the whole device job. */
    @get:Rule val timeout: Timeout = Timeout.seconds(90)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "vault-share-test-${System.nanoTime()}").apply { mkdirs() }
    private val key = Crypto.randomKey()
    private val profiles = listOf(Profile("a", "Sam"), Profile("o", "Lou"))
    private val pdf = "%PDF-1.4\n% partage\n%%EOF\n".toByteArray()

    @After fun cleanUp() { root.deleteRecursively(); key.fill(0) }

    private suspend fun open(demo: Boolean = false) = VaultRepository(context, root, key.copyOf(), demo).also { it.open() }
    private fun record(profileId: String, title: String, id: String = newId()) =
        Clinical.create(profileId, ClinicalInput(Category.CONSULTATION, title, "2026-11-10"), id = id)

    /** A share of [profileId] as `ShareEngine.start` leaves it: one stamp per current field, this device creator of every row. */
    private fun shareOf(state: Snapshot, profileId: String): ShareState {
        val clock = ShareClock(DEVICE)
        val rows = ShareRows.of(state, profileId)
        val stamps = LinkedHashMap<String, Stamp>()
        for ((row, fields) in rows) fields.keys.sorted().forEach { stamps["$row#$it"] = Stamp(clock.tick().toString()) }
        val meta = ShareMeta(newId(), profileId, DEVICE, stamps = stamps, creators = rows.keys.associate { it.toString() to DEVICE },
            clock = clock.latest?.toString().orEmpty())
        return ShareState(meta, Base64.getUrlEncoder().withoutPadding().encodeToString(Crypto.randomBytes(32)), ShareTarget("webdav", "https://nc.example/dav"))
    }

    /** Shares [profileId] of [repo]'s vault as it stands. */
    private suspend fun share(repo: VaultRepository, profileId: String): ShareState {
        val base = repo.state.value
        val share = shareOf(base, profileId)
        assertTrue(repo.commitShare(base, null, base, emptyMap(), share))
        return share
    }

    /** Rule 60: a restore keeps the shares « en pause » in the restored vault, that of a profile the file did not hold included. */
    @Test fun keptSharesSurviveTheRestoredVaultAndItsWrites() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            val held = share(repo, "a")
            val gone = shareOf(Snapshot(profiles = listOf(Profile("x", "Filou"))), "x")
            val paused = listOf(held, gone).map { s -> s.copy(status = s.status.copy(restored = ShareRestored(1L, if (s === gone) "Filou" else "Sam", absent = s === gone))) }
            repo.keepShares(paused)
            repo.update { it.copy(entries = it.entries + record("o", "Visite")) }
            assertEquals(setOf("a", "x"), repo.sharedProfiles().toSet())
            assertTrue(repo.shareView("x")!!.share.status.restored!!.absent)
        } finally { repo.close() }
        // Read again from the vault: still there, still paused.
        val again = open()
        try {
            assertEquals(setOf("a", "x"), again.sharedProfiles().toSet())
            assertNotNull(again.shareView("a")!!.share.status.restored)
            // A paused profile deleted by the user takes its share with it, as any share.
            again.update { s -> s.copy(profiles = s.profiles.filter { it.id != "a" }) }
            assertEquals(setOf("x"), again.sharedProfiles().toSet())
        } finally { again.close() }
    }

    @Test fun writeOfASharedProfileRecordsItsOps() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            share(repo, "a")
            val emitted = CopyOnWriteArrayList<String>()
            val collector = launch(Dispatchers.Unconfined) { repo.shareWrites.collect { emitted += it } }
            repo.update { it.copy(entries = it.entries + record("a", "Visite")) }
            val pending = repo.shareView("a")!!.share.meta.pending
            assertTrue(pending.isNotEmpty())
            repo.update { it.copy(entries = it.entries + record("o", "Autre")) }
            assertEquals(pending, repo.shareView("a")!!.share.meta.pending)
            delay(200)
            collector.cancelAndJoin()
            assertEquals(listOf("a"), emitted.toList())
        } finally { repo.close() }
    }

    @Test fun pendingOpsSurviveReopen() = runBlocking {
        val repo = open()
        repo.update { it.copy(profiles = profiles) }
        share(repo, "a")
        repo.update { it.copy(entries = it.entries + record("a", "Visite")) }
        val before = repo.shareView("a")!!.share
        repo.close()
        val reopened = open()
        try {
            assertEquals(before, reopened.shareView("a")!!.share)
            assertEquals(listOf("a"), reopened.sharedProfiles())
        } finally { reopened.close() }
    }

    @Test fun commitShareIsCompareAndSet() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            val stale = repo.state.value
            val shared = share(repo, "a")
            repo.update { it.copy(entries = it.entries + record("a", "Visite")) }
            val state = repo.state.value; val meta = repo.shareView("a")!!.share.meta
            // The state moved on since [stale]: nothing is written.
            assertFalse(repo.commitShare(stale, shared.meta, stale.copy(entries = listOf(record("a", "Reçu"))), emptyMap(), shared))
            // The meta moved on since [shared] (the write recorded an op): nothing is written either.
            assertFalse(repo.commitShare(state, shared.meta, state, emptyMap(), shared))
            assertSame(state, repo.state.value)
            assertEquals(meta, repo.shareView("a")!!.share.meta)
        } finally { repo.close() }
    }

    @Test fun commitShareWritesPiecesAndSkipsTheHook() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            val shared = share(repo, "a")
            val base = repo.state.value
            val doc = Document(profileId = "a", name = "reçu.pdf", sha256 = Crypto.sha256(pdf), size = pdf.size.toLong())
            val received = record("a", "Reçu").copy(attachmentIds = listOf(doc.id))
            val next = base.copy(entries = base.entries + received, documents = base.documents + doc)
            assertTrue(repo.commitShare(base, shared.meta, next, mapOf(doc.id to pdf), shared))
            assertArrayEquals(pdf, repo.readDocument(doc))
            assertTrue(repo.hasPiece(doc.sha256))
            assertEquals(shared.meta.pending, repo.shareView("a")!!.share.meta.pending)
            assertTrue(repo.state.value.entries.any { it.id == received.id })
        } finally { repo.close() }
    }

    // B5: a piece a sync set aside is taken by the commit that brings its document, then its staged copy goes.
    @Test fun stagedPieceIsWrittenByTheCommit() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            val shared = share(repo, "a")
            val doc = Document(profileId = "a", name = "reçu.pdf", sha256 = Crypto.sha256(pdf), size = pdf.size.toLong())
            assertFalse(repo.hasPiece(doc.sha256))
            repo.stagePiece(doc.sha256, pdf)
            assertTrue(repo.hasPiece(doc.sha256))
            assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.stagePiece(doc.sha256, "autre".toByteArray()) } }
            val base = repo.state.value
            assertTrue(repo.commitShare(base, shared.meta, base.copy(documents = base.documents + doc), emptyMap(), shared))
            assertArrayEquals(pdf, repo.readDocument(doc))
            assertEquals(emptyList<String>(), File(root, "partage-pieces").list().orEmpty().toList())
            // A document already here whose file went missing is repaired by a piece set aside.
            assertTrue(File(root, "documents/${doc.id}.enc").delete())
            repo.stagePiece(doc.sha256, pdf)
            val now = repo.state.value
            assertTrue(repo.commitShare(now, repo.shareView("a")!!.share.meta, now, emptyMap(), repo.shareView("a")!!.share))
            assertArrayEquals(pdf, repo.readDocument(doc))
        } finally { repo.close() }
    }

    @Test fun receivedDocumentWithKnownHashGetsItsFile() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            repo.addPdf("o", ClinicalInput(Category.EXAM, "Radio", "2026-11-02"), "radio.pdf", pdf)
            val shared = share(repo, "a")
            val base = repo.state.value
            val doc = Document(profileId = "a", name = "radio.pdf", sha256 = Crypto.sha256(pdf), size = pdf.size.toLong())
            assertTrue(repo.hasPiece(doc.sha256))
            assertTrue(repo.commitShare(base, shared.meta, base.copy(documents = base.documents + doc), emptyMap(), shared))
            assertArrayEquals(pdf, repo.readDocument(doc))
            repo.close()
            val reopened = open()
            try { assertArrayEquals(pdf, reopened.readDocument(doc.id, "a")) } finally { reopened.close() }
        } finally { repo.close() }
    }

    @Test fun deletingTheSharedProfileRemovesTheShare() = runBlocking {
        val repo = open()
        repo.update { it.copy(profiles = profiles, entries = listOf(record("a", "Visite"))) }
        share(repo, "a")
        repo.update { it.deleteProfile("a") }
        assertNull(repo.shareView("a"))
        assertTrue(repo.sharedProfiles().isEmpty())
        repo.close()
        val reopened = open()
        try { assertTrue(reopened.sharedProfiles().isEmpty()) } finally { reopened.close() }
    }

    @Test fun demoVaultRefusesShares() = runBlocking {
        val repo = open(demo = true)
        try {
            repo.update { it.copy(profiles = profiles) }
            val base = repo.state.value
            val error = assertThrows(IllegalStateException::class.java) { runBlocking { repo.commitShare(base, null, base, emptyMap(), shareOf(base, "a")) } }
            assertEquals(DemoLimits.SHARE, error.message)
            assertTrue(repo.sharedProfiles().isEmpty())
            assertNull(repo.shareView("a"))
        } finally { repo.close() }
    }

    @Test fun unreadableShareRowDoesNotBlockTheVault() = runBlocking {
        val repo = open()
        repo.update { it.copy(profiles = profiles, entries = listOf(record("a", "Visite"))) }
        share(repo, "a"); share(repo, "o")
        repo.close()
        val db = VaultDatabase.create(context, File(root, "vault.db").absolutePath, Crypto.derive(key, "database"))
        try { db.dao().upsertShares(listOf(ShareRow("a", "{pas du json"))) } finally { db.close() }

        val reopened = open()
        try {
            assertEquals(1, reopened.state.value.entries.size)
            assertEquals(setOf("a", "o"), reopened.sharedProfiles().toSet())
            assertNotNull(reopened.shareView("o"))
            val error = assertThrows(IllegalStateException::class.java) { runBlocking { reopened.shareView("a") } }
            assertEquals(VaultRepository.UNREADABLE_SHARE, error.message)
            // A write in the profile still works; leaving removes the unreadable row.
            reopened.update { it.copy(entries = it.entries + record("a", "Contrôle")) }
            reopened.removeShare("a")
            assertNull(reopened.shareView("a"))
            assertEquals(listOf("o"), reopened.sharedProfiles())
        } finally { reopened.close() }
        val again = open()
        try { assertEquals(listOf("o"), again.sharedProfiles()) } finally { again.close() }
    }

    @Test fun migrationFromVersion2KeepsTheVault() = runBlocking {
        val path = File(root, "vault.db").absolutePath
        System.loadLibrary("sqlcipher")
        val helper = SupportOpenHelperFactory(key.copyOf()).create(SupportSQLiteOpenHelper.Configuration.builder(context).name(path)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) { VERSION_2.forEach(db::execSQL) }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build())
        helper.writableDatabase.execSQL("INSERT INTO profiles (id, payload) VALUES (?, ?)", arrayOf<Any>("a", json.encodeToString(Profile("a", "Sam"))))
        helper.close()
        val db = VaultDatabase.create(context, path, key)
        try {
            assertEquals(listOf(Profile("a", "Sam")), db.read().profiles)
            assertTrue(db.dao().shareSizes().isEmpty())
        } finally { db.close() }
    }

    @Test fun migrationFromVersion3MarksTheHealthRecordsOfProfilesNotShared() = runBlocking {
        val path = File(root, "vault.db").absolutePath
        System.loadLibrary("sqlcipher")
        val helper = SupportOpenHelperFactory(key.copyOf()).create(SupportSQLiteOpenHelper.Configuration.builder(context).name(path)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) { (VERSION_2 + VERSION_3).forEach(db::execSQL) }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build())
        val w = helper.writableDatabase
        for (p in profiles) w.execSQL("INSERT INTO profiles (id, payload) VALUES (?, ?)", arrayOf<Any>(p.id, json.encodeToString(p)))
        fun hc(id: String, profileId: String, sourceKey: String) = Entry(id = id, profileId = profileId, category = Category.MEASURE, title = "Poids",
            date = "2026-11-17", source = Source.HEALTH_CONNECT, sourceKey = sourceKey, healthType = "Weight",
            resource = buildJsonObject { put("resourceType", JsonPrimitive("Observation")); put("status", JsonPrimitive("final")) })
        for (e in listOf(hc("e1", "a", "k1"), hc("e2", "a", "daily:Steps:2026-11-17"), hc("e3", "o", "k3")))
            w.execSQL("INSERT INTO entries (id, profileId, sourceKey, payload) VALUES (?, ?, ?, ?)", arrayOf<Any>(e.id, e.profileId, e.sourceKey, json.encodeToString(e)))
        // Profile « o » is shared: its Health Connect entries may come from another phone, so none is marked.
        w.execSQL("INSERT INTO share (profileId, payload) VALUES (?, ?)", arrayOf<Any>("o", "{}"))
        helper.close()
        val db = VaultDatabase.create(context, path, key)
        try {
            assertEquals(listOf("k1"), db.dao().healthImported("a"))
            assertTrue(db.dao().healthImported("o").isEmpty())
        } finally { db.close() }
    }

    @Test fun unchangedWriteKeepsTheSyncCompareAndSet() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            val share = share(repo, "a")
            val base = repo.state.value
            repo.update { s -> s.copy(entries = s.entries.map { it.copy() }) }
            assertSame(base, repo.state.value)
            assertTrue(repo.commitShare(base, share.meta, base, emptyMap(), share))
        } finally { repo.close() }
    }

    @Test fun aShareThatCannotRecordDoesNotBlockWrites() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            share(repo, "a")
            // A damaged meta (an unreadable clock) makes recording fail for this share.
            val base = repo.state.value
            val damaged = shareOf(base, "o").let { it.copy(meta = it.meta.copy(clock = "pas une horloge")) }
            assertTrue(repo.commitShare(base, null, base, emptyMap(), damaged))
            repo.update { it.copy(entries = it.entries + record("a", "Visite")) }
            assertTrue(repo.state.value.entries.any { it.title == "Visite" })
            assertTrue(repo.shareView("a")!!.share.meta.pending.isNotEmpty())
            val e = assertThrows(IllegalStateException::class.java) { runBlocking { repo.shareView("o") } }
            assertEquals(VaultRepository.UNREADABLE_SHARE, e.message)
            assertTrue("o" in repo.sharedProfiles())
        } finally { repo.close() }
        // Still out of sync after reopening, until it is left.
        val reopened = open()
        try {
            assertThrows(IllegalStateException::class.java) { runBlocking { reopened.shareView("o") } }
            reopened.removeShare("o")
            assertEquals(listOf("a"), reopened.sharedProfiles())
        } finally { reopened.close() }
    }

    @Test fun healthImportedStaysOnThisPhone() = runBlocking {
        val repo = open()
        try {
            repo.update { it.copy(profiles = profiles) }
            repo.markHealthImported("a", listOf("k1", "k2", "k1"))
            repo.markHealthImported("a", listOf("k2"))
            repo.markHealthImported("o", listOf("k9"))
            assertEquals(setOf("k1", "k2"), repo.healthImported("a"))
            assertEquals(setOf("k9"), repo.healthImported("o"))
        } finally { repo.close() }
        val reopened = open()
        try { assertEquals(setOf("k1", "k2"), reopened.healthImported("a")) } finally { reopened.close() }
    }

    @Test fun restoredHealthConnectRecordsAreTakenAsImportedHere() = runBlocking {
        fun hc(id: String, profileId: String, sourceKey: String) = Entry(id = id, profileId = profileId, category = Category.MEASURE, title = "Poids",
            date = "2026-11-17", source = Source.HEALTH_CONNECT, sourceKey = sourceKey, healthType = "Weight",
            resource = buildJsonObject { put("resourceType", JsonPrimitive("Observation")); put("status", JsonPrimitive("final")) })
        val repo = open()
        try {
            repo.stageFrom { Snapshot(profiles = profiles, entries = listOf(hc("e1", "a", "k1"), hc("e2", "o", "k2"), hc("e3", "a", "daily:Steps:2026-11-17"))) }
            assertEquals(setOf("k1"), repo.healthImported("a"))
            assertEquals(setOf("k2"), repo.healthImported("o"))
        } finally { repo.close() }
    }

    @Test fun writeInLargeSharedProfile() = runBlocking {
        val repo = open()
        val entries = (1..20_000).map { i ->
            Entry(id = "hc$i", profileId = "a", category = Category.MEASURE, title = "Poids", date = "2026-11-17", source = Source.HEALTH_CONNECT,
                sourceKey = "k$i", healthType = "Weight", resource = buildJsonObject { put("resourceType", JsonPrimitive("Observation")); put("status", JsonPrimitive("final")) })
        }
        repo.update { it.copy(profiles = profiles, entries = entries) }
        share(repo, "a")
        // A first write warms up the code paths (class loading, JIT) so that the measure is the cost of an edit, not of the first one.
        repo.update { s -> s.copy(entries = s.entries.map { if (it.id == "hc41") it.copy(notes = "Avant le repas", version = it.version + 1) else it }) }
        val started = System.nanoTime()
        repo.update { s -> s.copy(entries = s.entries.map { if (it.id == "hc42") it.copy(notes = "Après le repas", version = it.version + 1) else it }) }
        val elapsed = (System.nanoTime() - started) / 1_000_000
        // Only the edited record is diffed (ShareDiff.record), not the 20 000 of the profile.
        assertTrue("Écriture en $elapsed ms", elapsed < 2_000)
        val pending = repo.shareView("a")!!.share.meta.pending
        assertEquals(listOf("ENTRY/hc41", "ENTRY/hc42"), pending.map { it.row })
        repo.close()
        // A payload of a few MB (one stamp per record) is read back whole.
        val reopened = open()
        try { assertEquals(pending, reopened.shareView("a")!!.share.meta.pending) } finally { reopened.close() }
    }

    private companion object {
        const val DEVICE = "0123456789abcdef"

        /** The tables of version 2 as Room created them (`VaultDatabase_Impl.createAllTables` before the `share` table). */
        val VERSION_2 = listOf(
            "CREATE TABLE IF NOT EXISTS `profiles` (`id` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `entries` (`id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `sourceKey` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_entries_profileId` ON `entries` (`profileId`)",
            "CREATE INDEX IF NOT EXISTS `index_entries_profileId_sourceKey` ON `entries` (`profileId`, `sourceKey`)",
            "CREATE TABLE IF NOT EXISTS `documents` (`id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_documents_profileId` ON `documents` (`profileId`)",
            "CREATE TABLE IF NOT EXISTS `dossiers` (`id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_dossiers_profileId` ON `dossiers` (`profileId`)",
            "CREATE TABLE IF NOT EXISTS `links` (`dossierId` TEXT NOT NULL, `entryId` TEXT NOT NULL, PRIMARY KEY(`dossierId`, `entryId`))",
            "CREATE TABLE IF NOT EXISTS `settings` (`id` INTEGER NOT NULL, `sync` TEXT NOT NULL, `deletes` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `directory` (`id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_directory_profileId` ON `directory` (`profileId`)",
        )

        /** The table version 3 added ([VaultDatabase.ADD_SHARE]). */
        val VERSION_3 = listOf("CREATE TABLE IF NOT EXISTS `share` (`profileId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`profileId`))")
    }
}
