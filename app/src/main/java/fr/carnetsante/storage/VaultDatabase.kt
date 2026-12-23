package fr.carnetsante.storage

import android.content.Context
import androidx.room.*
import fr.carnetsante.core.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Entity(tableName = "profiles") data class ProfileRow(@PrimaryKey val id: String, val payload: String)
@Entity(tableName = "entries", indices = [Index("profileId"), Index(value = ["profileId", "sourceKey"])])
data class EntryRow(@PrimaryKey val id: String, val profileId: String, val sourceKey: String, val payload: String)
@Entity(tableName = "documents", indices = [Index("profileId")]) data class DocumentRow(@PrimaryKey val id: String, val profileId: String, val payload: String)
@Entity(tableName = "dossiers", indices = [Index("profileId")]) data class DossierRow(@PrimaryKey val id: String, val profileId: String, val payload: String)
@Entity(tableName = "links", primaryKeys = ["dossierId", "entryId"]) data class LinkRow(val dossierId: String, val entryId: String)
@Entity(tableName = "directory", indices = [Index("profileId")]) data class DirectoryRow(@PrimaryKey val id: String, val profileId: String, val payload: String)
@Entity(tableName = "settings") data class SettingsRow(@PrimaryKey val id: Int = 1, val sync: String, val deletes: String)
/**
 * A Health Connect record of [profileId] that this phone imported itself, by its source key (the record id): local only, never in a
 * share, a backup or an export. The full-read sweep deactivates only these, so that in a shared profile a phone never deactivates
 * what another phone's Health Connect imported.
 */
@Entity(tableName = "health_imported", primaryKeys = ["profileId", "sourceKey"]) data class HealthImportedRow(val profileId: String, val sourceKey: String)
/** The local state of one shared profile ([ShareState] as JSON, transport config included): never in backups or exports. */
@Entity(tableName = "share") data class ShareRow(@PrimaryKey val profileId: String, val payload: String /* ShareState JSON */)
/**
 * One version of a row of a shared profile (rule 52: who changed what, and when), [ShareVersion] as JSON: local only, never in a
 * share, a backup or an export; gone with the share.
 */
@Entity(tableName = "history", indices = [Index(value = ["profileId", "at"]), Index(value = ["profileId", "row"])])
data class HistoryRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val profileId: String, val row: String, val at: Long, val payload: String)

