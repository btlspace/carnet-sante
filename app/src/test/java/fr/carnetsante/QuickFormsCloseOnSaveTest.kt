package fr.carnetsante

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * B6: saveEntry() refuses while another operation runs (sync, export) and returns false; the form must then stay open with
 * what was typed. No screen closes its form right after the call without looking at the answer.
 */
class QuickFormsCloseOnSaveTest {
    private val closesAnyway = Regex("""vm\.saveEntry\([^;\n]*\);\s*(\w+\s*=\s*(null|false)|onDone\(\)|onClose\(\)|close\(\))""")

    @Test fun noFormClosesWhenTheSaveIsRefused() {
        // Unit tests run from the module's directory.
        val sources = File("src/main/java/fr/carnetsante/ui").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("sources de l'interface introuvables", sources.size > 10)
        val found = sources.flatMap { f -> f.readLines().mapIndexedNotNull { i, line -> if (closesAnyway.containsMatchIn(line)) "${f.name}:${i + 1}" else null } }
        assertEquals("Fermer le formulaire seulement si vm.saveEntry(...) renvoie true (B6)", emptyList<String>(), found)
    }

    @Test fun theCheckFindsTheOldPattern() {
        assertTrue(closesAnyway.containsMatchIn("MoodForm(null, null, onDismiss = { newMood = false }) { vm.saveEntry(it); newMood = false }"))
        assertTrue(closesAnyway.containsMatchIn("IntakeForm(null, treatments, null, onDismiss = onDone) { vm.saveEntry(it); onDone() }"))
        assertTrue(!closesAnyway.containsMatchIn("MoodForm(null, null, onDismiss = { newMood = false }) { if (vm.saveEntry(it)) newMood = false }"))
    }
}
