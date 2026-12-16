package fr.carnetsante

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * B6: saveEntry() and the other saves of a form refuse while another operation runs (sync, export) and return false; the
 * form must then stay open with what was typed. No screen closes its form right after the call without looking at the answer.
 */
class QuickFormsCloseOnSaveTest {
    private val save = Regex("""vm\.(saveEntry|saveProfile|saveDossier|saveDirectoryItem)\(""")
    private val close = Regex("""^[ \t]*(;|\r?\n)\s*(\w+\s*=\s*(null|false)|onDone\(\)|onClose\(\)|close\(\))""")

    /** Lines of [text] where a save's call (its parentheses matched, over several lines if need be) is followed by a close. */
    private fun closesAnyway(text: String): List<Int> = save.findAll(text).mapNotNull { m ->
        var i = m.range.last + 1; var depth = 1
        while (i < text.length && depth > 0) { if (text[i] == '(') depth++ else if (text[i] == ')') depth--; i++ }
        if (close.containsMatchIn(text.substring(i))) text.take(m.range.first).count { it == '\n' } + 1 else null
    }.toList()

    @Test fun noFormClosesWhenTheSaveIsRefused() {
        // Unit tests run from the module's directory.
        val sources = File("src/main/java/fr/carnetsante/ui").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("sources de l'interface introuvables", sources.size > 10)
        val found = sources.flatMap { f -> closesAnyway(f.readText()).map { "${f.name}:$it" } }
        assertEquals("Fermer le formulaire seulement si l'enregistrement renvoie true (B6)", emptyList<String>(), found)
    }

    @Test fun theCheckFindsTheOldPattern() {
        assertEquals(listOf(1), closesAnyway("MoodForm(null, null, onDismiss = { newMood = false }) { vm.saveEntry(it); newMood = false }"))
        assertEquals(listOf(1), closesAnyway("IntakeForm(null, treatments, null, onDismiss = onDone) { vm.saveEntry(it); onDone() }"))
        assertEquals(listOf(1), closesAnyway("ProfileForm(null, { profileForm = false }) { vm.saveProfile(it); profileForm = false }"))
        assertEquals(listOf(2), closesAnyway("x\nvm.saveEntry(Appointments.withItems(entry, items), entry,\n    EntryExtras(links = setOf(id)))\n bringing = false"))
        assertEquals(emptyList<Int>(), closesAnyway("MoodForm(null, null, onDismiss = { newMood = false }) { if (vm.saveEntry(it)) newMood = false }"))
        assertEquals(emptyList<Int>(), closesAnyway("{ if (vm.saveDossier(it)) form = false }\n f(a); linking = false"))
    }
}
