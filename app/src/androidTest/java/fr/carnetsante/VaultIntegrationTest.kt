package fr.carnetsante

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fr.carnetsante.core.*
import fr.carnetsante.storage.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import org.junit.*
import org.junit.runner.RunWith
import java.io.File
import org.junit.Assert.*

@RunWith(AndroidJUnit4::class)
class VaultIntegrationTest {
    @Test fun cancelledViewerDeletesItsDecryptedTemporaryFile() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ready = CompletableDeferred<File>()
        val job = launch {
            Documents.withTemporaryPdf(context, "%PDF-1.4\n".toByteArray()) { file -> ready.complete(file); awaitCancellation() }
        }
        val file = ready.await()
        assertTrue(file.exists())
        job.cancelAndJoin()
        assertFalse(file.exists())
    }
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
