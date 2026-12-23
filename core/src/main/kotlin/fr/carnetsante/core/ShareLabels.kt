package fr.carnetsante.core

import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The words the sharing screens use for a share (mockup page `partage`, rules 42 and 45): the storage type and where it is, the
 * folder picked on the phone, when the profile was last synced. Pure text, so it is tested on the JVM.
 */
object ShareLabels {
    const val NEXTCLOUD = "Nextcloud"
    const val WEBDAV = "WebDAV"
    const val FOLDER = "Dossier du téléphone"
    private const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
    private val MONTHS = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")

    /** The storage type of [target], as its tile names it: Nextcloud (turnkey, either side), WebDAV (own access) or the phone folder. */
    fun kind(target: ShareTarget): String = when {
        target.transport == ShareFolder.TRANSPORT -> FOLDER
        target.access == ShareAccess.OWNER || target.access == ShareAccess.LINK -> NEXTCLOUD
        else -> WEBDAV
    }

    /** « Nextcloud · cloud.exemple.fr », « WebDAV · nas.exemple.fr » or « Dossier du téléphone · [folderPath] » (the type alone without a path). */
    fun storage(target: ShareTarget, folderPath: String = ""): String = when (kind(target)) {
        NEXTCLOUD -> "$NEXTCLOUD · ${host(target.server.ifEmpty { target.url })}"
        WEBDAV -> "$WEBDAV · ${host(target.url)}"
        else -> if (folderPath.isEmpty()) FOLDER else "$FOLDER · $folderPath"
    }

    /**
     * The second line of the storage row of an active share: the Nextcloud folder and its protected link (the sharing phone), the
     * protected link (a phone that joined with it), the WebDAV folder reached with this phone's own access, or for a phone folder
     * that no network is used.
     */
    fun storageDetail(target: ShareTarget): String = when {
        target.transport == ShareFolder.TRANSPORT -> "Aucun accès réseau : une autre app copie ce dossier"
        target.access == ShareAccess.OWNER -> "Dossier « ${ShareNextcloud.FOLDER} », lien de partage protégé par mot de passe"
        target.access == ShareAccess.LINK -> "Lien de partage protégé par mot de passe"
        else -> folderName(target.url).let { if (it.isEmpty()) "Avec l'accès de ce téléphone" else "Dossier « $it », avec l'accès de ce téléphone" }
    }

    /** How to cut a phone's access, said under « Quitter le partage »; null for a phone that joined through a link (it cannot). */
    fun revokeHint(target: ShareTarget): String? = when {
        target.transport == ShareFolder.TRANSPORT -> "Pour couper l'accès d'un téléphone, arrêtez la copie de ce dossier vers lui dans l'autre app."
        target.access == ShareAccess.OWNER -> "Pour couper l'accès de tous les téléphones, supprimez le lien de partage du dossier « ${ShareNextcloud.FOLDER} » dans Nextcloud."
        target.access == ShareAccess.LINK -> null
        else -> "Pour couper l'accès d'un téléphone, retirez son accès au dossier sur le serveur."
    }

    /** The host of [address] (typed with or without `https://`), or the address itself when it has none. */
    fun host(address: String): String {
        val text = address.trim()
        val withScheme = if ("://" in text) text else "https://$text"
        return runCatching { URI(withScheme).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: text
    }

    /** The last folder of the WebDAV address [url], decoded (« Carnet »), or "" for a server root. */
    fun folderName(url: String): String =
        runCatching { URI(url.trim()).path.orEmpty() }.getOrDefault("").trimEnd('/').substringAfterLast('/')

    /**
     * The readable path of a folder picked in the phone's own storage (`content://com.android.externalstorage.documents/tree/primary%3A…`):
     * « Stockage interne/Syncthing/Carnet », or without its volume with [volume] false. Null for any other provider, whose document
     * ids say nothing readable (the app then asks the provider for the folder's name).
     */
    fun treePath(treeUri: String, volume: Boolean = true): String? {
        val uri = runCatching { URI(treeUri) }.getOrNull() ?: return null
        if (uri.scheme != "content" || uri.rawAuthority != EXTERNAL_STORAGE) return null
        val raw = uri.rawPath.orEmpty().removePrefix("/tree/").substringBefore('/')
        if (raw.isEmpty() || ':' !in decode(raw)) return null
        val id = decode(raw)
        val root = if (id.substringBefore(':') == "primary") "Stockage interne" else "Carte mémoire"
        val path = id.substringAfter(':').trim('/')
        return when {
            !volume -> path.ifEmpty { root }
            path.isEmpty() -> root
            else -> "$root/$path"
        }
    }

    /** Percent-decoding of a URI segment, where `+` stays a plus sign. */
    private fun decode(segment: String): String = URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8)

