package fr.carnetsante.share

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
 * calling thread, which the runner's caller keeps on `Dispatchers.IO` (never the main thread).
 */
class VaultSharePort(private val repo: VaultRepository) : ShareVault {
    override fun snapshot(): Snapshot = repo.state.value
    override fun view(profileId: String): ShareView? = runBlocking { repo.shareView(profileId) }
    override fun shared(): List<String> = runBlocking { repo.sharedProfiles() }
    override fun hasPiece(sha256: String): Boolean = runBlocking { repo.hasPiece(sha256) }
    override fun readDocument(doc: Document): ByteArray = runBlocking { repo.readDocument(doc) }
    override fun commit(baseState: Snapshot, baseMeta: ShareMeta?, state: Snapshot, pieces: Map<String, ByteArray>, share: ShareState): Boolean =
        runBlocking { repo.commitShare(baseState, baseMeta, state, pieces, share) }
    override fun updateShare(profileId: String, update: (ShareState) -> ShareState) { runBlocking { repo.updateShare(profileId, update) } }
    override fun removeShare(profileId: String) { runBlocking { repo.removeShare(profileId) } }
}
