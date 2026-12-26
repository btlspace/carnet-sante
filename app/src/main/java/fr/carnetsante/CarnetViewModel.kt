package fr.carnetsante

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.carnetsante.core.*
import fr.carnetsante.storage.*
import fr.carnetsante.health.*
import fr.carnetsante.reminders.*
import fr.carnetsante.quick.QuickAction
import fr.carnetsante.quick.QuickStore
import fr.carnetsante.share.ShareNextcloudClient
import fr.carnetsante.share.ShareSafTree
import fr.carnetsante.share.ShareSendGuard
import fr.carnetsante.share.ShareSync
import fr.carnetsante.core.ShareNews
import fr.carnetsante.share.ShareWebDav
import fr.carnetsante.share.VaultSharePort
import fr.carnetsante.widget.Widgets
import fr.carnetsante.ocr.Ocr
import fr.carnetsante.ocr.OnnxOcrEngine
import fr.carnetsante.ocr.PdfPages
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

data class PendingPdf(val name: String, val bytes: ByteArray, val profileId: String)
/** « Scanner un document » for the profile [profileId]: the choice of the source, the camera, then the reading. */
sealed interface Scan {
    val profileId: String
    data class Source(override val profileId: String) : Scan
    /** The pages already photographed, in memory only, kept across a rotation. */
    data class Camera(override val profileId: String, val shots: List<android.graphics.Bitmap> = emptyList()) : Scan
    /** Page [page] of [pages] is being read. */
    data class Reading(override val profileId: String, val page: Int, val pages: Int) : Scan
    /** « Analyse de l'ordonnance » (Lecture avancée): medication [line] of [lines] is being completed by the model. */
    data class Analysing(override val profileId: String, val line: Int, val lines: Int) : Scan
}
enum class ReadOutcome { READ, UNREADABLE, TOO_LONG, STOPPED, UNAVAILABLE }
/** What becomes of a file received (pick, ACTION_SEND): it opens, waits for the unlock or the task running, or is refused. */
enum class InputFate { OPEN, WAIT, REFUSED }
/**
 * A document read on the phone: its [pdf] (made of the [photos] or chosen), its number of [pages], what the reading proposes
 * ([proposal], null when nothing was read) and how it ended. Only [ReadOutcome.READ] opens a filled form; the others lead to
 * « Classer le document » with [pdf] as [UiState.pendingPdf]. [sourceName] is the name the document came with, shown in the
 * form's header: a document read is renamed (bilan-AAAA-MM-JJ.pdf) for the carnet.
 */
class ReadResult(
    val pdf: PendingPdf, val pages: Int, val photos: Boolean, val proposal: DocumentProposal?, val outcome: ReadOutcome, val sourceName: String = pdf.name,
    /** Keys ([ReadingForm.key]) of the lines completed by « Lecture avancée »: their extract says so. */
    val advanced: Set<String> = emptySet(),
)
/** The pure rules of the reading, kept out of the view model to be tested on the JVM. */
object ScanFlow {
    /** Whether a document of [pages] pages is read at all; otherwise [outcome] with no kind says why not. */
    fun readable(available: Boolean, pages: Int): Boolean = available && pages in 1..ScanPdf.MAX_PAGES
    /**
     * Whether a file received now (pick, ACTION_SEND) may open: not while a document is being read, scanned or classified
     * ([reading], [scanning], [read], [classifying]), whose document it would replace.
     */
    fun opensNow(reading: Boolean, scanning: Boolean, read: Boolean, classifying: Boolean): Boolean = !reading && !scanning && !read && !classifying
    /** How a reading ends: [kind] is what was read, null when nothing was. A document without a page is unreadable. */
    fun outcome(available: Boolean, pages: Int, kind: ReadKind?): ReadOutcome = when {
        !available -> ReadOutcome.UNAVAILABLE
        pages > ScanPdf.MAX_PAGES -> ReadOutcome.TOO_LONG
        pages <= 0 -> ReadOutcome.UNREADABLE
        kind == ReadKind.LAB || kind == ReadKind.PRESCRIPTION -> ReadOutcome.READ
        else -> ReadOutcome.UNREADABLE
    }
    /**
     * Whether a document read goes through « Lecture avancée » before its form opens: a prescription with at least one line
     * the rules left without posology ([candidates]), the model downloaded ([ready]) and « Analyser les ordonnances » on.
     */
    fun analyses(kind: ReadKind?, candidates: Int, ready: Boolean, enabled: Boolean): Boolean =
        kind == ReadKind.PRESCRIPTION && candidates > 0 && ready && enabled
    /** Said when more pages are given than a scan takes (the camera, the photos chosen). */
    val TOO_MANY_PAGES = "${ScanPdf.MAX_PAGES} pages au plus."
    /**
     * A file received while the carnet is locked waits for the unlock, and one received during a task for its end. Once
     * unlocked, a file that may not open now ([opens] false: a document or a form in progress) is refused, not kept: the
     * person shares it again once that document is done ([FINISH_FIRST]).
     */
    fun fate(unlocked: Boolean, busy: Boolean, opens: Boolean): InputFate = when {
        !unlocked -> InputFate.WAIT
        !opens -> InputFate.REFUSED
        busy -> InputFate.WAIT
        else -> InputFate.OPEN
    }
    /** Said when a file received is refused because a document or a form is in progress. */
    const val FINISH_FIRST = "Terminez d'abord le document en cours, puis partagez ce fichier à nouveau."
    /**
     * What a lock keeps of the documents in progress (rule « Le document n'est jamais perdu »). When [keep] (a changed form is
     * kept for the unlock), all of them: the PDFs joined to the form, the document to classify ([pendingPdf], photos that exist
     * nowhere else) and the reading it came from, given back as they were. Otherwise none, and [LockKept.wiped] lists their PDFs.
     */
    fun onLock(keep: Boolean, formPdfs: List<PendingPdf>, pendingPdf: PendingPdf?, read: ReadResult?): LockKept =
        if (keep) LockKept(formPdfs, pendingPdf, read, emptyList())
        else LockKept(emptyList(), null, null, (formPdfs + listOfNotNull(pendingPdf, read?.pdf)).fold(emptyList<PendingPdf>()) { acc, p -> if (acc.any { it === p }) acc else acc + p })
    /**
     * Whether a PDF taken off a form is wiped at once: not the document read ([read]), which its form still shows (the crops of
     * what was read) and « Changer » still classifies. It is wiped when its reading closes ([CarnetViewModel.closeRead]).
     */
    fun wipesOnDrop(pdf: PendingPdf, read: ReadResult?): Boolean = read?.pdf !== pdf
}
/** What [ScanFlow.onLock] keeps for the unlock, and the PDFs it lets go ([wiped]). */
class LockKept(val formPdfs: List<PendingPdf>, val pendingPdf: PendingPdf?, val read: ReadResult?, val wiped: List<PendingPdf>)
/** Wipes and frees a page photographed, unless it is already freed: the view model and the camera share it. */
internal fun wipeShot(bitmap: android.graphics.Bitmap) {
    if (bitmap.isRecycled) return
    if (bitmap.isMutable) bitmap.eraseColor(android.graphics.Color.WHITE)
    bitmap.recycle()
}
/**
 * What a form saves besides its fields: PDFs to attach, and the dossiers of the entry. [dossierIds] null keeps the entry's
 * links as they are (an edit that does not show dossiers); a set, even empty, replaces them. [relatedTo], when given, links the entry to that record.
 * [links] are records linked to the entry with it (the records an appointment's list brings), those already linked left as they are.
 * [profileId], when given, is the profile a new entry goes in (that of the record it is linked to); see [entryProfile].
 * [pregnancyStep] (pregnancy id, step code) notes the saved entry as the appointment of that step of the follow-up.
 * [detach]: documents of the edited entry to take off it in the same save (photos removed from a diaper's form).
 */
data class EntryExtras(val pdfs: List<PendingPdf> = emptyList(), val dossierIds: Set<String>? = null, val relatedTo: String? = null, val profileId: String? = null,
    val links: Set<String> = emptySet(), val pregnancyStep: Pair<String, String>? = null, val endsNursing: Long? = null,
    val detach: Set<String> = emptySet(),
    /** The id of a new entry, when the screen needs to find it again (a diaper saved by one tap, then completed or undone). */
    val id: String? = null)
/** The profile an entry is saved in: an edited one stays in its own; a new one goes in [EntryExtras.profileId], else in [selected]. */
fun entryProfile(prior: Entry?, extras: EntryExtras, selected: String): String = prior?.profileId ?: extras.profileId ?: selected
data class OutputFile(val file: File, val mime: String, val backup: Boolean = false, val changes: Int = 0, val skipped: Int = 0)
/** The document whose unreadable file stopped the last backup (review B9, mockup board ReglagesSauvegardeDocument). */
data class BackupBlock(val documentId: String, val name: String)
/** What is kept of a vault check outside the vault (rule 58): when it ran and how many problems it found, nothing that names a file. */
/**
 * A deletion waiting for « Annuler » (rule 56): [title] and [detail] are what the bar says (« Consultation supprimée », « Avec
 * son PDF et ses 3 liens »). [key] tells two deletions of the same entry apart, so that the bar of the first never closes the second.
 */
data class PendingRemoval(val entryId: String, val title: String, val detail: String?, val key: Long, internal val deletePublished: Boolean)
data class VaultCheckMark(val at: Long, val problems: Int)
/** A reminder notification the user touched: the dose to answer, once the vault is open. [occurrence] is ISO with offset. */
data class ReminderPrompt(val treatmentId: String, val occurrence: String)
/** What Android allows for reminders, read by the view model: the screens never read permissions themselves. */
data class ReminderAccess(val notifications: Boolean = true, val exactAlarms: Boolean = true)
data class UiState(
    val unlocked: Boolean = false, val busy: Boolean = false, val snapshot: Snapshot = Snapshot(),
    val selectedProfile: String = "", val message: String? = null, val preview: ImportPreview? = null,
    val pendingPdf: PendingPdf? = null, val viewer: File? = null, val restoreFile: File? = null,
    val reminderPrompt: ReminderPrompt? = null, val reminderAccess: ReminderAccess = ReminderAccess(),
    /** A Health Connect exchange runs in the background: the app stays usable, only a thin banner says so. [syncStep] names the type being read. */
    val syncing: Boolean = false, val syncStep: String = "",
    /** PDFs chosen in the open entry form, kept until it saves (then wiped) or is dismissed ([clearAttachments]). */
    val formPdfs: List<PendingPdf> = emptyList(),
    /** What the running task does, named under the bar while [busy] (« Enregistrement… », « Préparation de l'export… »). */
    val task: String = "",
    /** Why the last unlock failed (board VerrouillageEchec), until the next attempt. */
    val lockFailure: String? = null,
    /** The vault key was erased by Android (lock screen removed): the carnet cannot be opened here any more (review B3). */
    val keyLost: Boolean = false,
    /** « Utiliser ma clé de secours » chose a new carnet (rule 51): once open, « Votre carnet » opens its key scanner. */
    val keyRecovery: Boolean = false,
    /** « Scanner un document » is open: its source, its camera or its reading in progress. */
    val scan: Scan? = null,
    /**
     * The last document read, until its form or « Classer le document » closes. With [ReadOutcome.READ] its PDF is the first of
     * [formPdfs] (until taken off the form: it is still kept, for « Changer » and the crops, and wiped as the reading closes);
     * otherwise it is also [pendingPdf].
     */
    val read: ReadResult? = null,
    /**
     * The document that stopped the last backup (board ReglagesSauvegardeDocument), until a backup is made or the vault locks: the
     * backup page and Réglages name it and offer « Sauvegarder sans ce document ». Never kept outside memory (it names a file).
     */
    val backupBlock: BackupBlock? = null,
    /**
     * The last « Vérifier le coffre » of this session (rule 58), and the one before it on this phone ([vaultCheckBefore], only
     * its day and its count of problems are kept outside the vault). Gone with the lock, like everything that names a file.
     */
    val vaultCheck: VaultCheck.Result? = null, val vaultCheckBefore: VaultCheckMark? = null,
    /** An entry just deleted, hidden from the screens, whose deletion « Annuler » can still undo (rule 56). */
    val removal: PendingRemoval? = null,
    /** A short confirmation once a task has succeeded, shown with a check and then cleared by the screen ([notice]). */
    val notice: String? = null,
    /** The open vault is the demo one (mockup rule 29): fictive data, apart from the real carnet. */
    val demo: Boolean = false,
    /** A widget button or an app shortcut to follow once the vault is open (rule 27): the screen opens its form, then [consumeQuick]. */
    val quickAction: QuickAction? = null,
    /** The note [quickAction] is about, if any (the mood the widget shows), else "". */
    val quickEntry: String = "",
    /** The import preview comes from a scanned QR code: the card it was ([ScannedQr.card], null for plain FHIR), shown above the preview. */
    val previewQr: ScannedQr? = null,
    /** The QR code scanner is open. */
    val scanning: Boolean = false,
    /** The « Résumé en QR code » screen is open, for the selected profile. */
    val qrSummary: Boolean = false,
    /** The status of each shared profile by profile id, as its last sync left it (none in the demo). */
    val shares: Map<String, ShareStatus> = emptyMap(),
    /** The shared profile being synced now (rule 50: « Synchronisation… », the pull-to-refresh spinner), or null. */
    val shareSyncing: String? = null,
    /** What the other phones sent, by profile, not yet announced or dismissed: the banner « 2 nouveautés reçues » (rule 50). */
    val shareNews: Map<String, ShareNews> = emptyMap(),
    /** What the other phones sent, by profile, until it has been seen: the « Nouveau » tag of the entries (rule 50). */
    val shareFresh: Map<String, ShareNews> = emptyMap(),
    /** An invitation to a shared profile read from a scanned QR code, waiting for the user to join ([CarnetViewModel.joinShare]). */
    val invite: ShareInvite? = null,
    /** The phone just removed from a share (rule 55, board PartageRetireFait), until « Terminé ». */
    val shareRemoved: ShareRemoved? = null,
    /** A recovery key read from a scanned QR code or a pasted code, waiting for « Retrouver mon carnet » (rule 51). */
    val recovery: ShareRecovery? = null,
    /** Where the Nextcloud sign-in of turnkey sharing stands. Never the app password: that stays in the view model. */
    val nextcloudLogin: NextcloudLogin = NextcloudLogin.Idle,
    /** A paper being added (mockup board PapierAjouter, rule 39), waiting for its photos or PDF; [PaperDraft.camera] opens the card camera. */
    val paperDraft: PaperDraft? = null,
    /** Clear PDFs of papers written to the exports cache, for the screen to hand to the share sheet, then [paperShareLaunched]. */
    val paperShare: List<File>? = null,
    /** A chosen PDF that could not be imported (rule 48, board ErreurImport), until its page is closed ([dismissImportFailure]). */
    val importFailure: fr.carnetsante.ui.ImportFailure? = null,
    /** The name of the file [restoreFile] was copied from, as its app gives it ("" when unknown), for « Restaurer un fichier ». */
    val restoreName: String = "",
    /** What the restore of a file just did (rule 60, board RestaurationFaite), until « Plus tard » or « Terminé ». */
    val restored: RestoreOutcome? = null,
    /** The paused share whose « Reprendre le partage » page is open (rule 60, board ReprendrePartage), by profile id. */
    val resuming: String? = null,
)
/**
 * What a restore did (rule 60): the carnet's [profiles] and [documents] now, the shares kept [paused], the B9 sentence of the
 * documents the file was made without ([missing], "" when none), and whether sends could not leave before ([unsent]).
 */
data class RestoreOutcome(val profiles: Int, val documents: Int, val paused: List<PausedShare>, val missing: String = "", val unsent: Boolean = false)
/** A share paused by a restore (rule 60): its profile, the names of the other phones (none: « Sauvegarde continue »), since when. */
data class PausedShare(val profileId: String, val name: String, val phones: List<String>, val since: Long, val absent: Boolean = false)
/** The Nextcloud sign-in of turnkey sharing (Login Flow v2). */
sealed interface NextcloudLogin {
    data object Idle : NextcloudLogin
    /** The login page [loginUrl] is to be opened in the browser (`Intent.ACTION_VIEW`); the app polls until access is granted. */
    data class Waiting(val loginUrl: String) : NextcloudLogin
    /** Access granted: the share can be created ([CarnetViewModel.createShareNextcloud]). */
    data class Connected(val server: String, val loginName: String) : NextcloudLogin
    /** The sign-in failed; [message] is French. */
    data class Failed(val message: String) : NextcloudLogin
}
/**
 * What the sharing pages show of a share beside its [ShareStatus] (mockup boards PartageActif and PartageInvitation): its storage
 * ([ShareLabels]), the folder picked on this phone ([folder], with its volume; [folderUri] for a new pick), this phone's name and
 * the names the other phones published. Never the space key nor any credential: the invitation text has its own call
 * ([CarnetViewModel.shareInviteText]) and stays in the screen that shows it.
 */
