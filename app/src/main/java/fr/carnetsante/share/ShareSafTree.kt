package fr.carnetsante.share

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import fr.carnetsante.core.ShareFolderTree
import java.io.FileNotFoundException
import java.io.IOException

/**
 * The folder tree [tree] the user picked with `ACTION_OPEN_DOCUMENT_TREE`, mapped onto `DocumentsContract`: one query of the
 * children per level, `createDocument`, `renameDocument` (only when the document says `FLAG_SUPPORTS_RENAME`), a truncating
 * write and `deleteDocument`. No logic beyond the mapping: the rules live in [fr.carnetsante.core.ShareFolderTransport]. Blocking
 * calls, to run on `Dispatchers.IO`. No network: the third-party sync app carries the files.
 *
 * A provider that holds two children with the same name (a drive app) gives the first one listed. A provider that is still
 * loading a folder (`DocumentsContract.EXTRA_LOADING`) fails the call with an [IOException]: the next sync retries, instead of
 * taking a missing folder for absent and creating it twice. When the picked folder itself cannot be read (deleted, or its provider
 * gone) the calls throw [SecurityException], which [fr.carnetsante.core.ShareFolderTransport] reports as a revoked folder so the
 * user picks it again.
 */
class ShareSafTree(private val resolver: ContentResolver, private val tree: Uri) : ShareFolderTree {
    private val rootId: String = DocumentsContract.getTreeDocumentId(tree)

    private class Child(val id: String, val name: String, val folder: Boolean, val modified: Long, val flags: Int)

    companion object {
        private const val UNREADABLE = "Lecture impossible dans le dossier du partage."
        private const val UNWRITABLE = "Écriture impossible dans le dossier du partage."
        private const val LOADING = "Le dossier du partage est en cours de chargement : la synchronisation réessaiera."
        private const val GONE = "Dossier du partage introuvable."
        private const val OCTETS = "application/octet-stream"
        private val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )

        /** True while this app holds the persisted read and write permission on [tree] (taken at pick time). */
        fun hasAccess(resolver: ContentResolver, tree: Uri): Boolean =
            resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }
    }

    private fun documentUri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    /**
     * The children of the document [parentId] (one query). A partial listing (the provider still loading) is an [IOException]; the
     * picked folder itself unreadable (null cursor or [FileNotFoundException] on [rootId]) is a [SecurityException].
     */
    private fun query(parentId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cursor: Cursor? = try {
            resolver.query(uri, COLUMNS, null, null, null)
        } catch (e: FileNotFoundException) {
            if (parentId == rootId) throw SecurityException(GONE, e)
            throw e
        }
        if (cursor == null) {
            if (parentId == rootId) throw SecurityException(GONE)
            throw IOException(UNREADABLE)
        }
        return cursor.use { c ->
            if (c.extras?.getBoolean(DocumentsContract.EXTRA_LOADING, false) == true) throw IOException(LOADING)
            val id = c.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
            val name = c.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            val mime = c.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
            val modified = c.getColumnIndexOrThrow(Document.COLUMN_LAST_MODIFIED)
            val flags = c.getColumnIndexOrThrow(Document.COLUMN_FLAGS)
            val out = ArrayList<Child>(c.count)
            while (c.moveToNext()) {
                val childName = c.getString(name) ?: continue
                val childId = c.getString(id) ?: throw IOException(UNREADABLE)
                out += Child(
                    childId, childName, c.getString(mime) == Document.MIME_TYPE_DIR,
                    if (c.isNull(modified)) 0L else c.getLong(modified),
                    if (c.isNull(flags)) 0 else c.getInt(flags),
                )
            }
            out
        }
    }

    private fun child(parentId: String, name: String, folder: Boolean? = null): Child? =
        query(parentId).firstOrNull { it.name == name && (folder == null || it.folder == folder) }

    /** The document id of the folder [dir], or null when one of its levels is absent. */
    private fun find(dir: List<String>): String? {
        var id = rootId
        for (segment in dir) id = child(id, segment, folder = true)?.id ?: return null
        return id
    }

    /**
     * The document id of the folder [dir], creating the missing levels. A folder the provider created under another name (`paquets (1)`:
     * the sync app created `paquets` just before) is deleted and the level looked up again, so nothing is ever written where no
     * other phone looks.
     */
    private fun ensure(dir: List<String>): String {
        var id = rootId
        for (segment in dir) id = child(id, segment, folder = true)?.id ?: createFolder(id, segment)
        return id
    }

    /** Creates the folder [name] in [parentId] and returns its id; the existing one when the provider de-duplicated the name. */
    private fun createFolder(parentId: String, name: String): String {
        val created = DocumentsContract.createDocument(resolver, documentUri(parentId), Document.MIME_TYPE_DIR, name)
            ?: throw IOException(UNWRITABLE)
        if (nameOf(created) == name) return DocumentsContract.getDocumentId(created) ?: throw IOException(UNWRITABLE)
        DocumentsContract.deleteDocument(resolver, created)
        return child(parentId, name, folder = true)?.id ?: throw IOException(UNWRITABLE)
    }

    /** The display name of the document at [uri], as the provider gave it. */
    private fun nameOf(uri: Uri): String =
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)) else null
        } ?: throw IOException(UNREADABLE)

    private fun write(uri: Uri, bytes: ByteArray) {
        val out = resolver.openOutputStream(uri, "wt") ?: throw IOException(UNWRITABLE)
        out.use { it.write(bytes) }
    }

    override fun children(dir: List<String>): List<ShareFolderTree.Entry>? {
        val id = find(dir) ?: return null
        return query(id).map { ShareFolderTree.Entry(it.name, it.folder, it.modified) }
    }

    override fun read(dir: List<String>, name: String): ByteArray? {
        val parent = find(dir) ?: return null
        val file = child(parent, name, folder = false) ?: return null
        val input = resolver.openInputStream(documentUri(file.id)) ?: throw IOException(UNREADABLE)
        return input.use { it.readBytes() }
    }

    override fun create(dir: List<String>, name: String, bytes: ByteArray): String {
        val parent = ensure(dir)
        val uri = DocumentsContract.createDocument(resolver, documentUri(parent), OCTETS, name) ?: throw IOException(UNWRITABLE)
        write(uri, bytes)
        return nameOf(uri)
    }

    override fun rename(dir: List<String>, from: String, to: String): String? {
        val parent = find(dir) ?: throw FileNotFoundException(from)
        val file = child(parent, from, folder = false) ?: throw FileNotFoundException(from)
        if (file.flags and Document.FLAG_SUPPORTS_RENAME == 0) return null
        val renamed: Uri? = try {
            DocumentsContract.renameDocument(resolver, documentUri(file.id), to)
        } catch (e: UnsupportedOperationException) {
            return null
        }
        return nameOf(renamed ?: throw IOException(UNWRITABLE))
    }

    override fun overwrite(dir: List<String>, name: String, bytes: ByteArray) {
        val parent = find(dir) ?: throw FileNotFoundException(name)
        val file = child(parent, name, folder = false) ?: throw FileNotFoundException(name)
        write(documentUri(file.id), bytes)
    }

    override fun delete(dir: List<String>, name: String) {
        val parent = find(dir) ?: return
        val doc = child(parent, name) ?: return
        if (!DocumentsContract.deleteDocument(resolver, documentUri(doc.id))) throw IOException(UNWRITABLE)
    }
}
