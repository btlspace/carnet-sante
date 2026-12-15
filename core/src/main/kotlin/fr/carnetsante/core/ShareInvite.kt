package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.net.URI
import java.util.Base64

/** What a QR code carries to join a shared profile: where the files are, the space, the shared profile's id, the key (base64url, no padding) and optional credentials. */
@Serializable
data class ShareInvite(
    /** "webdav", "serveur" or "dossier". */
    val transport: String, val url: String, val space: String, val profileId: String, val key: String,
    val user: String = "", val secret: String = "", val profileName: String,
) {
    /** The QR text: `carnetsante-partage:1:` then the base64url JSON. */
    fun encode(): String = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(shareJson.encodeToString(this).toByteArray(Charsets.UTF_8))

    companion object {
        private const val PREFIX = "carnetsante-partage:1:"
        private val TRANSPORTS = setOf("webdav", "serveur", "dossier")
        private val IPV4 = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")
        private fun notInvite() = IllegalArgumentException("Ce QR code n'est pas une invitation Carnet Santé.")

        /** Reads a QR text; throws [IllegalArgumentException] (French message) when it is not a valid, safe invitation. */
        fun decode(text: String): ShareInvite {
            if (!text.startsWith(PREFIX)) throw notInvite()
            val invite = try { shareJson.decodeFromString<ShareInvite>(String(Base64.getUrlDecoder().decode(text.removePrefix(PREFIX).trim()), Charsets.UTF_8)) } catch (e: Exception) { throw notInvite() }
            if (invite.space.isBlank() || invite.profileId.isBlank()) throw notInvite()
            val key = try { Base64.getUrlDecoder().decode(invite.key) } catch (e: IllegalArgumentException) { throw notInvite() }
            if (key.size != 32) throw IllegalArgumentException("La clé de l'invitation est invalide.")
            if (invite.transport !in TRANSPORTS) throw IllegalArgumentException("Le type de partage de l'invitation est inconnu.")
            if (!secureEnough(invite.url)) throw IllegalArgumentException("L'adresse du partage doit commencer par https:// (sauf sur le réseau local).")
            return invite
        }

        private fun secureEnough(url: String): Boolean {
            val uri = try { URI(url) } catch (e: Exception) { return false }
            val host = uri.host?.lowercase() ?: return false
            return when (uri.scheme?.lowercase()) { "https" -> true; "http" -> isLocalHost(host); else -> false }
        }
        private fun isLocalHost(host: String): Boolean {
            if (host == "localhost" || host.endsWith(".ts.net")) return true
            val p = IPV4.matchEntire(host)?.groupValues?.drop(1)?.map { it.toInt() } ?: return false
            return p.all { it <= 255 } && (p[0] == 10 || p[0] == 127 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168))
        }
    }
}
