package fr.carnetsante

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import fr.carnetsante.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.Base64

/** The sharing pages of mockup page `partage` (boards PartageStockage, PartageRejoindre, PartageInvitation, PartageActif, Partage, PartageConflits, ConsultationConflit, MenuProfilPartage). */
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
        compose.setContent { CarnetTheme { ShareInviteDialog(Profile(id = "p1", name = "Léo Martin"), "Nextcloud · cloud.exemple.fr", linkInvite = false, qrText = text) {} } }
        compose.onNodeWithContentDescription("QR code d'invitation au partage de Léo").assertIsDisplayed()
        compose.onNodeWithText("Ce QR code contient la clé du partage : montrez-le en personne, ne l'envoyez pas.").performScrollTo().assertIsDisplayed()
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

    // ---- Boards PartageConflits and ConsultationConflit ----

    private val me = "aaaaaaaaaaaaaaaa"
    private val lou = "bbbbbbbbbbbbbbbb"
    private val visit = Clinical.create("p1", ClinicalInput(Category.CONSULTATION, "Pédiatrie", "2026-12-12", notes = "Contrôle dans un mois. Sirop arrêté."))
    private val treatment = Clinical.create("p1", ClinicalInput(Category.TREATMENT, "Amoxicilline 250 mg", "2026-12-10", details = mapOf("status" to "active")))
    private fun vault() = Snapshot(profiles = listOf(Profile("p1", "Léo Martin")), entries = listOf(visit, treatment)).validate()
    private fun stamp(ago: Long, device: String) = Hlc(System.currentTimeMillis() - ago, 0, device).toString()
    private fun notesConflict(): Pair<ShareConflict, String> {
        val lost = "Revoir dans 15 jours si la toux persiste."
        return ShareConflict("ENTRY/${visit.id}", ShareRows.ENTRY_FIELD, json.encodeToJsonElement(Entry.serializer(), visit.copy(notes = lost)),
            stamp(120_000, me), stamp(60_000, lou)) to lost
    }
    private fun shareMeta(vararg c: ShareConflict) = ShareMeta("space1", "p1", me, devices = mapOf(me to "Téléphone de Camille", lou to "Téléphone de Lou"), conflicts = c.toList())

    /** Board PartageConflits: « Remettre l'autre version » writes the lost value back as an edit (so it is sent) and the line leaves. */
    @Test fun restoringAConflictSendsIt() {
        val (conflict, lost) = notesConflict()
        var state by mutableStateOf(vault())
        var meta by mutableStateOf(shareMeta(conflict))
        compose.setContent {
            CarnetTheme {
                ShareConflictsDialog(ShareConflicts.views(state, meta, System.currentTimeMillis(), java.time.ZoneId.systemDefault()), busy = false,
                    onRestore = { c ->
                        val next = ShareLocal.restore(state, "p1", c)
                        meta = ShareLocal.dismiss(ShareDiff.record(state, next, meta, ShareClock(me)), c); state = next
                    },
                    onKeep = {}, onDeleteAgain = {}, onOpen = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText("Remplacé par la version de Téléphone de Lou", substring = true).assertIsDisplayed()
        // Board PartageConflitsModifie: the field named, its pair Gardée / Remplacée, and the count.
        compose.onNodeWithText("1 champ diffère").assertIsDisplayed()
        compose.onNodeWithText("Gardée").assertIsDisplayed()
        compose.onNodeWithText(lost).assertIsDisplayed()
        compose.onNodeWithText("Chaque choix retire la ligne. Rien n'est effacé tant que vous n'avez pas choisi.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Remettre l'autre version").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(lost, state.entries.single { it.id == visit.id }.notes)
            assertTrue(meta.conflicts.isEmpty())
            assertTrue(meta.pending.any { it.row == "ENTRY/${visit.id}" })
        }
        compose.onNodeWithText("Remettre l'autre version").assertDoesNotExist()
        compose.onNodeWithText("Remplacée").assertDoesNotExist()
    }

    /** Board PartageConflitsModifie: every field that differs has its pair, and one restore puts them all back. */
    @Test fun everyDifferingFieldIsListed() {
        val lost = visit.copy(title = "Pédiatre", notes = "Revoir dans 15 jours si la toux persiste.")
        val conflict = ShareConflict("ENTRY/${visit.id}", ShareRows.ENTRY_FIELD, json.encodeToJsonElement(Entry.serializer(), lost), stamp(120_000, me), stamp(60_000, lou))
        compose.setContent {
            CarnetTheme {
                ShareConflictsDialog(ShareConflicts.views(vault(), shareMeta(conflict), System.currentTimeMillis(), java.time.ZoneId.systemDefault()), busy = false,
                    onRestore = {}, onKeep = {}, onDeleteAgain = {}, onOpen = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText("2 champs diffèrent").assertIsDisplayed()
        compose.onNodeWithText("Pédiatre").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Revoir dans 15 jours si la toux persiste.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("« Remettre l'autre version » reprend les deux champs d'un coup.").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Gardée").assertCountEquals(2)
    }

    /** Board PartageConflitsModifie: an element edited since the conflict says so, and « Comparer les versions » takes the restore's place. */
    @Test fun anElementEditedSinceOffersToCompare() {
        val (conflict, _) = notesConflict()
        val meta = shareMeta(conflict).copy(stamps = mapOf("ENTRY/${visit.id}#${ShareRows.ENTRY_FIELD}" to Stamp(stamp(10_000, me), conflict.keptAt)))
        var compared: ShareConflict? = null
        compose.setContent {
            CarnetTheme {
                ShareConflictsDialog(ShareConflicts.views(vault(), meta, System.currentTimeMillis(), java.time.ZoneId.systemDefault()), busy = false,
                    onRestore = {}, onKeep = {}, onDeleteAgain = {}, onOpen = {}, onDismiss = {}, onCompare = { compared = it })
            }
        }
        compose.onNodeWithText("Modifié depuis", substring = true).assertIsDisplayed()
        compose.onNodeWithText("sur ce téléphone. Remettre l'autre version effacerait ce changement", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Remettre l'autre version").assertDoesNotExist()
        compose.onNodeWithText("Gardée").assertDoesNotExist()
        compose.onNodeWithText("Comparer les versions").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(conflict, compared) }
    }

    @Test fun keepingTheCurrentVersionDismissesIt() {
        val (conflict, _) = notesConflict()
        var kept: ShareConflict? = null
        compose.setContent {
            CarnetTheme {
                ShareConflictsDialog(ShareConflicts.views(vault(), shareMeta(conflict), System.currentTimeMillis(), java.time.ZoneId.systemDefault()), busy = false,
                    onRestore = {}, onKeep = { kept = it }, onDeleteAgain = {}, onOpen = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText("Garder la version actuelle").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(conflict, kept) }
    }

    /** A delete that lost to an edit made at the same time: the element is back, « Supprimer à nouveau » deletes it again. */
    @Test fun restoredElementCanBeDeletedAgain() {
        val conflict = ShareConflict("ENTRY/${treatment.id}", "*", null, stamp(120_000, me), "", restored = true)
        var state by mutableStateOf(vault())
        var meta by mutableStateOf(shareMeta(conflict))
        compose.setContent {
            CarnetTheme {
                ShareConflictsDialog(ShareConflicts.views(state, meta, System.currentTimeMillis(), java.time.ZoneId.systemDefault()), busy = false,
                    onRestore = {}, onKeep = {}, onDeleteAgain = { c -> state = ShareConflicts.deleteAgain(state, "p1", c); meta = ShareLocal.dismiss(meta, c) },
                    onOpen = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText("le traitement est restauré", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Remettre l'autre version").assertDoesNotExist()
        compose.onNodeWithText("Garder l'élément").assertIsDisplayed()
        compose.onNodeWithText("Supprimer à nouveau").performScrollTo().performClick()
        compose.runOnIdle { assertNull(state.entries.find { it.id == treatment.id }); assertTrue(meta.conflicts.isEmpty()) }
        compose.onNodeWithText("Supprimer à nouveau").assertDoesNotExist()
    }

    /** Board PartageActif: « Modifications en conflit (N) » opens the list. */
    @Test fun activeShareOpensItsConflicts() {
        var opened = 0
        compose.setContent {
            CarnetTheme {
                ShareActiveScreen("Léo Martin", ShareStatus(lastSync = System.currentTimeMillis()), folderDetails.copy(conflicts = 2), now = System.currentTimeMillis(), busy = false,
                    onSyncNow = {}, onChangeFolder = {}, onShowInvite = {}, onRename = {}, onLeave = {}, onBack = {}, onOpenConflicts = { opened++ })
            }
        }
        compose.onNodeWithText("Modifications en conflit (2)").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    /** Board ConsultationConflit: the neutral banner names the other phone, its actions under the text. */
    @Test fun recordBannerOffersTheOtherVersion() {
        val (conflict, _) = notesConflict()
        val view = ShareConflicts.views(vault(), shareMeta(conflict), System.currentTimeMillis(), java.time.ZoneId.systemDefault()).single()
        var seen = 0; var kept = 0
        compose.setContent { CarnetTheme { ConflictBanner(view, busy = false, onSeeOther = { seen++ }, onKeep = { kept++ }, onDeleteAgain = {}) } }
        compose.onNodeWithText("Modifiée aussi sur Téléphone de Lou", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Sa version des notes est gardée", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Voir l'autre version").performClick()
        compose.onNodeWithText("Garder la version actuelle").performClick()
        compose.runOnIdle { assertEquals(1, seen); assertEquals(1, kept) }
    }

    /** Board MenuProfilPartage: a shared profile carries the mark on its avatar. */
    @Test fun sharedProfileCarriesTheMark() {
        compose.setContent {
            CarnetTheme {
                androidx.compose.foundation.layout.Row {
                    SharedMark(shared = true, size = 56.dp) { ProfileAvatar("Léo Martin", 56.dp) }
                    SharedMark(shared = false, size = 40.dp) { ProfileAvatar("Camille Martin") }
                }
            }
        }
        compose.onAllNodesWithContentDescription("Profil partagé").assertCountEquals(1)
        assertEquals("Partagé avec Téléphone de Lou · synchronisé à l'instant", sharedLine(ShareStatus(lastSync = 1_000), listOf("Téléphone de Lou"), 1_000))
        assertEquals("Partagé avec Téléphone de Lou" to "Synchronisé à l'instant", sharedRow(ShareStatus(lastSync = 1_000), listOf("Téléphone de Lou"), 1_000))
    }
}
