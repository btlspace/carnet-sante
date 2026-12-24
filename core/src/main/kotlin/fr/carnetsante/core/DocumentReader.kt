package fr.carnetsante.core

import java.time.LocalDate

/** Point d'entrée de la lecture : du texte lu par l'OCR à la fiche proposée, puis au formulaire de saisie. */
object DocumentReader {
    /**
     * Rangées, type, date et soignant, puis résultats d'un bilan ou lignes d'une ordonnance. Un bilan sans résultat ou une
     * ordonnance sans ligne devient un document [ReadKind.OTHER], qui garde sa date et son soignant mais rien d'autre.
     */
    fun read(document: ReadDocument, snapshot: Snapshot, profileId: String, today: LocalDate): DocumentProposal {
        val rows = ReadingLayout.rows(document)
        val kind = ReadingHeader.kind(rows)
        val date = ReadingHeader.date(rows, kind, today)
        val practitioner = ReadingHeader.practitioner(rows, kind, Directory.practitionerNames(snapshot, profileId))
        val other = DocumentProposal(ReadKind.OTHER, date, practitioner)
        return when (kind) {
            ReadKind.LAB -> LabReading.read(rows).let { if (it.results.isEmpty()) other else other.copy(kind = kind, results = it.results, unread = it.unread) }
            ReadKind.PRESCRIPTION -> PrescriptionReading.read(rows, Directory.medicationNames(snapshot, profileId))
                .let { if (it.lines.isEmpty()) other else other.copy(kind = kind, lines = it.lines, unread = it.unread) }
            ReadKind.OTHER -> other
        }
    }

    /** La fiche à ouvrir, ou null pour un document de type OTHER (écran « Classer le document »). */
    fun input(proposal: DocumentProposal): ClinicalInput? {
        val date = proposal.date?.value.orEmpty(); val practitioner = proposal.practitioner?.value.orEmpty()
        return when (proposal.kind) {
            ReadKind.LAB -> ClinicalInput(Category.LAB, title = "", date = date, practitioner = practitioner, results = proposal.results.map { it.value })
            ReadKind.PRESCRIPTION -> ClinicalInput(Category.PRESCRIPTION, title = "", date = date, practitioner = practitioner, lines = proposal.lines.map { it.value })
            ReadKind.OTHER -> null
        }
    }
}
