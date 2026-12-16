package fr.carnetsante.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.URI

/**
 * The pure part of turnkey sharing over Nextcloud: the server address rule, Login Flow v2 answers, the user's WebDAV folder, the
 * OCS request and answer that create the public link, the public link's WebDAV root and the link password. The HTTP calls live
 * in the app (`ShareNextcloudClient`).
 */
object ShareNextcloud {
    /** The folder of the user's Nextcloud that holds the space folders. */
    const val FOLDER = "Carnet santé"
    /** Read, update, create, delete: never share (16). */
    const val PERMISSIONS = 15
    /** How long a Login Flow v2 token is valid: 20 minutes. */
    const val LOGIN_TIMEOUT_MS = 1_200_000L
    const val POLL_INTERVAL_MS = 2_000L

    private const val UNREADABLE = "Réponse de Nextcloud illisible."
    private const val OTHER_HOST = "Nextcloud renvoie vers une autre adresse : vérifiez l'adresse du serveur."
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789-_.!"
    private const val SYMBOLS = "-_.!"
    private const val PASSWORD_LENGTH = 24
    private val TOKEN = Regex("[A-Za-z0-9]+")
    private val SHARE_ID = Regex("[A-Za-z0-9:_-]+")
    private val INDEX_PHP = Regex("/index\\.php(/.*)?$")
    private val PUBLIC_PATH = Regex(".*/public\\.php/dav/files/[A-Za-z0-9]+/?")

    /**
     * The Nextcloud base URL from what the user typed: trimmed, `https://` added when there is no scheme, `/index.php` and what
     * follows cut, no trailing `/`. A query, a fragment, credentials in the address or an address [ShareDav.isSecureUrl] refuses
     * throws [IllegalArgumentException].
     */
    fun server(input: String): String {
        val bad = IllegalArgumentException("Adresse Nextcloud invalide : elle doit commencer par https://.")
        val text = input.trim().let { if ("://" in it) it else "https://$it" }
        val uri = try { URI(text) } catch (e: Exception) { throw bad }
        if (uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null || uri.host.isNullOrEmpty()) throw bad
        if (!ShareDav.isSecureUrl(text)) throw bad
        val path = (uri.rawPath ?: "").replace(INDEX_PHP, "").trimEnd('/')
        return "${uri.scheme.lowercase()}://${uri.rawAuthority}$path"
    }

    /** Where Login Flow v2 starts (POST). */
    fun loginStartUrl(server: String): String = "$server/index.php/login/v2"

    /** The answer that starts Login Flow v2: the [login] page (opened in the browser) and the poll [endpoint] with its [token]. */
    data class LoginStart(val login: String, val endpoint: String, val token: String) {
        override fun toString(): String = "LoginStart(login=$login, endpoint=$endpoint, token=***)"
    }

    /** Reads the answer of [loginStartUrl]; the login page and the poll endpoint must be on the host and port of [server]. */
    fun parseLoginStart(body: ByteArray, server: String): LoginStart {
        val root = obj(parse(body))
        val poll = obj(root["poll"])
        val start = LoginStart(string(root["login"]), string(poll["endpoint"]), string(poll["token"]))
        if (!sameOrigin(start.login, server) || !sameOrigin(start.endpoint, server)) throw IllegalArgumentException(OTHER_HOST)
        return start
    }

    /** What Login Flow v2 gives once the user granted access. [toString] hides [appPassword]. */
    data class LoginResult(val server: String, val loginName: String, val appPassword: String) {
        override fun toString(): String = "LoginResult(server=$server, loginName=$loginName, appPassword=***)"
    }

    /** Reads the 200 answer of the poll endpoint; its `server`, normalized by [server], must be on the host and port of [server]. */
    fun parseLoginResult(body: ByteArray, server: String): LoginResult {
        val root = obj(parse(body))
        val returned = string(root["server"])
        val loginName = string(root["loginName"])
        val appPassword = string(root["appPassword"])
        val normalized = try { server(returned) } catch (e: IllegalArgumentException) { throw IllegalArgumentException(OTHER_HOST) }
        if (!sameOrigin(normalized, server)) throw IllegalArgumentException(OTHER_HOST)
        return LoginResult(normalized, loginName, appPassword)
    }

