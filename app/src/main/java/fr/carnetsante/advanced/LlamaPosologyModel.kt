package fr.carnetsante.advanced

import com.llamatik.core.platform.LlamaBridge
import fr.carnetsante.core.AdvancedReading
import fr.carnetsante.core.PosologyModel
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Le moteur de la lecture avancée : llama.cpp par la bibliothèque Llamatik, dans le processus de l'app, sans réseau.
 * Chargé à la construction, pour une analyse seulement, et libéré par [close]. Consigne, texte lu et réponse restent en
 * mémoire : rien n'est écrit dans un journal ni dans un fichier. [LlamaBridge] est un objet unique : une seule instance
 * vit à la fois.
 */
class LlamaPosologyModel(file: File) : PosologyModel {
    private var closed = false
    /** Le moteur natif n'est arrêté que s'il a été appelé : sans fichier, il n'est jamais touché. */
    private var touched = false

    init {
        if (!slot.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS)) throw IllegalStateException(FAILED)
        val loaded = try {
            file.isFile && file.length() > 0 && run {
                touched = true
                LlamaBridge.updateGenerateParams(
                    temperature = 0f, maxTokens = AdvancedReading.MAX_TOKENS, topP = 1f, topK = 1, repeatPenalty = 1f,
                    contextLength = 1024, numThreads = 4, useMmap = true, flashAttention = false, batchSize = 256, gpuLayers = 0,
                )
                LlamaBridge.initGenerateModel(file.absolutePath)
            }
        } catch (e: Exception) { false } catch (e: LinkageError) { false } catch (e: Throwable) {
            // OutOfMemoryError et autres : la place est rendue avant de laisser passer l'erreur, sinon plus aucune analyse.
            release(); throw e
        }
        if (!loaded) {
            release()
            throw IllegalStateException(FAILED)
        }
    }

    override fun complete(system: String, line: String, schema: String, maxTokens: Int): String =
        LlamaBridge.generateJsonWithContext(system, "", line, schema)

    override fun cancel() {
        try { LlamaBridge.nativeCancelGenerate() } catch (e: Exception) { } catch (e: LinkageError) { }
    }

    override fun close() { if (!closed) release() }

    private fun release() {
        closed = true
        if (touched) try { LlamaBridge.shutdown() } catch (e: Exception) { } catch (e: LinkageError) { }
        slot.release()
    }

    companion object {
        const val FAILED = "Le modèle n'a pas pu être chargé."
        private const val WAIT_SECONDS = 10L
        private val slot = Semaphore(1)
    }
}
