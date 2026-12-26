package fr.carnetsante.advanced

import fr.carnetsante.core.AdvancedModel
import fr.carnetsante.core.DownloadFailure
import fr.carnetsante.core.DownloadState
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Le téléchargement du modèle de la lecture avancée, sur accord seulement : rien ne part vers l'hébergeur tant que [start]
 * n'est pas appelé. Un seul à la fois, dans la portée de l'application. Le fichier s'écrit dans `FILE.part`, reprend au
 * même octet après une coupure (`Range`), puis n'est gardé que si sa taille et son empreinte sont celles attendues.
 * La requête ne porte que les en-têtes d'OkHttp (et `Range`) : ni identifiant, ni en-tête propre à l'app ou au téléphone.
 */
class ModelDownloader(
    private val dir: File,
    private val client: OkHttpClient,
    private val url: String = AdvancedModel.URL,
    private val bytes: Long = AdvancedModel.BYTES,
    private val sha256: String = AdvancedModel.SHA256,
    private val onWifi: () -> Boolean,
    private val free: () -> Long,
    private val scope: CoroutineScope,
    /** Vrai tant qu'un téléchargement est voulu (lancé, pas mis en pause ni fini) : il reprend à l'ouverture suivante de l'app. */
    private val remember: (Boolean) -> Unit = {},
) {
    val file: File get() = File(dir, AdvancedModel.FILE)
    private val part: File get() = File(dir, AdvancedModel.FILE + ".part")
    private val lock = Any()
    private var job: Job? = null
    /** Le dernier travail lancé, même arrêté : le suivant l'attend. */
    private var last: Job? = null
    /** La requête du travail courant : l'annuler coupe aussi une lecture bloquée sur le réseau. */
    @Volatile private var call: Call? = null
    private var wifiOnly = true
    private val mutableState = MutableStateFlow(initial())
    val state: StateFlow<DownloadState> = mutableState.asStateFlow()

    private fun initial(): DownloadState = when {
        file.exists() -> DownloadState.Ready(day(file))
        part.exists() -> DownloadState.Paused(part.length())
        else -> DownloadState.Off
    }

    private fun day(f: File) = Instant.ofEpochMilli(f.lastModified()).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    private fun done() = if (part.exists()) part.length() else 0L

    /** Les octets déjà téléchargés : ils comptent dans la place nécessaire, comme dans [start]. */
    fun partBytes(): Long = done()

    /** Lance le téléchargement (ou le reprend). [wifiOnly] : il attend le Wi-Fi. */
    fun start(wifiOnly: Boolean) = synchronized(lock) {
        this.wifiOnly = wifiOnly
        if (job?.isActive == true || mutableState.value is DownloadState.Ready) return@synchronized
        if (free() + done() < bytes + bytes / 4) {
            mutableState.value = DownloadState.Failed(DownloadFailure.SPACE); remember(false); return@synchronized
        }
        remember(true)
        if (wifiOnly && !onWifi()) { mutableState.value = DownloadState.Waiting(done()); return@synchronized }
        launch()
    }

    fun resume() = start(wifiOnly)

    /** Arrête et garde le fichier partiel ; [resume] repart du même octet. */
    fun pause() = synchronized(lock) {
        if (mutableState.value is DownloadState.Ready) return@synchronized
        stop()
        remember(false)
        mutableState.value = DownloadState.Paused(done())
    }

    /** Arrête et supprime le fichier partiel. */
    fun cancel() = synchronized(lock) {
        if (mutableState.value is DownloadState.Ready) return@synchronized
        stopAndForget()
    }

    /** Supprime le modèle (ou le partiel) : la lecture avancée redevient à télécharger. */
    fun delete() = synchronized(lock) { stopAndForget(); file.delete() }

    /** Arrête le travail courant et sa requête. Le travail suivant attend sa fin avant d'écrire (voir [launch]). */
    private fun stop() {
        job?.cancel(); job = null
        call?.cancel(); call = null
    }

    private fun stopAndForget() {
        stop()
        remember(false)
        mutableState.value = DownloadState.Off
        // Un travail arrêté qui écrirait encore un morceau l'écrit dans le fichier effacé, jamais dans un nouveau partiel.
        part.delete()
    }

    /** Le réseau a changé : en Wi-Fi uniquement, l'attente du Wi-Fi reprend, et une perte du Wi-Fi met en attente. */
    fun networkChanged() = synchronized(lock) {
        val current = mutableState.value
        when {
            current is DownloadState.Waiting && (!wifiOnly || onWifi()) -> launch()
            current is DownloadState.Running && wifiOnly && !onWifi() -> {
                stop()
                mutableState.value = DownloadState.Waiting(done())
            }
        }
    }

    private fun launch() {
        mutableState.value = DownloadState.Running(done(), 0)
        // Un travail arrêté peut écrire encore un morceau : le suivant attend qu'il ait fini pour lire la taille du partiel.
        val previous = last
        val started = scope.launch(Dispatchers.IO) { previous?.join(); run() }
        job = started; last = started
    }

    /** Une passe du téléchargement ; l'état d'arrivée est écrit seulement si ce travail est encore le travail courant. */
    private suspend fun run() {
        val me = kotlinx.coroutines.currentCoroutineContext()[Job]
        fun end(state: DownloadState, wanted: Boolean = false) {
            synchronized(lock) {
                if (job !== me) return
                job = null; mutableState.value = state; remember(wanted)
            }
        }
        try {
            dir.mkdirs()
            val from = done()
            if (from > bytes) { part.delete(); end(DownloadState.Failed(DownloadFailure.HASH)); return }
            if (from < bytes) {
                val request = Request.Builder().url(url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()
                val pending = client.newCall(request)
                synchronized(lock) { if (job !== me) return; call = pending }
                pending.execute().use { response ->
                    val append = when {
                        // La reprise doit commencer à l'octet demandé, sinon le partiel serait faux.
                        response.code == 206 && from > 0 && response.header("Content-Range")?.startsWith("bytes $from-") == true -> true
                        response.code == 200 -> false
                        // 416 alors que le partiel est plus court que le modèle : le partiel ne vaut plus rien.
                        response.code == 206 || response.code == 416 -> { synchronized(lock) { if (job === me) part.delete() }; end(DownloadState.Failed(DownloadFailure.NETWORK)); return }
                        else -> { end(DownloadState.Failed(DownloadFailure.NETWORK)); return }
                    }
                    val body = response.body
                    var written = if (append) from else 0L
                    var mark = System.nanoTime(); var markBytes = written; var rate = 0L
                    FileOutputStream(part, append).use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                if (written + n > bytes) { out.close(); part.delete(); end(DownloadState.Failed(DownloadFailure.HASH)); return }
                                out.write(buffer, 0, n); written += n
                                val now = System.nanoTime()
                                if (now - mark >= 500_000_000L) {
                                    rate = (written - markBytes) * 1_000_000_000L / (now - mark)
                                    mark = now; markBytes = written
                                    synchronized(lock) { if (job === me) mutableState.value = DownloadState.Running(written, rate) }
                                }
                            }
                        }
                    }
                }
            }
            if (part.length() != bytes) { end(DownloadState.Failed(DownloadFailure.NETWORK)); return }
            if (!hash(part).equals(sha256, ignoreCase = true)) { part.delete(); end(DownloadState.Failed(DownloadFailure.HASH)); return }
            synchronized(lock) {
                if (job !== me) return
                if (!part.renameTo(file)) { job = null; mutableState.value = DownloadState.Failed(DownloadFailure.NETWORK); remember(false); return }
                job = null; mutableState.value = DownloadState.Ready(day(file)); remember(false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Réseau coupé, appli fermée : le partiel reste, la reprise repart de son dernier octet. En Wi-Fi uniquement,
            // une perte du Wi-Fi n'est pas une panne : il attend le Wi-Fi suivant.
            when {
                noSpace(e) -> end(DownloadState.Failed(DownloadFailure.SPACE))
                wifiOnly && !onWifi() -> end(DownloadState.Waiting(done()), wanted = true)
                else -> end(DownloadState.Failed(DownloadFailure.NETWORK))
            }
        }
    }

    private fun noSpace(e: IOException) = e.message?.let { "ENOSPC" in it || "No space left" in it } == true

    private suspend fun hash(f: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