    /**
     * The OCS endpoint that tells who is signed in (GET, headers `OCS-APIRequest: true` and `Accept: application/json`). Its user id
     * names the WebDAV folder: the login name of Login Flow v2 is what the user typed, which can be an e-mail address or, with LDAP
     * or SSO, differ from the user id.
     */
    fun userUrl(server: String): String = "$server/ocs/v2.php/cloud/user?format=json"

    /**
     * Reads the user id (`ocs.data.id`) from the answer of [userUrl]. A failure status throws [IOException] with a French message;
     * an unreadable answer, or an id [davFolder] could not use, throws [IllegalArgumentException].
     */
    fun parseUserId(body: ByteArray): String {
        val ocs = obj(obj(parse(body))["ocs"])
        val code = int(obj(ocs["meta"])["statuscode"])
        if (code != 100 && code != 200) throw IOException("Nextcloud a répondu $code.")
        val id = string(obj(ocs["data"])["id"])
        if ('/' in id || id == "." || id == "..") throw IllegalArgumentException(UNREADABLE)
        return id
    }

    /**
     * The user's WebDAV folder that holds the space folders: `{server}/remote.php/dav/files/{userId}/Carnet santé`, encoded.
     * [userId] is the id [parseUserId] reads, not the login name.
     */
    fun davFolder(server: String, userId: String): String {
        if (userId.isBlank() || '/' in userId || userId == "." || userId == "..") throw IllegalArgumentException(UNREADABLE)
        return "$server/remote.php/dav/files/" + ShareDav.encodePath(userId) + "/" + ShareDav.encodePath(FOLDER)
    }

    /** The OCS endpoint that creates a share (POST, headers `OCS-APIRequest: true` and `Accept: application/json`). */
    fun sharesUrl(server: String): String = "$server/ocs/v2.php/apps/files_sharing/api/v1/shares?format=json"

    /** The form that creates a password-protected public link with read, update, create and delete on the folder of [space]. */
    fun shareForm(space: String, password: String): List<Pair<String, String>> =
        listOf("path" to "/$FOLDER/$space", "shareType" to "3", "permissions" to "$PERMISSIONS", "password" to password)

    /** A public link created by the OCS Share API: its share [id], its [token] and the [permissions] Nextcloud granted. */
    data class LinkShare(val id: String, val token: String, val permissions: Int)

    /**
     * Reads the OCS answer of [sharesUrl]. A failure status throws [IOException] with a French message, and so does a link without
     * every permission of [PERMISSIONS]; an unreadable answer throws [IllegalArgumentException].
     */
    fun parseShare(body: ByteArray): LinkShare {
        val ocs = obj(obj(parse(body))["ocs"])
        val code = int(obj(ocs["meta"])["statuscode"])
        when (code) {
            100, 200 -> {}
            403 -> throw IOException("Nextcloud refuse de créer le lien public : l'administrateur limite peut-être les liens publics ou leur mot de passe.")
            404 -> throw IOException("Le dossier du partage est introuvable sur Nextcloud.")
            else -> throw IOException("Nextcloud a répondu $code.")
        }
        val data = obj(ocs["data"])
        val id = shareId(data["id"]) ?: throw IllegalArgumentException(UNREADABLE)
        val token = string(data["token"]).takeIf { TOKEN.matches(it) } ?: throw IllegalArgumentException(UNREADABLE)
        val permissions = int(data["permissions"])
        if ((permissions and PERMISSIONS) != PERMISSIONS) throw IOException("Nextcloud n'a pas accordé l'écriture au lien public : l'administrateur limite peut-être les liens publics.")
        return LinkShare(id, token, permissions)
    }

    /**
     * The share id of a link that [parseShare] refused although Nextcloud created it (fewer permissions than [PERMISSIONS]), so
     * that the app deletes it; null when the answer is not a success or holds no readable id. Never throws.
     */
    fun createdShareId(body: ByteArray): String? = try {
        val ocs = obj(obj(parse(body))["ocs"])
        val code = int(obj(ocs["meta"])["statuscode"])
        if (code != 100 && code != 200) null
        else shareId(obj(ocs["data"])["id"])
    } catch (e: Exception) { null }

