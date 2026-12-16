package fr.carnetsante

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.core.ShareFolder
import fr.carnetsante.core.ShareFolderTransport
import fr.carnetsante.share.ShareSafTree
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** The directory behind the test document provider of [authority], in the test APK's own files. */
private fun safBase(context: Context, authority: String): File = File(context.filesDir, "saf-$authority")

/**
 * A document provider over a temp directory of the test APK, like the platform's file system provider: document ids are
 * `root/…` paths, a name that exists already is de-duplicated to `name (1)`, rename is offered only when [renames], and a
 * deleted directory answers [FileNotFoundException]. It runs in the test APK's process, under its own UID, and is protected by
 * `MANAGE_DOCUMENTS` like every document provider: the app reaches it only through the grant of [SafTestControlProvider].
 */
abstract class TempDocumentsProvider(private val renames: Boolean) : DocumentsProvider() {
    private val base: File get() = safBase(context!!, authority)
    private lateinit var authority: String

    override fun attachInfo(context: android.content.Context, info: android.content.pm.ProviderInfo) {
        authority = info.authority
        super.attachInfo(context, info)
    }

    override fun onCreate(): Boolean = true

    private fun file(id: String): File {
        require(id == ROOT || id.startsWith("$ROOT/")) { "Bad id $id" }
        return if (id == ROOT) base else File(base, id.removePrefix("$ROOT/"))
    }

    private fun idOf(file: File): String = if (file == base) ROOT else "$ROOT/" + file.relativeTo(base).path

    private fun unique(parent: File, name: String): File {
        var f = File(parent, name)
        var n = 1
        while (f.exists()) f = File(parent, "$name (${n++})")
        return f
    }

    private fun row(cursor: MatrixCursor, f: File) {
        val rename = if (renames) Document.FLAG_SUPPORTS_RENAME else 0
        val flags = Document.FLAG_SUPPORTS_DELETE or rename or if (f.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        cursor.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, idOf(f))
            .add(Document.COLUMN_DISPLAY_NAME, if (f == base) "Carnet" else f.name)
            .add(Document.COLUMN_MIME_TYPE, if (f.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream")
            .add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
            .add(Document.COLUMN_FLAGS, flags)
            .add(Document.COLUMN_SIZE, f.length())
    }

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: ROOT_COLUMNS).apply {
        newRow().add(Root.COLUMN_ROOT_ID, ROOT).add(Root.COLUMN_DOCUMENT_ID, ROOT).add(Root.COLUMN_TITLE, "Test")
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD)
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val f = file(documentId)
        if (!f.exists()) throw FileNotFoundException(documentId)
        return MatrixCursor(projection ?: DOCUMENT_COLUMNS).also { row(it, f) }
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val dir = file(parentDocumentId)
        val children = dir.listFiles() ?: throw FileNotFoundException(parentDocumentId)
        return MatrixCursor(projection ?: DOCUMENT_COLUMNS).also { c -> children.sortedBy { it.name }.forEach { row(c, it) } }
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val f = unique(file(parentDocumentId), displayName)
        if (mimeType == Document.MIME_TYPE_DIR) check(f.mkdir()) else check(f.createNewFile())
        return idOf(f)
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        if (!renames) throw UnsupportedOperationException("Rename not supported")
        val f = file(documentId)
        val to = unique(f.parentFile!!, displayName)
        check(f.renameTo(to))
        return idOf(to)
    }

    override fun deleteDocument(documentId: String) {
        check(file(documentId).deleteRecursively())
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean = documentId.startsWith("$parentDocumentId/")

    companion object {
        const val ROOT = "root"
        val ROOT_COLUMNS = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS)
        val DOCUMENT_COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_SIZE)
    }
}

class RenamingTempProvider : TempDocumentsProvider(renames = true)
class PlainTempProvider : TempDocumentsProvider(renames = false)

/**
 * Test APK only, in the same process and UID as the document providers. The app cannot open a document provider before it holds
 * a grant on it (`MANAGE_DOCUMENTS` is `signature|role`, held neither by the app nor by the shell), and only the provider's own
 * UID can issue that grant: this unprotected provider does it, as the system picker would. `call(method, arg = authority)`:
 * `reset` empties the tree, `remove` deletes it (a folder deleted by the user), `grant` grants the caller read, write and prefix
 * access to the whole tree.
 */
class SafTestControlProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val authority = requireNotNull(arg).also { require(it in AUTHORITIES) { "Unknown authority $it" } }
        val base = safBase(context!!, authority)
        when (method) {
            "reset" -> { base.deleteRecursively(); check(base.mkdirs()) }
            "remove" -> check(base.deleteRecursively())
            "grant" -> context!!.grantUriPermission(
                requireNotNull(callingPackage), DocumentsContract.buildTreeDocumentUri(authority, TempDocumentsProvider.ROOT),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
            )
            else -> throw IllegalArgumentException("Unknown method $method")
        }
        return Bundle()
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "fr.carnetsante.saftest.control"
        val AUTHORITIES = setOf("fr.carnetsante.saftest.renaming", "fr.carnetsante.saftest.plain")
    }
}

/** [ShareFolderTransport] over [ShareSafTree] against a real `DocumentsProvider`, with and without rename. */
@RunWith(AndroidJUnit4::class)
class ShareSafTreeTest {
    /** A hang fails the test that hangs, with its stack, instead of stalling the whole device job. */
    @get:Rule val timeout: Timeout = Timeout.seconds(90)

    private val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
    private val space = "esp1"
    private val dir = listOf(space, "paquets", "0123456789abcdef")
    private val packet = "paquets/0123456789abcdef/000000000001"
    private val first = "paquet scellé".toByteArray()
    private val second = "autre paquet".toByteArray()

    private fun control(method: String, authority: String) {
        checkNotNull(resolver.call(SafTestControlProvider.AUTHORITY, method, authority, null)) { "Test control provider unreachable" }
    }

    /** An empty tree of [authority], granted to this app as the system picker would. */
    private fun tree(authority: String): Uri {
        control("reset", authority)
        control("grant", authority)
        return DocumentsContract.buildTreeDocumentUri(authority, TempDocumentsProvider.ROOT)
    }

    @Test fun withRename() = exercise("fr.carnetsante.saftest.renaming", renames = true)

    @Test fun withoutRename() = exercise("fr.carnetsante.saftest.plain", renames = false)

    /** The picked folder deleted while the permission stays: the revoked-folder message, which offers « Choisir le dossier ». */
    @Test fun deletedFolderSaysRevoked() {
        val authority = "fr.carnetsante.saftest.renaming"
        val transport = ShareFolderTransport(ShareSafTree(resolver, tree(authority)), space)
        transport.put("instantane", first, overwrite = true)
        control("remove", authority)
        for (call in listOf({ transport.get("instantane") }, { transport.list("") }, { transport.put("instantane", second, overwrite = true) })) {
            val e = assertThrows(IOException::class.java) { call() }
            assertEquals(ShareFolder.REVOKED, e.message)
        }
    }

    private fun exercise(authority: String, renames: Boolean) {
        val saf = ShareSafTree(resolver, tree(authority))
        val transport = ShareFolderTransport(saf, space)

        assertNull(transport.get("instantane"))
        assertEquals(emptyList<String>(), transport.list("paquets/"))
        assertNull(saf.children(dir))

        transport.put(packet, first, overwrite = false)
        assertArrayEquals(first, transport.get(packet))
        transport.put(packet, first, overwrite = false)   // same bytes: no-op
        val e = assertThrows(IllegalStateException::class.java) { transport.put(packet, second, overwrite = false) }
        assertEquals("Ce paquet existe déjà sur le stockage.", e.message)
        assertArrayEquals(first, transport.get(packet))

        transport.put("instantane", first, overwrite = true)
        transport.put("instantane", second, overwrite = true)
        assertArrayEquals(second, transport.get("instantane"))

        // What a sync app leaves next to the files: conflict copies and its own files are never listed.
        saf.create(dir, "000000000001.sync-conflict-20261216-101010-ABCDEFG", second)
        assertEquals("000000000001 (1)", saf.create(dir, "000000000001", second))
        saf.create(dir, ".stfolder", ByteArray(0))
        assertEquals(listOf(packet), transport.list("paquets/0123456789abcdef/"))
        assertEquals(listOf("paquets/0123456789abcdef/"), transport.list("paquets/"))
        assertEquals(listOf("instantane", "paquets/"), transport.list(""))

        // No temp left behind, and the tree says whether it renames.
        val names = saf.children(dir)!!.map { it.name } + saf.children(listOf(space))!!.map { it.name }
        assertTrue(names.none { ShareFolder.isTempName(it) })
        assertEquals(renames, saf.rename(dir, ".stfolder", ".stfolder2") != null)
    }
}
