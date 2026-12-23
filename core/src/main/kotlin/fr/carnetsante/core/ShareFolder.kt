package fr.carnetsante.core

import java.io.IOException

/**
 * One folder tree the user picked with the Storage Access Framework, which a third-party app (Syncthing, FolderSync, a drive
 * app) keeps in sync between phones. [dir] is a list of single segments from the tree root. Blocking calls. A revoked permission,
 * or the picked folder itself gone (deleted, its provider uninstalled), throws [SecurityException], reported as
 * [ShareFolder.REVOKED] so the user picks the folder again; a folder the provider is still loading throws [IOException] (never
 * "absent"). Missing folders are created under their exact name, never under a de-duplicated one. The app maps it onto
 * `DocumentsContract`; tests use a tree in memory.
 */
interface ShareFolderTree {
    /** A child of a folder: its display [name], whether it is a [folder], and its last change in ms since the epoch (0 when unknown). */
    data class Entry(val name: String, val folder: Boolean, val modified: Long)

    /** The children of [dir], or null when [dir] is absent. */
    fun children(dir: List<String>): List<Entry>?

    /** The bytes of the file [name] in [dir], or null when absent; a file the provider cannot deliver (kept cloud-only) throws [IOException]. */
    fun read(dir: List<String>, name: String): ByteArray?

    /** Creates the missing folders of [dir], then a new file [name] holding [bytes]; returns the name the provider gave (maybe `name (1)`). */
    fun create(dir: List<String>, name: String, bytes: ByteArray): String

    /** Renames the file [from] of [dir] to [to]; returns the resulting name (maybe de-duplicated), or null when the tree cannot rename. */
    fun rename(dir: List<String>, from: String, to: String): String?

    /** Replaces the content of the existing file [name] of [dir] (truncating write). */
    fun overwrite(dir: List<String>, name: String, bytes: ByteArray)

    /** Deletes the file or the folder (with what it holds) [name] from [dir]. */
    fun delete(dir: List<String>, name: String)
}

/** The rules of the phone folder transport (`dossier`): names, paths and the French messages. */
object ShareFolder {
    const val TRANSPORT = "dossier"
    const val TEMP_PREFIX = ".carnet-tmp-"
    /** The name a file is set aside under while it is replaced (`.carnet-old-journal-…`): read instead of it if the swap was cut. */
    const val OLD_PREFIX = ".carnet-old-"
    /** A temp file older than this was left by a crash between create and rename: it is deleted when its folder is listed. */
    const val STALE_TEMP_MS = 86_400_000L
    const val REVOKED = "Carnet Santé n'a plus accès au dossier du partage : choisissez-le de nouveau dans le partage du profil."
    const val UNAVAILABLE = "Un fichier du partage n'est pas encore disponible sur ce téléphone : vérifiez que l'application de synchronisation garde le dossier hors ligne."
    const val INCOMPLETE = "Écriture incomplète dans le dossier du partage."
    private const val INVALID_PATH = "Chemin de partage invalide."
    private val SHARE_NAME = Regex("[A-Za-z0-9_-]{1,128}")
    private val TEMP_NAME = Regex("\\.carnet-tmp-[0-9a-f]{16}")

    /**
     * True for a name the engine and the runner write (space id, `paquets`, `pieces`, `appareils`, `instantane`, device hex,
     * packet numbers, hashes) and nothing else: conflict copies, temp names and provider files are never read nor listed.
     */
    fun isShareName(name: String): Boolean = SHARE_NAME.matches(name)

    /** A fresh temp name: [TEMP_PREFIX] then 16 hex characters. */
    fun tempName(random: (Int) -> ByteArray = Crypto::randomBytes): String =
        TEMP_PREFIX + random(8).joinToString("") { "%02x".format(it) }

    fun isTempName(name: String): Boolean = TEMP_NAME.matches(name)

    /**
     * The folder and the name of the transport [path] in the space folder [space]: `"paquets/0123456789abcdef/000000000001"` →
     * `[space, "paquets", "0123456789abcdef"]` and `"000000000001"`; a list prefix (`"paquets/"`, or `""` for the space root) maps
     * to its folder and an empty name. Any other segment (empty, `.`, `..`, a conflict copy…) throws
     * `IllegalArgumentException("Chemin de partage invalide.")`.
     */
    fun locate(space: String, path: String): Pair<List<String>, String> {
        require(isShareName(space)) { INVALID_PATH }
        if (path.isEmpty()) return listOf(space) to ""
        val folder = path.endsWith('/')
        val parts = (if (folder) path.dropLast(1) else path).split('/')
        require(parts.all { isShareName(it) }) { INVALID_PATH }
        return if (folder) listOf(space) + parts to "" else listOf(space) + parts.dropLast(1) to parts.last()
    }