    /** A share id: a JSON string or whole number matching [SHARE_ID]; null for anything else (`null`, `true`, `1.5`, an object). */
    private fun shareId(e: JsonElement?): String? {
        val p = e as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        if (!p.isString && p.longOrNull == null) return null
        return p.content.takeIf { SHARE_ID.matches(it) }
    }

    /** The OCS endpoint of the share [id] (DELETE revokes the link; same headers as [sharesUrl]). */
    fun shareUrl(server: String, id: String): String {
        require(SHARE_ID.matches(id)) { UNREADABLE }
        return "$server/ocs/v2.php/apps/files_sharing/api/v1/shares/$id?format=json"
    }

    /** The WebDAV root of the public link [token] (Nextcloud 29 or later). */
    fun publicRoot(server: String, token: String): String = "$server/public.php/dav/files/$token/"

    /** True for a [ShareDav.isSecureUrl] address with no query, fragment or credentials whose path ends with `/public.php/dav/files/{token}/`. */
    fun isPublicRoot(url: String): Boolean {
        if (!ShareDav.isSecureUrl(url)) return false
        val uri = try { URI(url) } catch (e: Exception) { return false }
        if (uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) return false
        return PUBLIC_PATH.matches(uri.rawPath ?: "")
    }

    /**
     * A fresh 24-character link password from [ALPHABET], drawn by rejection sampling (no modulo bias) and redrawn until it holds
     * an upper-case letter, a lower-case letter, a digit and a symbol.
     */
    fun linkPassword(random: (Int) -> ByteArray = Crypto::randomBytes): String {
        val limit = 256 - 256 % ALPHABET.length
        while (true) {
            val out = StringBuilder(PASSWORD_LENGTH)
            while (out.length < PASSWORD_LENGTH) {
                for (b in random(32)) {
                    val v = b.toInt() and 0xff
                    if (v < limit) out.append(ALPHABET[v % ALPHABET.length])
                    if (out.length == PASSWORD_LENGTH) break
                }
            }
            if (out.any { it.isUpperCase() } && out.any { it.isLowerCase() } && out.any { it.isDigit() } && out.any { it in SYMBOLS }) return out.toString()
        }
    }

    /**
     * The target of the sharing phone once it signed in ([login], whose user id is [userId]) and created the public link [share]
     * with [password]. The folder uses [userId]; Basic auth uses the login name.
     */
    fun ownerTarget(login: LoginResult, userId: String, share: LinkShare, password: String): ShareTarget = ShareTarget(
        transport = "webdav", url = davFolder(login.server, userId), user = login.loginName, secret = login.appPassword,
        access = ShareAccess.OWNER, server = login.server, link = ShareLink(publicRoot(login.server, share.token), password), linkId = share.id,
    )

    /** The target of a phone that joined with the public [link] of an invitation. */
    fun linkTarget(transport: String, link: ShareLink): ShareTarget =
        ShareTarget(transport, link.url, "anonymous", link.password, ShareAccess.LINK)

    private fun parse(body: ByteArray): JsonElement =
        try { shareJson.parseToJsonElement(String(body, Charsets.UTF_8)) } catch (e: Exception) { throw IllegalArgumentException(UNREADABLE) }

    private fun obj(e: JsonElement?): JsonObject = e as? JsonObject ?: throw IllegalArgumentException(UNREADABLE)

    private fun string(e: JsonElement?): String =
        (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException(UNREADABLE)

    private fun int(e: JsonElement?): Int = (e as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: throw IllegalArgumentException(UNREADABLE)

    /** True when [url] is a secure address with the same scheme, host and port as [server]. */
    private fun sameOrigin(url: String, server: String): Boolean {
        if (!ShareDav.isSecureUrl(url)) return false
        val a = try { URI(url) } catch (e: Exception) { return false }
        val b = try { URI(server) } catch (e: Exception) { return false }
        if (a.rawUserInfo != null) return false
        return a.scheme.equals(b.scheme, true) && a.host.equals(b.host, true) && port(a) == port(b)
    }

    private fun port(u: URI): Int = if (u.port != -1) u.port else if (u.scheme.equals("https", true)) 443 else 80
}
