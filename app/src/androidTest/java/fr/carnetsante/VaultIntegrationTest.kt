package fr.carnetsante

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.core.*
import fr.carnetsante.storage.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class VaultIntegrationTest {
    @Test fun encryptedRepositoryRoundTripAndProfileIsolation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "vault-test-${System.nanoTime()}").apply { mkdirs() }
        val key = Crypto.randomKey()
        try {
            val repo = VaultRepository(context, root, key)
            repo.open()
            repo.update { it.copy(profiles = listOf(Profile("adult", "Sensitive Person"), Profile("child", "Child"))) }
            repo.close()
            assertFalse(File(root, "vault.db").readBytes().toString(Charsets.ISO_8859_1).contains("Sensitive Person"))
            val reopened = VaultRepository(context, root, key)
            reopened.open()
            assertEquals(2, reopened.state.value.profiles.size)
            reopened.update { it.deleteProfile("adult") }
            assertEquals("Child", reopened.state.value.profiles.single().name)
            reopened.close()
        } finally { root.deleteRecursively(); key.fill(0) }
    }
}
