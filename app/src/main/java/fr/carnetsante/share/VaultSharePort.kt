package fr.carnetsante.share

import android.os.Looper
import fr.carnetsante.core.Document
import fr.carnetsante.core.ShareMeta
import fr.carnetsante.core.ShareState
import fr.carnetsante.core.ShareVault
import fr.carnetsante.core.ShareView
import fr.carnetsante.core.Snapshot
import fr.carnetsante.storage.VaultRepository
import kotlinx.coroutines.runBlocking

/**
 * The vault as the sync runner sees it: each blocking call runs the matching suspend method of [repo] with `runBlocking` on the
 * calling thread, which the runner's caller keeps on `Dispatchers.IO`: a call from the main thread throws instead of freezing the
 * screens. The repository never calls the runner while it holds its lock, so these calls cannot wait on each other.
 */
class VaultSharePort(private val repo: VaultRepository) : ShareVault {
    private fun <T> blocking(block: suspend () -> T): T {
        check(!Looper.getMainLooper().isCurrentThread) { "Profile sync called on the main thread." }
        return runBlocking { block() }
    }

    override fun snapshot(): Snapshot = repo.state.value
    override fun view(profileId: String): ShareView? = blocking { repo.shareView(profileId) }
    override fun shared(): List<String> = blocking { repo.sharedProfiles() }
    override fun hasPiece(sha256: String): Boolean = blocking { repo.hasPiece(sha256) }
    override fun stagePiece(sha256: String, bytes: ByteArray) { blocking { repo.stagePiece(sha256, bytes) } }
    override fun readDocument(doc: Document): ByteArray = blocking { repo.readDocument(doc) }
    override fun commit(baseState: Snapshot, baseMeta: ShareMeta?, state: Snapshot, pieces: Map<String, ByteArray>, share: ShareState): Boolean =
        blocking { repo.commitShare(baseState, baseMeta, state, pieces, share) }
    override fun updateShare(profileId: String, update: (ShareState) -> ShareState) { blocking { repo.updateShare(profileId, update) } }
    override fun removeShare(profileId: String) { blocking { repo.removeShare(profileId) } }
}
