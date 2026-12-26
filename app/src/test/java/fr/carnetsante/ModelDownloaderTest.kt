package fr.carnetsante

import fr.carnetsante.advanced.ModelDownloader
import fr.carnetsante.core.DownloadFailure
import fr.carnetsante.core.DownloadState
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ModelDownloaderTest {
    private val server = MockWebServer()
    private val model = Random(7).nextBytes(1 shl 20)
    private val hash = MessageDigest.getInstance("SHA-256").digest(model).joinToString("") { "%02x".format(it) }
    private lateinit var dir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wifi = true
    private var space = 10L shl 30
    private val client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()

    @Before fun setUp() { server.start(); dir = Files.createTempDirectory("modele").toFile() }
    @After fun tearDown() { scope.cancel(); server.close(); dir.deleteRecursively() }

    private fun downloader(bytes: Long = model.size.toLong(), sha: String = hash) =
        ModelDownloader(File(dir, "lecture-avancee"), client, server.url("/m.gguf").toString(), bytes, sha, onWifi = { wifi }, free = { space }, scope = scope)

    private fun whole(bytes: ByteArray = model) = MockResponse.Builder().code(200).body(Buffer().write(bytes)).build()

    private fun rest(from: Long) = MockResponse.Builder().code(206).addHeader("Content-Range", "bytes $from-${model.size - 1}/${model.size}")
        .body(Buffer().write(model, from.toInt(), model.size - from.toInt())).build()

    private fun partOf(d: ModelDownloader) = File(d.file.path + ".part")

    private fun settled(d: ModelDownloader): DownloadState = runBlocking {
        withTimeout(10_000) { d.state.first { it !is DownloadState.Running } }
    }

    @Test fun aCompleteDownloadIsReadyWithTheRightFile() {
        server.enqueue(whole())
        val d = downloader()
        d.start(wifiOnly = false)
        assertTrue(settled(d) is DownloadState.Ready)
        assertTrue(d.file.readBytes().contentEquals(model))
        assertFalse(File(d.file.path + ".part").exists())
    }

    @Test fun aCutDownloadResumesAtTheSameByte() {
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(model)).onResponseBody(SocketEffect.ShutdownConnection).build())
        val d = downloader()
        d.start(wifiOnly = false)
        assertEquals(DownloadState.Failed(DownloadFailure.NETWORK), settled(d))
        val part = File(d.file.path + ".part")
        val kept = part.length()
        assertTrue("partiel gardé : $kept", kept in 1 until model.size)
        server.takeRequest()
        server.enqueue(rest(kept))
        d.resume()
        assertTrue(settled(d) is DownloadState.Ready)
        assertEquals("bytes=$kept-", server.takeRequest().headers["Range"])
        assertTrue(d.file.readBytes().contentEquals(model))
    }

    @Test fun aChangedByteIsRejectedAndNothingIsKept() {
        val changed = model.copyOf().also { it[1000] = (it[1000] + 1).toByte() }
        server.enqueue(whole(changed))
        val d = downloader()
        d.start(wifiOnly = false)
        assertEquals(DownloadState.Failed(DownloadFailure.HASH), settled(d))
        assertFalse(d.file.exists())
        assertFalse(File(d.file.path + ".part").exists())
    }

    @Test fun aServerErrorIsANetworkFailure() {
        server.enqueue(MockResponse(code = 404))
        val d = downloader()
        d.start(wifiOnly = false)
        assertEquals(DownloadState.Failed(DownloadFailure.NETWORK), settled(d))
    }

    @Test fun tooLittleSpaceAsksNothing() {
        space = 1000
        val d = downloader()
        d.start(wifiOnly = false)
        assertEquals(DownloadState.Failed(DownloadFailure.SPACE), d.state.value)
        assertEquals(0, server.requestCount)
    }

    @Test fun withoutWifiItWaitsThenStarts() {
        wifi = false
        server.enqueue(whole())
        val d = downloader()
        d.start(wifiOnly = true)
        assertEquals(DownloadState.Waiting(0), d.state.value)
        assertEquals(0, server.requestCount)
        wifi = true
        d.networkChanged()
        assertTrue(settled(d) is DownloadState.Ready)
    }

    @Test fun pauseKeepsThePartAndCancelDeletesIt() {
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(model)).throttleBody(64 * 1024, 200, TimeUnit.MILLISECONDS).build())
        val d = downloader()
        d.start(wifiOnly = false)
        val part = File(d.file.path + ".part")
        runBlocking { withTimeout(10_000) { while (part.length() == 0L) kotlinx.coroutines.delay(20) } }
        d.pause()
        assertTrue(d.state.value is DownloadState.Paused)
        assertTrue(part.exists())
        d.cancel()
        assertEquals(DownloadState.Off, d.state.value)
        assertFalse(part.exists())
    }

    @Test fun deleteAfterReadyRemovesTheModel() {
        server.enqueue(whole())
        val d = downloader()
        d.start(wifiOnly = false)
        assertTrue(settled(d) is DownloadState.Ready)
        d.delete()
        assertEquals(DownloadState.Off, d.state.value)
        assertFalse(d.file.exists())
    }

    @Test fun nothingIsAskedBeforeStart() {
        val d = downloader()
        assertEquals(DownloadState.Off, d.state.value)
        Thread.sleep(200)
        assertEquals(0, server.requestCount)
    }

    @Test fun aPartFoundAtLaunchIsPausedAndAModelIsReady() {
        File(dir, "lecture-avancee").mkdirs()
        val d = downloader()
        File(d.file.path + ".part").writeBytes(model.copyOf(1000))
        assertEquals(DownloadState.Paused(1000), downloader().state.value)
        d.file.writeBytes(model)
        assertTrue(downloader().state.value is DownloadState.Ready)
    }

    @Test fun theRequestCarriesOnlyOkHttpHeaders() {
        server.enqueue(whole())
        val d = downloader()
        d.start(wifiOnly = false)
        settled(d)
        val names = server.takeRequest().headers.names().map { it.lowercase() }.toSet()
        val allowed = setOf("range", "host", "user-agent", "accept-encoding", "connection")
        assertTrue("en-têtes : $names", allowed.containsAll(names))
        assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
    }

    @Test fun aResumeRightAfterAPauseWritesEachByteOnce() {
        // Le premier travail est lent : sa pause tombe pendant une lecture. La reprise part de la taille du partiel une fois
        // le premier travail fini, et la réponse suit l'octet demandé.
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                val range = request.headers["Range"] ?: return MockResponse.Builder().code(200).body(Buffer().write(model))
                    .throttleBody(64 * 1024, 100, TimeUnit.MILLISECONDS).build()
                return rest(range.removePrefix("bytes=").removeSuffix("-").toLong())
            }
        }
        val d = downloader()
        d.start(wifiOnly = false)
        val part = partOf(d)
        runBlocking { withTimeout(10_000) { while (part.length() == 0L) kotlinx.coroutines.delay(5) } }
        d.pause()
        d.resume()
        assertTrue(settled(d) is DownloadState.Ready)
        assertTrue(d.file.readBytes().contentEquals(model))
    }

    @Test fun losingWifiWhileOnWifiOnlyWaitsForIt() {
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(model)).throttleBody(64 * 1024, 100, TimeUnit.MILLISECONDS)
            .onResponseBody(SocketEffect.ShutdownConnection).build())
        val d = downloader()
        d.start(wifiOnly = true)
        runBlocking { withTimeout(10_000) { while (partOf(d).length() == 0L) kotlinx.coroutines.delay(5) } }
        wifi = false
        val state = settled(d)
        assertTrue("attend le Wi-Fi : $state", state is DownloadState.Waiting)
        assertTrue(partOf(d).exists())
    }

    @Test fun aRangeRefusedWithAShortPartDeletesThePart() {
        val d0 = downloader()
        File(dir, "lecture-avancee").mkdirs()
        partOf(d0).writeBytes(model.copyOf(1000))
        val d = downloader()
        assertEquals(DownloadState.Paused(1000), d.state.value)
        server.enqueue(MockResponse(code = 416))
        d.resume()
        assertEquals(DownloadState.Failed(DownloadFailure.NETWORK), settled(d))
        assertFalse(partOf(d).exists())
    }

    @Test fun aResumeFromAnotherByteIsNotAppended() {
        File(dir, "lecture-avancee").mkdirs()
        partOf(downloader()).writeBytes(model.copyOf(1000))
        val d = downloader()
        server.enqueue(MockResponse.Builder().code(206).addHeader("Content-Range", "bytes 0-${model.size - 1}/${model.size}").body(Buffer().write(model)).build())
        d.resume()
        assertEquals(DownloadState.Failed(DownloadFailure.NETWORK), settled(d))
        assertFalse(partOf(d).exists())
        assertFalse(d.file.exists())
    }
}
