package fr.carnetsante.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.util.Base64

/**
 * The recovery key of a carnet (rule 51, board CleSecours): the invitations of every protected profile, so that a new phone finds
 * them all again (board RetrouverCarnet). Made on [made] (epoch milliseconds). Like an invitation, it never holds the credentials
 * of an account: a profile kept with one's own WebDAV access or in a phone folder asks for that access again on the new phone.
 * Whoever holds it can read these profiles: it is shown, printed or copied, never kept on the phone.
 */
@Serializable
data class ShareRecovery(val made: Long, val invites: List<ShareInvite>) {
    /** Hides every key: a recovery key never reaches a log in clear. */
    override fun toString(): String = "ShareRecovery(made=$made, invites=$invites)"

    /** The QR text and the code to copy: `carnetsante-secours:1:` then the base64url JSON. */
    fun encode(): String = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(shareJson.encodeToString(this).toByteArray(Charsets.UTF_8))

    /** The ids of the profiles it opens. */
    val profileIds: Set<String> get() = invites.mapTo(LinkedHashSet()) { it.profileId }

    companion object {
        private const val PREFIX = "carnetsante-secours:1:"
        /** The start of every recovery key, whatever its version. */
        const val START = "carnetsante-secours:"
        private fun notKey() = IllegalArgumentException("Ce code n'est pas une clé de secours Carnet Santé.")

        /** True when [text] looks like a recovery key (to tell it from an invitation before reading it). */
        fun looksLike(text: String): Boolean = text.trim().startsWith(START)

        /** Reads a recovery key; throws [IllegalArgumentException] (French message) when it is not a valid one. */
        fun decode(text: String): ShareRecovery {
            val body = text.trim().filterNot { it.isWhitespace() }
            if (!body.startsWith(START)) throw notKey()
            if (!body.startsWith(PREFIX)) throw IllegalArgumentException("Cette clé de secours vient d'une version plus récente de Carnet Santé : mettez l'application à jour.")
            val key = try { shareJson.decodeFromString<ShareRecovery>(String(Base64.getUrlDecoder().decode(body.removePrefix(PREFIX)), Charsets.UTF_8)) } catch (e: Exception) { throw notKey() }
            if (key.invites.isEmpty()) throw notKey()
            // Each invitation passes the checks of a scanned one.
            val invites = key.invites.map { ShareInvite.decode(it.encode()) }
            if (invites.map { it.profileId }.toSet().size != invites.size) throw notKey()
            return key.copy(invites = invites)
        }
    }
}
