package fr.carnetsante

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import fr.carnetsante.core.*
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.Base64

/** The sharing pages of mockup page `partage` (boards PartageStockage, PartageRejoindre, PartageInvitation, PartageActif, Partage). */
class ShareScreensTest {
    @get:Rule val compose = createComposeRule()
    private val tree: Uri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ASyncthing%2FCarnet")
    private val key = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })
    private val keyOnly = ShareInvite("webdav", "space1", "p1", key, "Léo Martin")
    private val withLink = keyOnly.copy(link = ShareLink("https://cloud.exemple.fr/public.php/dav/files/aB3dE5fG7hJ9kL1/", "link-pw"))
    private val folderDetails = ShareDetails(
        kind = ShareLabels.FOLDER, storage = "Dossier du téléphone · Syncthing/Carnet", storageDetail = "Aucun accès réseau : une autre app copie ce dossier",
        revokeHint = null, folder = "Stockage interne/Syncthing/Carnet", folderUri = tree.toString(), deviceName = "Téléphone de Camille",
        others = listOf("Téléphone de Lou"), linkInvite = false,
    )

    private fun storage(
        login: NextcloudLogin = NextcloudLogin.Idle, folder: () -> Uri? = { null }, onPickFolder: () -> Unit = {}, onCancelLogin: () -> Unit = {},
        onOpenBrowser: (String) -> Unit = {}, onCreateWebDav: (ShareTarget, String) -> Unit = { _, _ -> }, onCreateFolder: (Uri, String) -> Unit = { _, _ -> },
    ) = compose.setContent {
        CarnetTheme {
            ShareStorageDialog(
                profileName = "Léo Martin", initialDevice = "Téléphone de Camille", login = login, created = false, busy = false, error = null,
                folder = folder(), folderLabel = "Stockage interne/Syncthing/Carnet", onPickFolder = onPickFolder, onNextcloudLogin = {},
                onOpenBrowser = onOpenBrowser, onCancelLogin = onCancelLogin, onCreateNextcloud = {}, onCreateWebDav = onCreateWebDav,
                onCreateFolder = onCreateFolder, onContinue = {}, onDismiss = {},
            )
        }
    }

    private fun join(invite: ShareInvite, device: String = "Téléphone de Lou", folder: () -> Uri? = { null }, onPickFolder: () -> Unit = {},
        onJoin: (String, ShareTarget?) -> Unit = { _, _ -> }) = compose.setContent {
        CarnetTheme {
            ShareJoinDialog(invite, initialDevice = device, busy = false, error = null, folder = folder(), folderLabel = "Stockage interne/Syncthing/Carnet",
                onPickFolder = onPickFolder, onJoin = onJoin, onCancel = {})
        }
    }

    private fun active(status: ShareStatus, details: ShareDetails? = folderDetails, onChangeFolder: () -> Unit = {}, onLeave: () -> Unit = {}) = compose.setContent {
        CarnetTheme {
            ShareActiveScreen("Léo Martin", status, details, now = System.currentTimeMillis(), busy = false, onSyncNow = {}, onChangeFolder = onChangeFolder,
                onShowInvite = {}, onRename = {}, onLeave = onLeave, onBack = {})
        }
    }

    @Test fun storageOffersThreeTiles() {
        storage()
        compose.onNodeWithText("Nextcloud").assertIsSelected()
        compose.onNodeWithText("WebDAV").assertIsNotSelected()
        compose.onNodeWithText("Dossier du téléphone").assertIsNotSelected()
        compose.onNodeWithText("Se connecter à Nextcloud").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("WebDAV").performClick()
        compose.onNodeWithText("WebDAV").assertIsSelected()
        compose.onNodeWithText("Adresse WebDAV").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Tester et partager").assertExists()
        compose.onNodeWithText("Se connecter à Nextcloud").assertDoesNotExist()
        compose.onNodeWithText("Dossier du téléphone").performClick()
        compose.onNodeWithText("Choisir un dossier").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Adresse WebDAV").assertDoesNotExist()
        compose.onNodeWithText("Tester et partager").assertDoesNotExist()
    }

    @Test fun folderTileAsksForAFolder() {
        var folder by mutableStateOf<Uri?>(null)
        var created: Pair<Uri, String>? = null
        storage(folder = { folder }, onPickFolder = { folder = tree }, onCreateFolder = { uri, name -> created = uri to name })
        compose.onNodeWithText("Dossier du téléphone").performClick()
        compose.onNodeWithText("Partager").assertDoesNotExist()
        compose.onNodeWithText("Choisir un dossier").performScrollTo().performClick()
        compose.onNodeWithText("Stockage interne/Syncthing/Carnet").assertExists()
        compose.onNodeWithText("Partager").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(tree to "Téléphone de Camille", created) }
    }

    @Test fun webdavStorageFormNeedsHttps() {
        var target: ShareTarget? = null
        storage(onCreateWebDav = { t, _ -> target = t })
        compose.onNodeWithText("WebDAV").performClick()
        compose.onNodeWithText("Adresse WebDAV").performScrollTo().performTextInput("http://example.org")
        compose.onNodeWithText("Identifiant").performScrollTo().performTextInput("camille")
        compose.onNodeWithText("Mot de passe").performScrollTo().performTextInput("secret")
        compose.onNodeWithText("Tester et partager").assertIsNotEnabled()
        compose.onNodeWithText("Adresse WebDAV").performScrollTo().performTextReplacement("https://nc.example/dav")
        compose.onNodeWithText("Tester et partager").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(ShareTarget("webdav", "https://nc.example/dav", "camille", "secret"), target)
            assertEquals(ShareAccess.OWN, target!!.access)
        }
    }

    @Test fun nextcloudLoginCanBeCancelled() {
        var cancelled = 0
        val opened = mutableListOf<String>()
        storage(login = NextcloudLogin.Waiting("https://cloud.exemple.fr/login/v2/flow/abc"), onCancelLogin = { cancelled++ }, onOpenBrowser = { opened += it })
        compose.onNodeWithText("En attente de votre connexion dans le navigateur…").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("https://cloud.exemple.fr/login/v2/flow/abc"), opened); assertEquals(0, cancelled) }
        compose.onNodeWithText("Annuler").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, cancelled) }
    }

    @Test fun invitationShowsAQrCode() {
        val text = keyOnly.encode()
        compose.setContent { CarnetTheme { ShareInviteDialog(Profile(id = "p1", name = "Léo Martin"), "Nextcloud · cloud.exemple.fr", linkInvite = true, qrText = text) {} } }
        compose.onNodeWithContentDescription("QR code d'invitation au partage de Léo").assertIsDisplayed()
        compose.onNodeWithText("Ce QR code contient la clé du partage et l'accès au dossier : montrez-le en personne, ne l'envoyez pas.").performScrollTo().assertIsDisplayed()
    }

    @Test fun keyOnlyInviteOffersAccessOrFolder() {
        var folder by mutableStateOf<Uri?>(null)
        var joined: ShareTarget? = null
        join(keyOnly, folder = { folder }, onPickFolder = { folder = tree }, onJoin = { _, own -> joined = own })
        compose.onNodeWithText("WebDAV").assertIsSelected()
        compose.onNodeWithText("Dossier du téléphone").performScrollTo().performClick()
        compose.onNodeWithText("Dossier du téléphone").assertIsSelected()
        compose.onNodeWithText("Rejoindre").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Choisir un dossier").performScrollTo().performClick()
        compose.onNodeWithText("Rejoindre").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(ShareFolder.target(tree.toString()), joined) }
    }

    @Test fun keyOnlyInviteAsksForOwnAccess() {
        var joined: Pair<String, ShareTarget?>? = null
        join(keyOnly, onJoin = { name, own -> joined = name to own })
        compose.onNodeWithText("Configuration avancée").assertDoesNotExist()
        compose.onNodeWithText("Rejoindre").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Adresse WebDAV").performScrollTo().performTextInput("https://nas.exemple.fr/dav")
        compose.onNodeWithText("Rejoindre").assertIsNotEnabled()
        compose.onNodeWithText("Identifiant").performScrollTo().performTextInput("lou")
        compose.onNodeWithText("Rejoindre").assertIsNotEnabled()
        compose.onNodeWithText("Mot de passe").performScrollTo().performTextInput("secret")
        compose.onNodeWithText("Rejoindre").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("Téléphone de Lou" to ShareTarget("webdav", "https://nas.exemple.fr/dav", "lou", "secret"), joined) }
    }

    @Test fun linkInviteNeedsNoAccess() {
        var joined: Pair<String, ShareTarget?>? = null
        join(withLink, device = "", onJoin = { name, own -> joined = name to own })
        compose.onNodeWithText("Rejoindre Léo · cloud.exemple.fr").assertIsDisplayed()
        compose.onNodeWithText("Adresse WebDAV").assertDoesNotExist()
        compose.onNodeWithText("Rejoindre").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Nom de ce téléphone").performScrollTo().performTextInput("Téléphone de Lou")
        compose.onNodeWithText("Rejoindre").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("Téléphone de Lou" to null, joined) }
        // « Configuration avancée » offers one's own access instead.
        compose.onNodeWithText("Configuration avancée").performScrollTo().performClick()
        compose.onNodeWithText("WebDAV").assertExists()
        compose.onNodeWithText("Dossier du téléphone").assertExists()
    }

    @Test fun revokedFolderOffersRepick() {
        var repicked = 0
        active(ShareStatus(lastSync = System.currentTimeMillis() - 3_600_000, error = ShareFolder.REVOKED), onChangeFolder = { repicked++ })
        compose.onNodeWithText(ShareFolder.REVOKED).assertIsDisplayed()
        compose.onNodeWithText("Choisir le dossier").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, repicked) }
    }

    @Test fun leaveAsksForConfirmation() {
        var left = 0
        active(ShareStatus(lastSync = System.currentTimeMillis()), onLeave = { left++ })
        compose.onNodeWithText("Quitter le partage").performScrollTo().performClick()
        compose.onNodeWithText("Quitter le partage ?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, left) }
        compose.onNode(hasText("Quitter le partage") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(1, left) }
        compose.onNodeWithText("Quitter le partage ?").assertDoesNotExist()
    }

    @Test fun demoShowsTheDemoLimit() {
        var asked = 0
        compose.setContent {
            CarnetTheme {
                ShareHomeScreen(listOf(Profile(id = "p1", name = "Léo Martin")), emptyMap(), "p1", now = System.currentTimeMillis(), demo = true, busy = false,
                    onSelect = {}, onShare = { asked++ }, onJoin = { asked++ }, onOpenShare = {}, onBack = {})
            }
        }
        compose.onNodeWithText(DemoLimits.SHARE).assertIsDisplayed()
        compose.onNodeWithText("Partager ce profil").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Rejoindre un partage").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { assertEquals(0, asked) }
    }
}