@Dao interface VaultDao {
    @Query("SELECT * FROM profiles") suspend fun profiles(): List<ProfileRow>
    @Query("SELECT * FROM entries") suspend fun entries(): List<EntryRow>
    @Query("SELECT * FROM documents") suspend fun documents(): List<DocumentRow>
    @Query("SELECT * FROM dossiers") suspend fun dossiers(): List<DossierRow>
    @Query("SELECT * FROM links") suspend fun links(): List<LinkRow>
    @Query("SELECT * FROM settings WHERE id=1") suspend fun settings(): SettingsRow?
    @Query("SELECT * FROM directory") suspend fun directory(): List<DirectoryRow>
    @Insert suspend fun directory(rows: List<DirectoryRow>)
    @Query("DELETE FROM directory") suspend fun clearDirectory()
    @Insert suspend fun profiles(rows: List<ProfileRow>)
    @Insert suspend fun entries(rows: List<EntryRow>)
    @Insert suspend fun documents(rows: List<DocumentRow>)
    @Insert suspend fun dossiers(rows: List<DossierRow>)
    @Insert suspend fun links(rows: List<LinkRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun settings(row: SettingsRow)
    @Query("DELETE FROM profiles") suspend fun clearProfiles()
    @Query("DELETE FROM entries") suspend fun clearEntries()
    @Query("DELETE FROM documents") suspend fun clearDocuments()
    @Query("DELETE FROM dossiers") suspend fun clearDossiers()
    @Query("DELETE FROM links") suspend fun clearLinks()
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertProfiles(rows: List<ProfileRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertEntries(rows: List<EntryRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertDocuments(rows: List<DocumentRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertDossiers(rows: List<DossierRow>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addLinks(rows: List<LinkRow>)
    @Delete suspend fun removeLinks(rows: List<LinkRow>)
    @Query("DELETE FROM profiles WHERE id IN (:ids)") suspend fun deleteProfiles(ids: List<String>)
    @Query("DELETE FROM entries WHERE id IN (:ids)") suspend fun deleteEntries(ids: List<String>)
    @Query("DELETE FROM documents WHERE id IN (:ids)") suspend fun deleteDocuments(ids: List<String>)
    @Query("DELETE FROM dossiers WHERE id IN (:ids)") suspend fun deleteDossiers(ids: List<String>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertDirectory(rows: List<DirectoryRow>)
    @Query("DELETE FROM directory WHERE id IN (:ids)") suspend fun deleteDirectory(ids: List<String>)
    @Query("SELECT sourceKey FROM health_imported WHERE profileId = :profileId") suspend fun healthImported(profileId: String): List<String>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addHealthImported(rows: List<HealthImportedRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertShares(rows: List<ShareRow>)
    @Query("DELETE FROM share WHERE profileId IN (:ids)") suspend fun deleteShares(ids: List<String>)
    /** Ids of the shares, and the length in characters of each payload, read without the payload (it may exceed a cursor window). */
    @Query("SELECT profileId, length(payload) AS size FROM share") suspend fun shareSizes(): List<ShareSize>
    /** [count] characters of [profileId]'s payload from [start] (1-based). */
    @Query("SELECT substr(payload, :start, :count) FROM share WHERE profileId = :profileId") suspend fun sharePart(profileId: String, start: Int, count: Int): String
    @Insert suspend fun addHistory(rows: List<HistoryRow>)
    @Query("DELETE FROM history WHERE profileId IN (:ids)") suspend fun deleteHistory(ids: List<String>)
    /** The latest [limit] versions of [profileId], the last recorded first (a merge can bring an older change after a newer one). */
    @Query("SELECT * FROM history WHERE profileId = :profileId ORDER BY id DESC LIMIT :limit") suspend fun history(profileId: String, limit: Int): List<HistoryRow>
    /** Every version of the row [row] of [profileId], the last recorded first (a merge can bring an older change after a newer one). */
    @Query("SELECT * FROM history WHERE profileId = :profileId AND row = :row ORDER BY id DESC") suspend fun rowHistory(profileId: String, row: String): List<HistoryRow>
}
/** The shares read from the `share` table: the [readable] ones by profile id, and the profile ids whose row could not be decoded. */
data class StoredShares(val readable: Map<String, ShareState>, val unreadable: Set<String>)
/** A share's id and the length of its payload. */
data class ShareSize(val profileId: String, val size: Int)
@Database(entities = [ProfileRow::class, EntryRow::class, DocumentRow::class, DossierRow::class, LinkRow::class, SettingsRow::class, DirectoryRow::class, ShareRow::class, HealthImportedRow::class, HistoryRow::class], version = 5, exportSchema = false)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun dao(): VaultDao
    companion object {
        /** Version 2: the directory of practitioners, facilities and medications (empty: cards come from the records' names). */
        val ADD_DIRECTORY = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `directory` (`id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_directory_profileId` ON `directory` (`profileId`)")
            }
        }
        /** Version 3: the shared profiles (one [ShareState] per profile; no share yet). */
        val ADD_SHARE = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `share` (`profileId` TEXT NOT NULL, `payload` TEXT NOT NULL, PRIMARY KEY(`profileId`))")
            }
        }
        /**
         * Version 4: the Health Connect records this phone imported ([HealthImportedRow]). Until now the sweep took every Health
         * Connect entry for this phone's: the records of the profiles that are not shared are marked, which keeps that behaviour for
         * them (`daily:` summaries are never swept and are left out).
         */
        val ADD_HEALTH_IMPORTED = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `health_imported` (`profileId` TEXT NOT NULL, `sourceKey` TEXT NOT NULL, PRIMARY KEY(`profileId`, `sourceKey`))")
                db.execSQL("INSERT OR IGNORE INTO `health_imported` (`profileId`, `sourceKey`) SELECT `profileId`, `sourceKey` FROM `entries` " +
                    "WHERE `sourceKey` != '' AND `sourceKey` NOT LIKE 'daily:%' AND `profileId` NOT IN (SELECT `profileId` FROM `share`)")
            }
        }
        /** Version 5: the history of the shared profiles ([HistoryRow], rule 52), empty: it starts with the next change. */
        val ADD_HISTORY = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `profileId` TEXT NOT NULL, `row` TEXT NOT NULL, `at` INTEGER NOT NULL, `payload` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_history_profileId_at` ON `history` (`profileId`, `at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_history_profileId_row` ON `history` (`profileId`, `row`)")
            }
        }
        /** Characters of a share payload read at a time: a shared profile of 20 000 records weighs a few MB, more than a cursor window holds. */
        private const val SHARE_PART = 256 * 1024
        fun create(context: Context, path: String, key: ByteArray): VaultDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, VaultDatabase::class.java, path)
                .openHelperFactory(SupportOpenHelperFactory(key.copyOf()))
                .addMigrations(ADD_DIRECTORY, ADD_SHARE, ADD_HEALTH_IMPORTED, ADD_HISTORY)
                .setJournalMode(JournalMode.TRUNCATE).build()
        }
    }
    /** Settings parts set aside by [readTolerant]: kept as stored while the state holds their fallback (see [VaultRead.settingsPayload]). */
    @Volatile private var keptSync: String? = null
    @Volatile private var keptDeletes: String? = null
    private fun settingsRow(state: Snapshot): SettingsRow {
        val row = SettingsRow(
            sync = VaultRead.settingsPayload(keptSync, state.sync, SyncConfig()) { json.encodeToString(it) },
            deletes = VaultRead.settingsPayload(keptDeletes, state.pendingDeletes, emptyList()) { json.encodeToString(it) },
        )
        if (row.sync != keptSync) keptSync = null
        if (row.deletes != keptDeletes) keptDeletes = null
        return row
    }
    suspend fun read(): Snapshot = readTolerant().snapshot
    /** The vault, with any row that cannot be read set aside rather than failing the whole read (see [VaultRead], review B23). */
    suspend fun readTolerant(): VaultRead.Result = withTransaction {
        val dao = dao(); val settings = dao.settings()
        val documents = dao.documents()
        VaultRead.read(VaultRead.Rows(
            profiles = dao.profiles().map { it.payload }, entries = dao.entries().map { it.payload }, documents = documents.map { it.payload }, documentIds = documents.map { it.id },
            dossiers = dao.dossiers().map { it.payload }, links = dao.links().map { Link(it.dossierId, it.entryId) }, directory = dao.directory().map { it.payload },
            sync = settings?.sync, deletes = settings?.deletes,
        )).also { keptSync = it.keptSync; keptDeletes = it.keptDeletes }
    }
    suspend fun write(state: Snapshot) = withTransaction {
        state.validate(); val dao = dao()
        dao.clearDirectory(); dao.clearLinks(); dao.clearEntries(); dao.clearDocuments(); dao.clearDossiers(); dao.clearProfiles()
        dao.profiles(state.profiles.map { ProfileRow(it.id, json.encodeToString(it)) })
        dao.entries(state.entries.map { EntryRow(it.id, it.profileId, it.sourceKey, json.encodeToString(it)) })
        dao.documents(state.documents.map { DocumentRow(it.id, it.profileId, json.encodeToString(it)) })
        dao.dossiers(state.dossiers.map { DossierRow(it.id, it.profileId, json.encodeToString(it)) })
        dao.links(state.links.map { LinkRow(it.dossierId, it.entryId) })
        dao.directory(state.directory.map { DirectoryRow(it.id, it.profileId, json.encodeToString(it)) })
        dao.settings(settingsRow(state))
    }
    /**
     * [write] of a restored [state] into this new vault, and in the same transaction its Health Connect records marked as imported by
     * this phone ([SyncPolicy.ownImports]: all of them but those of the profiles in [shared], whose shares a restore keeps paused
     * (rule 60): their records may come from another phone): a backup never carries those marks, and without them the sweep would
     * never deactivate a restored record deleted from Health Connect since.
     */
    suspend fun writeRestored(state: Snapshot, shared: Set<String> = emptySet()) = withTransaction {
        write(state)
        val imported = SyncPolicy.ownImports(state, shared).map { (profileId, sourceKey) -> HealthImportedRow(profileId, sourceKey) }
        if (imported.isNotEmpty()) dao().addHealthImported(imported)
    }
    /**
     * The shares of the vault by profile id, each payload read in parts (see [SHARE_PART]). A payload that cannot be decoded (a
     * damaged row, or one written by a newer build in a form this one cannot read) does not fail the others: its profile id is
     * listed in [StoredShares.unreadable].
     */
    suspend fun shares(): StoredShares = withTransaction {
        val dao = dao()
        val readable = LinkedHashMap<String, ShareState>()
        val unreadable = LinkedHashSet<String>()
        for ((id, size) in dao.shareSizes()) {
            val payload = StringBuilder(size)
            var start = 1
            while (start <= size) { payload.append(dao.sharePart(id, start, SHARE_PART)); start += SHARE_PART }
            try {
                readable[id] = ShareState.decode(payload.toString()).also { require(it.meta.profileId == id) }
            } catch (e: IllegalArgumentException) {   // includes SerializationException
                unreadable += id
            }
        }
        StoredShares(readable, unreadable)
    }
    /** Writes only the rows that differ between the stored [old] and [next]; the caller has validated [next]. A replaced row gets a new rowid, so it is read back last. */
    suspend fun write(old: Snapshot, next: Snapshot) = write(old, next, emptyList(), emptyList())
    /**
     * [write] of the rows, and in the same transaction the shares of [shareUpserts] stored and those of the profiles [shareDeletes]
     * removed (with their history), and the versions of [history] added.
     */
    suspend fun write(old: Snapshot, next: Snapshot, shareUpserts: List<ShareState>, shareDeletes: List<String>, history: List<ShareVersion> = emptyList()) = withTransaction {
        val dao = dao()
        val c = if (old === next) null else next.changesFrom(old)
        if (c != null && !c.isEmpty) {
            if (c.removedLinks.isNotEmpty()) dao.removeLinks(c.removedLinks.map { LinkRow(it.dossierId, it.entryId) })
            c.entries.deletes.chunked(500).forEach { dao.deleteEntries(it) }; c.documents.deletes.chunked(500).forEach { dao.deleteDocuments(it) }
            c.dossiers.deletes.chunked(500).forEach { dao.deleteDossiers(it) }; c.directory.deletes.chunked(500).forEach { dao.deleteDirectory(it) }
            c.profiles.deletes.chunked(500).forEach { dao.deleteProfiles(it) }
            if (c.profiles.upserts.isNotEmpty()) dao.upsertProfiles(c.profiles.upserts.map { ProfileRow(it.id, json.encodeToString(it)) })
            if (c.entries.upserts.isNotEmpty()) dao.upsertEntries(c.entries.upserts.map { EntryRow(it.id, it.profileId, it.sourceKey, json.encodeToString(it)) })
            if (c.documents.upserts.isNotEmpty()) dao.upsertDocuments(c.documents.upserts.map { DocumentRow(it.id, it.profileId, json.encodeToString(it)) })
            if (c.dossiers.upserts.isNotEmpty()) dao.upsertDossiers(c.dossiers.upserts.map { DossierRow(it.id, it.profileId, json.encodeToString(it)) })
            if (c.directory.upserts.isNotEmpty()) dao.upsertDirectory(c.directory.upserts.map { DirectoryRow(it.id, it.profileId, json.encodeToString(it)) })
            if (c.addedLinks.isNotEmpty()) dao.addLinks(c.addedLinks.map { LinkRow(it.dossierId, it.entryId) })
            if (c.settings) dao.settings(settingsRow(next))
        }
        shareDeletes.chunked(500).forEach { dao.deleteShares(it); dao.deleteHistory(it) }
        history.chunked(500).forEach { part -> dao.addHistory(part.map { HistoryRow(profileId = it.profileId, row = it.row, at = it.at, payload = json.encodeToString(ShareVersion.serializer(), it)) }) }
        if (shareUpserts.isNotEmpty()) dao.upsertShares(shareUpserts.map { ShareRow(it.meta.profileId, it.encode()) })
    }
}
