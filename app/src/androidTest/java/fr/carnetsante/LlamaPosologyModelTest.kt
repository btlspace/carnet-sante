package fr.carnetsante

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.llamatik.core.platform.LlamaBridge
import fr.carnetsante.advanced.LlamaPosologyModel
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** The engine of « Lecture avancée », without its model (1,3 Go, never in a test): a missing or broken file fails cleanly. */
@RunWith(AndroidJUnit4::class)
class LlamaPosologyModelTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun aMissingModelFailsWithoutKillingTheProcess() {
        val e = assertThrows(IllegalStateException::class.java) { LlamaPosologyModel(File(context.cacheDir, "absent.gguf")) }
        assertEquals("Le modèle n'a pas pu être chargé.", e.message)
    }

    @Test fun aBrokenFileFailsToo() {
        val broken = File(context.cacheDir, "casse.gguf").apply { writeBytes(Random(3).nextBytes(16)) }
        try {
            assertThrows(IllegalStateException::class.java) { LlamaPosologyModel(broken) }
            // The engine was let go: shutting it again does not throw, and a new attempt is not blocked.
            LlamaBridge.shutdown()
            assertThrows(IllegalStateException::class.java) { LlamaPosologyModel(broken) }
        } finally { broken.delete() }
    }
}
