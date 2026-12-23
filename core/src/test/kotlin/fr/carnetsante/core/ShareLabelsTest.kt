package fr.carnetsante.core

import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.*

class ShareLabelsTest {
    private val zone = ZoneId.of("Europe/Paris")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()
    private val tree = "content://com.android.externalstorage.documents/tree/primary%3ASyncthing%2FFamille%20Martin%2FCarnet"

    @Test fun storageKindFollowsTransportAndAccess() {
        assertEquals(ShareLabels.NEXTCLOUD, ShareLabels.kind(ShareTarget("webdav", "https://cloud.exemple.fr/remote.php/dav/files/c/Carnet%20sant%C3%A9", access = ShareAccess.OWNER, server = "https://cloud.exemple.fr")))
        assertEquals(ShareLabels.NEXTCLOUD, ShareLabels.kind(ShareTarget("webdav", "https://cloud.exemple.fr/public.php/dav/files/aB3/", "anonymous", "pw", ShareAccess.LINK)))
        assertEquals(ShareLabels.WEBDAV, ShareLabels.kind(ShareTarget("webdav", "https://nas.exemple.fr/dav/Carnet", "c", "pw")))
        assertEquals(ShareLabels.FOLDER, ShareLabels.kind(ShareFolder.target(tree)))
    }

    @Test fun storageNamesTheHostOrTheFolder() {
        assertEquals("Nextcloud · cloud.exemple.fr", ShareLabels.storage(ShareTarget("webdav", "https://cloud.exemple.fr/remote.php/dav/files/c/x", access = ShareAccess.OWNER, server = "https://cloud.exemple.fr")))
        assertEquals("Nextcloud · cloud.exemple.fr", ShareLabels.storage(ShareTarget("webdav", "https://cloud.exemple.fr/public.php/dav/files/aB3/", "anonymous", "pw", ShareAccess.LINK)))
        assertEquals("WebDAV · nas-maison.exemple.fr", ShareLabels.storage(ShareTarget("webdav", "https://nas-maison.exemple.fr/remote.php/dav/files/camille/Carnet", "c", "pw")))
        assertEquals("Dossier du téléphone · Syncthing/Famille Martin/Carnet", ShareLabels.storage(ShareFolder.target(tree), "Syncthing/Famille Martin/Carnet"))
        assertEquals("Dossier du téléphone", ShareLabels.storage(ShareFolder.target(tree)))
    }

    @Test fun storageDetailAndRevokeHintFollowTheAccess() {
        val owner = ShareTarget("webdav", "https://cloud.exemple.fr/remote.php/dav/files/c/x", "c", "app", ShareAccess.OWNER, "https://cloud.exemple.fr")
        val link = ShareTarget("webdav", "https://cloud.exemple.fr/public.php/dav/files/aB3/", "anonymous", "pw", ShareAccess.LINK)
        val own = ShareTarget("webdav", "https://nas.exemple.fr/dav/Carnet/", "c", "pw")
        val folder = ShareFolder.target(tree)
        assertEquals("Dossier « Carnet santé », lien de partage protégé par mot de passe", ShareLabels.storageDetail(owner))
        assertEquals("Lien de partage protégé par mot de passe", ShareLabels.storageDetail(link))
        assertEquals("Dossier « Carnet », avec l'accès de ce téléphone", ShareLabels.storageDetail(own))
        assertEquals("Avec l'accès de ce téléphone", ShareLabels.storageDetail(own.copy(url = "https://nas.exemple.fr/")))
        assertEquals("Aucun accès réseau : une autre app copie ce dossier", ShareLabels.storageDetail(folder))
        assertTrue(ShareLabels.revokeHint(owner)!!.contains("supprimez le lien de partage"))
        assertNull(ShareLabels.revokeHint(link))
        assertTrue(ShareLabels.revokeHint(own)!!.contains("sur le serveur"))
        assertTrue(ShareLabels.revokeHint(folder)!!.contains("dans l'autre app"))
        // Neither says anything of a credential.
        listOf(owner, link, own).forEach { t -> listOf(ShareLabels.storageDetail(t), ShareLabels.revokeHint(t).orEmpty()).forEach { assertFalse("pw" in it || "app" in it.split(' ')) } }
    }

    @Test fun folderNameIsTheLastSegmentDecoded() {
        assertEquals("Carnet", ShareLabels.folderName("https://nas.exemple.fr/remote.php/dav/files/camille/Carnet/"))
        assertEquals("Carnet santé", ShareLabels.folderName("https://nas.exemple.fr/dav/Carnet%20sant%C3%A9"))
        assertEquals("", ShareLabels.folderName("https://nas.exemple.fr/"))
    }

