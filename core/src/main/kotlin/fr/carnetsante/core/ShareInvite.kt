package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.util.Base64

/**
 * What a QR code carries to join a shared profile: the transport, the space, the shared profile's id, the key (base64url, no
 * padding), the profile's name and, in turnkey mode (transport "webdav" only), the Nextcloud public [link]. Never the credentials of anyone's account: a
 * key-only invitation ([link] null) asks the joiner for their own access.
 */
@Serializable
data class ShareInvite(
    /** "webdav", "serveur" or "dossier". */
    val transport: String, val space: String, val profileId: String, val key: String, val profileName: String,
    val link: ShareLink? = null,
) {
    /** True when the invitation carries the access to the store (turnkey); false when the joiner types their own. */
    fun hasAccess(): Boolean = link != null

    /** Hides the key and, through [ShareLink.toString], the link password: an invitation never reaches a log or a report in clear. */
    override fun toString(): String = "ShareInvite(transport=$transport, space=$space, profileId=$profileId, key=***, profileName=$profileName, link=$link)"

    /** The QR text: `carnetsante-partage:2:` then the base64url JSON. */
    fun encode(): String = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(shareJson.encodeToString(this).toByteArray(Charsets.UTF_8))

    companion object {
        private const val PREFIX = "carnetsante-partage:2:"
        /** Version 1 carried the owner's credentials; it was never released. */
        private const val PREFIX_V1 = "carnetsante-partage:1:"
        private val TRANSPORTS = setOf("webdav", "serveur", "dossier")
        private fun notInvite() = IllegalArgumentException("Ce QR code n'est pas une invitation Carnet Santé.")

        /** Reads a QR text; throws [IllegalArgumentException] (French message) when it is not a valid, safe invitation. */
        fun decode(text: String): ShareInvite {
            if (text.startsWith(PREFIX_V1)) throw IllegalArgumentException("Cette invitation vient d'une version précédente de Carnet Santé : demandez-en une nouvelle.")
            if (!text.startsWith(PREFIX)) throw notInvite()
            val invite = try { shareJson.decodeFromString<ShareInvite>(String(Base64.getUrlDecoder().decode(text.removePrefix(PREFIX).trim()), Charsets.UTF_8)) } catch (e: Exception) { throw notInvite() }
            if (invite.space.isBlank() || invite.profileId.isBlank()) throw notInvite()
            val key = try { Base64.getUrlDecoder().decode(invite.key) } catch (e: IllegalArgumentException) { throw notInvite() }
            if (key.size != 32) throw IllegalArgumentException("La clé de l'invitation est invalide.")
            if (invite.transport !in TRANSPORTS) throw IllegalArgumentException("Le type de partage de l'invitation est inconnu.")
            val link = invite.link
            if (link != null && (invite.transport != "webdav" || !ShareNextcloud.isPublicRoot(link.url) || link.password.isBlank())) throw IllegalArgumentException("Le lien de l'invitation est invalide.")
            return invite
        }
    }
}