/** A store where a profile can be protected without signing in again (rule 51): reached through the share of [profileId]; [names] are the profiles already there. */
/** A protected profile (rule 51): the space of its share, and how many other phones it has (none: « Sauvegarde continue »). */
data class Protection(val space: String, val guests: Int)
data class ProtectStore(val profileId: String, val names: List<String>, val label: String)
/** A phone removed from the share of [profileId] (rule 55): its [name], and whether the old space is already closed. */
data class ShareRemoved(val profileId: String, val name: String, val closed: Boolean)
/** Another phone of a share (rule 55): its device id and name. */
data class SharePhone(val device: String, val name: String)
data class ShareDetails(
    val kind: String, val storage: String, val storageDetail: String, val revokeHint: String?, val folder: String, val folderUri: String,
    val deviceName: String, val others: List<String>,
    /** The other phones, by name (rule 55: each opens « Retirer un téléphone »). */
    val phones: List<SharePhone> = emptyList(),
    /** This phone can remove another one: false for a phone that joined a turnkey share (it has only the link). */
    val canRemove: Boolean = false,
    /** How many changes of this phone wait to be sent (board PartageCleChangee). */
    val pending: Int = 0,
    /** The invitation carries the access to the store (turnkey Nextcloud); false when the other person brings their own. */
    val linkInvite: Boolean,
    /** How many changes wait in « Modifications en conflit » (mockup board PartageConflits). */
    val conflicts: Int = 0,
)
/** Who is who in a share (rule 52): this phone's device id, the names of the devices, the device that created each row. */
data class ShareAuthors(val own: String, val names: Map<String, String>, val creators: Map<String, String>)
/** What is known of a paper before its file: whose, of which kind, valid until when (ISO date or empty), and its optional [name]. */
data class PaperDraft(
    val profileId: String, val label: String, val validUntil: String, val camera: Boolean = false,
    val name: String = "",
    /** The card photos already taken in the app (the recto, in memory only), kept here across a rotation. */
    val shots: List<android.graphics.Bitmap> = emptyList(),
)
class CarnetViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application
    val keys = VaultKeys(application)
    val health = HealthSync(application)
    val lockSettings = LockSettings(application)
    val themeSettings = ThemeSettings(application)
    /** « Lecture avancée des ordonnances »: its settings and the download of its model live with the application. */
    val advancedSettings = (application as? CarnetApplication)?.advancedSettings ?: fr.carnetsante.advanced.AdvancedSettings(application)
    val modelDownloader: fr.carnetsante.advanced.ModelDownloader? get() = (context as? CarnetApplication)?.modelDownloader
    val unitSettings = UnitSettings(application)
    val backups = BackupStore(application)
    val recoveryKeys = RecoveryStore(application)
    val onboarding = OnboardingSettings(application)
    val demo = DemoSettings(application)
    val reminders = ReminderStore(application)
    val scheduler = ReminderScheduler(application, reminders)
    /** Réglages › Rappels (rule 54): the follow-up of a dose and the appointment reminders. */
    val reminderSettings = fr.carnetsante.reminders.ReminderSettings(application)
    /** One writer at a time for the appointment schedules (vault changes and settings), in the order they come. */
    private val appointmentWrites = Mutex()
    /** What the widgets note and show outside the vault (moods waiting, doses of the day already answered). */
    private val quickStore = QuickStore(application)
    /** The profile shown last, found again after the app was stopped. An identifier drawn at random: it says nothing of the person. */
    private val lastProfile = application.getSharedPreferences("carnet_settings", android.content.Context.MODE_PRIVATE)
    private fun lastProfileKey(demoOn: Boolean) = if (demoOn) "last_profile_demo" else "last_profile"
    private val mutableUi = MutableStateFlow(UiState())
    val ui = mutableUi.asStateFlow()
    private val mutableOutput = MutableStateFlow<OutputFile?>(null)
    val output = mutableOutput.asStateFlow()
    private val mutableOutputsLaunched = MutableStateFlow(0)
    /** Files handed to the file picker so far: an export page closes once its file is (B21). */
    val outputsLaunched = mutableOutputsLaunched.asStateFlow()
    /** What the open forms hold, kept across a rebuilt screen and a lock (B1). In memory only. */
    val drafts = fr.carnetsante.ui.DraftStore()
    private val mutableHealthRequest = MutableStateFlow<Set<String>?>(null)
    /** Health Connect permissions to ask for, collected by the activity. */
    val healthRequest = mutableHealthRequest.asStateFlow()
    private val sessionMutex = Mutex()
    private var repository: VaultRepository? = null
    private var master: ByteArray? = null
    private var collector: Job? = null
    private var removalTimer: Job? = null; private var removalKey = 0L
    /** Entries whose deletion is being written: still hidden, so that none flashes back before the write ends. */
    private val removalsWriting = mutableSetOf<String>()
    /** The writes of those deletions: a vault is closed only once they have ended ([awaitRemovals]). */
    private val removalWrites = mutableListOf<Job>()
    /** Entries deleted from their « ⋮ » menu this session: a form opened during « Annuler » may still name one in its links. */
    private val removedEntries = mutableSetOf<String>()
    private var operation: Job? = null
    private var unlocking: Job? = null
    private var syncJob: Job? = null
    private var epoch = 0
    /** A merge asked for while an operation was running: started when it ends. */
    private var mergeAfterTask = false
    private var input: Triple<Uri, String, String>? = null
    private var prompt: ReminderPrompt? = null
    private var quick: Pair<QuickAction, String>? = null
    /** « Utiliser ma clé de secours » prepared a new carnet: the unlock that follows asks for the key ([UiState.keyRecovery]). */
    private var keyAfterUnlock = false
    private var pendingOutput: OutputFile? = null
    private var viewerClosed: CompletableDeferred<Unit>? = null
    /**
     * Profile sync of the open real vault (never the demo, rule 29): the runner and its schedule, built at unlock and dropped, with
     * [shareScope], at lock and on a change of vault. Runner calls are blocking and always run on `Dispatchers.IO`.
     */
    private var shareRunner: ShareRunner? = null
    private var shareSync: ShareSync? = null
    /** B26: the send of what was not sent when the vault last locked; may outlive the lock by one request ([sendBeforeClose]). */
    private var lockSend: Job? = null
    private var shareScope: CoroutineScope? = null
    /** One HTTP client for every WebDAV and Nextcloud call (redirects never followed). */
    private val shareHttp by lazy { ShareWebDav.client() }
    private val nextcloud by lazy { ShareNextcloudClient(shareHttp) }
    private var nextcloudJob: Job? = null
    /** The Nextcloud login of turnkey sharing, until its share is created: only here, never in [UiState], a log or a message. */
    private var nextcloudAccount: ShareNextcloud.LoginResult? = null

    fun message(text: String?) { mutableUi.update { it.copy(message = text) } }
    /** Android did not open the carnet: [text] says why on the lock screen, null clears it (a new attempt). */
    fun lockFailed(text: String?) { mutableUi.update { it.copy(lockFailure = text, message = if (text != null) null else it.message) } }
    /** Android erased the vault's key (B3, board VerrouillageCleEffacee): the lock screen says so instead of offering to unlock. */
    fun keyLostFound() { mutableUi.update { it.copy(keyLost = true, message = null, lockFailure = null) } }
    /**
     * « Restaurer une sauvegarde » on the lost-key screen, once [uri], the backup, is chosen: the old vault is set aside, an empty
     * one takes its place and the backup waits for the unlock that follows (which creates the new key); [then] starts that unlock.
     */
    fun restoreLost(uri: Uri, then: () -> Unit) = withNewCarnet { receiveInput(uri, "restore"); then() }
    /**
     * « Utiliser ma clé de secours » on the lost-key screen (rules 48 and 51, board VerrouillageCleEffacee): the old vault is set
     * aside, an empty one takes its place, and [then] starts the unlock that creates its key; once open, « Votre carnet » opens
     * the scanner of the recovery key, which brings the protected profiles back through « Retrouver mon carnet ».
     */
    fun recoverLost(then: () -> Unit) = withNewCarnet {
        keyAfterUnlock = true
        // An empty carnet: the tour opens on « Votre carnet », where the key is read and its profiles joined.
        onboarding.restart()
        then()
    }
    fun keyRecoveryShown() = mutableUi.update { it.copy(keyRecovery = false) }
    /** Sets the lost vault aside for an empty one, then runs [next]; a failure says so on the lock screen. */
    private fun withNewCarnet(next: () -> Unit) {
        // Not [UiState.keyLost]: after the process was recreated behind the picker it is false again. [VaultKeys.forgetLostKey]
        // checks the key itself and refuses a key that is not lost.
        if (ui.value.unlocked || ui.value.busy) return
        mutableUi.update { it.copy(busy = true, task = "Préparation d'un carnet neuf…") }
        viewModelScope.launch {
            val ready = try { withContext(Dispatchers.IO) { keys.forgetLostKey() }; true }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { message("Impossible de préparer un carnet neuf. ${safeError(e)}"); false }
                finally { mutableUi.update { it.copy(busy = false) } }
            if (!ready) return@launch
            mutableUi.update { it.copy(keyLost = false, message = null) }
            next()
        }
    }
    /** An unlock is still opening the vault: [lock] cancels it. */
    val opening: Boolean get() = unlocking?.isActive == true
    fun unlock() {
        if (ui.value.unlocked || ui.value.busy) return
        val expected = epoch
        mutableUi.update { it.copy(busy = true, task = "Ouverture du carnet…", lockFailure = null) }
        operation = viewModelScope.launch {
            var opened = false
            var merged = true
            try {
                sessionMutex.withLock {
                    val secret = withContext(Dispatchers.IO) { keys.unlock() }
                    if (expected != epoch) { secret.fill(0); return@withLock }
                    val demoOn = inDemo
                    val repo = try { openVault(secret, demoOn, seed = demoOn && !demo.seeded) } catch (e: CancellationException) { secret.fill(0); throw e } catch (e: Exception) {
                        secret.fill(0)
                        // A demo that cannot open must not keep the real carnet out of reach: the next unlock opens it.
                        if (demoOn) withContext(NonCancellable + Dispatchers.IO) { demo.set(false); dropDemo() }
                        throw e
                    }
                    if (expected != epoch) { secret.fill(0); repo.close(); return@withLock }
                    master = secret; repository = repo
                    // After the assignment, so that a lock during the merge closes this repository. Answers given from
                    // notifications belong to the real carnet: they wait while the demo is open.
                    merged = demoOn || mergeAnswers(repo)
                    if (expected != epoch) return@withLock
                    val known = repo.state.value.profiles.map { it.id }
                    val selected = ui.value.selectedProfile.takeIf { it in known } ?: lastProfile.getString(lastProfileKey(demoOn), null)?.takeIf { it in known } ?: known.firstOrNull().orEmpty()
                    // B1: the PDFs of a changed form kept by the lock go back to it.
                    mutableUi.value = UiState(unlocked = true, snapshot = repo.state.value, selectedProfile = selected, reminderAccess = reminderAccess(), demo = demoOn, formPdfs = ui.value.formPdfs, read = ui.value.read, pendingPdf = ui.value.pendingPdf,
                        keyRecovery = keyAfterUnlock && !demoOn)
                    keyAfterUnlock = false
                    observe(repo)
                    startShares(repo)
                    withContext(Dispatchers.IO) { keys.cleanStaging(); File(context.cacheDir, "restore").deleteRecursively(); if (!demoOn) dropDemo() }
                    opened = true
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (expected == epoch) {
                    if (fr.carnetsante.storage.VaultKeyLost.among(e)) mutableUi.update { it.copy(keyLost = true) }
                    message("Impossible d'ouvrir le coffre. ${safeError(e)}")
                }
            }
            finally { if (expected == epoch) mutableUi.update { it.copy(busy = false) } }
            if (opened && expected == epoch) {
                prompt?.let(::showPrompt)
                quick?.let { (action, entry) -> quick = null; showQuick(action, entry) }
                val pending = input; input = null
                // A document read kept with its form for the unlock keeps the screen: the file is refused, to be shared again.
                val opens = pending != null && !ui.value.demo && readingAllows()
                val refused = if (pending == null || opens) null else if (ui.value.demo) DemoLimits.IMPORT else ScanFlow.FINISH_FIRST
                // A file waiting, opened or refused, starts no sync: its result would replace the message below.
                if (pending != null) { if (opens) consumeInput(pending) } else if (ui.value.snapshot.sync.profileId.isNotEmpty()) sync()
                // After the task above starts: runTask clears the message. One message, as each call replaces the last: the
                // set-aside entries first (data integrity), the refusal last, as it answers the file just shared.
                val notes = listOfNotNull(
                    repository?.setAside?.takeIf { it > 0 }?.let { n -> VaultRead.asideMessage(n) },
                    ANSWERS_FAILED.takeIf { !merged },
                    refused,
                )
                if (notes.isNotEmpty()) message(notes.joinToString("\n"))
            }
        }
        unlocking = operation
    }
    private fun observe(repo: VaultRepository) {
        collector?.cancel()
        collector = viewModelScope.launch { repo.state.collect { snapshot -> if (repository === repo && ui.value.unlocked) {
            mutableUi.update { current ->
                current.copy(snapshot = shown(snapshot, current), selectedProfile = current.selectedProfile.takeIf { id -> snapshot.profiles.any { it.id == id } } ?: snapshot.profiles.firstOrNull()?.id.orEmpty())
            }
            if (!repo.demo) applyOutside(snapshot)
        } } }
    }
    /**
     * What the vault's content sets outside it: reminders, stock and vaccine alerts, widgets. In order and to the end: the
     * stored schedules and the alarms must not part. The demo carnet sets none of them: those of the real carnet stay as
     * they were (rules 27 and 29).
     */
    private suspend fun applyOutside(snapshot: Snapshot) = withContext(Dispatchers.Default + NonCancellable) {
        var schedulesChanged = false
        try { if (reminders.replace(Reminders.schedules(snapshot))) { schedulesChanged = true; scheduler.apply() } } catch (e: Exception) { /* kept until the next change */ }
        try { StockAlerts.replace(context, Directory.alertDays(snapshot, LocalDate.now())) } catch (e: Exception) { /* kept until the next change */ }
        try { appointmentWrites.withLock { fr.carnetsante.reminders.AppointmentAlarms.replace(context, appointmentSchedules(snapshot)) } } catch (e: Exception) { /* kept until the next change */ }
        try { VaccineAlerts.replace(context, Vaccines.alertDays(snapshot)) } catch (e: Exception) { /* kept until the next change */ }
        try { publishWidgets(snapshot, schedulesChanged) } catch (e: Exception) { /* kept until the next change */ }
    }
    /**
     * Adds the answers given from notifications or the « Prises du jour » widget while locked, and the moods noted from the
     * « Humeur » widget (to the selected person, else the first person). False if they could not be written: they then stay queued.
     */
    private suspend fun mergeAnswers(repo: VaultRepository): Boolean = try {
        val pending = withContext(Dispatchers.IO) { reminders.pending() }
        val moods = withContext(Dispatchers.IO) { quickStore.pendingMoods() }
        if (pending.isNotEmpty() || moods.isNotEmpty()) {
            val profile = QuickAccess.moodProfile(repo.state.value, ui.value.selectedProfile)
            repo.update { QuickAccess.mergeMoods(Reminders.merge(it, pending, ZoneId.systemDefault()), moods, profile) }
            if (repo.lastWriteUnprotected) backups.update(BackupPolicy::changed)
            // Only the answers that this persisted merge has seen: one given meanwhile waits for the next.
            // Each dose stays answered for the alarms once its waiting answer is gone (a « Plus tard » set before a widget's
            // « Pris » no longer shows it), as for an intake recorded in the app.
            withContext(Dispatchers.IO) {
                pending.forEach { scheduler.answered(it.treatmentId, it.scheduled); scheduler.cancelSnooze(it.treatmentId, it.scheduled) }
                reminders.removePending(pending); quickStore.removeMoods(moods)
            }
            Widgets.refresh(context)
        }
        true
    } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
    /**
     * Writes outside the vault what the « Prises du jour » widget needs from it, the doses of today already answered (ids,
     * planned times and statuses; no name), then refreshes the widgets when that changed or when the reminders did
     * ([schedulesChanged]: a dose added or removed, a name shown or hidden).
     */
    private fun publishWidgets(snapshot: Snapshot, schedulesChanged: Boolean) {
        val doneChanged = quickStore.setDoneDoses(QuickAccess.doneDoses(snapshot, LocalDate.now(), ZoneId.systemDefault()))
        if (doneChanged || schedulesChanged) Widgets.refresh(context)
    }
    private fun reminderAccess() = ReminderAccess(ReminderNotifications.enabled(context), scheduler.canExact())
    /** Called when the activity comes back: permissions may have changed, and answers may have been given meanwhile. */
    fun resumed() {
        mutableUi.update { it.copy(reminderAccess = reminderAccess()) }
        shareSync?.resume()
        mergeWaiting()
    }
    /**
     * The app went to the background: no scheduled sync until [resumed] (rule 50: never in the background), and what was received
     * for the profile on screen counts as seen (its « Nouveau » tags go).
     */
    fun stopped() {
        // Rule 56: the app put away validates a deletion still waiting for « Annuler ».
        commitRemoval()
        shareSync?.pause()
        // B26: a write of the last seconds leaves now, not 10 s later: Android may close the app in the background before then.
        // Kept alive until it has left: otherwise Android freezes the app a few seconds later, in the middle of the send.
        val sending = shareSync?.takeIf { ui.value.shares.isNotEmpty() }?.flush()
        sending?.let { ShareSendGuard.hold(context, it) }
        val shown = ui.value.selectedProfile
        mutableUi.update { it.copy(shareFresh = it.shareFresh - shown) }
    }
    /** The banner « nouveautés reçues » of [profileId] was touched or has faded (rule 50); the « Nouveau » tags stay. */
    fun dismissShareNews(profileId: String) { mutableUi.update { it.copy(shareNews = it.shareNews - profileId) } }
    /** Pull to refresh and « Réessayer » (rule 50): syncs the profile on screen now; the job ends with the sync. */
    fun refreshShare(): Job? = syncShareNow(ui.value.selectedProfile)
    /** [news] arrived for [profileId] through its share: announced by the banner, tagged « Nouveau » until seen. */
    private fun shareReceived(profileId: String, news: ShareNews) = mutableUi.update {
        it.copy(shareNews = it.shareNews + (profileId to ((it.shareNews[profileId] ?: ShareNews()) + news)),
            shareFresh = it.shareFresh + (profileId to ((it.shareFresh[profileId] ?: ShareNews()) + news)))
    }
    /**
     * Merges the answers and moods waiting outside the vault; while another operation runs, once it has ended ([runTask]).
     * They belong to the real carnet: in the demo they wait (rule 27).
     */
    private fun mergeWaiting() {
        if (!ui.value.unlocked || ui.value.demo || (reminders.pending().isEmpty() && quickStore.pendingMoods().isEmpty())) return
        if (ui.value.busy) { mergeAfterTask = true; return }
        runTask { repo -> if (!mergeAnswers(repo)) message(ANSWERS_FAILED) }
    }
    /** The appointment reminders of [snapshot] as they are written outside the vault, with their labels only if asked (rule 54). */
    private fun appointmentSchedules(snapshot: Snapshot) =
        AppointmentReminders.schedules(snapshot, LocalDate.now(), ZoneId.systemDefault(), reminderSettings.appointments.value.details)

    /**
     * Réglages › Rappels › Rendez-vous: stores the settings, writes the schedules again (labels added or erased) and sets the
     * alarms again. The demo carnet changes nothing of the real one's reminders (rule 29).
     */
    fun setAppointmentReminders(value: AppointmentReminderSettings) {
        if (ui.value.demo || inDemo) { message(DemoLimits.REMINDERS); return }
        reminderSettings.setAppointments(value)
        refreshAppointmentAlarms()
    }

    /** Writes the appointment schedules again with the current settings (labels added or erased) and sets their alarms again. */
    private fun refreshAppointmentAlarms() {
        viewModelScope.launch(Dispatchers.Default) {
            withContext(NonCancellable) {
                try {
                    appointmentWrites.withLock {
                        // Read when written, under the same lock as the vault's own writes: an older snapshot never comes last.
                        val repo = repository
                        if (!reminderSettings.appointments.value.details) fr.carnetsante.reminders.AppointmentAlarms.dropLabels(context)
                        if (repo != null && !repo.demo && ui.value.unlocked) fr.carnetsante.reminders.AppointmentAlarms.replace(context, appointmentSchedules(repo.state.value))
                        fr.carnetsante.reminders.AppointmentAlarms.apply(context)
                    }
                } catch (e: Exception) { /* set again at the next opening */ }
            }
        }
    }

    /** « Relancer une prise sans réponse »: a setting of the real carnet, not changed from the demo (rule 29). */
    fun setFollowUp(on: Boolean) {
        if (ui.value.demo || inDemo) { message(DemoLimits.REMINDERS); return }
        reminderSettings.setFollowUp(on)
    }

    /** From a reminder notification: shown now if the vault is open, otherwise after the unlock, on the treatment's profile. */
    fun openReminder(treatmentId: String, occurrence: String) {
        if (runCatching { OffsetDateTime.parse(occurrence) }.isFailure) return
        val request = ReminderPrompt(treatmentId, occurrence)
        if (ui.value.unlocked) showPrompt(request) else prompt = request
    }
    private fun showPrompt(request: ReminderPrompt) {
        // A reminder of the real carnet waits until the demo is quit (rule 29).
        if (ui.value.demo) { prompt = request; message("Ce rappel concerne votre carnet : il s'ouvrira quand vous quitterez la démo."); return }
        prompt = null
        val treatment = ui.value.snapshot.entries.find { it.id == request.treatmentId && it.category == Category.TREATMENT } ?: return
        mutableUi.update { it.copy(reminderPrompt = request, selectedProfile = treatment.profileId) }
        // The open PDF gives way to the prompt: closed so that viewDocument() ends and the app is no longer busy.
        closeViewer()
    }
    /** From a widget or a shortcut, on [entry] if given: followed now if the vault is open, otherwise after the unlock. */
    fun openQuick(action: QuickAction, entry: String = "") {
        if (ui.value.unlocked) showQuick(action, entry) else quick = action to entry
    }
    private fun showQuick(action: QuickAction, entry: String) {
        mutableUi.update { it.copy(quickAction = action, quickEntry = entry) }
        // The open PDF gives way, as for a reminder: closed so that viewDocument() ends and the app is no longer busy.
        closeViewer()
    }
    fun consumeQuick() { mutableUi.update { it.copy(quickAction = null, quickEntry = "") } }
    fun dismissReminderPrompt() { mutableUi.update { it.copy(reminderPrompt = null) } }
    /** The vault to open at the next unlock: the demo one while the demo mode is on. */
    private val inDemo: Boolean get() = demo.active.value
    /**
     * Opens the real vault, or the demo one (rule 29) in its own folder under a key derived for it alone. With [seed] (a demo
     * just started, or one whose preparation was cut short), the empty demo vault is filled with [DemoData]: what the visitor then
     * adds or deletes stays until they quit.
     */
    private suspend fun openVault(secret: ByteArray, demoOn: Boolean, seed: Boolean = false): VaultRepository {
        val repo = if (!demoOn) VaultRepository(context, keys.current(), secret) else {
            val key = Crypto.derive(secret, "demo-vault")
            try { VaultRepository(context, withContext(Dispatchers.IO) { keys.demoRoot() }, key, demo = true) } finally { key.fill(0) }
        }
        try {
            repo.open()
            if (demoOn && seed) {
                if (repo.state.value.profiles.isEmpty()) repo.update { DemoData.snapshot(LocalDate.now(), ZoneId.systemDefault()) }
                withContext(Dispatchers.IO) { demo.markSeeded() }
            }
        } catch (e: Exception) { repo.close(); throw e }
        return repo
    }
    /** Erases the demo carnet, and the breastfeeding timer started in it. */
    private fun dropDemo() { keys.deleteDemo(); fr.carnetsante.nursing.NursingTimers.clearDemo(context) }
    /** « Essayer avec des données fictives »: the real vault is closed untouched and a new demo carnet opens in its place. */
    fun startDemo() = switchVault(demoOn = true)
    /** « Quitter la démo »: the demo carnet is erased, the real one opens again, and the tour starts over. */
    fun quitDemo() {
        if (ui.value.busy) { message("Une opération est en cours. Réessayez dans un instant."); return }
        switchVault(demoOn = false)
    }
    private fun switchVault(demoOn: Boolean) {
        val state = ui.value
        if (!state.unlocked || state.busy || state.demo == demoOn) return
        val expected = epoch
        commitRemoval()
        mutableUi.update { it.copy(busy = true, task = if (demoOn) "Préparation de la démo…" else "Fermeture de la démo…", message = null, notice = null) }
        operation = viewModelScope.launch {
            var opened: VaultRepository? = null
            var failed = false
            try {
                stopSync()
                stopShares()
                sessionMutex.withLock {
                    val key = master?.copyOf() ?: error("Coffre verrouillé.")
                    try {
                        withContext(NonCancellable) {
                            collector?.cancel()
                            awaitRemovals()
                            val prior = repository; repository = null; prior?.close()
                            // A demo starts afresh, and quitting leaves nothing of it behind.
                            withContext(Dispatchers.IO) { dropDemo(); demo.set(demoOn) }
                        }
                        val repo = openVault(key, demoOn, seed = true).also { opened = it }
                        if (expected != epoch) return@withLock
                        repository = repo; opened = null
                        val merged = demoOn || mergeAnswers(repo)
                        if (expected != epoch) return@withLock
                        if (!demoOn) onboarding.restart()
                        val snapshot = repo.state.value
                        mutableUi.update { it.copy(snapshot = snapshot, selectedProfile = snapshot.profiles.firstOrNull()?.id.orEmpty(), demo = demoOn, reminderPrompt = null) }
                        observe(repo)
                        startShares(repo)
                        if (!merged) message(ANSWERS_FAILED)
                    } finally { key.fill(0) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { failed = expected == epoch }
            finally {
                opened?.close()
                if (expected == epoch) mutableUi.update { it.copy(busy = false, task = "") }
            }
            if (!failed && !demoOn && expected == epoch) {
                // Back in the real carnet: what waited during the demo goes on, as after an unlock.
                prompt?.let(::showPrompt)
                if (ui.value.snapshot.sync.profileId.isNotEmpty()) sync()
            }
            // Nothing is open any more: the next unlock opens the real carnet.
            if (failed) {
                withContext(NonCancellable + Dispatchers.IO) { demo.set(false); dropDemo() }
                lock()
                message(if (demoOn) "La démo n'a pas pu s'ouvrir. Votre carnet est intact : déverrouillez-le." else "La démo n'a pas pu se fermer. Déverrouillez le carnet pour continuer.")
            }
        }
    }
    fun lock() {
        epoch++; mergeAfterTask = false; operation?.cancel(); unlocking?.cancel(); syncJob?.cancel(); syncJob = null; collector?.cancel(); prompt = null; mutableHealthRequest.value = null
        // B26: the schedule stops, but what was written and not sent yet leaves before the vault closes (below).
        val sender = shareRunner
        val sharing = ui.value.shares.isNotEmpty()
        dropShares()
        // Rule 56: locking validates a deletion still waiting for « Annuler »; it is written before the vault closes.
        removalTimer?.cancel(); removalTimer = null
        val waiting = ui.value.removal
        val prior = repository; repository = null; master?.fill(0); master = null
        // B1: a changed form is found again after unlocking, with the PDFs joined to it, the document it classifies and the
        // reading it came from; otherwise they are wiped.
        // An analysis cut by the lock opens the form of the rules, kept for the unlock like any form just read.
        val analysisCut = cutAnalysis()
        val kept = ScanFlow.onLock(drafts.onLock() || analysisCut, ui.value.formPdfs, ui.value.pendingPdf, ui.value.read)
        // A reading in progress stops and its PDF is wiped.
        dropReading()
        (ui.value.scan as? Scan.Camera)?.let { releaseShots(it.shots) }
        // The document being added is still read by its write: [savePdf] wipes it once written.
        kept.wiped.forEach { if (it !== savingPdf) it.bytes.fill(0) }
        mutableUi.value = UiState(selectedProfile = ui.value.selectedProfile, formPdfs = kept.formPdfs, read = kept.read, pendingPdf = kept.pendingPdf)
        // Kept alive until the vault is closed (the last sends included): the app is usually put away when it locks, and Android
        // freezes it a few seconds later, in the middle of a send, with the keys still in memory.
        val closing = viewModelScope.launch(NonCancellable) { sessionMutex.withLock {
            awaitRemovals()
            if (prior != null && waiting != null) try {
                prior.update { Removal.apply(it, waiting.entryId, waiting.deletePublished) }
                if (!prior.demo && prior.lastWriteUnprotected) backups.update(BackupPolicy::changed)
                // The collector is already stopped: the reminders of a deleted treatment are taken off here, before closing.
                if (!prior.demo) applyOutside(prior.state.value)
            } catch (e: Exception) { /* the entry stays: nothing is lost */ }
            if (prior != null && sender != null && !prior.demo) {
                val before = prior.state.value
                lockSend = viewModelScope.launch(Dispatchers.IO) { sender.sendAll() }.also { sendBeforeClose(sender, it) }
                // What the send pulled from the other phones counts towards the backup reminder, and its reminders are set now.
                if (prior.state.value !== before) {
                    if (prior.lastWriteUnprotected) backups.update(BackupPolicy::changed)
                    try { applyOutside(prior.state.value) } catch (e: Exception) { /* set again at the next unlock */ }
                }
            }
            prior?.close(); withContext(Dispatchers.IO) { File(context.cacheDir, "viewer").deleteRecursively(); File(context.cacheDir, "restore").deleteRecursively(); ExportFiles.sweep(ExportFiles.root(context), System.currentTimeMillis()) } } }
        if (sharing) ShareSendGuard.hold(context, closing)
    }
    fun notice(text: String?) { mutableUi.update { it.copy(notice = text) } }
    /** [runTask], then true: for a save whose caller closes its form once the save has started. */
    private fun launchedTask(task: String = "Enregistrement…", done: (() -> String?)? = null, block: suspend (VaultRepository) -> Unit): Boolean {
        runTask(task, done, block); return true
    }
    /**
     * Runs [block] on the vault, one task at a time. [task] names it under the bar while it runs; [done], computed once it
     * has succeeded, is the confirmation shown after it (none when null).
     */
    private fun runTask(task: String = "Enregistrement…", done: (() -> String?)? = null, block: suspend (VaultRepository) -> Unit) {
        val repo = repository ?: return
        if (ui.value.busy) return
        val expected = epoch
        // Any other operation validates a deletion still waiting for « Annuler » (rule 56): an export, a sync or a save
        // never sees an entry that the screens no longer show.
        commitRemoval()
        mutableUi.update { it.copy(busy = true, task = task, message = null, notice = null) }
        operation = viewModelScope.launch {
            try {
                // An export reads the vault's state directly: the deletion it validated is written first.
                awaitRemovals()
                block(repo)
                val text = done?.invoke()
                if (text != null && expected == epoch) notice(text)
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (expected == epoch) message(safeError(e)) }
            // A file too large for this phone's memory (an import, an export) is an error, not a crash (review B11).
            catch (e: OutOfMemoryError) { if (expected == epoch) message(TOO_LARGE) }
            finally {
                if (expected == epoch) {
                    mutableUi.update { it.copy(busy = false, task = "") }
                    // Started in the same step, so that the screens never see the app idle with a mood still waiting.
                    if (mergeAfterTask) { mergeAfterTask = false; mergeWaiting() }
                    // A file received during the task opens now, or is refused if the task left a document open.
                    openQueuedInput()
                }
            }
        }
    }
    fun selectProfile(id: String) {
        require(ui.value.snapshot.profiles.any { it.id == id })
        // Leaving a profile: what it received has been seen (rule 50).
        val left = ui.value.selectedProfile
        mutableUi.update { it.copy(selectedProfile = id, shareFresh = if (left != id) it.shareFresh - left else it.shareFresh) }
        closeViewer()
        lastProfile.edit().putString(lastProfileKey(ui.value.demo), id).apply()
    }
    /** B6: a form's save refused while another operation runs says so and returns true; the form then stays open. */
    private fun refusedWhileBusy(): Boolean {
        if (!ui.value.busy) return false
        message("Une opération est en cours. Réessayez dans un instant."); return true
    }
    /** Saves [profile]; false, with a message, when another operation is still running (the form stays open). */
    fun saveProfile(profile: Profile): Boolean = !refusedWhileBusy() && launchedTask(done = { "Profil enregistré" }) { repo ->
        require(profile.name.isNotBlank()) { "Indiquez un nom." }
        require(profile.birthDate.isEmpty() || (validDate(profile.birthDate) && profile.birthDate.length <= 10)) { "Date de naissance invalide." }
        repo.update { it.putProfile(profile) }
        markChanged()
        mutableUi.update { it.copy(selectedProfile = profile.id) }
    }
    fun deleteProfile(id: String) = runTask("Suppression…", { "Profil supprimé" }) {
        it.update { s -> s.deleteProfile(id) }; markChanged()
        fr.carnetsante.nursing.NursingTimers.clearProfile(context, id, it.demo)
    }
    /**
     * Saves an entry with its [extras]. Returns false, with a message, when another operation is still running: nothing is
     * saved and the form's PDFs stay in [UiState.formPdfs], so the form can stay open and save again.
     */
    /** Counts a change for the backup reminder; the demo carnet is never backed up. */
    private fun markChanged() { val repo = repository; if (repo?.demo != true && repo?.lastWriteUnprotected != false) backups.update(BackupPolicy::changed) }
    fun saveEntry(input: ClinicalInput, prior: Entry? = null, extras: EntryExtras = EntryExtras()): Boolean {
        if (ui.value.busy) { message("Une opération est en cours. Réessayez dans un instant."); return false }
        val appointment = input.category == Category.CONSULTATION && (input.details[Appointments.BOOKING] == Appointments.TO_BOOK ||
            java.time.ZonedDateTime.now().let { now -> Appointments.upcoming(input.date, now.toLocalDate(), now.zone, now) })
        runTask(done = { if (prior == null && Pregnancy.isInput(input)) "Grossesse enregistrée" else Feedback.saved(input.category, prior != null, appointment) }) { repo -> storeEntry(repo, input, prior, extras) }
        return true
    }
    private suspend fun storeEntry(repo: VaultRepository, given: ClinicalInput, prior: Entry?, extras: EntryExtras) {
        // A reminder counts its doses from the moment it is switched on, not from the morning of that day.
        val input = Reminders.stamped(prior, given, java.time.OffsetDateTime.now())
        // Taken from the form at once (this runs before the caller closes it), so that dismissing the form does not wipe them mid-save.
        mutableUi.update { s -> s.copy(formPdfs = s.formPdfs.filterNot { p -> extras.pdfs.any { it === p } }) }
        val entry = try {
            val profile = entryProfile(prior, extras, ui.value.selectedProfile)
            require(prior == null || prior.source == Source.MANUAL) { "Les imports gardent leur source. Créez une nouvelle saisie pour les corriger." }
            val created = if (prior == null) Clinical.create(profile, input, id = extras.id ?: newId()) else Clinical.revise(prior, input)
            // Records named by the entry (an appointment's records to bring) are linked with it, unless already linked either way.
            val state = repo.state.value
            val added = extras.links.filter { id -> id != created.id && id != extras.relatedTo && id !in created.related && !state.related(created.id, id) &&
                state.entries.any { it.id == id && it.profileId == created.profileId && relatable(it) } }
            // A form opened while a linked record waited for « Annuler » still names it once its deletion is written: that
            // link goes with the record (rule 56), instead of the save being refused.
            val linked = created.related.filterNot { it in removedEntries && state.entries.none { e -> e.id == it } }
            val revised = if (added.isEmpty() && linked.size == created.related.size) created else created.copy(related = linked + added)
            repo.saveEntry(revised, extras.pdfs.map { it.name to it.bytes }, extras.dossierIds, extras.relatedTo)
            // A photo removed then taken again (same file) was joined again under its old document: it stays.
            val again = extras.pdfs.mapTo(HashSet()) { Crypto.sha256(it.bytes) }
            val kept = repo.state.value.entries.find { e -> e.id == revised.id }?.attachmentIds.orEmpty()
            val gone = extras.detach.filter { id -> id in kept && repo.state.value.documents.none { it.id == id && it.sha256 in again } }
            if (gone.isNotEmpty()) repo.update { s -> gone.fold(s) { acc, id -> acc.detach(revised.id, id) } }
            // An appointment booked from a step of a pregnancy is noted on that step.
            extras.pregnancyStep?.let { (id, code) ->
                repo.state.value.entries.find { it.id == id && it.profileId == revised.profileId && it.source == Source.MANUAL && Pregnancy.data(it) != null }?.let { p ->
                    repo.saveEntry(Clinical.revise(p, Pregnancy.withMark(p, StepMark(code, ref = Appointments.refOf(revised)))), emptyList(), null, null)
                }
            }
            revised
        } finally { extras.pdfs.forEach { it.bytes.fill(0) } }
        markChanged()
        // The breastfeeding timer this meal comes from, once the meal is in the vault (a failed save keeps it to try again).
        extras.endsNursing?.let { fr.carnetsante.nursing.NursingTimers.clear(context, startedAt = it) }
        // An answer given in the app removes the reminder still shown for that dose.
        if (entry.category == Category.INTAKE && !repo.demo) Journal.details(entry)["scheduled"]?.let { at ->
            Journal.treatment(repo.state.value, entry)?.let { treatment ->
                withContext(Dispatchers.IO) { scheduler.answered(treatment.id, at); scheduler.cancelSnooze(treatment.id, at) }
                ReminderNotifications.cancel(context, treatment.id, at)
            }
        }
    }
    /** Reads the PDF at [uri] (same checks as an imported PDF) into the open form's [UiState.formPdfs]. */
    fun pickAttachment(uri: Uri) = if (ui.value.demo) message(DemoLimits.IMPORT) else runTask("Lecture du PDF…") {
        val bytes = withContext(Dispatchers.IO) { Documents.read(context, uri, 25 * 1024 * 1024) }
        val name = try { checkPdf(bytes); withContext(Dispatchers.IO) { Documents.name(context, uri) } } catch (e: Exception) { bytes.fill(0); throw e }
        mutableUi.update { it.copy(formPdfs = it.formPdfs + PendingPdf(name, bytes, it.selectedProfile)) }
    }
    fun dropAttachment(index: Int) {
        val pdf = ui.value.formPdfs.getOrNull(index) ?: return
        mutableUi.update { s -> s.copy(formPdfs = s.formPdfs.filterNot { it === pdf }) }
        if (ScanFlow.wipesOnDrop(pdf, ui.value.read)) pdf.bytes.fill(0)
    }
    /** Wipes the PDFs of a form closed without saving. */
    fun clearAttachments() {
        val pdfs = ui.value.formPdfs
        mutableUi.update { it.copy(formPdfs = emptyList()) }
        pdfs.forEach { it.bytes.fill(0) }
    }
    /**
     * « C'est vu » on a pale-stool alert (rule 40): only the local mark changes, so a diaper imported from another carnet keeps its
     * source and can be acknowledged too.
     */
    fun markPaleSeen(entryId: String) = runTask(done = { "C'est noté" }) { repo ->
        val entry = repo.state.value.entries.find { it.id == entryId && it.active } ?: throw IllegalArgumentException("Élément introuvable.")
        repo.saveEntry(BabyLog.markSeen(entry, java.time.OffsetDateTime.now()), emptyList(), null, null)
        markChanged()
    }
    /** Attaches the PDF at [uri] to the stored entry [entryId], from its detail. */
    fun attachTo(entryId: String, uri: Uri) = if (ui.value.demo) message(DemoLimits.IMPORT) else runTask("Ajout du PDF…", { "PDF joint" }) { repo ->
        val bytes = withContext(Dispatchers.IO) { Documents.read(context, uri, 25 * 1024 * 1024) }
        try {
            checkPdf(bytes)
            val name = withContext(Dispatchers.IO) { Documents.name(context, uri) }
            val entry = repo.state.value.entries.find { it.id == entryId } ?: throw IllegalArgumentException("Élément introuvable.")
            // A new PDF is a revision of the entry, as a detach is.
            repo.saveEntry(entry.copy(version = entry.version + 1), listOf(name to bytes), null, null)
        } finally { bytes.fill(0) }
        markChanged()
    }
    /** Starts adding a paper (rule 39): [PaperDraft.camera] opens the card camera, otherwise the screen opens the file picker. */
    /**
     * An image picked for a diaper's photos (rule 40), handed to the form that asked for it, which takes it once.
     * [photoForm] names the open form; it lives only in memory, so after the process is recreated no form owns a result
     * and it is dropped instead of reaching another entry or profile.
     */
    val pickedPhoto = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, Uri>?>(null)
    var photoForm: String? = null
    fun receivePhoto(uri: Uri) {
        val form = photoForm
        if (!ui.value.unlocked || form == null) { message("Déverrouillez le carnet, puis ajoutez la photo à nouveau."); return }
        pickedPhoto.value = form to uri
    }
    fun startPaper(draft: PaperDraft) {
        if (ui.value.demo) { message(DemoLimits.IMPORT); return }
        mutableUi.update { it.copy(paperDraft = draft) }
    }
    fun cancelPaper() = mutableUi.update { it.copy(paperDraft = null) }
    /** The camera was refused (rule 57): the open draft takes photos of the phone instead; the screen then opens the picker. */
    fun paperFromPhotos() = mutableUi.update { it.copy(paperDraft = it.paperDraft?.copy(camera = false, shots = emptyList())) }
    /** Stores the PDF at [uri] as the paper of the open draft. */
    fun addPaperPdf(uri: Uri) {
        val draft = ui.value.paperDraft ?: return
        runTask("Lecture du PDF…", { "Papier ajouté" }) { repo ->
            mutableUi.update { it.copy(paperDraft = null) }
            val bytes = withContext(Dispatchers.IO) { Documents.read(context, uri, 25 * 1024 * 1024) }
            try {
                checkPdf(bytes)
                val name = withContext(Dispatchers.IO) { Documents.name(context, uri) }
                repo.savePaper(draft.profileId, draft.label, draft.name, draft.validUntil, name, bytes, LocalDate.now().toString())
            } finally { bytes.fill(0) }
            markChanged()
        }
    }
    /** Makes one PDF of the photos at [uris] (one to four, fitted to the page) and stores it as the paper of the open draft. */
    fun addPaperPhotos(uris: List<Uri>) {
        val draft = ui.value.paperDraft ?: return
        if (uris.isEmpty()) return
        runTask("Préparation du PDF…", { "Papier ajouté" }) { repo ->
            mutableUi.update { it.copy(paperDraft = null) }
            require(uris.size <= 4) { "Choisissez quatre photos au plus." }
            val photos = withContext(Dispatchers.IO) { uris.map { Documents.photo(context, it) } }
            savePaperPhotos(repo, draft, photos)
        }
    }
    /** Adds a card photo taken in the app: the recto waits for the verso, the verso saves both. */
    fun addPaperShot(bitmap: android.graphics.Bitmap) {
        val draft = ui.value.paperDraft ?: return
        val shots = draft.shots + bitmap
        if (shots.size >= 2) addPaperCapture(shots) else mutableUi.update { it.copy(paperDraft = draft.copy(shots = shots)) }
    }
    /** Stores the card photos taken in the app (recto, then verso if any) as one PDF, the card at its real size. */
    fun addPaperCapture(bitmaps: List<android.graphics.Bitmap>) {
        val draft = ui.value.paperDraft ?: return
        runTask("Préparation du PDF…", { "Papier ajouté" }) { repo ->
            mutableUi.update { it.copy(paperDraft = null) }
            // Not recycled here: the camera screen may still be drawing the recto; the collector frees them.
            val photos = withContext(Dispatchers.Default) { bitmaps.map { Documents.jpeg(it, card = true) } }
            savePaperPhotos(repo, draft, photos)
        }
    }
    private suspend fun savePaperPhotos(repo: VaultRepository, draft: PaperDraft, photos: List<CardPdf.Photo>) {
        // The PDF is titled as it will be sent: « Carte mutuelle MGEN – Camille Martin », « Carte mutuelle 2 – … » (rule 39).
        val title = repo.state.value.let { state ->
            val draftDoc = Document(profileId = draft.profileId, name = "", sha256 = "", size = 0)
            val next = state.putPaper(draftDoc, draft.label, draft.validUntil, LocalDate.now().toString(), draft.name)
            Papers.fileName(next, next.documents.single { it.id == draftDoc.id })
        }.removeSuffix(".pdf")
        val pdf = withContext(Dispatchers.Default) { CardPdf.build(photos, title) }
        photos.forEach { it.jpeg.fill(0) }
        try { repo.savePaper(draft.profileId, draft.label, draft.name, draft.validUntil, "$title.pdf", pdf, LocalDate.now().toString()) } finally { pdf.fill(0) }
        markChanged()
    }
    /** Changes the kind, the name (empty: none) or the « valable jusqu'au » day of the paper [id]. */
    fun updatePaper(id: String, label: String, name: String, validUntil: String) = runTask(done = { "Papier enregistré" }) { repo ->
        repo.update { s -> s.putPaper(s.documents.single { it.id == id }, label, validUntil, LocalDate.now().toString(), name) }; markChanged()
    }
    /** « Vérifier le coffre » (rule 58): reads the whole vault again; changes nothing. The demo vault keeps no mark. */
    /** True when the check started (false while another operation runs). Drops the previous result first: never shown as new. */
    fun checkVault(): Boolean {
        if (ui.value.busy || repository == null) return false
        mutableUi.update { it.copy(vaultCheck = null) }
        runTask("Vérification du coffre…") { repo ->
            val before = if (repo.demo) null else lastProfile.getLong(VAULT_CHECK_AT, 0L).takeIf { it > 0 }?.let { VaultCheckMark(it, lastProfile.getInt(VAULT_CHECK_PROBLEMS, 0)) }
            val result = repo.check()
            if (!repo.demo) lastProfile.edit().putLong(VAULT_CHECK_AT, result.at).putInt(VAULT_CHECK_PROBLEMS, result.problems).apply()
            mutableUi.update { it.copy(vaultCheck = result, vaultCheckBefore = before) }
        }
        return true
    }
    /** The problems still open after the person dealt with some: the mark kept for « Vérification précédente » follows. */
    private fun recountCheck(result: VaultCheck.Result) {
        if (repository?.demo == false) lastProfile.edit().putInt(VAULT_CHECK_PROBLEMS, result.problems).apply()
    }
    /** « Supprimer ces fichiers » of a vault check: only files no record or paper uses; the check's list follows. */
    fun dropOrphans(ids: Set<String>) = runTask("Suppression…", { if (ids.size == 1) "Fichier supprimé" else "Fichiers supprimés" }) { repo ->
        repo.dropOrphans(ids); markChanged()
        // A file both unused and unreadable leaves both lists: nothing is left to act on.
        mutableUi.update { it.copy(vaultCheck = it.vaultCheck?.let { c ->
            c.copy(orphans = c.orphans - ids, unreadable = c.unreadable - ids, documents = c.documents - c.orphans.count { o -> o in ids })
        }) }
        ui.value.vaultCheck?.let(::recountCheck)
    }
    /** « Garder » a file without a record: it becomes a « Document » record of its profile, dated today. */
    fun keepOrphan(id: String) = runTask(done = { "Gardé dans les documents" }) { repo ->
        repo.keepOrphan(id, LocalDate.now().toString()); markChanged()
        mutableUi.update { it.copy(vaultCheck = it.vaultCheck?.let { c -> c.copy(orphans = c.orphans - id) }) }
        ui.value.vaultCheck?.let(::recountCheck)
    }
    fun removePaper(id: String) = runTask("Suppression…", { "Papier supprimé" }) { repo -> repo.update { it.removePaper(id) }; markChanged() }
    /**
     * Writes the papers [ids] in clear to the exports cache (emptied after [ExportFiles.KEEP_MILLIS]), each under its file name
     * (« Carte Vitale – Camille Martin.pdf », « Carte mutuelle MGEN – Camille Martin.pdf »: never twice the same), for the screen to open the share sheet with them.
     */
    fun sharePapers(ids: List<String>) {
        if (ui.value.demo) { message(DemoLimits.EXPORT); return }
        if (ids.isEmpty()) return
        runTask("Préparation de l'envoi…") { repo ->
            val state = repo.state.value
            val files = ids.mapNotNull { id -> state.documents.find { it.id == id && it.paper.isNotEmpty() } }.map { d ->
                val bytes = repo.readDocument(d.id, d.profileId)
                try {
                    withContext(Dispatchers.IO) {
                        File(context.cacheDir, "exports/${newId()}/${Papers.fileName(state, d)}").also { f -> f.parentFile!!.mkdirs(); f.writeBytes(bytes) }
                    }
                } finally { bytes.fill(0) }
            }
            ExportFiles.scheduleSweep(context)
            mutableUi.update { it.copy(paperShare = files) }
        }
    }
    fun paperShareLaunched() = mutableUi.update { it.copy(paperShare = null) }
    /**
     * « Envoyer » on a document (board Document): its PDF [id] written in clear to the exports cache (emptied after
     * [ExportFiles.KEEP_MILLIS]) under its own name, for the share sheet, as for the papers.
     */
    fun shareDocument(id: String) {
        if (ui.value.demo) { message(DemoLimits.EXPORT); return }
        runTask("Préparation de l'envoi…") { repo ->
            val d = repo.state.value.documents.find { it.id == id } ?: error("Ce document n'est plus dans le carnet.")
            val bytes = repo.readDocument(d.id, d.profileId)
            val name = d.name.replace(Regex("[/\\\\:*?\"<>|]"), " ").trim().ifBlank { "Document" }.let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }
            val file = try {
                withContext(Dispatchers.IO) { File(context.cacheDir, "exports/${newId()}/$name").also { f -> f.parentFile!!.mkdirs(); f.writeBytes(bytes) } }
            } finally { bytes.fill(0) }
            ExportFiles.scheduleSweep(context)
            mutableUi.update { it.copy(paperShare = listOf(file)) }
        }
    }
    /** Removes a PDF from an entry; its encrypted file is deleted when no other entry uses it. */
    fun detach(entryId: String, documentId: String) = runTask("Suppression…", { "PDF retiré" }) { repo -> repo.update { it.detach(entryId, documentId) }; markChanged() }
    fun deleteEntry(id: String, published: Boolean) = runTask("Suppression…", { "Élément supprimé" }) { repo -> repo.update { s -> s.deleteEntry(id, published) }; markChanged() }
    /**
     * Rule 56: deletes an entry from its « ⋮ » menu with no question. The entry leaves the screens at once and the bar offers
     * « Annuler » for ten seconds; the vault is only written once that time is over, or sooner when the bar goes (another
     * deletion, the tab or the profile left, the app put away, the carnet locked). So a shared profile only sends it then.
     */
    fun removeEntry(id: String, deletePublished: Boolean) {
        if (repository == null) return
        val entry = ui.value.snapshot.entries.find { it.id == id } ?: return
        commitRemoval()
        val zone = ZoneId.systemDefault(); val now = java.time.ZonedDateTime.now(zone)
        val appointment = entry.category == Category.CONSULTATION && Appointments.isUpcoming(entry, now.toLocalDate(), zone, now)
        // A record read from Health Connect stays there: a full read could bring it back, so the bar says so.
        val detail = if (entry.source == Source.HEALTH_CONNECT) "Toujours dans Health Connect" else Removal.detail(Removal.reach(ui.value.snapshot, id))
        val pending = PendingRemoval(id, Feedback.removed(entry.category, appointment), detail, ++removalKey, deletePublished)
        mutableUi.update { it.copy(removal = pending, snapshot = Removal.hide(it.snapshot, id), notice = null) }
        removalTimer?.cancel()
        removalTimer = viewModelScope.launch { delay(Removal.MILLIS); commitRemoval(pending.key) }
    }
    /** « Annuler » (rule 56): the entry comes back as it was, with its PDFs and links; nothing had been written. */
    fun undoRemoval(key: Long) {
        val pending = ui.value.removal?.takeIf { it.key == key } ?: return
        removalTimer?.cancel(); removalTimer = null
        val stored = repository?.state?.value ?: return
        mutableUi.update { it.copy(removal = null, snapshot = shown(stored, it.copy(removal = null))) }
        if (stored.entries.none { it.id == pending.entryId }) message("Cet élément a déjà été supprimé sur un autre téléphone.")
    }
    /**
     * Writes the waiting deletion ([key]: only that one; null: whichever waits). The repository serialises it with any task
     * running, so it is never refused for being busy; a failure brings the entry back and says so.
     */
    fun commitRemoval(key: Long? = null) {
        val pending = ui.value.removal?.takeIf { key == null || it.key == key } ?: return
        val repo = repository ?: return
        removalTimer?.cancel(); removalTimer = null
        // Hidden until written, so that the entry never flashes back between the bar going and the write.
        removalsWriting += pending.entryId
        mutableUi.update { it.copy(removal = null) }
        removalWrites.removeAll { it.isCompleted }
        removalWrites += viewModelScope.launch(NonCancellable) { writeRemoval(repo, pending) }
    }
    /** [stored] as the screens show it: without the entries whose deletion waits or is being written (rule 56). */
    private fun shown(stored: Snapshot, state: UiState = ui.value): Snapshot =
        (removalsWriting + listOfNotNull(state.removal?.entryId)).fold(stored) { s, id -> Removal.hide(s, id) }
    /** Waits for the deletions being written, before their vault closes. */
    private suspend fun awaitRemovals() = removalWrites.toList().joinAll()
    private suspend fun writeRemoval(repo: VaultRepository, pending: PendingRemoval) {
        try {
            repo.update { Removal.apply(it, pending.entryId, pending.deletePublished) }
            removedEntries += pending.entryId
            // Counted for the vault it was written to, even if another one (the demo) has opened since.
            if (!repo.demo && repo.lastWriteUnprotected) backups.update(BackupPolicy::changed)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            removalsWriting -= pending.entryId
            if (repository === repo) mutableUi.update { it.copy(snapshot = shown(repo.state.value, it), message = "La suppression n'a pas pu être enregistrée : l'élément est toujours là.") }
        } finally { removalsWriting -= pending.entryId }
    }
    /** Stores the details of a directory card; [formerName] is the name it had, kept as an alias when it changes. */
    fun saveDirectoryItem(item: DirectoryItem, formerName: String = ""): Boolean = !refusedWhileBusy() && launchedTask(done = { "Fiche enregistrée" }) { it.update { s -> Directory.save(s, item, formerName) }; markChanged() }
    fun deleteDirectoryItem(id: String) = runTask("Suppression…", { "Fiche supprimée" }) { it.update { s -> Directory.delete(s, id) }; markChanged() }
    fun mergeDirectory(from: DirectoryCard, into: DirectoryItem) = runTask(done = { "Fiches fusionnées" }) { it.update { s -> Directory.merge(s, from, into) }; markChanged() }
    fun saveDossier(folder: Dossier): Boolean = !refusedWhileBusy() && launchedTask(done = { "Dossier enregistré" }) { repo -> require(folder.title.isNotBlank()); repo.update { it.copy(dossiers = it.dossiers.filterNot { d -> d.id == folder.id } + folder) }; markChanged() }
    fun deleteDossier(id: String) = runTask("Suppression…", { "Dossier supprimé" }) { it.update { s -> s.copy(dossiers = s.dossiers.filterNot { d -> d.id == id }, links = s.links.filterNot { l -> l.dossierId == id }).validate() }; markChanged() }
    /**
     * Creates the dossier [title] of [profileId] and returns its id, so that the form that asked can select it at once; with
     * [entryId] (a stored record's detail) the record is put in it in the same write. Returns null, with a message, when
     * another operation is still running: nothing is created.
     */
    fun createDossier(title: String, profileId: String, entryId: String? = null): String? {
        if (ui.value.busy) { message("Une opération est en cours. Réessayez dans un instant."); return null }
        val dossier = Dossier(newId(), profileId, title.trim())
        runTask(done = { "Dossier créé" }) { repo -> repo.update { it.addDossier(dossier, entryId) }; markChanged() }
        return dossier.id
    }
    /** Makes [ids] the dossiers of the stored entry [entryId] (its detail's picker). */
    fun setDossiers(entryId: String, ids: Set<String>) = runTask { repo -> repo.update { it.setDossiers(entryId, ids) }; markChanged() }
    /** Links the stored records [entryId] and [otherId] (« Lier à un élément existant » of a detail). */
    fun relate(entryId: String, otherId: String) = runTask(done = { "Éléments liés" }) { repo -> repo.update { it.relate(entryId, otherId) }; markChanged() }
    /** Removes the link between [entryId] and [otherId], whichever side holds it (« Retirer le lien »). */
    fun unrelate(entryId: String, otherId: String) = runTask("Suppression…", { "Lien retiré" }) { repo -> repo.update { it.unrelate(entryId, otherId) }; markChanged() }
    fun toggleLink(dossier: String, entry: String) = runTask { it.update { s -> val link = Link(dossier, entry); if (link in s.links) s.copy(links = s.links - link) else s.link(dossier, entry) }; markChanged() }
    fun receiveInput(uri: Uri, type: String, profile: String = ui.value.selectedProfile) {
        if (ui.value.unlocked && (ui.value.demo || inDemo)) { message(DemoLimits.IMPORT); return }
        val pending = Triple(uri, type, profile)
        when (ScanFlow.fate(ui.value.unlocked, ui.value.busy, readingAllows())) {
            InputFate.OPEN -> consumeInput(pending)
            // A document being read, classified or a form in progress keeps the screen: the file is not kept (nothing of it is read yet).
            InputFate.REFUSED -> message(ScanFlow.FINISH_FIRST)
            // Locked: the unlock opens it. Unlocked during a task: it opens when the task ends, with nothing to say.
            InputFate.WAIT -> { input = pending; if (!ui.value.unlocked) message("Déverrouillez le carnet pour ouvrir le fichier sélectionné.") }
        }
    }
    /**
     * No document is being read, scanned or classified, no entry form is changed or holds PDFs, and no import preview (FHIR,
     * QR code) or restore waits for its confirmation: a file received may open (rule « Le document n'est jamais perdu »). A
     * form filled from it would otherwise let go of the PDFs of the form open, and a second preview or restore would replace
     * the first (the copy of a restore being deleted).
     */
    private fun readingAllows(): Boolean = ui.value.let { s ->
        ScanFlow.opensNow(readingJob != null, s.scan != null, s.read != null, s.pendingPdf != null) && !drafts.changed && s.formPdfs.isEmpty() &&
            s.preview == null && s.restoreFile == null
    }
    /** The file received during a task, opened once the vault is idle; refused if a document or a form is left in progress. */
    private fun openQueuedInput() {
        val pending = input ?: return
        if (!ui.value.unlocked || ui.value.busy || repository == null) return
        input = null
        if (ui.value.demo || inDemo) message(DemoLimits.IMPORT) else if (readingAllows()) consumeInput(pending) else message(ScanFlow.FINISH_FIRST)
    }
    private fun consumeInput(pending: Triple<Uri, String, String>) = runTask("Lecture du fichier…") {
        val (uri, type, profile) = pending
        when (type) {
            "pdf" -> {
                val target = profile.ifEmpty { ui.value.selectedProfile }
                require(ui.value.snapshot.profiles.any { it.id == target }) { "Créez ou sélectionnez un profil, puis importez le PDF." }
                // Rule 48: a file that cannot be read gets its own page (why, what to do), not a passing message.
                val name = withContext(Dispatchers.IO) { runCatching { Documents.name(context, uri) }.getOrDefault("") }
                fun failed(problem: fr.carnetsante.ui.ImportProblem, technical: String) =
                    mutableUi.update { it.copy(importFailure = fr.carnetsante.ui.ImportFailure(name, problem, technical.take(240))) }
                val data = try { withContext(Dispatchers.IO) { Documents.read(context, uri, 25 * 1024 * 1024).also(::checkPdf) } }
                catch (e: CancellationException) { throw e }
                catch (e: IllegalArgumentException) { failed(fr.carnetsante.ui.ImportErrors.problemOf(e.message), e.message.orEmpty()); return@runTask }
                if (withContext(Dispatchers.IO) { passwordProtected(uri) }) {
                    data.fill(0); failed(fr.carnetsante.ui.ImportProblem.PROTECTED, "Le lecteur PDF d'Android demande un mot de passe pour ouvrir ce fichier."); return@runTask
                }
                // Read on the phone first (rule 61): a filled form, or « Classer le document » when nothing could be read.
                mutableUi.update { it.copy(selectedProfile = target) }
                startRead(PendingPdf(name, data, target), photos = false)
            }
            "qrimage" -> {
                val bytes = withContext(Dispatchers.IO) { Documents.read(context, uri, 32 * 1024 * 1024) }
                val text = withContext(Dispatchers.Default) {
                    // Large photos are read at most about 2000 px wide: enough for a QR code, light on memory.
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1; while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2000) sample *= 2
                    val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: throw IllegalArgumentException("Cette image ne peut pas être lue.")
                    try { QrCodes.decode(bitmap) } finally { bitmap.recycle() }
                } ?: throw IllegalArgumentException("Aucun QR code trouvé dans cette image.")
                val scanned = withContext(Dispatchers.Default) { HealthCards.read(text) }
                val preview = withContext(Dispatchers.Default) { Fhir.preview(scanned.bundle) }
                mutableUi.update { it.copy(scanning = false, preview = preview, previewQr = scanned) }
            }
            "fhir" -> {
                val preview = withContext(Dispatchers.Default) { Fhir.preview(Documents.read(context, uri, Fhir.MAX_JSON).decodeToString()) }
                mutableUi.update { it.copy(preview = preview) }
            }
            "restore" -> {
                val file = File(context.cacheDir, "restore/${newId()}.csbk")
                val name = withContext(Dispatchers.IO) { Documents.copy(context, uri, file, Archives.MAX_FILE); runCatching { Documents.name(context, uri) }.getOrNull() }
                val prior = ui.value.restoreFile
                mutableUi.update { it.copy(restoreFile = file, restoreName = name?.takeUnless { it == "Document.pdf" }.orEmpty()) }
                if (prior != null) withContext(Dispatchers.IO) { prior.delete() }
            }
        }
    }
    /** Whether Android's PDF reader asks a password for the picked file; false when it cannot tell (the file is then imported as before). */
    private fun passwordProtected(uri: Uri): Boolean {
        val pfd = try { context.contentResolver.openFileDescriptor(uri, "r") } catch (e: Exception) { null } ?: return false
        return try { android.graphics.pdf.PdfRenderer(pfd).close(); false }
        catch (e: SecurityException) { true }
        catch (e: Exception) { false }
        finally { runCatching { pfd.close() } }
    }
    fun dismissImportFailure() = mutableUi.update { it.copy(importFailure = null) }
    fun discardImport() {
        ui.value.pendingPdf?.bytes?.fill(0); val restoreFile = ui.value.restoreFile
        mutableUi.update { it.copy(pendingPdf = null, preview = null, previewQr = null, restoreFile = null, read = it.read.takeUnless { r -> r != null && r.pdf === it.pendingPdf }) }
        if (restoreFile != null) viewModelScope.launch(Dispatchers.IO + NonCancellable) { restoreFile.delete() }
    }
    /** The document « Ajouter au carnet » is writing: the lock never wipes it ([savePdf] does, once written). */
    private var savingPdf: PendingPdf? = null
    /**
     * A lock during the write does not stop it ([VaultRepository.close] waits for it): once written, the document leaves
     * « Classer le document » even if the lock kept it, so that it never comes back to be added twice. A failed write keeps it
     * where the lock left it, or wipes it if nothing holds it any more.
     */
    fun savePdf(input: ClinicalInput) = runTask(done = { "Document ajouté au carnet" }) { repo ->
        val pdf = ui.value.pendingPdf ?: return@runTask
        savingPdf = pdf
        withContext(NonCancellable) {
            try {
                repo.addPdf(pdf.profileId, input, pdf.name, pdf.bytes)
                // Not markChanged(): after a lock it no longer sees this vault.
                if (!repo.demo && repo.lastWriteUnprotected) backups.update(BackupPolicy::changed)
                pdf.bytes.fill(0)
                mutableUi.update { it.copy(pendingPdf = it.pendingPdf.takeUnless { p -> p === pdf }, read = it.read.takeUnless { r -> r != null && r.pdf === pdf }) }
            } finally {
                if (savingPdf === pdf) savingPdf = null
                val s = ui.value
                if (s.pendingPdf !== pdf && s.read?.pdf !== pdf && s.formPdfs.none { it === pdf }) pdf.bytes.fill(0)
            }
        }
    }
    fun importFhir(mapping: Map<String, String>, replace: Boolean) = runTask("Import en cours…") { repo ->
        val preview = ui.value.preview ?: return@runTask
        val newProfiles = preview.patients.filter { mapping[it.key] == "new" }.associate { it.key to Profile(name = it.name, birthDate = it.birthDate, gender = it.gender, kind = if (it.animal) ProfileKind.ANIMAL else ProfileKind.HUMAN, species = it.species) }
        val resolved = mapping.mapValues { (k, v) -> newProfiles[k]?.id ?: v }
        // Preview the complete operation before changing the repository, including newly created profiles.
        Fhir.apply(repo.state.value.copy(profiles = repo.state.value.profiles + newProfiles.values), preview, resolved, replace)
        repo.import(preview, resolved, replace, newProfiles.values.toList())
        markChanged()
        mutableUi.update { it.copy(preview = null, previewQr = null, message = if (it.previewQr != null) "Import du QR code terminé." else "Import FHIR terminé.") }
    }
    /** Opens the QR code scanner (« Ajouter au carnet » › Scanner un QR code); refused in the demo, like any import. */
    fun openScanner() {
        if (ui.value.demo) { message(DemoLimits.IMPORT); return }
        mutableUi.update { it.copy(scanning = true) }
    }
    fun closeScanner() { mutableUi.update { it.copy(scanning = false) } }
    /** The reading in progress and its document, until it ends; [readingRun] tells a reading let go from the current one. */
    private var readingJob: Job? = null
    /** The last reading started, stopped or not: the next one starts once it has ended ([startRead]). */
    private var lastReading: Job? = null
    private var readingPdf: PendingPdf? = null
    private var readingPhotos = false
    @Volatile private var readingPages = 0
    @Volatile private var readingRun = 0
    /**
     * The PDF of photos being made before a reading ([preparingCamera]: the camera whose pages it is made of, null for photos
     * of the phone). A stop or a close cancels it; [cameraKept] says that the camera came back with its pages, not to free.
     */
    private var preparing: Job? = null
    private var preparingCamera: Scan.Camera? = null
    private var cameraKept = false
    /** « Scanner un document » (feuille « Ajouter »), for the selected profile; refused in the demo, like any import. */
    fun openScan() {
        if (ui.value.demo) { message(DemoLimits.IMPORT); return }
        mutableUi.update { it.copy(scan = Scan.Source(it.selectedProfile)) }
    }
    /** Closes the source or the camera (its photos are let go); a reading in progress ends by [stopReading] instead. */
    fun closeScan() {
        val scan = ui.value.scan ?: return
        if (scan is Scan.Reading || scan is Scan.Analysing) return
        // Photos of the phone being made into a PDF: nothing is read, the photos stay in the gallery.
        preparing?.cancel()
        mutableUi.update { it.copy(scan = null) }
        if (scan is Scan.Camera) releaseShots(scan.shots)
    }
    /** « Photographier le document »: the camera opens for the profile of the scan. */
    fun scanFromCamera() = mutableUi.update { s -> s.copy(scan = Scan.Camera(s.scan?.profileId ?: s.selectedProfile)) }
    /** A page photographed in the app, kept in memory until « Terminer »: ten at most. */
    fun addScanShot(bitmap: android.graphics.Bitmap) {
        val scan = ui.value.scan as? Scan.Camera ?: return
        if (scan.shots.size >= ScanPdf.MAX_PAGES) { message(ScanFlow.TOO_MANY_PAGES); return }
        mutableUi.update { it.copy(scan = scan.copy(shots = scan.shots + bitmap)) }
    }
    /** « Terminer »: the pages photographed become one PDF, one photo per page, which is then read. */
    fun finishScanShots() {
        val scan = ui.value.scan as? Scan.Camera ?: return
        if (scan.shots.isEmpty()) return
        val expected = epoch
        runTask("Préparation du PDF…") {
            val job = currentCoroutineContext()[Job]
            preparing = job; preparingCamera = scan; cameraKept = false
            // The camera screen gives way first, so that it no longer draws the pages while they are freed.
            mutableUi.update { it.copy(scan = Scan.Reading(scan.profileId, 1, scan.shots.size)) }
            val photos = ArrayList<CardPdf.Photo>()
            var built: ByteArray? = null
            try {
                withContext(Dispatchers.Default) { scan.shots.forEach { ensureActive(); photos += Documents.jpeg(it, card = false) } }
                withContext(Dispatchers.Default) { built = ScanPdf.build(photos) }
                val pdf = checkNotNull(built)
                // The reading owns the PDF from here: it wipes it, or hands it to « Classer le document ».
                built = null
                preparing = null; preparingCamera = null
                startRead(PendingPdf(SCAN_PHOTO, pdf, scan.profileId), photos = true)
                releaseShots(scan.shots)
            } catch (e: CancellationException) {
                // A stop brought the camera back with its pages (stopPreparing); a lock let the PDF go, and the pages go too.
                if (!cameraKept) releaseShots(scan.shots)
                throw e
            } catch (e: Exception) {
                // Nothing was made: the camera comes back with its pages, to try again.
                if (expected == epoch) mutableUi.update { it.copy(scan = scan) }
                throw e
            } catch (e: OutOfMemoryError) {
                if (expected == epoch) mutableUi.update { it.copy(scan = scan) }
                throw e
            } finally {
                if (preparing === job) { preparing = null; preparingCamera = null }
                cameraKept = false
                photos.forEach { it.jpeg.fill(0) }; built?.fill(0)
            }
        }
    }
    /** « Choisir des photos »: one to ten photos of the phone, made into one PDF (one photo per page), then read. */
    fun scanPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (ui.value.demo) { message(DemoLimits.IMPORT); return }
        if (uris.size > ScanPdf.MAX_PAGES) { message(ScanFlow.TOO_MANY_PAGES); return }
        val profile = ui.value.scan?.profileId ?: ui.value.selectedProfile
        runTask("Préparation du PDF…") {
            require(ui.value.snapshot.profiles.any { it.id == profile }) { "Créez ou sélectionnez un profil, puis importez le PDF." }
            val job = currentCoroutineContext()[Job]
            // Closing the scan meanwhile (closeScan) cancels this PDF: the photos stay in the gallery, nothing is read.
            preparing = job; preparingCamera = null
            val photos = ArrayList<CardPdf.Photo>()
            var built: ByteArray? = null
            try {
                withContext(Dispatchers.IO) { uris.forEach { ensureActive(); photos += Documents.photo(context, it) } }
                // Kept outside the block, so that a PDF built just before a lock or a close is wiped (finally).
                withContext(Dispatchers.Default) { built = ScanPdf.build(photos) }
                val pdf = checkNotNull(built)
                // The reading owns the PDF from here.
                built = null
                preparing = null
                startRead(PendingPdf(SCAN_PHOTO, pdf, profile), photos = true)
            } finally {
                if (preparing === job) preparing = null
                photos.forEach { it.jpeg.fill(0) }; built?.fill(0)
            }
        }
    }
    /** « Arrêter et classer à la main »: the reading is let go at once and the document goes to « Classer le document ». */
    fun stopReading() {
        val pdf = readingPdf ?: return stopPreparing()
        readingRun++; readingJob?.cancel(); readingJob = null; readingPdf = null
        finishRead(ReadResult(pdf, readingPages, readingPhotos, null, ReadOutcome.STOPPED))
    }
    /**
     * A stop while the PDF of the pages photographed is still being made: it is cancelled (its bytes wiped as it ends) and
     * the camera comes back at once with its pages, kept, to finish again or to cancel.
     */
    private fun stopPreparing() {
        val camera = preparingCamera ?: return
        val job = preparing ?: return
        if (ui.value.scan !is Scan.Reading) return
        preparingCamera = null; cameraKept = true
        job.cancel()
        mutableUi.update { it.copy(scan = camera) }
    }
    /**
     * The form or the page of the document read is closed: its bytes are wiped, unless the open form still holds them or a
     * save took them ([saved]: the save wipes them once written, and may still be writing them).
     */
    fun closeRead(saved: Boolean = false) {
        val read = ui.value.read ?: return
        mutableUi.update { s -> s.copy(read = null, pendingPdf = s.pendingPdf.takeUnless { it === read.pdf }) }
        if (!saved && ui.value.formPdfs.none { it === read.pdf }) read.pdf.bytes.fill(0)
    }
    /** « Changer »: the document read is classified by hand instead, the date and the practitioner read kept. */
    fun classRead() {
        val read = ui.value.read?.takeIf { it.outcome == ReadOutcome.READ } ?: return
        val kept = read.proposal?.let { DocumentProposal(ReadKind.OTHER, it.date, it.practitioner) }
        val stopped = ReadResult(read.pdf, read.pages, read.photos, kept, ReadOutcome.STOPPED, read.sourceName)
        mutableUi.update { s -> s.copy(read = stopped, pendingPdf = read.pdf, formPdfs = s.formPdfs.filterNot { it === read.pdf }) }
    }
    /** « Reprendre la photo »: the document read is wiped and the camera opens again for its profile. */
    fun retakeRead() {
        val read = ui.value.read ?: return
        (ui.value.scan as? Scan.Camera)?.let { releaseShots(it.shots) }
        mutableUi.update { s -> s.copy(read = null, pendingPdf = s.pendingPdf.takeUnless { it === read.pdf },
            formPdfs = s.formPdfs.filterNot { it === read.pdf }, scan = Scan.Camera(read.pdf.profileId)) }
        read.pdf.bytes.fill(0)
    }
    /**
     * Reads [pdf] on the phone (rule 61), on [Dispatchers.Default]: its pages counted, then rendered one at a time in memory
     * and read by the models, then laid out by [DocumentReader]. The engine lives only for this reading.
     */
    private fun startRead(pdf: PendingPdf, photos: Boolean) {
        dropReading()
        val run = ++readingRun; val expected = epoch
        readingPdf = pdf; readingPhotos = photos; readingPages = 0
        val previous = lastReading
        val job = viewModelScope.launch {
            // A reading stopped just before may still hold its engine and a page: this one waits, without blocking the
            // screen, until it has let them go, so that two engines never live at once.
            previous?.join()
            val result = withContext(Dispatchers.Default) { readPdf(pdf, photos, run) }
            if (run == readingRun && expected == epoch) finishRead(result)
        }
        readingJob = job; lastReading = job
    }
    private fun CoroutineScope.readPdf(pdf: PendingPdf, photos: Boolean, run: Int): ReadResult {
        // The pages of this reading, kept here: readingPages belongs to whichever reading is current.
        var counted = 0
        fun ended(outcome: ReadOutcome, proposal: DocumentProposal? = null, named: PendingPdf = pdf) = ReadResult(named, counted, photos, proposal, outcome, sourceName = pdf.name)
        val available = Ocr.available(context)
        return try {
            PdfPages(pdf.bytes).use { pages ->
                val count = pages.count
                counted = count
                if (run == readingRun) readingPages = count
                if (!ScanFlow.readable(available, count)) return ended(ScanFlow.outcome(available, count, null))
                ensureActive()
                showPage(run, pdf.profileId, 1, count)
                val engine = try { OnnxOcrEngine(context) }
                    catch (e: Exception) { return ended(ReadOutcome.UNAVAILABLE) }
                    catch (e: LinkageError) { return ended(ReadOutcome.UNAVAILABLE) }
                val lines = ArrayList<ReadLine>()
                // Closed however the reading ends, a stop included.
                engine.use {
                    val dictionary = Ocr.dictionary(context)
                    for (index in 0 until count) {
                        ensureActive()
                        showPage(run, pdf.profileId, index + 1, count)
                        val image = pages.render(index)
                        try {
                            ensureActive()
                            lines += PageReader.read(image, index + 1, engine, dictionary) { ensureActive() }
                        } finally { image.pixels.fill(0) }
                    }
                }
                val today = LocalDate.now()
                val proposal = DocumentReader.read(ReadDocument(count, lines), ui.value.snapshot, pdf.profileId, today)
                val outcome = ScanFlow.outcome(true, count, proposal.kind)
                if (outcome == ReadOutcome.READ) analyse(run, pdf.profileId, ended(outcome, proposal, pdf.copy(name = ReadingForm.fileName(proposal.kind, proposal.date?.value, today))))
                else ended(outcome, proposal)
            }
        } catch (e: CancellationException) { throw e }
        // A PDF Android cannot open, or a page too large for this phone's memory: the document is classified by hand.
        catch (e: Exception) { ended(if (available) ReadOutcome.UNREADABLE else ReadOutcome.UNAVAILABLE) }
        catch (e: OutOfMemoryError) { ended(if (available) ReadOutcome.UNREADABLE else ReadOutcome.UNAVAILABLE) }
    }
    private fun showPage(run: Int, profileId: String, page: Int, pages: Int) =
        mutableUi.update { s -> if (run == readingRun) s.copy(scan = Scan.Reading(profileId, page, pages)) else s }

    /** The model of the analysis in progress, to interrupt; the form of the rules, opened at once by [cutAnalysis]. */
    @Volatile private var analysisModel: PosologyModel? = null
    @Volatile private var analysisRules: ReadResult? = null
    /**
     * « Lecture avancée » of a prescription read ([rules], what the rules read): on the phone, the model completes the lines
     * left without posology, one at a time (« Médicament 1 sur 2 »), each one « À vérifier ». Loaded for this analysis only
     * and let go at its end. It stops by itself after [ANALYSIS_LIMIT_MS], keeping the lines already completed; a failure
     * of the model opens the form of the rules, without a message. Nothing of it is logged.
     */
    private fun CoroutineScope.analyse(run: Int, profileId: String, rules: ReadResult): ReadResult {
        val proposal = rules.proposal ?: return rules
        val downloader = modelDownloader ?: return rules
        if (ui.value.demo || !fr.carnetsante.advanced.AdvancedSettings.eligible(context)) return rules
        val candidates = AdvancedReading.candidates(proposal)
        if (!ScanFlow.analyses(proposal.kind, candidates.size, downloader.state.value is DownloadState.Ready, advancedSettings.analyse.value)) return rules
        if (run != readingRun) return rules
        analysisRules = rules
        mutableUi.update { s -> if (run == readingRun) s.copy(scan = Scan.Analysing(profileId, 1, candidates.size)) else s }
        val late = java.util.concurrent.atomic.AtomicBoolean(false)
        val watchdog = viewModelScope.launch { delay(ANALYSIS_LIMIT_MS); late.set(true); analysisModel?.cancel() }
        return try {
            val done = fr.carnetsante.advanced.LlamaPosologyModel(downloader.file).use { model ->
                analysisModel = model
                try {
                    AdvancedReading.complete(proposal, model,
                        progress = { line, lines -> mutableUi.update { s -> if (run == readingRun) s.copy(scan = Scan.Analysing(profileId, line, lines)) else s } },
                        check = { ensureActive() }, stop = { late.get() })
                } finally { analysisModel = null }
            }
            val advanced = done.lines.indices.filter { done.lines[it] != proposal.lines[it] }.map { ReadingForm.key(done.lines[it].evidence) }.toSet()
            ReadResult(rules.pdf, rules.pages, rules.photos, done, rules.outcome, rules.sourceName, advanced)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { rules }
        catch (e: OutOfMemoryError) { rules }
        finally {
            watchdog.cancel()
            if (analysisRules === rules) analysisRules = null
        }
    }

    /**
     * « Passer l'analyse », the system back or a lock during « Analyse de l'ordonnance »: the model is interrupted and let
     * go, and the form opens at once with what the rules read. False when no analysis is in progress.
     */
    private fun cutAnalysis(): Boolean {
        if (ui.value.scan !is Scan.Analysing) return false
        val rules = analysisRules ?: return false
        analysisRules = null
        readingRun++; readingJob?.cancel(); readingJob = null; readingPdf = null
        analysisModel?.cancel()
        finishRead(rules)
        return true
    }

    /** « Passer l'analyse ». */
    fun skipAnalysis() { cutAnalysis() }

    /** « Télécharger et activer », « Reprendre », « Réessayer »: the only way the model's download starts. Not in the demo. */
    fun startAdvancedDownload() {
        if (ui.value.demo) { message(DemoLimits.IMPORT); return }
        val downloader = modelDownloader ?: return
        // « Télécharger et activer » active l'analyse, même si elle avait été coupée avant une suppression du modèle.
        advancedSettings.setAnalyse(true)
        downloader.start(advancedSettings.wifiOnly.value)
        watchDownload(downloader)
    }
    fun pauseAdvancedDownload() { modelDownloader?.pause() }
    fun cancelAdvancedDownload() { modelDownloader?.cancel() }
    fun deleteAdvancedModel() { modelDownloader?.delete() }
    /** « En Wi-Fi uniquement »: a download waiting for Wi-Fi, or running on mobile data, follows the new choice at once. */
    fun setAdvancedWifiOnly(on: Boolean) {
        advancedSettings.setWifiOnly(on)
        val downloader = modelDownloader ?: return
        val state = downloader.state.value
        if (state is DownloadState.Waiting || state is DownloadState.Running) { downloader.start(on); downloader.networkChanged() }
    }
    private var downloadWatch: Job? = null
    /** « Lecture avancée activée » once the download in progress ends with the model checked, while the app is open. */
    private fun watchDownload(downloader: fr.carnetsante.advanced.ModelDownloader) {
        if (downloadWatch?.isActive == true || downloader.state.value is DownloadState.Ready) return
        downloadWatch = viewModelScope.launch {
            val end = downloader.state.first { it is DownloadState.Ready || it is DownloadState.Off || it is DownloadState.Failed }
            if (end is DownloadState.Ready) message("Lecture avancée activée")
        }
    }
    // A download that went on with the application (reopened mid-way) still says when it ends.
    init { if (advancedSettings.downloading) modelDownloader?.let(::watchDownload) }
    /** A filled form for a document read ([ReadOutcome.READ], its PDF first of the form's), « Classer le document » otherwise. */
    private fun finishRead(result: ReadResult) {
        readingJob = null; readingPdf = null
        val replaced = ui.value.pendingPdf?.takeIf { result.outcome != ReadOutcome.READ && it !== result.pdf }
        mutableUi.update { s ->
            if (result.outcome == ReadOutcome.READ) s.copy(scan = null, read = result, formPdfs = listOf(result.pdf) + s.formPdfs)
            else s.copy(scan = null, read = result, pendingPdf = result.pdf)
        }
        replaced?.bytes?.fill(0)
    }
    /** Lets the reading in progress go (lock, a new reading) and wipes its PDF. */
    private fun dropReading() {
        readingRun++
        analysisRules = null; analysisModel?.cancel()
        readingJob?.cancel(); readingJob = null
        readingPdf?.bytes?.fill(0); readingPdf = null
    }
    /**
     * Wipes and frees the pages photographed once the camera screen no longer shows them: a moment later, so that a frame
     * drawn before the screen changes never meets a recycled bitmap.
     */
    private fun releaseShots(shots: List<android.graphics.Bitmap>) {
        if (shots.isEmpty()) return
        // A PDF still being made of them (stopped, not ended yet) reads them until it ends: they are freed after it.
        val making = preparing
        viewModelScope.launch(NonCancellable) { making?.join(); delay(SHOT_RELEASE_MS); shots.forEach(::wipeShot) }
    }
    /**
     * The text of a scanned QR code: a SMART Health Card or plain FHIR goes to the usual import preview, with the card
     * shown above it; anything else closes nothing and says why. Nothing is stored before the preview is confirmed.
     */
    fun scannedQr(text: String): Boolean {
        if (text.startsWith(INVITE_PREFIX)) return scannedInvite(text)
        if (ShareRecovery.looksLike(text)) return readRecovery(text)
        if (ui.value.busy || ui.value.preview != null || repository == null) return false
        runTask("Lecture du QR code…") {
            try {
                val scanned = withContext(Dispatchers.Default) { HealthCards.read(text) }
                val preview = withContext(Dispatchers.Default) { Fhir.preview(scanned.bundle) }
                mutableUi.update { it.copy(scanning = false, preview = preview, previewQr = scanned) }
            } catch (e: IllegalArgumentException) {
                // Read as something else than health data: the scanner stays open on its message.
                message(e.message ?: "Ce QR code ne peut pas être importé.")
            }
        }
        return true
    }
    /** Opens « Résumé en QR code »; refused in the demo, like any export (rule 29). */
    fun openQrSummary() {
        if (ui.value.demo) { message(DemoLimits.EXPORT); return }
        mutableUi.update { it.copy(qrSummary = true) }
    }
    fun closeQrSummary() { mutableUi.update { it.copy(qrSummary = false) } }
    /**
     * The `shc:/` text of the summary of [profileId] limited to [categories], signed by this phone's key.
     * Throws [HealthCards.TooLarge] when it no longer fits in one QR code. Runs off the main thread.
     */
    suspend fun healthCardText(profileId: String, categories: Set<Category>): String = withContext(Dispatchers.Default) {
        val state = ui.value.snapshot
        val profile = state.profiles.single { it.id == profileId }
        val entries = QrSummary.entries(state, profileId, categories)
        val key = HealthCardKey.publicKey()
        HealthCards.qrText(HealthCards.jws(HealthCards.bundle(profile, entries), key, System.currentTimeMillis() / 1000, HealthCardKey::sign))
    }
    fun viewDocument(id: String, profileId: String) = runTask("Ouverture du document…") { repo ->
        val bytes = repo.readDocument(id, profileId)
        val closed = CompletableDeferred<Unit>(); viewerClosed = closed
        try {
            Documents.withTemporaryPdf(context, bytes) { file ->
                mutableUi.update { it.copy(viewer = file) }
                closed.await()
            }
        } finally { viewerClosed = null; mutableUi.update { it.copy(viewer = null) } }
    }
    /** Closes the PDF viewer, if open, and ends the viewDocument() task waiting on it (never `viewer = null` alone). */
    fun closeViewer() { mutableUi.update { it.copy(viewer = null) }; viewerClosed?.complete(Unit) }
    /** [skip]: for a backup, the documents to leave out (« Sauvegarder sans ce document », review B9); they are named in it. */
    fun export(format: String, selection: Selection, password: CharArray = charArrayOf(), skip: Set<String> = emptySet()) {
        if (ui.value.demo) { password.fill('\u0000'); message(DemoLimits.EXPORT); return }
        exportVault(format, selection, password, skip)
    }
    private fun exportVault(format: String, selection: Selection, password: CharArray, skip: Set<String>) = runTask("Préparation de l'export…") { repo ->
        try {
            val state = repo.state.value
            val csvTables = if (format == "csv") Exports.csv(state, selection) else emptyMap()
            val extension = when (format) { "backup" -> "csbk"; "csv" -> if (csvTables.size == 1) "csv" else "zip"; else -> format }
            val filename = "carnet-${if (format == "backup") "sauvegarde" else format}-${LocalDate.now()}.$extension"
            val mime = when (extension) { "pdf" -> "application/pdf"; "json" -> "application/fhir+json"; "zip" -> "application/zip"; "csv" -> "text/csv"; else -> "application/octet-stream" }
            // The backup is written frame by frame straight into the cache file: the vault is never held whole in memory.
            // One unreadable document stops it: named on the page and in Réglages, with « Sauvegarder sans ce document » (review B9).
            if (format == "backup") {
                // Said again only if this attempt is stopped by a document: another failure is not this one.
                mutableUi.update { it.copy(backupBlock = null) }
                try {
                    val skipped = skip.count { id -> state.documents.any { it.id == id } }
                    publish(filename, mime, backup = true, skipped = skipped) { file -> withContext(Dispatchers.IO) { file.outputStream().buffered().use { repo.backupTo(it, password, skip, appSettings()) } } }
                    mutableUi.update { it.copy(backupBlock = null) }
                } catch (e: BackupDocumentError) {
                    mutableUi.update { it.copy(backupBlock = BackupBlock(e.document.id, e.document.name)) }
                }
            }
            // Written straight into the cache file one PDF at a time: a carnet rich in PDFs is never held whole in memory (review B11).
            else if (format == "zip") publish(filename, mime) { file -> withContext(Dispatchers.IO) { file.outputStream().buffered().use { repo.exportZipTo(selection, it) } } }
            else if (format == "json") publish(filename, mime) { file -> withContext(Dispatchers.IO) { file.outputStream().buffered().use { repo.exportFhirTo(selection, it) } } }
            else {
                val bytes = withContext(Dispatchers.IO) {
                    when (format) {
                        "pdf" -> Documents.blocksPdf(SummaryDoc.blocks(state, selection, LocalDate.now()), context)
                        "csv" -> if (csvTables.size == 1) csvTables.values.single().toByteArray() else zipFiles(csvTables.mapValues { it.value.toByteArray() })
                        else -> error("Format inconnu")
                    }
                }
                publish(bytes, filename, mime)
            }
        } finally { password.fill('\u0000') }
    }
    /** The health summary of [profileId] (mockup, rule 37) as a PDF handed to the file picker. */
    fun exportSummary(profileId: String, options: SummaryDoc.Options) {
        if (ui.value.demo) { message(DemoLimits.EXPORT); return }
        runTask("Préparation de l'export…") { repo ->
            val day = LocalDate.now()
            publish(withContext(Dispatchers.IO) { Documents.blocksPdf(SummaryDoc.summary(repo.state.value, profileId, day, options), context) }, "resume-sante-$day.pdf", "application/pdf")
        }
    }
    /** Shows the health summary as it would be exported, in the viewer of the app: nothing leaves the vault. */
    fun previewSummary(profileId: String, options: SummaryDoc.Options) = runTask("Préparation de l'aperçu…") { repo ->
        val bytes = withContext(Dispatchers.IO) { Documents.blocksPdf(SummaryDoc.summary(repo.state.value, profileId, LocalDate.now(), options), context) }
        val closed = CompletableDeferred<Unit>(); viewerClosed = closed
        try {
            Documents.withTemporaryPdf(context, bytes) { file ->
                mutableUi.update { it.copy(viewer = file) }
                closed.await()
            }
        } finally { bytes.fill(0); viewerClosed = null; mutableUi.update { it.copy(viewer = null) } }
    }
    /** Mood (and later sleep and doses) of the period, as one PDF or as CSV: one file for one kind of note, a ZIP for several. */
    fun exportJournal(request: JournalExportRequest, format: String) {
        if (ui.value.demo) { message(DemoLimits.EXPORT); return }
        exportJournalFile(request, format)
    }
    private fun exportJournalFile(request: JournalExportRequest, format: String) = runTask("Préparation de l'export…") { repo ->
        require(request.kinds.isNotEmpty() && !request.from.isAfter(request.to)) { "Choisissez au moins une catégorie et une période valide." }
        val state = repo.state.value; val zone = ZoneId.systemDefault(); val day = LocalDate.now(zone)
        when (format) {
            "pdf" -> publish(withContext(Dispatchers.IO) { Documents.blocksPdf(JournalDoc.blocks(state, request, zone, day), context) }, "journal-$day.pdf", "application/pdf")
            "csv" -> {
                val tables = JournalExport.csv(state, request, zone)
                if (tables.size == 1) publish(tables.values.single().toByteArray(), "journal-$day.csv", "text/csv")
                else publish(withContext(Dispatchers.IO) { zipFiles(tables.mapValues { it.value.toByteArray() }) }, "journal-$day.zip", "application/zip")
            }
            else -> error("Format inconnu")
        }
    }
    /** The sleep diary of a period as a PDF for a sleep consultation: the hours noted beside the nights measured by the phone. */
    fun exportSleepDiary(profileId: String, from: LocalDate, to: LocalDate) {
        if (ui.value.demo) { message(DemoLimits.EXPORT); return }
        runTask("Préparation de l'export…") { repo ->
            require(!from.isAfter(to) && from.plusDays(SleepDiaryDoc.MAX_NIGHTS) > to) { "Choisissez une période valide, d'un an au plus." }
            val state = repo.state.value; val zone = ZoneId.systemDefault(); val day = LocalDate.now(zone)
            publish(withContext(Dispatchers.IO) { Documents.blocksPdf(SleepDiaryDoc.blocks(state, profileId, from, to, zone, day), context) }, "carnet-sommeil-$day.pdf", "application/pdf")
        }
    }
    /** Writes [bytes] to a private cache file, hands it to the file picker and deletes it after 10 minutes. [bytes] are wiped. */
    private suspend fun publish(bytes: ByteArray, filename: String, mime: String) {
        try { publish(filename, mime) { file -> withContext(Dispatchers.IO) { file.writeBytes(bytes) } } } finally { bytes.fill(0) }
    }
    /** Lets [write] fill a private cache file, hands it to the file picker and deletes it after 10 minutes, or at once on failure. */
    private suspend fun publish(filename: String, mime: String, backup: Boolean = false, skipped: Int = 0, write: suspend (File) -> Unit) {
        val file = File(context.cacheDir, "exports/${newId()}/$filename")
        try {
            withContext(Dispatchers.IO) { file.parentFile!!.mkdirs() }
            // Taken before the vault is read: a change made while the backup is written or saved is not in it and stays counted.
            val changes = if (backup) backups.state.value.changes else 0
            write(file)
            val output = OutputFile(file, mime, backup, changes, skipped)
            pendingOutput = output; mutableOutput.value = output
            ExportFiles.scheduleSweep(context)
        } finally {
            if (pendingOutput?.file != file) withContext(NonCancellable + Dispatchers.IO) { file.parentFile?.deleteRecursively() }
        }
    }
    fun snoozeBackup() { backups.update { BackupPolicy.snoozed(it, LocalDate.now()) } }
    fun outputLaunched() { mutableOutput.value = null; mutableOutputsLaunched.update { it + 1 } }
    fun saveOutput(uri: Uri?) {
        val output = pendingOutput; pendingOutput = null
        // The picker has already created the file: when the export it was for is gone (Android closed the app meanwhile, or it
        // expired), that empty file is deleted and the user told to start again, instead of nothing (review B24).
        if (ExportFiles.destination(uri != null, output?.file, System.currentTimeMillis()) == ExportFiles.Destination.LOST) {
            viewModelScope.launch(NonCancellable) {
                withContext(Dispatchers.IO) { uri?.let(::deleteDestination); output?.file?.parentFile?.deleteRecursively() }
                if (output?.backup == true) backups.update(BackupPolicy::failed)
                message(ExportFiles.LOST_MESSAGE)
            }
            return
        }
        output ?: return
        viewModelScope.launch {
            var written = false
            try {
                if (uri != null) withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { sink -> output.file.inputStream().use { it.copyTo(sink) } } ?: error("Destination inaccessible.")
                    written = true
                }
                backups.update { BackupPolicy.afterOutput(it, output.backup, saved = uri != null && written, LocalDate.now(), captured = output.changes) }
                message(when {
                    uri == null -> "Export annulé."
                    // The backup made without unreadable documents says so (board ReglagesSauvegardeDocument).
                    output.skipped > 0 -> "Sauvegarde enregistrée. Il y manque ${output.skipped} document${if (output.skipped > 1) "s" else ""} illisible${if (output.skipped > 1) "s" else ""}."
                    else -> "Fichier enregistré."
                })
            } catch (e: Exception) {
                // A file left empty or cut short is not a copy of the carnet: removed (review B24).
                if (uri != null && !written) withContext(NonCancellable + Dispatchers.IO) { deleteDestination(uri) }
                // A backup that could not be written is said in Réglages until one succeeds (board ReglagesSauvegardeErreur).
                if (output.backup) backups.update(BackupPolicy::failed)
                message("Enregistrement impossible. Vérifiez la destination.")
            }
            finally { withContext(Dispatchers.IO) { output.file.parentFile?.deleteRecursively() } }
        }
    }
    /** Deletes the file the picker created at [uri], when its provider allows it. */
    private fun deleteDestination(uri: Uri) {
        runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }
    fun restore(password: CharArray) {
        if (ui.value.demo) { password.fill('\u0000'); discardImport(); message(DemoLimits.IMPORT); return }
        restoreBackup(password)
    }
    private fun restoreBackup(password: CharArray) = runTask("Restauration…") { old ->
        stopSync()
        // Rule 60: what waits to be sent leaves first (best effort: offline, it stays in the paused share and leaves at « Reprendre »).
        sendBeforeRestore(old)
        // The background exchanges write into the vault being replaced: stopped first, and waited for (one runner per vault).
        stopShares()
        // Each share of the vault replaced is kept « en pause » in the restored one (rule 60): key, store, space, phone and name,
        // and what was not sent. Backups never carry shares; one that cannot be read here is lost, as before.
        val names = old.state.value.profiles.associate { it.id to it.name }
        val kept = old.sharedProfiles().mapNotNull { id -> try { old.shareView(id)?.share } catch (e: IllegalStateException) { null } }
        val restoreEpoch = epoch
        var staged: VaultRepository? = null
        var stage: File? = null
        var data: File? = null
        // The documents the backup was made without (review B9): said once it is restored.
        var missing = emptyList<MissingDocument>()
        // The app's settings the backup carries: applied once the carnet is restored, not before (a failed restore keeps the phone's).
        var settings: AppSettings? = null
        try {
            val source = ui.value.restoreFile ?: return@runTask
            data = source
            sessionMutex.withLock {
                val key = master?.copyOf() ?: error("Coffre verrouillé.")
                try {
                    stage = keys.staging(); staged = VaultRepository(context, stage!!, key); staged!!.open()
                    // Read, verified and written one document at a time: a wrong passphrase or an altered file stops before the pointer moves.
                    // The Health Connect records of a paused share may come from another phone: none is marked as this phone's own.
                    staged!!.stageFrom(kept.mapTo(HashSet()) { it.meta.profileId }) { onDocument -> source.inputStream().buffered().use { SyncPolicy.afterRestore(Archives.restore(it, password, onMissing = { m -> missing = m }, onSettings = { s -> settings = s }, onDocument = onDocument)) } }
                    val restoredIds = staged!!.state.value.profiles.mapTo(HashSet()) { it.id }
                    val paused = kept.map { s ->
                        val id = s.meta.profileId
                        val before = s.status.restored
                        s.copy(status = s.status.copy(error = "", offline = false,
                            restored = ShareRestored(before?.at ?: System.currentTimeMillis(), names[id] ?: before?.name.orEmpty(), absent = id !in restoredIds)))
                    }
                    staged!!.keepShares(paused)
                    // What they have still to send keeps its PDF, which the file may lack (added since, not sent): set aside for « Reprendre ».
                    val needed = paused.flatMapTo(HashSet()) { ShareLocal.pendingHashes(it.meta) }
                    // Taken from a document of the old vault, or from a piece it kept aside itself (a restore before this one, still paused).
                    for (hash in needed) {
                        if (staged!!.hasPiece(hash)) continue
                        val bytes = try { old.readPiece(hash) } catch (e: Exception) { null } ?: continue   // unreadable here: resume says so
                        try { staged!!.stagePiece(hash, bytes) } finally { bytes.fill(0) }
                    }
                    currentCoroutineContext().ensureActive()
                    // The pointer commit and adapter replacement cannot be cancelled halfway through.
                    withContext(NonCancellable) {
                        keys.activate(stage!!); collector?.cancel(); awaitRemovals(); old.close()
                        // The restored carnet is now this phone's: its settings come with it, even if the session ends meanwhile;
                        // before [observe], which writes the appointment schedules with them.
                        settings?.let { withContext(Dispatchers.IO) { applyAppSettings(it) } }
                        // A carnet whose key Android erased was kept aside until now (B3): the backup replaces it.
                        withContext(Dispatchers.IO) { runCatching { keys.dropLost() } }
                        if (restoreEpoch == epoch && ui.value.unlocked) {
                            repository = staged; observe(staged!!)
                            // The paused shares exchange nothing until « Reprendre » (rule 60).
                            startShares(staged!!)
                            // The folders of the paused shares stay; only those no share uses any more are given back.
                            releaseUnusedFolders(staged!!)
                            // The restored file is a backup of exactly this content.
                            backups.update { BackupPolicy.afterOutput(it, backup = true, saved = true, LocalDate.now()) }
                            val state = staged!!.state.value
                            val outcome = RestoreOutcome(state.profiles.size, state.documents.size, paused.map(::pausedShare), missingSentence(missing),
                                unsent = paused.any { it.meta.pending.isNotEmpty() })
                            mutableUi.update { it.copy(snapshot = state, restoreFile = null, selectedProfile = state.profiles.firstOrNull()?.id.orEmpty(), message = null, restored = outcome, backupBlock = null) }
                        } else staged!!.close()
                        // Even if the session ended meanwhile: labels the restored settings no longer allow go now.
                        if (settings != null) refreshAppointmentAlarms()
                    }
                    staged = null; stage = null
                } finally { key.fill(0) }
            }
        } finally {
            password.fill('\u0000')
            // A failed restore keeps the vault it had: its shares sync again.
            if (repository === old && shareScope == null && restoreEpoch == epoch && ui.value.unlocked) startShares(old)
            staged?.close(); stage?.deleteRecursively()
            // Kept after a failure (another passphrase can be tried); gone once restored, discarded or locked.
            data?.let { file -> if (ui.value.restoreFile != file) withContext(NonCancellable + Dispatchers.IO) { file.delete() } }
        }
    }
    /** The app's settings as a full backup carries them (they live outside the vault, on this phone). */
    private fun appSettings(): AppSettings {
        val appointments = reminderSettings.appointments.value
        return AppSettings(theme = themeSettings.mode.value.name, lockDelaySeconds = lockSettings.delaySeconds.value, allowScreenshots = lockSettings.allowScreenshots.value,
            glucoseUnit = unitSettings.chosenGlucose()?.name, pressureUnit = unitSettings.chosenPressure()?.name, followUp = reminderSettings.followUp.value,
            appointmentEve = appointments.eve, appointmentBefore = appointments.before, appointmentDetails = appointments.details)
    }

    /**
     * Gives back the settings of a restored backup, outside the vault: each value this version knows replaces the phone's own,
     * the others stay. The appointment alarms are set again afterwards ([refreshAppointmentAlarms]).
     */
    private fun applyAppSettings(s: AppSettings) {
        s.theme?.let { name -> fr.carnetsante.ui.ThemeMode.entries.find { it.name == name } }?.let(themeSettings::set)
        s.lockDelaySeconds?.takeIf { d -> LockPolicy.choices.any { it.first == d } }?.let(lockSettings::setDelay)
        s.allowScreenshots?.let(lockSettings::setAllowScreenshots)
        s.glucoseUnit?.let { name -> fr.carnetsante.ui.GlucoseUnit.entries.find { it.name == name } }?.let { unitSettings.set(it) }
        s.pressureUnit?.let { name -> fr.carnetsante.ui.PressureUnit.entries.find { it.name == name } }?.let { unitSettings.set(it) }
        s.followUp?.let(reminderSettings::setFollowUp)
        val prior = reminderSettings.appointments.value
        val next = prior.copy(eve = s.appointmentEve ?: prior.eve, before = s.appointmentBefore ?: prior.before, details = s.appointmentDetails ?: prior.details)
        if (next != prior) reminderSettings.setAppointments(next)
    }

    /** The sentence of board RestaurationFaite naming the documents the backup was made without (review B9), or "". */
    private fun missingSentence(missing: List<MissingDocument>): String {
        val names = missing.joinToString(", ") { m -> "« ${m.name} »" + if (m.place.isNotEmpty()) " (${m.place})" else "" }
        return when (missing.size) {
            0 -> ""
            1 -> "Il y manque un document, illisible quand elle a été faite : $names."
            else -> "Il y manque ${missing.size} documents, illisibles quand elle a été faite : $names."
        }
    }
    /**
     * Before a restore (rule 60): each share with sends waiting is synced once, so they reach the store before the vault is replaced.
     * A failure (offline) is not one of the restore: the sends stay in the share kept in pause and leave at « Reprendre ».
     */
    private suspend fun sendBeforeRestore(repo: VaultRepository) {
        val runner = shareRunner ?: return
        val waiting = repo.sharedProfiles().filter { id ->
            try { repo.shareView(id)?.share?.let { it.meta.pending.isNotEmpty() && it.status.restored == null && it.status.ended == null } == true }
            catch (e: IllegalStateException) { false }
        }
        if (waiting.isEmpty()) return
        mutableUi.update { it.copy(task = "Envoi de ce qui attendait…") }
        withContext(Dispatchers.IO) { waiting.forEach { id -> runCatching { runner.sync(id) } } }
        mutableUi.update { it.copy(task = "Restauration…") }
    }
    private fun pausedShare(s: ShareState): PausedShare = PausedShare(s.meta.profileId, s.status.restored?.name.orEmpty(),
        s.meta.devices.filterKeys { it != s.meta.device }.values.filter { it.isNotBlank() }, s.status.restored?.at ?: 0L, s.status.restored?.absent == true)
    /** The shares paused by a restore (rule 60), for Réglages and « Reprendre le partage ». */
    suspend fun pausedShares(): List<PausedShare> {
        if (ui.value.demo) return emptyList()
        val repo = repository ?: return emptyList()
        return repo.sharedProfiles().mapNotNull { id -> try { repo.shareView(id)?.share } catch (e: IllegalStateException) { null } }
            .filter { it.status.restored != null }.map(::pausedShare)
    }
    /** « Plus tard » or « Terminé » on board RestaurationFaite: the pauses stay, with no time limit. */
    fun dismissRestored() = mutableUi.update { it.copy(restored = null) }
    /** Opens « Reprendre le partage » (board ReprendrePartage) for [profileId]. */
    fun openResume(profileId: String) = mutableUi.update { it.copy(resuming = profileId) }
    fun closeResume() = mutableUi.update { it.copy(resuming = null) }
    /**
     * « Reprendre le partage » / « Tout reprendre » (rule 60): each paused share of [profileIds] is loaded again from its store and
     * what this phone noted is merged and sent ([ShareRunner.resume]); one that fails stays paused, its reason said.
     */
    fun resumeShares(profileIds: List<String>) = shareTask("Reprise du partage…") { _, runner ->
        val names = pausedShares().associate { it.profileId to it.name }
        val failed = LinkedHashMap<String, Exception>()
        for (id in profileIds) {
            try {
                val share = withContext(Dispatchers.IO) { runner.resume(id) }
                shareSync?.report(id, share.status)
                // Closed meanwhile by another phone (rule 55): still paused, a new invitation is needed.
                if (share.status.ended != null) { failed[id] = IllegalStateException(ShareRunner.PAUSED_CLOSED); continue }
                // What this phone noted leaves at once, and its journal says it holds the space again.
                syncShareNow(id)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed[id] = e }
        }
        mutableUi.update { state ->
            // Only what resumed leaves the « Carnet restauré » list: a profile not tried (one resumed from its own page) stays.
            val done = profileIds.filterTo(HashSet()) { it !in failed }
            state.copy(resuming = if (failed.isEmpty()) null else state.resuming,
                restored = state.restored?.let { r -> r.copy(paused = r.paused.filter { it.profileId !in done }) }?.takeIf { it.paused.isNotEmpty() })
        }
        val who = failed.keys.map { names[it] ?: it }
        when (failed.size) {
            0 -> notice(if (profileIds.size > 1) "Partages repris" else "Partage repris")
            1 -> throw IllegalArgumentException("${who[0]} reste en pause : ${shareError(failed.values.first())}")
            else -> throw IllegalArgumentException("${failed.size} profils restent en pause (${who.joinToString(", ")}) : ${shareError(failed.values.last())}")
        }
    }
    fun healthRequestLaunched() { mutableHealthRequest.value = null }
    /** The permission screen has been answered: exchange right away when the vault is open and linked. */
    fun healthPermissionsAnswered() {
        val state = ui.value
        if (state.demo) return
        // An exchange begun under the former permissions starts again with the new ones.
        if (state.unlocked && state.snapshot.sync.profileId.isNotEmpty()) { val expected = epoch; viewModelScope.launch { stopSync(); if (expected == epoch) sync() } } else message("Autorisations mises à jour. Déverrouillez le carnet pour synchroniser.")
    }
    fun configureHealth(config: SyncConfig, askPermission: Boolean = false) {
        if (ui.value.demo) { message(DemoLimits.HEALTH); return }
        saveHealth(config, askPermission)
    }
    private fun saveHealth(config: SyncConfig, askPermission: Boolean) = runTask(done = { "Réglages enregistrés" }) { repo ->
        // An exchange under the former settings would write for a profile or types no longer chosen.
        stopSync()
        var saved = config
        repo.update { old ->
            // B19: only the choices of the page are taken; what a sync wrote since it was opened stays.
            val chosen = HealthChoices.applied(old.sync, config)
            val changed = old.sync.profileId != chosen.profileId || old.sync.readTypes != chosen.readTypes || old.sync.readHistory != chosen.readHistory
            saved = if (changed) chosen.copy(tokens = emptyMap(), lastSync = "", aggregates = emptyMap(), historyStart = "", lastCounts = emptyMap()) else chosen
            old.copy(sync = saved, pendingDeletes = old.pendingDeletes.filter { it.profileId == config.profileId })
        }
        if (!askPermission || config.profileId.isEmpty()) message("Réglages enregistrés. Autorisez les échanges dans Health Connect.")
        else health.permissions(saved).let { if (it.isEmpty()) message("Choisissez au moins un type de donnée.") else mutableHealthRequest.value = it }
    }
    /**
     * Exchanges with Health Connect in the background, outside [runTask]: [UiState.busy] stays false, so every screen stays usable
     * while it runs. Each write goes through [VaultRepository.update], which applies it to the latest state: the user's own changes
     * made meanwhile are kept. Does nothing while an exchange already runs.
     */
    fun sync() {
        val repo = repository ?: return
        // The demo carnet never exchanges with Health Connect (rule 29).
        if (!ui.value.unlocked || repo.demo || syncJob?.isActive == true) return
        val expected = epoch
        mutableUi.update { it.copy(syncing = true, syncStep = "") }
        syncJob = viewModelScope.launch {
            try {
                val result = health.sync(repo) { step -> if (expected == epoch) mutableUi.update { it.copy(syncStep = step) } }
                if (expected == epoch && repository === repo) message(result)
            }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (expected == epoch && repository === repo) message(safeError(e)) }
            finally { if (expected == epoch) mutableUi.update { it.copy(syncing = false, syncStep = "") } }
        }
    }
    /**
     * Heart rate of [day] for the selected profile, read on demand in Health Connect and never stored. Outside [runTask]: the day
     * screen shows its own sentence on failure, and the summary of the day stays displayed.
     */
    suspend fun heartRateDay(day: LocalDate): Result<List<HeartPoint>> = try {
        if (ui.value.demo) throw HeartRateUnavailable(DemoLimits.HEALTH)
        if (!health.available()) throw HeartRateUnavailable("Health Connect n'est pas disponible sur ce téléphone.")
        val state = ui.value
        if (!state.unlocked || state.snapshot.sync.profileId.isEmpty() || state.snapshot.sync.profileId != state.selectedProfile) throw HeartRateUnavailable("Ce profil n'est pas associé à Health Connect.")
        val points = withContext(Dispatchers.IO) {
            if (!health.canReadHeartRate()) throw HeartRateUnavailable("La lecture de la fréquence cardiaque n'est pas autorisée dans Health Connect.")
            // Without the history permission, Health Connect refuses days older than the 30 days before the first grant.
            try { health.heartRateDay(day, ZoneId.systemDefault()) } catch (e: SecurityException) { throw HeartRateUnavailable("Health Connect ne donne pas accès à cette journée.") }
        }
        Result.success(points)
    }
    catch (e: CancellationException) { throw e }
    catch (e: HeartRateUnavailable) { Result.failure(e) }
    catch (e: Exception) { Result.failure(HeartRateUnavailable("La fréquence cardiaque de cette journée n'a pas pu être lue.")) }
    /** A failure of [heartRateDay] whose message can be shown as it is. */
    class HeartRateUnavailable(message: String) : Exception(message)
    // ---- Profile sync (shared profiles) ----

    /** The store of a share: WebDAV (a typed access or a Nextcloud public link) or a phone folder (Storage Access Framework). */
    private fun transportFor(target: ShareTarget, space: String): ShareTransport {
        val resolver = context.contentResolver
        return when (target.transport) {
            "webdav" -> ShareWebDav(target, space, shareHttp)
            ShareFolder.TRANSPORT -> Uri.parse(target.url).let { tree ->
                ShareFolderTransport(ShareSafTree(resolver, tree), space, hasAccess = { ShareSafTree.hasAccess(resolver, tree) })
            }
            else -> throw IllegalArgumentException("Ce type de partage n'est pas encore pris en charge.")
        }
    }
    /**
     * Builds the runner of [repo] and starts its schedule ([ShareSync]: at once, every 5 minutes, 10 s after a write), every
     * transport alike. Never for the demo carnet (rule 29): no runner, no request.
     */
    private fun startShares(repo: VaultRepository) {
        dropShares()
        if (repo.demo) return
        // Changes received through the share (a join, a pull that changes the vault) count towards the backup reminder, as local ones do.
        val runner = ShareRunner(VaultSharePort(repo), ::transportFor, changed = { if (repository === repo) markChanged() },
            received = { id, news -> if (repository === repo) shareReceived(id, news) })
        val scope = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
        val sync = ShareSync(scope, { repo.sharedProfiles() }, { runner.sync(it) }, repo.shareWrites,
            unsent = { withContext(Dispatchers.IO) { runner.unsent() } })
        shareRunner = runner; shareSync = sync; shareScope = scope
        // B26: a send of the last lock may still have a request in flight on the same folder: the schedule starts once it has ended.
        val previous = lockSend
        scope.launch { sync.status.collect { statuses -> if (repository === repo) mutableUi.update { it.copy(shares = statuses) } } }
        scope.launch { sync.running.collect { id -> if (repository === repo) mutableUi.update { it.copy(shareSyncing = id) } } }
        // Rule 50: the profile on screen every minute (and at once when it changes), the others every 5 minutes.
        scope.launch { ui.map { it.selectedProfile }.distinctUntilChanged().collect { sync.show(it) } }
        scope.launch { previous?.join(); sync.start() }
        scope.launch {
            val stored = repo.sharedProfiles().mapNotNull { id -> (try { repo.shareView(id)?.share?.status } catch (e: IllegalStateException) { null })?.let { id to it } }.toMap()
            if (repository === repo) sync.seed(stored)
        }
    }
    /**
     * B26: sends what [runner] has not sent yet (a write of the last seconds, the deletion [lock] just validated), before the vault
     * closes, within [SEND_BEFORE_LOCK]; past it the sync stops before its next request ([ShareRunner.stop]) and the vault closes
     * anyway: what is left leaves at the next unlock. On IO, apart from the caller: a blocked request never holds the lock up.
     */
    private suspend fun sendBeforeClose(runner: ShareRunner, job: Job) {
        val sent = withTimeoutOrNull(SEND_BEFORE_LOCK) { job.join() } != null
        // Stopped in any case: this runner is dropped, nothing else may start on it.
        runner.stop()
        // The request in flight ends on its own (or on its timeout): a short wait so that its commit is not cut by the close.
        if (!sent) withTimeoutOrNull(SEND_STOP_WAIT) { job.join() }
    }
    /** B26: the profiles of [this] runner with ops not sent yet, synced in turn (blocking). */
    private fun ShareRunner.sendAll() {
        val ids = try { unsent() } catch (e: Exception) { emptyList() }
        ids.forEach { sync(it) }
    }
    /**
     * Stops the schedule and drops the runner and the Nextcloud sign-in. A sync already inside a blocking call ends on its own (its
     * vault calls fail once the vault is closed); none starts afterwards.
     */
    private fun dropShares() {
        shareScope?.cancel(); shareScope = null; shareSync = null; shareRunner = null
        nextcloudJob?.cancel(); nextcloudJob = null; nextcloudAccount = null
    }
    /**
     * [dropShares], waits until the schedule's in-flight run has ended (suspends, never blocks the caller's thread: the run is on IO),
     * and the screens forget the statuses, the scanned invitation and the sign-in. One repository has at most one runner: a runner is
     * only built ([startShares]) once the previous one no longer touches the vault, otherwise two [ShareLocal.afterPush] could drop
     * the same pending operations twice. Not for [lock], whose screen locks at once (its last sends are bounded: [sendBeforeClose]).
     */
    private suspend fun stopShares() {
        val job = shareScope?.coroutineContext?.get(Job)
        dropShares()
        job?.join()
        mutableUi.update { it.copy(shares = emptyMap(), shareSyncing = null, shareNews = emptyMap(), shareFresh = emptyMap(), invite = null, recovery = null, nextcloudLogin = NextcloudLogin.Idle) }
    }
    /** True, with the demo message, when the open carnet is the demo one: it never shares (rule 29). */
    private fun shareRefused(): Boolean {
        if (!ui.value.demo && repository?.demo != true) return false
        message(DemoLimits.SHARE)
        return true
    }
    /** The French message of a share failure. */
    private fun shareError(e: Exception): String = if (e is SecurityException) ShareFolder.REVOKED else ShareRunner.messageOf(e)
    /**
     * Runs [block] as a task ([runTask]) with the runner of the open vault; a failure shows its French message ([shareError]).
     * Refused in the demo.
     */
    private fun shareTask(task: String = "Enregistrement…", block: suspend (VaultRepository, ShareRunner) -> Unit) {
        if (shareRefused()) return
        // Said rather than ignored: a tap that does nothing reads as a broken button.
        val runner = shareRunner
        if (runner == null || repository == null) { message(SHARE_UNAVAILABLE); return }
        if (ui.value.busy) { message(SHARE_BUSY); return }
        val expected = epoch
        runTask(task) { repo ->
            try { block(repo, runner) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (expected == epoch) message(shareError(e)) }
        }
    }
    /** Takes the lasting read and write permission on the folder [tree] the user just picked. */
    private suspend fun takeFolder(tree: Uri) {
        withContext(Dispatchers.IO) {
            context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }
    /**
     * Gives back the permission on the folder [url] when no share of [repo] uses it any more. Kept when that cannot be told (an
     * unreadable share, a closed vault).
     */
    private suspend fun releaseFolder(repo: VaultRepository, url: String) {
        withContext(NonCancellable + Dispatchers.IO) {
            val inUse = try {
                // The old folder of a removal not yet closed (rule 55) is still needed too.
                repo.sharedProfiles().any { id -> repo.shareView(id)?.share?.let { s -> listOfNotNull(s.target, s.status.closing?.target) }.orEmpty()
                    .any { it.transport == ShareFolder.TRANSPORT && it.url == url } }
            } catch (e: Exception) { true }
            if (!inUse) {
                try {
                    context.contentResolver.releasePersistableUriPermission(Uri.parse(url), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                } catch (e: SecurityException) { /* not held any more */ }
            }
        }
    }
    /**
     * Gives back every lasting folder permission the app holds that no share of [repo] uses (only shares take them): those of a
     * vault a restore replaced, or of an unreadable share just left. Everything is kept when the shares cannot all be read.
     */
    private suspend fun releaseUnusedFolders(repo: VaultRepository) {
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                val used = repo.sharedProfiles().flatMap { id -> repo.shareView(id)?.share?.let { s -> listOfNotNull(s.target, s.status.closing?.target) }.orEmpty() }
                    .filter { it.transport == ShareFolder.TRANSPORT }.mapTo(HashSet()) { it.url }
                val resolver = context.contentResolver
                for (grant in resolver.persistedUriPermissions) {
                    if (grant.uri.toString() in used) continue
                    try { resolver.releasePersistableUriPermission(grant.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
                    catch (e: SecurityException) { /* not held any more */ }
                }
            } catch (e: Exception) { /* cannot tell which are in use: all kept */ }
        }
    }
    /** Shares [profileId] on the WebDAV store of [target] (the access typed by the user, [ShareAccess.OWN]), as [deviceName]. */
    fun createShare(profileId: String, target: ShareTarget, deviceName: String) = shareTask("Préparation du partage…") { _, runner ->
        require(target.transport == "webdav" && target.access == ShareAccess.OWN) { "Saisissez l'adresse et les identifiants de votre propre stockage." }
        val share = withContext(Dispatchers.IO) { runner.create(profileId, target, deviceName) }
        shareSync?.report(profileId, share.status)
    }
    /** Shares [profileId] in the phone folder [treeUri] the user picked (kept in sync by another app), as [deviceName]. */
    fun createShareFolder(profileId: String, treeUri: Uri, deviceName: String) = shareTask("Préparation du partage…") { repo, runner ->
        takeFolder(treeUri)
        val share = try {
            withContext(Dispatchers.IO) { runner.create(profileId, ShareFolder.target(treeUri.toString()), deviceName) }
        } catch (e: Exception) { releaseFolder(repo, treeUri.toString()); throw e }
        shareSync?.report(profileId, share.status)
    }
    /**
     * Joins the shared profile of [invite] as [deviceName], through the invitation's public link or, when given, [own] (the user's
     * own WebDAV access, or a folder target whose permission is taken first).
     */
    fun joinShare(invite: ShareInvite, deviceName: String, own: ShareTarget? = null) = shareTask("Connexion au partage…") { repo, runner ->
        val folder = own?.takeIf { it.transport == ShareFolder.TRANSPORT }?.url
        if (folder != null) takeFolder(Uri.parse(folder))
        val share = try {
            withContext(Dispatchers.IO) { runner.join(invite, deviceName, own) }
        } catch (e: Exception) { if (folder != null) releaseFolder(repo, folder); throw e }
        shareSync?.report(invite.profileId, share.status)
        mutableUi.update { it.copy(invite = null) }
        // Joined again after a removal (rule 55): what this phone noted meanwhile leaves at once.
        if (share.meta.pending.isNotEmpty()) syncShareNow(invite.profileId)
    }
    /** Points the folder share of [profileId] at the folder [treeUri] picked again (« Choisir le dossier »), then syncs it. */
    fun changeShareFolder(profileId: String, treeUri: Uri) = shareTask { repo, runner ->
        val old = withContext(Dispatchers.IO) { repo.shareView(profileId) }?.share?.target?.url ?: throw IllegalArgumentException("Ce profil n'est pas partagé.")
        val url = treeUri.toString()
        takeFolder(treeUri)
        try {
            withContext(Dispatchers.IO) { runner.retarget(profileId, ShareFolder.target(url)) }
        } catch (e: Exception) { if (url != old) releaseFolder(repo, url); throw e }
        if (url != old) releaseFolder(repo, old)
        syncShareNow(profileId)
    }
    /** Leaves the share of [profileId]: the profile stays, nothing goes to the store, a folder no other share uses is given back. */
    fun leaveShare(profileId: String) = shareTask { repo, runner ->
        // An unreadable share has no target to read: it is left all the same.
        val target = try { withContext(Dispatchers.IO) { repo.shareView(profileId) }?.share?.target } catch (e: IllegalStateException) { null }
        withContext(Dispatchers.IO) { runner.leave(profileId) }
        shareSync?.forget(profileId)
        if (target == null) releaseUnusedFolders(repo)
        else if (target.transport == ShareFolder.TRANSPORT) releaseFolder(repo, target.url)
    }
    /**
     * « Retirer ce téléphone » (rule 55, board PartageRetirer): moves the share of [profileId] to a new space and key without the
     * phone [device] named [name] (on Nextcloud, a new folder and public link with the account of this phone), then closes the old
     * space. Refused, with its reason, offline (rule 48) and on a phone that joined through a link. Board PartageRetireFait follows.
     */
    fun removeShareDevice(profileId: String, device: String, name: String) = shareTask("Retrait du téléphone…") { _, runner ->
        val share = withContext(Dispatchers.IO) { repository?.shareView(profileId) }?.share ?: throw IllegalArgumentException("Ce profil n'est pas partagé.")
        val target = share.target
        val space = newId()
        val login = if (target.access == ShareAccess.OWNER) ShareNextcloud.LoginResult(target.server, target.user, target.secret) else null
        val next = if (login != null) withContext(Dispatchers.IO) { nextcloud.createLink(login, space) } else target
        var stored = false
        val closed = try {
            withContext(Dispatchers.IO) { runner.remove(profileId, device, next, space).also { stored = true } }
        } catch (e: Exception) {
            // Nothing moved: the new folder and link are not left behind on the user's Nextcloud.
            if (!stored && login != null) withContext(NonCancellable + Dispatchers.IO) { nextcloud.discard(login, next, space) }
            throw e
        }
        // Board PartageRetireFait first, then the new status: the share's page never shows in between.
        mutableUi.update { it.copy(shareRemoved = ShareRemoved(profileId, name, closed)) }
        withContext(Dispatchers.IO) { repository?.shareView(profileId) }?.share?.status?.let { shareSync?.report(profileId, it) }
    }
    /** « Terminé » on board PartageRetireFait. */
    fun dismissShareRemoved() = mutableUi.update { it.copy(shareRemoved = null) }
    /** « Synchroniser maintenant »: syncs [profileId] after the sync in progress, if any; [UiState.shares] shows the outcome. */
    fun syncShareNow(profileId: String): Job? {
        if (shareRefused()) return null
        val sync = shareSync
        val scope = shareScope
        if (sync == null || scope == null) { message(SHARE_UNAVAILABLE); return null }
        return scope.launch { sync.syncNow(profileId) }
    }
    /** Renames this phone in the share of [profileId] (at most 60 characters); the next sync publishes it. */
    fun renameShareDevice(profileId: String, name: String) = shareTask { _, runner ->
        withContext(Dispatchers.IO) { runner.rename(profileId, name) }
    }
    /**
     * Puts back the value [conflict] lost, as an ordinary edit (so it is sent to the other phones), and drops the conflict. Refused,
     * with its message, when the element was edited since ([ShareLocal.changedSince]): those edits would be lost.
     */
    fun restoreConflict(profileId: String, conflict: ShareConflict) = shareTask { repo, _ ->
        repo.update(profileId) { state, meta -> ShareLocal.restore(state, profileId, conflict, meta) }
        repo.updateShare(profileId) { it.copy(meta = ShareLocal.dismiss(it.meta, conflict)) }
        markChanged()
    }
    /** Keeps the value that won [conflict] and drops it from the list. */
    fun dismissConflict(profileId: String, conflict: ShareConflict) = shareTask { repo, _ ->
        repo.updateShare(profileId) { it.copy(meta = ShareLocal.dismiss(it.meta, conflict)) }
    }
    /**
     * « Supprimer à nouveau » (mockup board PartageConflits): deletes again the element [conflict] restored, as an ordinary edit (so
     * the delete is sent to the other phones), and drops the conflict. An element already gone only drops it.
     */
    fun deleteConflictAgain(profileId: String, conflict: ShareConflict) = shareTask("Suppression…") { repo, _ ->
        repo.update { ShareConflicts.deleteAgain(it, profileId, conflict) }
        repo.updateShare(profileId) { it.copy(meta = ShareLocal.dismiss(it.meta, conflict)) }
        markChanged()
    }
    /**
     * The lines of « Modifications en conflit » of [profileId] (boards PartageConflits and ConsultationConflit), worded in French;
     * empty when it is not shared, its share cannot be read or the vault is closed. Reads the vault off the main thread.
     */
    suspend fun shareConflicts(profileId: String): List<ShareConflictView> {
        val repo = repository ?: return emptyList()
        val view = (try { repo.shareView(profileId) } catch (e: IllegalStateException) { null }) ?: return emptyList()
        if (view.share.meta.conflicts.isEmpty()) return emptyList()
        return withContext(Dispatchers.Default) { ShareConflicts.views(view.state, view.share.meta, System.currentTimeMillis(), ZoneId.systemDefault()) }
    }
    /**
     * The double-intake alert of mockup board SaisiePriseAlerte, before an intake is saved: the sentence naming the other phone and
     * the time of its intake of the same treatment within the hour, or null (not shared, nothing near, not taken, or an edit that
     * changes neither the treatment nor the time). [input] is the intake about to be saved, [priorId] the intake it edits, if any;
     * [profileId] the profile of a new intake when it is not the one shown.
     */
    suspend fun intakeWarning(input: ClinicalInput, priorId: String?, profileId: String? = null): String? {
        val repo = repository ?: return null
        if (repo.demo || input.category != Category.INTAKE) return null
        val prior = priorId?.let { id -> ui.value.snapshot.entries.find { it.id == id } }
        val owner = prior?.profileId ?: profileId ?: ui.value.selectedProfile
        // The stored share, not the sync statuses: those only fill once a sync has run since the unlock.
        val view = (try { repo.shareView(owner) } catch (e: IllegalStateException) { null }) ?: return null
        return withContext(Dispatchers.Default) {
            val intake = try { if (prior == null) Clinical.create(owner, input) else Clinical.revise(prior, input) } catch (e: IllegalArgumentException) { return@withContext null }
            val same = prior != null && prior.date == intake.date && Journal.treatmentId(prior) == Journal.treatmentId(intake) &&
                Journal.details(prior)["intakeStatus"] == Journal.details(intake)["intakeStatus"]
            if (same) null else ShareAlerts.intakeWarning(view.state, view.share.meta, intake, System.currentTimeMillis(), ZoneId.systemDefault())
        }
    }
    /** A scanned QR code that is a share invitation: kept in [UiState.invite] for the join screen, or its French error shown. */
    private fun scannedInvite(text: String): Boolean {
        if (repository == null) return false
        if (shareRefused()) return true
        try {
            val invite = ShareInvite.decode(text)
            // A share closed by a removal (rule 55): the new QR code is all it takes, this phone keeps its access and its name.
            if (ui.value.shares[invite.profileId]?.ended != null) {
                mutableUi.update { it.copy(scanning = false, message = null) }
                joinShare(invite, "")
                return true
            }
            mutableUi.update { it.copy(scanning = false, invite = invite, message = null) }
        } catch (e: IllegalArgumentException) {
            message(e.message ?: "Ce QR code n'est pas une invitation Carnet Santé.")
        }
        return true
    }
    /**
     * A code read by the scanner of « Rejoindre un partage »: an invitation goes to [UiState.invite]; anything else (a health card
     * included) leaves the scanner open with the reason, and is never imported from there.
     */
    fun scannedShareQr(text: String): Boolean {
        if (ShareRecovery.looksLike(text)) return readRecovery(text)
        if (!text.startsWith(INVITE_PREFIX)) { message(NOT_AN_INVITE); return true }
        return scannedInvite(text)
    }
    /**
     * What the sharing pages show of the share of [profileId] (storage, folder, phone names), or null when it is not shared, its
     * share cannot be read, or the vault is closed. Reads the vault off the main thread.
     */
    suspend fun shareDetails(profileId: String): ShareDetails? {
        val repo = repository ?: return null
        val share = (try { repo.shareView(profileId)?.share } catch (e: IllegalStateException) { null }) ?: return null
        val target = share.target
        val folder = target.transport == ShareFolder.TRANSPORT
        val path = if (folder) folderLabel(Uri.parse(target.url)) else ShareLabels.folderName(target.url)
        val short = if (folder) ShareLabels.treePath(target.url, volume = false) ?: path else ""
        val meta = share.meta
        return ShareDetails(
            kind = ShareLabels.kind(target), storage = ShareLabels.storage(target, short), storageDetail = ShareLabels.storageDetail(target),
            revokeHint = ShareLabels.revokeHint(target), folder = path, folderUri = if (folder) target.url else "",
            deviceName = meta.devices[meta.device].orEmpty(), others = meta.devices.filterKeys { it != meta.device }.values.filter { it.isNotBlank() }.sorted(),
            phones = meta.devices.filter { (id, name) -> id != meta.device && name.isNotBlank() }.map { (id, name) -> SharePhone(id, name) }.sortedBy { it.name },
            canRemove = target.access == ShareAccess.OWN || target.access == ShareAccess.OWNER,
            pending = meta.pending.map { it.row }.distinct().size,
            linkInvite = target.publicLink() != null, conflicts = meta.conflicts.size,
        )
    }
    /** Who is who in the share of [profileId] (rule 52), or null when it is not shared (never in the demo). */
    suspend fun shareAuthors(profileId: String): ShareAuthors? {
        if (ui.value.demo) return null
        val repo = repository ?: return null
        val meta = (try { repo.shareView(profileId)?.share?.meta } catch (e: IllegalStateException) { null }) ?: return null
        return ShareAuthors(meta.device, meta.devices, meta.creators)
    }
    /** The latest versions of the shared profile [profileId], newest first (rule 52: « Activité du profil »). */
    suspend fun shareHistory(profileId: String): List<ShareVersion> = if (ui.value.demo) emptyList() else repository?.history(profileId).orEmpty()
    /** Every version of the row [row] (`ENTRY/id`…) of [profileId], newest first (rule 52: « Modifications »). */
    suspend fun rowHistory(profileId: String, row: String): List<ShareVersion> = if (ui.value.demo) emptyList() else repository?.rowHistory(profileId, row).orEmpty()
    /** « Revenir à cette version » (rule 52): puts the row back as [version] left it, as a new version; nothing is erased. */
    fun revertVersion(version: ShareVersion) = runTask(done = { "Version rétablie" }) { repo ->
        repo.update { ShareHistory.revert(it, version) }
        markChanged()
    }
    /**
     * The QR text that invites another phone into the share of [profileId] (mockup board PartageInvitation), or null when it is not
     * shared. It holds the space key: the screen draws it and keeps it nowhere else (never in [UiState], a file or a message).
     */
    suspend fun shareInviteText(profileId: String): String? {
        if (ui.value.demo) return null
        val repo = repository ?: return null
        val name = ui.value.snapshot.profiles.find { it.id == profileId }?.name ?: return null
        val share = (try { repo.shareView(profileId)?.share } catch (e: IllegalStateException) { null }) ?: return null
        return withContext(Dispatchers.Default) { share.invite(name).encode() }
    }
    /**
     * The readable name of a folder picked with the Storage Access Framework: its path in the phone's storage (« Stockage
     * interne/Syncthing/Carnet »), else the name its provider gives, else « Dossier choisi ».
     */
    suspend fun folderLabel(tree: Uri): String = ShareLabels.treePath(tree.toString()) ?: withContext(Dispatchers.IO) {
        runCatching {
            val doc = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
            context.contentResolver.query(doc, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }?.takeIf { it.isNotBlank() } ?: "Dossier choisi"
    /** Drops the scanned invitation (the join screen was left). */
    fun dismissInvite() = mutableUi.update { it.copy(invite = null) }
    /**
     * Starts the Nextcloud sign-in of turnkey sharing on [server]: [NextcloudLogin.Waiting] with the login page to open, then polls
     * until access is granted ([NextcloudLogin.Connected]), the 20 minutes pass, or [cancelNextcloudLogin], [lock] or a change of
     * vault ends it. The login stays in this view model only.
     */
    fun nextcloudLogin(server: String) {
        if (shareRefused()) return
        if (repository == null) { message(SHARE_UNAVAILABLE); return }
        cancelNextcloudLogin()
        val expected = epoch
        nextcloudJob = viewModelScope.launch {
            try {
                val base = ShareNextcloud.server(server)
                val start = withContext(Dispatchers.IO) { nextcloud.startLogin(base) }
                mutableUi.update { it.copy(nextcloudLogin = NextcloudLogin.Waiting(start.login)) }
                // Interruptible: « Annuler », a lock or a change of vault cancels the poll in flight.
                val account = runInterruptible(Dispatchers.IO) { nextcloud.awaitLogin(start, base) }
                if (expected != epoch) return@launch
                nextcloudAccount = account
                mutableUi.update { it.copy(nextcloudLogin = NextcloudLogin.Connected(account.server, account.loginName)) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (expected == epoch) mutableUi.update { it.copy(nextcloudLogin = NextcloudLogin.Failed(shareError(e))) } }
        }
    }
    /** « Annuler », or the sharing pages left: stops the sign-in (no poll afterwards) and forgets the login. */
    fun cancelNextcloudLogin() {
        nextcloudJob?.cancel(); nextcloudJob = null; nextcloudAccount = null
        mutableUi.update { it.copy(nextcloudLogin = NextcloudLogin.Idle) }
    }
    /**
     * Turnkey sharing of [profileId] once signed in: creates the share folder and its password-protected public link on the user's
     * Nextcloud, then the share, as [deviceName]. The login is then dropped: the app password lives only in the share. When the
     * share cannot be created, the new folder and link are deleted again (best effort).
     */
    fun createShareNextcloud(profileId: String, deviceName: String) {
        if (shareRefused()) return
        val account = nextcloudAccount
        if (account == null || ui.value.nextcloudLogin !is NextcloudLogin.Connected) { message("Connectez-vous d'abord à Nextcloud."); return }
        shareTask("Préparation du partage…") { _, runner ->
            val space = newId()
            val target = withContext(Dispatchers.IO) { nextcloud.createLink(account, space) }
            var created: ShareState? = null
            val share = try {
                withContext(Dispatchers.IO) { runner.create(profileId, target, deviceName, space).also { created = it } }
            } catch (e: Exception) {
                // No share uses the new folder and link: removed, so no orphan public link stays on the user's Nextcloud. Never once
                // the share is stored (a lock cancelling the task after the commit): it uses them.
                if (created == null) withContext(NonCancellable + Dispatchers.IO) { nextcloud.discard(account, target, space) }
                throw e
            }
            shareSync?.report(profileId, share.status)
            if (nextcloudAccount === account) { nextcloudAccount = null; mutableUi.update { it.copy(nextcloudLogin = NextcloudLogin.Idle) } }
        }
    }
    // ---- Rule 51: the sync as a backup ----

    /**
     * Where [profileId] can be protected without signing in again (board SauvegardeContinue, « Avec Léo et Camille »): the store of
     * a share this phone created (a Nextcloud account, one's own WebDAV access, a phone folder), by the profiles already there. A
     * share joined through someone's link has no room for another profile.
     */
    suspend fun protectStores(): List<ProtectStore> {
        if (ui.value.demo) return emptyList()
        val repo = repository ?: return emptyList()
        val profiles = ui.value.snapshot.profiles
        val shares = profiles.mapNotNull { p -> (try { repo.shareView(p.id)?.share } catch (e: IllegalStateException) { null })?.let { p to it } }
        return shares.filter { (_, s) -> s.target.access == ShareAccess.OWNER || s.target.access == ShareAccess.OWN }
            .groupBy { (_, s) -> storeKey(s.target) }.values.map { group ->
                val target = group.first().second.target
                val label = if (target.transport == ShareFolder.TRANSPORT) ShareLabels.treePath(target.url) ?: ShareLabels.FOLDER
                    else "${if (target.access == ShareAccess.OWNER) ShareLabels.NEXTCLOUD else ShareLabels.WEBDAV} · ${ShareLabels.host(target.server.ifEmpty { target.url })}"
                ProtectStore(group.first().first.id, group.map { firstName(it.first.name) }, label)
            }
    }
    private fun storeKey(t: ShareTarget): String = "${t.transport}|${t.access}|${t.server}|${t.url}|${t.user}"
    private fun firstName(name: String): String = name.trim().substringBefore(' ').ifEmpty { name }
    /**
     * « Protéger » [profileId] on the store of the share of [fromProfileId] (rule 51): a share without guest, in a new space of the
     * same store, under this phone's name there. On Nextcloud it gets its own public link, so a phone can be invited later.
     */
    fun protectWith(profileId: String, fromProfileId: String) = shareTask("Protection du profil…") { repo, runner ->
        val from = withContext(Dispatchers.IO) { repo.shareView(fromProfileId) }?.share ?: throw IllegalArgumentException("Ce stockage n'est plus utilisé.")
        val target = from.target
        require(target.access == ShareAccess.OWNER || target.access == ShareAccess.OWN) { "Ce stockage n'accepte pas d'autre profil." }
        val device = from.meta.devices[from.meta.device].orEmpty().ifBlank { android.os.Build.MODEL.orEmpty().trim().take(60) }
        val space = newId()
        val login = if (target.access == ShareAccess.OWNER) ShareNextcloud.LoginResult(target.server, target.user, target.secret) else null
        val next = if (login != null) withContext(Dispatchers.IO) { nextcloud.createLink(login, space) } else target
        var created: ShareState? = null
        val share = try {
            withContext(Dispatchers.IO) { runner.create(profileId, next, device, space).also { created = it } }
        } catch (e: Exception) {
            // As for a first share: no orphan folder and public link stay on the user's Nextcloud.
            if (created == null && login != null) withContext(NonCancellable + Dispatchers.IO) { nextcloud.discard(login, next, space) }
            throw e
        }
        shareSync?.report(profileId, share.status)
    }
    /**
     * The recovery key of the carnet (board CleSecours): the invitations of every protected profile this phone can read, made now.
     * Null when no profile is protected. Shown, printed or copied by the screen, never kept.
     */
    suspend fun recoveryKey(): ShareRecovery? {
        if (ui.value.demo) return null
        val repo = repository ?: return null
        val invites = ui.value.snapshot.profiles.mapNotNull { p ->
            (try { repo.shareView(p.id)?.share } catch (e: IllegalStateException) { null })?.invite(p.name)
        }
        return if (invites.isEmpty()) null else ShareRecovery(System.currentTimeMillis(), invites)
    }
    /** « J'ai rangé ma clé de secours »: the key [key] is away from the phone. */
    fun recoverySaved(key: ShareRecovery) = recoveryKeys.saved(key.made, key.invites.mapTo(HashSet()) { "${it.profileId}/${it.space}" })
    /** The protected profiles this phone can read (rule 51): their share space, and how many other phones the share has. */
    suspend fun protection(): Map<String, Protection> {
        if (ui.value.demo) return emptyMap()
        val repo = repository ?: return emptyMap()
        return ui.value.snapshot.profiles.mapNotNull { p ->
            (try { repo.shareView(p.id)?.share } catch (e: IllegalStateException) { null })?.let { s -> p.id to Protection(s.meta.space, s.meta.devices.keys.count { it != s.meta.device }) }
        }.toMap()
    }
    /** A recovery key read or pasted: kept for « Retrouver mon carnet », or its French error shown. */
    fun readRecovery(text: String): Boolean {
        if (repository == null) return false
        if (shareRefused()) return true
        try {
            val key = ShareRecovery.decode(text)
            mutableUi.update { it.copy(scanning = false, recovery = key, message = null) }
        } catch (e: IllegalArgumentException) { message(e.message ?: "Ce code n'est pas une clé de secours Carnet Santé.") }
        return true
    }
    fun dismissRecovery() = mutableUi.update { it.copy(recovery = null) }
    /**
     * « Récupérer » (board RetrouverCarnet): joins, as [deviceName], every profile of the key that carries its access and is not on
     * this phone yet. The others (one's own WebDAV access, a phone folder) are joined one by one from the page, through the join sheet.
     */
    fun recoverCarnet(deviceName: String) {
        val key = ui.value.recovery ?: return
        shareTask("Récupération du carnet…") { repo, runner ->
            // A profile here without share (restored from a file) is attached too (rule 60); one already shared is left as it is.
            val here = repo.sharedProfiles().toHashSet()
            val failed = ArrayList<Pair<String, Exception>>()
            for (invite in key.invites.filter { it.hasAccess() && it.profileId !in here }) {
                try {
                    val share = withContext(Dispatchers.IO) { runner.join(invite, deviceName, null) }
                    shareSync?.report(invite.profileId, share.status)
                } catch (e: CancellationException) { throw e } catch (e: Exception) { failed += invite.profileName to e }
            }
            // The profiles joined stay: « Récupérer » again tries only the others.
            when (failed.size) {
                0 -> {}
                1 -> throw IllegalArgumentException("${failed[0].first} n'a pas pu être récupéré : ${shareError(failed[0].second)}")
                else -> throw IllegalArgumentException("${failed.size} profils n'ont pas pu être récupérés (${failed.joinToString(", ") { it.first }}) : ${shareError(failed.last().second)}")
            }
        }
    }
    /** Joins one profile of the recovery key that needs its access again: the join sheet opens on it. */
    fun recoverOne(invite: ShareInvite) = mutableUi.update { it.copy(invite = invite) }
    /** Cancels the background exchange and waits until it no longer writes. */
    private suspend fun stopSync() { syncJob?.cancelAndJoin(); syncJob = null }
    private fun safeError(error: Exception): String = when (error) {
        is ImportConflict -> "Conflit d'import : activez « Remplacer les versions différentes » si vous souhaitez les remplacer."
        is javax.crypto.AEADBadTagException -> "Phrase secrète incorrecte ou sauvegarde altérée."
        is fr.carnetsante.storage.VaultKeyLost -> fr.carnetsante.storage.VaultKeyLost.MESSAGE
        is android.security.keystore.KeyPermanentlyInvalidatedException -> fr.carnetsante.storage.VaultKeyLost.MESSAGE
        is SecurityException -> "Autorisation manquante ou révoquée. Réautorisez l'accès concerné."
        is IllegalArgumentException -> error.message?.take(240) ?: "Données invalides."
        else -> "L'opération n'a pas pu aboutir. Vérifiez le fichier, l'espace disponible et les autorisations."
    }
    private companion object {
        /** B26: how long the lock waits for the last sends before the vault closes, then for the request in flight to end. */
        const val SEND_BEFORE_LOCK = 8_000L
        const val SEND_STOP_WAIT = 2_000L
        const val VAULT_CHECK_AT = "vault_check_at"
        const val VAULT_CHECK_PROBLEMS = "vault_check_problems"
        const val ANSWERS_FAILED = "Les réponses aux rappels n'ont pas pu être enregistrées."
        const val TOO_LARGE = "Mémoire insuffisante : ce fichier est trop volumineux pour ce téléphone."
        /** The name of a PDF made of photos, until it is classified. */
        const val SCAN_PHOTO = "Photo"
        /** How long after the camera screen closes its pages are freed (a few frames). */
        private const val SHOT_RELEASE_MS = 500L
        /** « Lecture avancée »: an analysis stops by itself past this, keeping the lines already completed. */
        private const val ANALYSIS_LIMIT_MS = 60_000L
        /** The start of every share invitation QR text, whatever its version ([ShareInvite.decode] tells them apart). */
        const val INVITE_PREFIX = "carnetsante-partage:"
        const val NOT_AN_INVITE = "Ce QR code n'est pas une invitation Carnet Santé."
        /** A sharing action while the vault is closing or not open yet. */
        const val SHARE_UNAVAILABLE = "Le partage n'est pas disponible pour le moment : rouvrez le carnet, puis réessayez."
        /** A sharing action while another task runs (an export, a save). */
        const val SHARE_BUSY = "Une opération est en cours : réessayez quand elle sera terminée."
    }
    override fun onCleared() {
        master?.fill(0)
        // Nothing of a reading outlives the view model: its PDF, the document read, the one to classify, the pages photographed.
        readingJob?.cancel(); readingPdf?.bytes?.fill(0); readingPdf = null
        ui.value.read?.pdf?.bytes?.fill(0); ui.value.pendingPdf?.bytes?.fill(0); ui.value.formPdfs.forEach { it.bytes.fill(0) }
        (ui.value.scan as? Scan.Camera)?.shots?.forEach(::wipeShot)
        super.onCleared()
    }
}
