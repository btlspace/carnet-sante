package fr.carnetsante.core

/**
 * « Vérifier le coffre » (mockup boards VerifierCoffre, VerifierCoffreProbleme, rule 58): what a reading of the whole vault
 * found. Nothing in it is repaired or deleted by the check itself (rule 48): the screen offers a way out for each problem.
 */
object VaultCheck {
    /**
     * The outcome of one check, made at [at] (epoch milliseconds) in [millis]. [entries] records were read in [profiles]
     * profiles, [aside] rows could not be read (set aside, see [VaultRead]); [documents] files of [bytes] in all were
     * decrypted, of which [unreadable] (document ids) did not open in full or did not match their hash; [orphans] (document
     * ids) are files that no record or paper uses any more.
     */
    data class Result(
        val at: Long, val millis: Long, val profiles: Int, val entries: Int, val aside: Int,
        val documents: Int, val bytes: Long, val unreadable: List<String>, val orphans: List<String>,
    ) {
        val problems: Int get() = aside + unreadable.size + orphans.size
        val ok: Boolean get() = problems == 0
    }

    /**
     * The documents of [state] that nothing uses: neither a paper of a profile, nor the attachment of a record. Those of
     * [reserved] belong to a record set aside at opening and are never counted (it may become readable again).
     */
    fun orphans(state: Snapshot, reserved: Set<String> = emptySet()): List<Document> {
        val used = state.entries.flatMapTo(HashSet()) { it.attachmentIds }
        return state.documents.filter { it.paper.isEmpty() && it.id !in used && it.id !in reserved }
    }

    /** [state] without the orphan documents of [ids] (any other id is left alone): their encrypted files go with them. */
    fun dropOrphans(state: Snapshot, ids: Set<String>, reserved: Set<String> = emptySet()): Snapshot {
        val gone = orphans(state, reserved).mapTo(HashSet()) { it.id }.intersect(ids)
        return if (gone.isEmpty()) state else state.copy(documents = state.documents.filterNot { it.id in gone }).validate()
    }

    /**
     * [state] with the orphan document [id] kept as a « Document » record of its profile, titled by its file name and dated
     * [today]: « Garder » on the list of files without a record. Fails when [id] is not an orphan.
     */
    fun keepOrphan(state: Snapshot, id: String, today: String, reserved: Set<String> = emptySet()): Snapshot {
        val doc = requireNotNull(orphans(state, reserved).find { it.id == id }) { "Ce fichier appartient déjà à un élément." }
        val title = doc.name.substringBeforeLast('.').trim().ifEmpty { "Document" }.take(150)
        val entry = Clinical.create(doc.profileId, ClinicalInput(category = Category.DOCUMENT, title = title, date = today)).copy(attachmentIds = listOf(doc.id))
        return state.copy(entries = state.entries + entry).validate()
    }

    /** « Vérifié à l'instant, en 6 secondes ». */
    fun durationLabel(millis: Long): String {
        val seconds = (millis + 500) / 1000
        return when {
            seconds < 1 -> "Vérifié à l'instant, en moins d'une seconde"
            seconds < 60 -> "Vérifié à l'instant, en $seconds seconde${if (seconds > 1) "s" else ""}"
            else -> (seconds / 60).let { "Vérifié à l'instant, en $it minute${if (it > 1) "s" else ""}" }
        }
    }

    /** « 1 élément », « 412 éléments »… */
    fun count(n: Int, one: String, many: String = one + "s"): String = "$n ${if (n == 1) one else many}"
}
