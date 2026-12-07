package fr.carnetsante.core

import java.time.LocalDate
import java.time.OffsetDateTime

/**
 * A medication offered first for an intake (mockup « Saisie d'une prise », named by « Noter une prise » on « Accueil », rule 35): its [name], the [dose]
 * noted last time or planned by its treatment ("1 comprimé", empty when unknown), and the in-progress [treatmentId] the
 * intake answers, if any.
 */
data class QuickIntake(val name: String, val dose: String, val treatmentId: String?)

/** Intakes written without asking the unit: the medication's form gives it (rule 35). */
object QuickIntakes {
    /** At most this many medications offered. */
    const val MAX = 4
    /** An intake noted by hand within these days puts its medication on « Noter une prise ». */
    const val RECENT_DAYS = 30L

    /** The unit word of [form] for [quantity]: « comprimé », « comprimés » from 2, « ml » always. */
    fun unit(form: String, quantity: Double): String {
        val f = form.trim()
        if (f.isEmpty() || quantity < 2 || f == "ml" || f.endsWith("s") || f.endsWith("x")) return f
        return f + "s"
    }

    private val number = Regex("^(\\d+(?:[.,]\\d+)?|\\d+ ?/ ?\\d+|½)$")
    private fun value(text: String): Double? = Directory.units(text)

    /**
     * The dose written for a [quantity] typed alone, with the unit of [form]: "1" → "1 comprimé", "2" → "2 comprimés",
     * "0,5" → "0,5 comprimé". Anything else (no form, "500 mg", "1/2 comprimé") is kept as typed.
     */
    fun dose(quantity: String, form: String): String {
        val q = quantity.trim()
        if (form.isBlank() || !number.matches(q)) return q
        val n = value(q) ?: return q
        return "$q ${unit(form, n)}"
    }

    /**
     * The quantity alone of a [dose] written in the unit of [form]: "1 comprimé" → "1", "2 comprimés" → "2", "1" → "1".
     * Null when the dose says another unit ("500 mg") or is not a single number, so that the form keeps it as free text.
     */
    fun quantity(dose: String, form: String): String? {
        val d = dose.trim().replace(Regex("\\s+"), " ")
        if (d.isEmpty() || form.isBlank()) return null
        val m = Regex("^(\\d+(?:[.,]\\d+)?|\\d+ ?/ ?\\d+|½)(?: (.+))?$").find(d) ?: return null
        val word = m.groupValues[2]
        if (word.isEmpty()) return m.groupValues[1]
        val k = Vocabulary.key(word); val f = Vocabulary.key(form)
        return if (k == f || k == f + "s" || k == Vocabulary.key(unit(form, 2.0))) m.groupValues[1] else null
    }

    /** The form (comprimé, gélule…) of the medication [name] on [profileId]'s card, or empty when it is unknown. */
    fun form(snapshot: Snapshot, profileId: String, name: String): String =
        if (name.isBlank()) "" else Directory.find(snapshot, DirectoryKind.MEDICATION, profileId, name)?.item?.form.orEmpty()

    /**
     * The medications offered first for an intake on [today]: those noted by hand in the last [RECENT_DAYS] days, most recent first,
     * then the treatments in progress without set times (« si besoin », or paced by a frequency only), whose planned doses are
     * not already on the page. Each carries its last dose, else its treatment's, else one unit of its form. At most [MAX].
     */
    fun list(snapshot: Snapshot, profileId: String, today: LocalDate): List<QuickIntake> {
        val since = today.minusDays(RECENT_DAYS)
        val treatments = snapshot.entries.filter { it.active && it.profileId == profileId && MedicationPage.inProgress(it) }
            .sortedWith(compareByDescending<Entry> { it.date }.thenBy { it.id })
        fun treatmentOf(name: String) = treatments.firstOrNull { Directory.key(it.title) == Directory.key(name) }
        fun fallback(name: String, treatment: Entry?): String {
            val planned = treatment?.let { Clinical.details(it)["dose"] }.orEmpty().trim()
            if (planned.isNotEmpty()) return planned
            val form = form(snapshot, profileId, name)
            return if (form.isEmpty()) "" else dose("1", form)
        }
        val out = LinkedHashMap<String, QuickIntake>()
        snapshot.entries.asSequence()
            .filter { it.active && it.profileId == profileId && it.category == Category.INTAKE && it.source == Source.MANUAL }
            .filter { Journal.details(it)["intakeStatus"] == "completed" && Journal.details(it)["scheduled"] == null }
            .mapNotNull { e -> runCatching { OffsetDateTime.parse(e.date) }.getOrNull()?.let { e to it } }
            .filter { (_, at) -> !at.toLocalDate().isBefore(since) && !at.toLocalDate().isAfter(today) }
            .sortedByDescending { it.second.toInstant() }
            .forEach { (e, _) ->
                val k = Directory.key(e.title)
                if (k.isNotEmpty() && k !in out) {
                    val t = treatmentOf(e.title)
                    out[k] = QuickIntake(e.title.trim(), Journal.details(e)["dose"]?.trim()?.takeIf { it.isNotEmpty() } ?: fallback(e.title, t), t?.id)
                }
            }
        treatments.filter { Clinical.details(it)["times"].orEmpty().isBlank() }.forEach { t ->
            val k = Directory.key(t.title)
            if (k.isNotEmpty() && k !in out) out[k] = QuickIntake(t.title.trim(), fallback(t.title, t), t.id)
        }
        return out.values.take(MAX)
    }

}
