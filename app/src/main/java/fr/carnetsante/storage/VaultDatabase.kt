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
}
@Database(entities = [ProfileRow::class, EntryRow::class, DocumentRow::class, DossierRow::class, LinkRow::class, SettingsRow::class, DirectoryRow::class], version = 2, exportSchema = false)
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
        fun create(context: Context, path: String, key: ByteArray): VaultDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, VaultDatabase::class.java, path)
                .openHelperFactory(SupportOpenHelperFactory(key.copyOf()))
                .addMigrations(ADD_DIRECTORY)
                .setJournalMode(JournalMode.TRUNCATE).build()
        }
    }
    suspend fun read(): Snapshot = withTransaction {
        val dao = dao(); val settings = dao.settings()
        Snapshot(profiles = dao.profiles().map { json.decodeFromString<Profile>(it.payload) },
            entries = dao.entries().map { json.decodeFromString<Entry>(it.payload) },
            documents = dao.documents().map { json.decodeFromString<Document>(it.payload) },
            dossiers = dao.dossiers().map { json.decodeFromString<Dossier>(it.payload) },
            links = dao.links().map { Link(it.dossierId, it.entryId) },
            sync = settings?.let { json.decodeFromString<SyncConfig>(it.sync) } ?: SyncConfig(),
            pendingDeletes = settings?.let { json.decodeFromString<List<PendingDelete>>(it.deletes) } ?: emptyList(),
            directory = dao.directory().map { json.decodeFromString<DirectoryItem>(it.payload) }).withoutDanglingRelations().let(Prescriptions::wholeTitles).validate()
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
        dao.settings(SettingsRow(sync = json.encodeToString(state.sync), deletes = json.encodeToString(state.pendingDeletes)))
    }
    /** Writes only the rows that differ between the stored [old] and [next]; the caller has validated [next]. A replaced row gets a new rowid, so it is read back last. */
    suspend fun write(old: Snapshot, next: Snapshot) = withTransaction {
        val c = next.changesFrom(old); if (c.isEmpty) return@withTransaction
        val dao = dao()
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
        if (c.settings) dao.settings(SettingsRow(sync = json.encodeToString(next.sync), deletes = json.encodeToString(next.pendingDeletes)))
    }
}
