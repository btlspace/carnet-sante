package fr.carnetsante.share

import fr.carnetsante.core.ShareDav
import fr.carnetsante.core.ShareNextcloud
import fr.carnetsante.core.ShareTarget
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.UnknownServiceException

/**
 * The HTTP calls of turnkey sharing over Nextcloud, over OkHttp: Login Flow v2 (start, poll, wait) and the creation of the share
 * folder and its password-protected public link. Blocking calls, to run on `Dispatchers.IO`; the JSON and URL rules live in
 * [ShareNextcloud]. Redirects are never followed ([ShareWebDav.client]). No Android import: the class also compiles and runs on a
 * plain JVM. No message of an exception thrown here holds the app password or the link password.
 *
 * [server] arguments are Nextcloud base URLs as [ShareNextcloud.server] returns them.
 */
class ShareNextcloudClient(private val client: OkHttpClient = ShareWebDav.client()) {
    companion object {
        /** Nextcloud names the app password after the user agent of the Login Flow. */
        const val USER_AGENT = "Carnet Santé (Android)"
        const val LOGIN_TIMEOUT_MS = ShareNextcloud.LOGIN_TIMEOUT_MS
        const val POLL_INTERVAL_MS = ShareNextcloud.POLL_INTERVAL_MS
        private const val EXPIRED = "La connexion à Nextcloud a expiré : recommencez."
        private const val APP_PASSWORD_REFUSED = "Nextcloud refuse le mot de passe d'application : reconnectez-vous."
        private const val CLEARTEXT = "L'adresse Nextcloud doit commencer par https://."
        private const val BAD_SPACE = "Nom de dossier de partage invalide."
    }

    /** An HTTP answer that is an error in itself (not a connection failure): never retried by [awaitLogin]. */
    private class HttpError(message: String) : IOException(message)

    /**
     * A request with the user agent [USER_AGENT]. Its « é » is not ASCII, which [Request.Builder.header] refuses: it is sent as
     * UTF-8 bytes, which Nextcloud shows as is in the name of the app password.
     */
    private fun request(url: String): Request.Builder =
        Request.Builder().url(url).headers(Headers.Builder().addUnsafeNonAscii("User-Agent", USER_AGENT).build())

    /** Runs [request] and hands its response to [read]; maps the refused cleartext call to a French message. */
    private fun <T> call(request: Request, read: (Response) -> T): T = try {
        client.newCall(request).execute().use(read)
    } catch (e: UnknownServiceException) {
        if (request.url.isHttps) throw e else throw HttpError(CLEARTEXT)
    }

    /**
     * Starts Login Flow v2 on [server]: the login page to open in the browser and the poll endpoint. A login page or endpoint on
     * another host throws [IllegalArgumentException] (from [ShareNextcloud.parseLoginStart]).
     */
    fun startLogin(server: String): ShareNextcloud.LoginStart {
        val post = request(ShareNextcloud.loginStartUrl(server)).post(ByteArray(0).toRequestBody(null)).build()
        val body = call(post) { response ->
            if (response.code != 200) throw HttpError("Nextcloud a répondu ${response.code} : vérifiez l'adresse du serveur.")
            response.body.bytes()
        }
        return ShareNextcloud.parseLoginStart(body, server)
    }

    /** Polls Login Flow v2 once: null while the user has not granted access yet (404), the login once granted (200). */
    fun pollLogin(start: ShareNextcloud.LoginStart, server: String): ShareNextcloud.LoginResult? {
        val post = request(start.endpoint).post(FormBody.Builder().add("token", start.token).build()).build()
        val body = call(post) { response ->
            when (response.code) {
                200 -> response.body.bytes()
                404 -> null
                else -> throw HttpError("Nextcloud a répondu ${response.code}.")
            }
        } ?: return null
        return ShareNextcloud.parseLoginResult(body, server)
    }

    /**
     * Polls Login Flow v2 every [intervalMs] until the user grants access, and returns the login. A connection failure while
     * polling is retried until the deadline; an HTTP error other than 404 is thrown. Past [timeoutMs] (the token's validity),
     * throws `IOException` « expiré » with no poll after the deadline. Cancel by interrupting the thread (the caller runs this in
     * `runInterruptible(Dispatchers.IO)`): [InterruptedException] from [sleep] propagates, and so does an interrupt that ends a
     * poll in flight.
     */
    fun awaitLogin(
        start: ShareNextcloud.LoginStart, server: String, timeoutMs: Long = LOGIN_TIMEOUT_MS, intervalMs: Long = POLL_INTERVAL_MS,
        sleep: (Long) -> Unit = Thread::sleep, now: () -> Long = System::currentTimeMillis,
    ): ShareNextcloud.LoginResult {
        val deadline = now() + timeoutMs
        while (true) {
            if (Thread.interrupted()) throw InterruptedException()
            if (now() >= deadline) throw IOException(EXPIRED)
            val result = try {
                pollLogin(start, server)
            } catch (e: HttpError) {
                throw e
            } catch (e: IOException) {
                if (Thread.interrupted()) throw InterruptedException()
                null
            }
            if (result != null) return result
            sleep(intervalMs)
        }
    }

    /**
     * Creates the folder of [space] in the user's « Carnet santé » folder and a password-protected public link on it (read,
     * update, create, delete), and returns the target of the sharing phone. A link Nextcloud grants with fewer permissions, or an
     * OCS failure, throws [IOException] with a French message ([ShareNextcloud.parseShare]).
     */
    fun createLink(login: ShareNextcloud.LoginResult, space: String): ShareTarget {
        require(space.isNotBlank() && '/' !in space && '?' !in space && '#' !in space && space != "." && space != "..") { BAD_SPACE }
        val auth = Credentials.basic(login.loginName, login.appPassword, Charsets.UTF_8)
        val folder = ShareNextcloud.davFolder(login.server, login.loginName)
        for (url in listOf("$folder/", "$folder/${ShareDav.encodePath(space)}/")) {
            val mkcol = request(url).header("Authorization", auth).method("MKCOL", null).build()
            when (val code = call(mkcol) { it.code }) {
                201, 405 -> {}
                401 -> throw HttpError(APP_PASSWORD_REFUSED)
                else -> throw HttpError("Nextcloud a répondu $code.")
            }
        }
        val password = ShareNextcloud.linkPassword()
        val form = FormBody.Builder().apply { for ((k, v) in ShareNextcloud.shareForm(space, password)) add(k, v) }.build()
        val post = request(ShareNextcloud.sharesUrl(login.server)).header("Authorization", auth)
            .header("OCS-APIRequest", "true").header("Accept", "application/json").post(form).build()
        // OCS v2 answers its failures with an HTTP error code and a JSON body: read the body whatever the code.
        val (code, body) = call(post) { response -> response.code to if (response.code in 300..399) ByteArray(0) else response.body.bytes() }
        if (code == 401) throw HttpError(APP_PASSWORD_REFUSED)
        val share = if (code in 200..299) {
            ShareNextcloud.parseShare(body)
        } else {
            try { ShareNextcloud.parseShare(body) } catch (e: IllegalArgumentException) { throw HttpError("Nextcloud a répondu $code.") }
            throw HttpError("Nextcloud a répondu $code.")
        }
        return ShareNextcloud.ownerTarget(login, share, password)
    }
}
