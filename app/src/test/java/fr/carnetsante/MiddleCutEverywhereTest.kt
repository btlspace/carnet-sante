package fr.carnetsante

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Rule 30: the cut in the middle is the norm everywhere, so no screen cuts a text at the end by itself. */
class MiddleCutEverywhereTest {
    @Test fun onlyMiddleTextEndsATextWithAnEllipsis() {
        // Unit tests run from the module's directory.
        val sources = File("src/main/java/fr/carnetsante/ui").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("sources de l'interface introuvables", sources.size > 10)
        val cutAtTheEnd = sources.filter { it.name != "Motion.kt" && "TextOverflow.Ellipsis" in it.readText() }.map { it.name }
        assertEquals("Utiliser MiddleText (règle 30) au lieu de TextOverflow.Ellipsis", emptyList<String>(), cutAtTheEnd)
    }
}
