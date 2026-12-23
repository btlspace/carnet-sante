package fr.carnetsante.share

import fr.carnetsante.core.ShareAccess
import fr.carnetsante.core.ShareDav
import fr.carnetsante.core.ServerClock
import fr.carnetsante.core.ShareTarget
import fr.carnetsante.core.ShareTransport
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit

/**
 * The files of one space on a WebDAV store (Nextcloud, a NAS…), over OkHttp: blocking calls, to run on `Dispatchers.IO`.
 * Paths are relative to the space root ([ShareTarget.spaceRoot]); the XML and URL rules live in [ShareDav]. No Android import
 * here: the class also compiles and runs on a plain JVM.
 *
 * In link mode ([ShareAccess.LINK], a Nextcloud public link) the space root is the link itself, every request carries
 * `X-Requested-With: XMLHttpRequest` (Nextcloud answers 401 to a non-GET request on a public link without it) and the Basic
 * credentials `anonymous` / link password of the target; a 401, or a listing whose space root is gone, means the link was deleted
 * or its password changed.
 */
class ShareWebDav(target: ShareTarget, space: String, private val client: OkHttpClient = client()) : ShareTransport {
    private val root: String = target.spaceRoot(space)
    private val rootUrl: HttpUrl
    private val auth: String? = if (target.user.isNotEmpty()) Credentials.basic(target.user, target.secret, Charsets.UTF_8) else null
    private val linkMode: Boolean = target.access == ShareAccess.LINK

    init {
        require(ShareDav.isSecureUrl(root)) { NOT_SECURE }
        require(space.isNotBlank() && '/' !in space && '?' !in space && '#' !in space && space != "." && space != "..") { NOT_SECURE }
        rootUrl = try { root.toHttpUrl() } catch (e: IllegalArgumentException) { throw IllegalArgumentException(NOT_SECURE) }
    }

    companion object {
        private const val NOT_SECURE = "L'adresse du partage doit commencer par https:// (sauf sur le réseau local)."
        private const val EXISTS = "Ce paquet existe déjà sur le stockage."
        private const val UNAUTHORIZED = "Le stockage refuse l'identifiant ou le mot de passe d'application."
        private const val REDIRECT = "Le stockage redirige vers une autre adresse : vérifiez l'adresse du partage."
        private const val CLEARTEXT = "L'adresse du partage doit commencer par https://."
        private const val LINK_GONE = "Le lien de partage n'existe plus ou son mot de passe a changé : demandez une nouvelle invitation."
        private val OCTETS = "application/octet-stream".toMediaType()
        private val XML = "application/xml; charset=utf-8".toMediaType()

        /** Longest a whole request may take (a PDF of tens of MB on a slow connection), then it fails as « Le stockage ne répond pas ». */
        const val CALL_TIMEOUT_MINUTES = 5L

        /**
         * The client of the transport: redirects are never followed (a captive portal or a moved store is an error), 30 s without
         * any byte, and at most [CALL_TIMEOUT_MINUTES] for a whole request (a store that sends a trickle never ends otherwise).
         */
        fun client(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            .build()
    }

    private fun url(path: String): HttpUrl = (root + ShareDav.encodePath(path)).toHttpUrl()

    private fun request(path: String): Request.Builder =
        Request.Builder().url(url(path)).apply {
            if (auth != null) header("Authorization", auth)
            if (linkMode) header("X-Requested-With", "XMLHttpRequest")
        }

    @Volatile private var clock: ServerClock? = null

    /**
     * Keeps the store's time from the `Date` header of [response], paired with this phone's time halfway between sending and
     * receiving (the header is to the second: a few hundred milliseconds of travel do not matter).
     */
    private fun noteClock(response: Response) {
        val server = runCatching { response.headers.getDate("Date")?.time }.getOrNull() ?: return
        clock = ServerClock(server, (response.sentRequestAtMillis + response.receivedResponseAtMillis) / 2)
    }

    override fun serverClock(): ServerClock? = clock

    /** Runs [request] and hands its response to [read]; maps the refused cleartext call to a French message. */
    private fun <T> call(request: Request, read: (Response) -> T): T = try {
        client.newCall(request).execute().use { response -> noteClock(response); read(response) }
    } catch (e: UnknownServiceException) {
        if (request.url.isHttps) throw e else throw IOException(CLEARTEXT, e)
    }

    /** The error for an unexpected [code]. */
    private fun failure(code: Int): IOException = when (code) {
        401 -> IOException(if (linkMode) LINK_GONE else UNAUTHORIZED)
        in 300..399 -> IOException(REDIRECT)
        else -> IOException("Le stockage a répondu $code.")
    }

    override fun put(path: String, bytes: ByteArray, overwrite: Boolean) {
        fun send(): Int {
            val builder = request(path).put(bytes.toRequestBody(OCTETS))
            if (!overwrite) builder.header("If-None-Match", "*")
            return call(builder.build()) { it.code }
        }
        var code = send()
        // A missing parent folder: 409 per RFC 4918, but Nextcloud answers 404 to a PUT into a folder that does not exist.
        if (code == 409 || code == 404) { makeFolders(path); code = send() }
        when {
            code in 200..299 -> return
            code == 412 && !overwrite -> {
                val stored = get(path)
                if (stored != null && stored.contentEquals(bytes)) return
                throw IllegalStateException(EXISTS)
            }
            else -> throw failure(code)
        }
    }

    /** Creates the space root and every folder above [path] (MKCOL; 405 means it already exists). */
    private fun makeFolders(path: String) {
        val segments = path.split('/').dropLast(1)
        val folders = listOf("") + segments.indices.map { segments.subList(0, it + 1).joinToString("/") + "/" }
        for (folder in folders) {
            val code = call(request(folder).method("MKCOL", null).build()) { it.code }
            if (code != 201 && code != 405 && code !in 200..299) throw failure(code)
        }
    }

    override fun get(path: String): ByteArray? = call(request(path).get().build()) { response ->
        when (response.code) {
            200 -> response.body.bytes()
            404 -> null
            else -> throw failure(response.code)
        }
    }

    /** DELETE of the file or folder [path] (a folder goes with what it holds); 404 (already gone) is not an error. */
    override fun delete(path: String) {
        require(path.isNotEmpty()) { "Chemin de partage invalide." }   // never the space root itself
        val code = call(request(path).delete().build()) { it.code }
        if (code !in 200..299 && code != 404) throw failure(code)
    }

    override fun list(prefix: String): List<String> {
        val propfind = request(prefix).header("Depth", "1").method("PROPFIND", ShareDav.propfindBody().toRequestBody(XML)).build()
        val body = call(propfind) { response ->
            when (response.code) {
                207 -> response.body.bytes()
                404 -> null
                else -> throw failure(response.code)
            }
        } ?: return if (linkMode && !rootExists()) throw IOException(LINK_GONE) else emptyList()
        return try { ShareDav.children(body, rootUrl.encodedPath, prefix) } catch (e: IllegalArgumentException) { throw IOException(e.message, e) }
    }

    /** Whether the space root answers a depth-0 PROPFIND (a deleted public link answers 404 for every path). */
    private fun rootExists(): Boolean {
        val propfind = request("").header("Depth", "0").method("PROPFIND", ShareDav.propfindBody().toRequestBody(XML)).build()
        return call(propfind) { response ->
            when (response.code) {
                207 -> true
                404 -> false
                else -> throw failure(response.code)
            }
        }
    }
}
