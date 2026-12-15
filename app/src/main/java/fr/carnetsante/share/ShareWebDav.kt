package fr.carnetsante.share

import fr.carnetsante.core.ShareDav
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
 */
class ShareWebDav(target: ShareTarget, space: String, private val client: OkHttpClient = client()) : ShareTransport {
    private val root: String = target.spaceRoot(space)
    private val rootUrl: HttpUrl
    private val auth: String? = if (target.user.isNotEmpty()) Credentials.basic(target.user, target.secret, Charsets.UTF_8) else null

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
        private val OCTETS = "application/octet-stream".toMediaType()
        private val XML = "application/xml; charset=utf-8".toMediaType()

        /** The client of the transport: redirects are never followed (a captive portal or a moved store is an error), 30 s timeouts. */
        fun client(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun url(path: String): HttpUrl = (root + ShareDav.encodePath(path)).toHttpUrl()

    private fun request(path: String): Request.Builder =
        Request.Builder().url(url(path)).apply { if (auth != null) header("Authorization", auth) }

    /** Runs [request] and hands its response to [read]; maps the refused cleartext call to a French message. */
    private fun <T> call(request: Request, read: (Response) -> T): T = try {
        client.newCall(request).execute().use(read)
    } catch (e: UnknownServiceException) {
        if (request.url.isHttps) throw e else throw IOException(CLEARTEXT, e)
    }

    /** The error for an unexpected [code]. */
    private fun failure(code: Int): IOException = when (code) {
        401 -> IOException(UNAUTHORIZED)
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
        if (code == 409) { makeFolders(path); code = send() }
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

    override fun list(prefix: String): List<String> {
        val propfind = request(prefix).header("Depth", "1").method("PROPFIND", ShareDav.propfindBody().toRequestBody(XML)).build()
        val body = call(propfind) { response ->
            when (response.code) {
                207 -> response.body.bytes()
                404 -> null
                else -> throw failure(response.code)
            }
        } ?: return emptyList()
        return try { ShareDav.children(body, rootUrl.encodedPath, prefix) } catch (e: IllegalArgumentException) { throw IOException(e.message, e) }
    }
}