    /**
     * When [lastSync] (ms) was, seen at [now] in [zone] (rule 45: « 8:04 », « 12 nov. 2026 »): « Synchronisé à l'instant », « il y a
     * 2 min », « à 8:04 » the same day, « hier à 21:15 », else « le 3 nov. 2026 »; « Pas encore synchronisé » before the first sync.
     */
    fun synced(lastSync: Long, now: Long, zone: ZoneId): String {
        if (lastSync <= 0) return "Pas encore synchronisé"
        val minutes = (now - lastSync) / 60_000
        if (minutes < 1) return "Synchronisé à l'instant"
        if (minutes < 60) return "Synchronisé il y a $minutes min"
        val then = Instant.ofEpochMilli(lastSync).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = "${then.hour}:${"%02d".format(java.util.Locale.ROOT, then.minute)}"
        return when (then.toLocalDate()) {
            today -> "Synchronisé à $time"
            today.minusDays(1) -> "Synchronisé hier à $time"
            else -> "Synchronisé le ${day(then.toLocalDate())}"
        }
    }

    /** « 12 nov. 2026 », « 1er août 2026 » (rule 45). */
    fun day(date: LocalDate): String =
        "${if (date.dayOfMonth == 1) "1er" else date.dayOfMonth.toString()} ${MONTHS[date.monthValue - 1]} ${date.year}"

    /** The state a freshness chip shows (rule 50): checked, being synced, offline, failed otherwise, never synced yet, waiting, paused (rule 60). */
    enum class Fresh { OK, SYNCING, OFFLINE, FAILED, NEVER, WAITING, PAUSED }

    /**
     * The freshness chip of a shared profile (rule 50, boards AccueilPartage*): « À jour · vérifié il y a 1 min », « Synchronisation… »,
     * « Hors ligne · à jour il y a 3 h », « À vérifier · à jour il y a 2 h » (another failure: the share page says which), or
     * « Pas encore synchronisé ».
     */
    fun freshness(status: ShareStatus?, syncing: Boolean, now: Long, zone: ZoneId): Pair<Fresh, String> {
        val last = status?.lastSync ?: 0L
        val error = status?.error.orEmpty()
        val ended = status?.ended
        return when {
            // Rule 55: a share closed by a removal waits for the new QR code (or for the user's choice, on the phone removed).
            ended != null -> Fresh.WAITING to (if (ended.removed) "Retiré du partage" else "Partage en attente")
            // Rule 60: paused by the restore of a file, until « Reprendre ».
            status?.restored != null -> Fresh.PAUSED to "Partage en pause"
            syncing -> Fresh.SYNCING to "Synchronisation…"
            error.isNotEmpty() && status?.offline == true -> Fresh.OFFLINE to (if (last > 0) "Hors ligne · à jour ${ago(last, now, zone)}" else "Hors ligne")
            error.isNotEmpty() -> Fresh.FAILED to (if (last > 0) "À vérifier · à jour ${ago(last, now, zone)}" else "À vérifier")
            last <= 0 -> Fresh.NEVER to "Pas encore synchronisé"
            else -> Fresh.OK to "À jour · vérifié ${ago(last, now, zone)}"
        }
    }

    /** « à l'instant », « il y a 5 min », « il y a 3 h » within a day, « hier », else « le 3 nov. 2026 » (rule 45). */
    fun ago(time: Long, now: Long, zone: ZoneId): String {
        val minutes = (now - time) / 60_000
        if (minutes < 1) return "à l'instant"
        if (minutes < 60) return "il y a $minutes min"
        if (minutes < 24 * 60) return "il y a ${minutes / 60} h"
        val then = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return if (then == today.minusDays(1)) "hier" else "le ${day(then)}"
    }
}
