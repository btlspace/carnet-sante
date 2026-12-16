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
 * A provider that holds two children with the same name (a drive app) gives the first one listed.
 */
class ShareSafTree(private val resolver: ContentResolver, private val tree: Uri) : ShareFolderTree {
    private val rootId: String = DocumentsContract.getTreeDocumentId(tree)

    private class Child(val id: String, val name: String, val folder: Boolean, val modified: Long, val flags: Int)

    companion object {
        private const val UNREADABLE = "Lecture impossible dans le dossier du partage."
        private const val UNWRITABLE = "Écriture impossible dans le dossier du partage."
        private const val OCTETS = "application/octet-stream"
        private val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )

        /** True while this app holds the persisted read and write permission on [tree] (taken at pick time). */
        fun hasAccess(resolver: ContentResolver, tree: Uri): Boolean =
            resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }
    }

    private fun documentUri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    /** The children of the document [parentId] (one query). */
    private fun query(parentId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cursor: Cursor = resolver.query(uri, COLUMNS, null, null, null) ?: throw IOException(UNREADABLE)
        return cursor.use { c ->
            val id = c.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
            val name = c.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            val mime = c.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
            val modified = c.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
            val flags = c.getColumnIndex(Document.COLUMN_FLAGS)
            val out = ArrayList<Child>(c.count)
            while (c.moveToNext()) {
                val childName = c.getString(name) ?: continue
                out += Child(
                    c.getString(id), childName, c.getString(mime) == Document.MIME_TYPE_DIR,
                    if (modified >= 0 && !c.isNull(modified)) c.getLong(modified) else 0L,
                    if (flags >= 0 && !c.isNull(flags)) c.getInt(flags) else 0,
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

    /** The document id of the folder [dir], creating the missing levels. */
    private fun ensure(dir: List<String>): String {
        var id = rootId
        for (segment in dir) {
            id = child(id, segment, folder = true)?.id
                ?: DocumentsContract.createDocument(resolver, documentUri(id), Document.MIME_TYPE_DIR, segment)
                    ?.let { DocumentsContract.getDocumentId(it) }
                ?: throw IOException(UNWRITABLE)
        }
        return id
    }

    /** The display name of the document at [uri], as the provider gave it. */
    private fun nameOf(uri: Uri): String =
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: throw IOException(UNREADABLE)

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
