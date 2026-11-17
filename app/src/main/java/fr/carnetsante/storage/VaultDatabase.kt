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
@Entity(tableName = "settings") data class SettingsRow(@PrimaryKey val id: Int = 1, val sync: String, val deletes: String)

@Dao interface VaultDao {
    @Query("SELECT * FROM profiles") suspend fun profiles(): List<ProfileRow>
    @Query("SELECT * FROM entries") suspend fun entries(): List<EntryRow>
    @Query("SELECT * FROM documents") suspend fun documents(): List<DocumentRow>
    @Query("SELECT * FROM dossiers") suspend fun dossiers(): List<DossierRow>
    @Query("SELECT * FROM links") suspend fun links(): List<LinkRow>
    @Query("SELECT * FROM settings WHERE id=1") suspend fun settings(): SettingsRow?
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
}
@Database(entities = [ProfileRow::class, EntryRow::class, DocumentRow::class, DossierRow::class, LinkRow::class, SettingsRow::class], version = 1, exportSchema = false)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun dao(): VaultDao
    companion object {
        fun create(context: Context, path: String, key: ByteArray): VaultDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, VaultDatabase::class.java, path)
                .openHelperFactory(SupportOpenHelperFactory(key.copyOf()))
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
            pendingDeletes = settings?.let { json.decodeFromString<List<PendingDelete>>(it.deletes) } ?: emptyList()).validate()
    }
    suspend fun write(state: Snapshot) = withTransaction {
        state.validate(); val dao = dao()
        dao.clearLinks(); dao.clearEntries(); dao.clearDocuments(); dao.clearDossiers(); dao.clearProfiles()
        dao.profiles(state.profiles.map { ProfileRow(it.id, json.encodeToString(it)) })
        dao.entries(state.entries.map { EntryRow(it.id, it.profileId, it.sourceKey, json.encodeToString(it)) })
        dao.documents(state.documents.map { DocumentRow(it.id, it.profileId, json.encodeToString(it)) })
        dao.dossiers(state.dossiers.map { DossierRow(it.id, it.profileId, json.encodeToString(it)) })
        dao.links(state.links.map { LinkRow(it.dossierId, it.entryId) })
        dao.settings(SettingsRow(sync = json.encodeToString(state.sync), deletes = json.encodeToString(state.pendingDeletes)))
    }
}