    /** The target of a share kept in the picked tree [treeUri]: access [ShareAccess.OWN], no user nor secret. */
    fun target(treeUri: String): ShareTarget = ShareTarget(TRANSPORT, treeUri)
}

/**
 * The files of one space in a picked folder ([ShareFolderTree]), in the subfolder named [space]. No network: the third-party sync
 * app carries the files, and it is untrusted for timing and completeness. Every call first checks [hasAccess] (the persisted tree
 * permission) and maps a [SecurityException] of the tree, both to `IOException(ShareFolder.REVOKED)`.
 *
 * A new file is written under a temp name, checked, then renamed, so its final name never holds a partial write; a tree that cannot
 * rename gets the file written in place and read back. A name the provider de-duplicated (`name (1)`) means the name appeared
 * meanwhile: the copy is deleted and the name counts as present.
 */
class ShareFolderTransport(
    private val tree: ShareFolderTree,
    private val space: String,
    private val hasAccess: () -> Boolean = { true },
    private val random: (Int) -> ByteArray = Crypto::randomBytes,
    private val now: () -> Long = System::currentTimeMillis,
) : ShareTransport {
    private companion object {
        const val EXISTS = "Ce paquet existe déjà sur le stockage."
    }

    /** Whether the tree renames, once a rename told; null until then. */
    private var renames: Boolean? = null

    private fun <T> guarded(block: () -> T): T {
        if (!hasAccess()) throw IOException(ShareFolder.REVOKED)
        return try { block() } catch (e: SecurityException) { throw IOException(ShareFolder.REVOKED, e) }
    }

    private fun locateFile(path: String): Pair<List<String>, String> =
        ShareFolder.locate(space, path).also { require(it.second.isNotEmpty()) { "Chemin de partage invalide." } }

    private fun read(dir: List<String>, name: String): ByteArray? =
        try { tree.read(dir, name) } catch (e: IOException) { throw IOException(ShareFolder.UNAVAILABLE, e) }

    /** Deletes [name], ignoring a failure other than a revoked permission (cleanup only). */
    private fun discard(dir: List<String>, name: String) {
        try { tree.delete(dir, name) } catch (e: SecurityException) { throw e } catch (e: Exception) {}
    }

    override fun get(path: String): ByteArray? = guarded {
        val (dir, name) = locateFile(path)
        // A replace cut between setting the old file aside and naming the new one: the old one is still the file.
        read(dir, name) ?: read(dir, ShareFolder.OLD_PREFIX + name)?.also { putBack(dir, ShareFolder.OLD_PREFIX + name, name) }
    }

    override fun put(path: String, bytes: ByteArray, overwrite: Boolean) = guarded {
        val (dir, name) = locateFile(path)
        if (!overwrite) {
            val present = read(dir, name)
            if (present == null && writeNew(dir, name, bytes)) return@guarded
            same(present ?: read(dir, name) ?: throw IOException(ShareFolder.INCOMPLETE), bytes)
        } else {
            val present = tree.children(dir)?.any { it.name == name && !it.folder } == true
            if (!present && writeNew(dir, name, bytes)) return@guarded
            replace(dir, name, bytes)
        }
    }

    /** Without overwrite: the same bytes are a no-op, other bytes the contract's error. */
    private fun same(present: ByteArray, bytes: ByteArray) {
        check(present.contentEquals(bytes)) { EXISTS }
    }

    /** A temp file holding [bytes], read back; a cut write throws [ShareFolder.INCOMPLETE] and leaves nothing. */
    private fun writeTemp(dir: List<String>, bytes: ByteArray): String {
        val temp = tree.create(dir, ShareFolder.tempName(random), bytes)
        if (read(dir, temp)?.contentEquals(bytes) != true) {
            discard(dir, temp)
            throw IOException(ShareFolder.INCOMPLETE)
        }
        return temp
    }

    /** [bytes] written in place as [name] (a tree that cannot rename), then read back. False when the name appeared meanwhile. */
    private fun writeInPlace(dir: List<String>, name: String, bytes: ByteArray): Boolean {
        val given = tree.create(dir, name, bytes)
        if (given != name) { discard(dir, given); return false }
        if (read(dir, name)?.contentEquals(bytes) != true) {
            discard(dir, name)
            throw IOException(ShareFolder.INCOMPLETE)
        }
        return true
    }

    /** Writes the absent file [name]; false when it appeared meanwhile (the provider de-duplicated the name). */
    private fun writeNew(dir: List<String>, name: String, bytes: ByteArray): Boolean {
        if (renames == false) return writeInPlace(dir, name, bytes)
        val temp = writeTemp(dir, bytes)
        val given = renameTemp(dir, temp, name)
        return when (given) {
            null -> { discard(dir, temp); writeInPlace(dir, name, bytes) }
            name -> true
            else -> { discard(dir, given); false }
        }
    }

    /** Replaces the present file [name] with [bytes]. */
    /**
     * Replaces the present file [name] with [bytes]. The old file is set aside as [ShareFolder.OLD_PREFIX] + [name] (never deleted
     * first) until the new one has its name: a cut swap leaves it there, and [get] reads it back. A tree that cannot set it aside
     * gets the file overwritten in place.
     */
    private fun replace(dir: List<String>, name: String, bytes: ByteArray) {
        if (renames == false) return overwriteInPlace(dir, name, bytes)
        val temp = writeTemp(dir, bytes)
        val old = ShareFolder.OLD_PREFIX + name
        discard(dir, old)   // a leftover of an older cut swap: the present file is newer
        val aside = try { tree.rename(dir, name, old) } catch (e: SecurityException) { throw e } catch (e: Exception) { null }
        if (aside == null) { discard(dir, temp); return overwriteInPlace(dir, name, bytes) }
        val given = try { renameTemp(dir, temp, name) } catch (e: Exception) { putBack(dir, aside, name); throw e }
        when (given) {
            name -> discard(dir, aside)
            null -> { discard(dir, temp); putBack(dir, aside, name); overwriteInPlace(dir, name, bytes) }
            else -> { discard(dir, given); discard(dir, aside); overwriteInPlace(dir, name, bytes) }   // the name came back meanwhile
        }
    }

    /** Gives [aside] its name [name] back after a failed swap; a failure leaves it aside, where [get] still finds it. */
    private fun putBack(dir: List<String>, aside: String, name: String) {
        try { tree.rename(dir, aside, name) } catch (e: SecurityException) { throw e } catch (e: Exception) {}
    }

    private fun overwriteInPlace(dir: List<String>, name: String, bytes: ByteArray) {
        tree.overwrite(dir, name, bytes)
        if (read(dir, name)?.contentEquals(bytes) != true) throw IOException(ShareFolder.INCOMPLETE)
    }

    /** Renames [temp] to [name] and learns whether the tree renames; a failed rename deletes the temp. */
    private fun renameTemp(dir: List<String>, temp: String, name: String): String? {
        val given = try {
            tree.rename(dir, temp, name)
        } catch (e: SecurityException) {
            throw e
        } catch (e: Exception) {
            discard(dir, temp)
            throw e
        }
        renames = given != null
        return given
    }

    /** Deletes the file [path], or the folder [path] (ending with '/') with what it holds; an absent one is not an error. */
    override fun delete(path: String) = guarded {
        val folder = path.endsWith('/')
        val (dir, name) = ShareFolder.locate(space, path)
        if (folder) {
            require(dir.size > 1) { "Chemin de partage invalide." }   // never the space folder itself
            tree.delete(dir.dropLast(1), dir.last())
        } else {
            require(name.isNotEmpty()) { "Chemin de partage invalide." }
            tree.delete(dir, name)
        }
    }

    override fun list(prefix: String): List<String> = guarded {
        require(prefix.isEmpty() || prefix.endsWith('/')) { "Chemin de partage invalide." }
        val (dir, _) = ShareFolder.locate(space, prefix)
        val entries = tree.children(dir) ?: return@guarded emptyList()
        val time = now()
        for (e in entries) {
            if (!e.folder && ShareFolder.isTempName(e.name) && e.modified > 0 && time - e.modified > ShareFolder.STALE_TEMP_MS) discard(dir, e.name)
        }
        // A file set aside by a cut replace, whose name is free: given its name back, and listed under it.
        val names = entries.mapTo(HashSet()) { it.name }
        val restored = entries.filter { !it.folder && it.name.startsWith(ShareFolder.OLD_PREFIX) }
            .map { it.name.removePrefix(ShareFolder.OLD_PREFIX) }
            .filter { ShareFolder.isShareName(it) && it !in names }
            .onEach { putBack(dir, ShareFolder.OLD_PREFIX + it, it) }
        (entries.filter { ShareFolder.isShareName(it.name) }.map { prefix + it.name + if (it.folder) "/" else "" } + restored.map { prefix + it })
            .distinct().sorted()
    }
}
