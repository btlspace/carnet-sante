package fr.carnetsante

import fr.carnetsante.ExportFiles.Destination
import fr.carnetsante.storage.VaultKeyLost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Review of 2026-12-16: B10 (clear files left in the exports cache), B24 (empty file left by an interrupted export), B3 (key lost). */
class ExportFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_800_000_000_000L

    private fun shared(root: File, name: String, age: Long): File =
        File(root, "$name/Carte Vitale.pdf").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)); setLastModified(now - age); parentFile!!.setLastModified(now - age) }

    @Test fun sweepDeletesOnlyTheFilesOlderThanTheDelay() {
        val root = folder.newFolder("exports")
        val old = shared(root, "old", ExportFiles.KEEP_MILLIS)
        val fresh = shared(root, "fresh", 60_000L)
        assertEquals(1, ExportFiles.sweep(root, now))
        assertFalse(old.exists()); assertFalse(old.parentFile!!.exists())
        assertTrue(fresh.exists())
        // Ten minutes later the fresh one goes too.
        assertEquals(1, ExportFiles.sweep(root, now + ExportFiles.KEEP_MILLIS))
        assertFalse(fresh.exists())
        assertEquals(0, ExportFiles.sweep(File(folder.root, "absent"), now))
    }

    @Test fun aDestinationWithoutItsExportIsDeleted() {
        val root = folder.newFolder("exports")
        val prepared = shared(root, "backup", 30_000L)
        assertEquals(Destination.CANCELLED, ExportFiles.destination(picked = false, prepared = prepared, now = now))
        assertEquals(Destination.WRITE, ExportFiles.destination(picked = true, prepared = prepared, now = now))
        // Android closed the app while the picker was open: the export is gone, the picked file is empty.
        assertEquals(Destination.LOST, ExportFiles.destination(picked = true, prepared = null, now = now))
        assertEquals(Destination.LOST, ExportFiles.destination(picked = true, prepared = File(root, "gone/x.csbk"), now = now))
        assertEquals(Destination.LOST, ExportFiles.destination(picked = true, prepared = prepared, now = now + ExportFiles.KEEP_MILLIS))
        assertEquals(Destination.CANCELLED, ExportFiles.destination(picked = false, prepared = null, now = now))
    }

    @Test fun aLostVaultKeyIsRecognisedThroughItsCauses() {
        val lost = VaultKeyLost(null)
        assertTrue(VaultKeyLost.among(lost))
        assertTrue(VaultKeyLost.among(RuntimeException("ouverture", lost)))
        assertFalse(VaultKeyLost.among(IllegalStateException("Coffre verrouillé.")))
        assertFalse(VaultKeyLost.among(null))
        assertTrue(lost.message!!.contains("restaurez votre dernière sauvegarde"))
    }
}
