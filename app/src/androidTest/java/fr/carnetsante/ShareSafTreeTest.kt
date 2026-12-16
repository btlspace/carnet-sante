package fr.carnetsante

import android.net.Uri
import android.provider.DocumentsContract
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
import java.io.IOException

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