    @Test fun treePathOfTheInternalStorage() {
        assertEquals("Stockage interne/Syncthing/Famille Martin/Carnet", ShareLabels.treePath(tree))
        assertEquals("Syncthing/Famille Martin/Carnet", ShareLabels.treePath(tree, volume = false))
        assertEquals("Stockage interne", ShareLabels.treePath("content://com.android.externalstorage.documents/tree/primary%3A"))
        assertEquals("Carte mémoire/Carnet", ShareLabels.treePath("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3ACarnet"))
        // A plus sign is a plus sign, not a space.
        assertEquals("Stockage interne/A+B", ShareLabels.treePath("content://com.android.externalstorage.documents/tree/primary%3AA%2BB"))
        // Other providers name their folders by opaque ids: the app asks the provider instead.
        assertNull(ShareLabels.treePath("content://com.google.android.apps.docs.storage/tree/acc%3D1%3Bdoc%3Dencoded%3Dxyz"))
        assertNull(ShareLabels.treePath("not a uri"))
    }

    @Test fun hostOfAnAddress() {
        assertEquals("cloud.exemple.fr", ShareLabels.host("https://cloud.exemple.fr/index.php"))
        assertEquals("cloud.exemple.fr", ShareLabels.host("cloud.exemple.fr"))
        assertEquals("cloud.exemple.fr", ShareLabels.host(" https://cloud.exemple.fr "))
    }

    @Test fun syncedFollowsRule45() {
        val now = at(2026, 11, 12, 14, 30)
        assertEquals("Pas encore synchronisé", ShareLabels.synced(0, now, zone))
        assertEquals("Synchronisé à l'instant", ShareLabels.synced(now - 20_000, now, zone))
        assertEquals("Synchronisé à l'instant", ShareLabels.synced(now + 5_000, now, zone))
        assertEquals("Synchronisé il y a 2 min", ShareLabels.synced(now - 2 * 60_000, now, zone))
        assertEquals("Synchronisé il y a 59 min", ShareLabels.synced(now - 59 * 60_000, now, zone))
        assertEquals("Synchronisé à 8:04", ShareLabels.synced(at(2026, 11, 12, 8, 4), now, zone))
        assertEquals("Synchronisé hier à 21:15", ShareLabels.synced(at(2026, 11, 11, 21, 15), now, zone))
        assertEquals("Synchronisé le 3 nov. 2026", ShareLabels.synced(at(2026, 11, 3, 9, 0), now, zone))
        assertEquals("Synchronisé le 1er août 2026", ShareLabels.synced(at(2026, 8, 1, 9, 0), now, zone))
    }

    @Test fun freshnessChip() {
        val zone = java.time.ZoneId.of("Europe/Paris")
        val now = java.time.ZonedDateTime.of(2026, 12, 2, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val min = 60_000L
        assertEquals(ShareLabels.Fresh.OK to "À jour · vérifié il y a 1 min", ShareLabels.freshness(ShareStatus(lastSync = now - min), false, now, zone))
        assertEquals(ShareLabels.Fresh.OK to "À jour · vérifié à l'instant", ShareLabels.freshness(ShareStatus(lastSync = now - 5_000), false, now, zone))
        assertEquals(ShareLabels.Fresh.SYNCING to "Synchronisation…", ShareLabels.freshness(ShareStatus(lastSync = now - min), true, now, zone))
        assertEquals(ShareLabels.Fresh.OFFLINE to "Hors ligne · à jour il y a 3 h",
            ShareLabels.freshness(ShareStatus(lastSync = now - 180 * min, error = "Serveur introuvable.", offline = true), false, now, zone))
        assertEquals(ShareLabels.Fresh.OFFLINE to "Hors ligne", ShareLabels.freshness(ShareStatus(error = "x", offline = true), false, now, zone))
        assertEquals(ShareLabels.Fresh.FAILED to "À vérifier · à jour hier", ShareLabels.freshness(ShareStatus(lastSync = now - 30 * 60 * min, error = "x"), false, now, zone))
        assertEquals(ShareLabels.Fresh.NEVER to "Pas encore synchronisé", ShareLabels.freshness(null, false, now, zone))
        // Rule 55: a share closed by a removal waits, whatever else the status says.
        assertEquals(ShareLabels.Fresh.WAITING to "Partage en attente",
            ShareLabels.freshness(ShareStatus(lastSync = now - min, ended = ShareEnded(removed = false, by = "Téléphone de Camille", at = now)), true, now, zone))
        assertEquals(ShareLabels.Fresh.WAITING to "Retiré du partage",
            ShareLabels.freshness(ShareStatus(ended = ShareEnded(removed = true, by = "", at = now)), false, now, zone))
        assertEquals("le 28 nov. 2026", ShareLabels.ago(now - 4 * 24 * 60 * min, now, zone))
    }
}
