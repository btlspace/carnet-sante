package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What the person knew when she entered her pregnancy: the first day of her last period, its start, or the due date. */
enum class PregnancyBasis(val code: String, val label: String, val dateLabel: String) {
    LMP("lmp", "Dernières règles", "Premier jour des dernières règles"),
    CONCEPTION("conception", "Début de grossesse", "Date de début de grossesse"),
    DUE("due", "Terme prévu", "Terme prévu"),
}

/** What the person noted on a step: [state] is [Pregnancy.DONE], [Pregnancy.SKIPPED] or empty; [ref] names a linked record, « Encounter/id ». */
data class StepMark(val code: String, val state: String = "", val date: String = "", val ref: String? = null)

/** The state of a step, from the one that wins to the one that is left when nothing else applies. */
enum class StepState { SKIPPED, DONE, BOOKED, TO_BOOK, CURRENT, UPCOMING, UNRECORDED }

/** Where a step stands in the follow-up: a trimester, or after the birth. */
enum class StepGroup(val label: String) { FIRST("1er trimestre"), SECOND("2e trimestre"), THIRD("3e trimestre"), AFTER("Après la naissance") }

/** A step of the French pregnancy follow-up: [code] is stable (it is stored), [hint] says in one line what it is, without advice. */
data class PregnancyStep(val code: String, val label: String, val group: StepGroup, val hint: String, val period: String)

/** A step with its dates for one pregnancy and its state on a given day. [day] is the day it was done or is booked, when known. */
data class StepView(val step: PregnancyStep, val from: LocalDate, val to: LocalDate, val state: StepState, val mark: StepMark?, val entry: Entry?, val day: LocalDate?)

/** What an ongoing or past pregnancy holds besides the Condition itself. [end] and [outcome] are set once it is closed. */
data class PregnancyData(
    val start: LocalDate, val basis: PregnancyBasis = PregnancyBasis.LMP, val babies: Int = 1,
    val marks: List<StepMark> = emptyList(), val outcome: String = "", val end: LocalDate? = null,
)

/**
 * Pregnancy follow-up (mockup « Suivi de grossesse », rule 38). A pregnancy is a Condition of kind « pregnancy » that
 * carries one [EXTENSION]: its start, what was entered, the number of babies and what was noted on each step. Everything
 * else is computed: the due date is the start plus nine months (the French convention, 41 weeks of amenorrhoea), the
 * weeks of amenorrhoea are counted from fourteen days before the start.
 *
 * The steps are landmarks, taken from service-public.gouv.fr (« Grossesse : examens médicaux », F954, checked on
 * 16 March 2026). They are never advice and never late: a step whose period has passed unnoted is [StepState.UNRECORDED].
 */
object Pregnancy {
    const val EXTENSION = "https://carnet.invalid/fhir/StructureDefinition/pregnancy"
    const val KIND = "pregnancy"
    const val START = "pregnancyStart"
    const val BASIS = "pregnancyBasis"
    const val BABIES = "pregnancyBabies"
    const val STEPS = "pregnancySteps"
    const val OUTCOME = "pregnancyOutcome"
    const val DONE = "done"
    const val SKIPPED = "skipped"
    const val BIRTH = "birth"
    const val SOURCE = "service-public.gouv.fr (fiche vérifiée le 16 mars 2026)"
    private val REF = Regex("[A-Za-z]{1,64}/[A-Za-z0-9._-]{1,64}")
    private val CODE = Regex("[a-z0-9-]{1,40}")

    val steps: List<PregnancyStep> = listOf(
        PregnancyStep("consult-1", "1re consultation prénatale", StepGroup.FIRST, "Premier examen de la grossesse, chez un médecin ou une sage-femme.", "Avant la fin du 3e mois"),
        PregnancyStep("declaration", "Déclaration de grossesse", StepGroup.FIRST, "Faite par le professionnel après le premier examen, pour l'Assurance maladie et la Caf.", "Avant la fin du 3e mois"),
        PregnancyStep("bilan-1", "Bilan sanguin du début de grossesse", StepGroup.FIRST, "Groupe sanguin et recherches prescrites au premier examen.", "Avant la fin du 3e mois"),
        PregnancyStep("echo-1", "Échographie du 1er trimestre", StepGroup.FIRST, "Échographie de datation, la première des trois prévues.", "Entre 11 SA et 13 SA + 6 j"),
        PregnancyStep("epp", "Entretien prénatal précoce", StepGroup.FIRST, "Un temps d'échange avec une sage-femme ou un médecin, seule ou en couple.", "Dès que possible"),
        PregnancyStep("consult-2", "2e consultation prénatale", StepGroup.SECOND, "Consultation mensuelle de suivi.", "4e mois"),
        PregnancyStep("dentaire", "Examen bucco-dentaire", StepGroup.SECOND, "Examen de prévention chez le dentiste.", "À partir du 4e mois"),
        PregnancyStep("consult-3", "3e consultation prénatale", StepGroup.SECOND, "Consultation mensuelle de suivi.", "5e mois"),
        PregnancyStep("echo-2", "Échographie du 2e trimestre", StepGroup.SECOND, "Échographie de la morphologie et de la croissance, la deuxième des trois prévues.", "Entre 20 et 25 SA"),
        PregnancyStep("consult-4", "4e consultation prénatale", StepGroup.SECOND, "Consultation mensuelle de suivi.", "6e mois"),
        PregnancyStep("bilan-6", "Bilan sanguin du 6e mois", StepGroup.SECOND, "Prise de sang prescrite à la consultation du 6e mois.", "6e mois"),
        PregnancyStep("consult-5", "5e consultation prénatale", StepGroup.THIRD, "Consultation mensuelle de suivi.", "7e mois"),
        PregnancyStep("echo-3", "Échographie du 3e trimestre", StepGroup.THIRD, "Échographie du placenta, de la position et de la croissance, la dernière des trois prévues.", "Entre 30 et 35 SA"),
        PregnancyStep("preparation", "Préparation à la naissance", StepGroup.THIRD, "Séances de préparation à la naissance et à la parentalité.", "À partir du 7e mois"),
        PregnancyStep("consult-6", "6e consultation prénatale", StepGroup.THIRD, "Consultation mensuelle de suivi.", "8e mois"),
        PregnancyStep("anesthesie", "Consultation d'anesthésie", StepGroup.THIRD, "Consultation avec un anesthésiste, prévue pour tous les accouchements.", "8e mois"),
        PregnancyStep("consult-7", "7e consultation prénatale", StepGroup.THIRD, "Dernière consultation mensuelle de suivi.", "9e mois"),
        PregnancyStep("postnatal-entretien", "Entretien postnatal précoce", StepGroup.AFTER, "Un temps d'échange avec une sage-femme ou un médecin après la naissance.", "4 à 8 semaines après la naissance"),
        PregnancyStep("postnatal-examen", "Examen postnatal", StepGroup.AFTER, "Examen médical de la mère après la naissance.", "Dans les 8 semaines après la naissance"),
    )
    private val byCode = steps.associateBy { it.code }
    fun step(code: String): PregnancyStep? = byCode[code]

    // ---- Dates

    /** The start of the pregnancy for a [date] entered on [basis]. */
    fun start(basis: PregnancyBasis, date: LocalDate): LocalDate = when (basis) {
        PregnancyBasis.LMP -> date.plusDays(14)
        PregnancyBasis.CONCEPTION -> date
        PregnancyBasis.DUE -> date.minusMonths(9)
    }
    /** The date shown again in the form for [basis]. A due date read back may differ by a day or two at a month's end: the start is what is kept. */
    fun entered(basis: PregnancyBasis, start: LocalDate): LocalDate = when (basis) {
        PregnancyBasis.LMP -> lastPeriod(start)
        PregnancyBasis.CONCEPTION -> start
        PregnancyBasis.DUE -> due(start)
    }
    fun due(start: LocalDate): LocalDate = start.plusMonths(9)
    fun lastPeriod(start: LocalDate): LocalDate = start.minusDays(14)

    /** Why [start] cannot be kept on [today], or null: a pregnancy starts today at the latest and ten months ago at the earliest. */
    fun startError(start: LocalDate, today: LocalDate): String? = when {
        start.isAfter(today) -> "Cette date place le début de la grossesse dans le futur."
        start.isBefore(today.minusMonths(10)) -> "Cette date place le début de la grossesse il y a plus de dix mois."
        else -> null
    }

    /** Completed weeks of amenorrhoea and remaining days on [day]; (0, 0) before the last period. */
    fun weeks(start: LocalDate, day: LocalDate): Pair<Int, Int> {
        val days = ChronoUnit.DAYS.between(lastPeriod(start), day).coerceAtLeast(0).toInt()
        return days / 7 to days % 7
    }
    /** « 22 SA + 1 j », « 22 SA ». */
    fun weeksText(start: LocalDate, day: LocalDate): String = weeks(start, day).let { (w, d) -> if (d == 0) "$w SA" else "$w SA + $d j" }

    /** The month of pregnancy on [day]: 1 to 9, 10 once the due date has passed, 1 before the start. */
    fun month(start: LocalDate, day: LocalDate): Int =
        if (day.isBefore(start)) 1 else (ChronoUnit.MONTHS.between(start, day).toInt() + 1).coerceIn(1, 10)
    fun trimester(start: LocalDate, day: LocalDate): Int = ((month(start, day).coerceAtMost(9) - 1) / 3) + 1
    private fun ordinal(n: Int) = if (n == 1) "1er" else "${n}e"
    /** « 5e mois », « Terme dépassé ». */
    fun monthText(start: LocalDate, day: LocalDate): String = month(start, day).let { if (it > 9) "Terme dépassé" else "${ordinal(it)} mois" }
    fun trimesterText(start: LocalDate, day: LocalDate): String = "${ordinal(trimester(start, day))} trimestre"

    /** How much of each trimester has passed on [day], each from 0 to 1: what the three-part bar shows. */
    fun progress(start: LocalDate, day: LocalDate): List<Float> = (0..2).map { t ->
        val from = start.plusMonths(3L * t); val to = start.plusMonths(3L * (t + 1))
        (ChronoUnit.DAYS.between(from, day).toFloat() / ChronoUnit.DAYS.between(from, to)).coerceIn(0f, 1f)
    }

    /** « dans 19 semaines », « dans 5 jours », « aujourd'hui », « dépassé de 3 jours ». */
    fun dueIn(start: LocalDate, day: LocalDate): String {
        val days = ChronoUnit.DAYS.between(day, due(start)).toInt()
        fun count(n: Int) = if (n >= 14) "${n / 7} semaines" else if (n == 1) "1 jour" else "$n jours"
        return when { days == 0 -> "aujourd'hui"; days > 0 -> "dans ${count(days)}"; else -> "dépassé de ${count(-days)}" }
    }

    // ---- Steps

    private fun monthSpan(start: LocalDate, from: Int, to: Int = from) = start.plusMonths(from - 1L) to start.plusMonths(to.toLong()).minusDays(1)
    private fun weekSpan(start: LocalDate, from: Int, to: Int) = lastPeriod(start).plusWeeks(from.toLong()) to lastPeriod(start).plusWeeks(to.toLong()).plusDays(6)

    /** The first and last day of a step. The steps after the birth are counted from [birth], or from the due date while it is not known. */
    fun window(code: String, start: LocalDate, birth: LocalDate? = null): Pair<LocalDate, LocalDate> {
        val after = birth ?: due(start)
        return when (code) {
            "consult-1", "declaration", "bilan-1" -> monthSpan(start, 1, 3)
            "echo-1" -> weekSpan(start, 11, 13)
            "epp" -> monthSpan(start, 1, 4)
            "consult-2" -> monthSpan(start, 4)
            "dentaire" -> monthSpan(start, 4, 9)
            "consult-3" -> monthSpan(start, 5)
            "echo-2" -> weekSpan(start, 20, 25)
            "consult-4", "bilan-6" -> monthSpan(start, 6)
            "consult-5" -> monthSpan(start, 7)
            "echo-3" -> weekSpan(start, 30, 35)
            "preparation" -> monthSpan(start, 7, 9)
            "consult-6", "anesthesie" -> monthSpan(start, 8)
            "consult-7" -> monthSpan(start, 9)
            "postnatal-entretien" -> after.plusWeeks(4) to after.plusWeeks(8)
            "postnatal-examen" -> after to after.plusWeeks(8)
            else -> throw IllegalArgumentException("Étape inconnue.")
        }
    }

    /**
     * The state of a step whose period is [from]..[to], on [today]. [linked] is the record its mark names, when it still
     * exists: an appointment to book, an appointment or a consultation (done once its day has passed), or any other
     * record (done as soon as it is linked).
     */
    fun state(from: LocalDate, to: LocalDate, mark: StepMark?, linked: Entry?, today: LocalDate, zone: ZoneId): StepState = when {
        mark?.state == SKIPPED -> StepState.SKIPPED
        mark?.state == DONE -> StepState.DONE
        linked != null && Appointments.toBook(linked) -> StepState.TO_BOOK
        linked != null && Appointments.isVisit(linked) && Appointments.upcoming(linked.date, today, zone) -> StepState.BOOKED
        linked != null -> StepState.DONE
        today.isBefore(from) -> StepState.UPCOMING
        today.isAfter(to) -> StepState.UNRECORDED
        else -> StepState.CURRENT
    }

    /** The record a mark names, among the active records of [profileId]: by id, or by the key it was imported under. */
    private fun resolve(snapshot: Snapshot, profileId: String, ref: String?): Entry? {
        val id = ref?.substringAfter('/')?.takeIf { it.isNotEmpty() } ?: return null
        val own = snapshot.entries.filter { it.profileId == profileId && it.active }
        return own.firstOrNull { it.id == id } ?: own.firstOrNull { it.sourceKey == ref }
    }

    /**
     * The steps of [entry] on [today], in the order of the follow-up. The two steps after the birth are left out once the
     * pregnancy is closed otherwise than by a birth.
     */
    fun views(snapshot: Snapshot, entry: Entry, today: LocalDate, zone: ZoneId): List<StepView> {
        val data = data(entry) ?: return emptyList()
        val marks = data.marks.associateBy { it.code }
        val birth = data.end?.takeIf { data.outcome == BIRTH }
        return steps.filter { it.group != StepGroup.AFTER || data.end == null || birth != null }.map { step ->
            val (from, to) = window(step.code, data.start, birth)
            val mark = marks[step.code]
            val linked = resolve(snapshot, entry.profileId, mark?.ref)
            val state = state(from, to, mark, linked, today, zone)
            val day = when (state) {
                StepState.DONE -> mark?.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: linked?.let { Appointments.day(it.date, zone) }
                StepState.BOOKED -> linked?.let { Appointments.day(it.date, zone) }
                else -> null
            }
            StepView(step, from, to, state, mark, linked, day)
        }
    }

    /** The step Accueil names: the nearest booked appointment, else the first step in its period, else the first to come; none once all are noted. */
    fun next(views: List<StepView>): StepView? =
        views.filter { it.state == StepState.BOOKED }.minByOrNull { it.day ?: LocalDate.MAX }
            ?: views.firstOrNull { it.state == StepState.TO_BOOK }
            ?: views.firstOrNull { it.state == StepState.CURRENT }
            ?: views.firstOrNull { it.state == StepState.UPCOMING }

    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH)
    private fun short(day: LocalDate, today: LocalDate) = day.format(if (day.year == today.year) dayMonth else dayMonthYear)

    /** The line under a step's name: « Faite le 3 nov. », « Rendez-vous le 8 déc. », « À prendre avant le 28 déc. », « Du 14 déc. au 13 janv. »… */
    fun stateText(view: StepView, today: LocalDate): String = when (view.state) {
        StepState.SKIPPED -> "Sans objet"
        StepState.DONE -> view.day?.let { "Faite le ${short(it, today)}" } ?: "Faite"
        StepState.BOOKED -> view.day?.let { "Rendez-vous le ${short(it, today)}" } ?: "Rendez-vous pris"
        StepState.TO_BOOK -> "À prendre avant le ${short(view.to, today)}"
        StepState.CURRENT -> "Jusqu'au ${short(view.to, today)}"
        StepState.UPCOMING -> "Du ${short(view.from, today)} au ${short(view.to, today)}"
        StepState.UNRECORDED -> "Non renseignée"
    }

    // ---- Stored form

    /** The text form of [marks] in [ClinicalInput.details]: one per line, « code|state|date|ref », empty marks dropped. */
    fun encode(marks: List<StepMark>): String = marks.filter { it.code in byCode && (it.state.isNotEmpty() || it.ref != null) }.distinctBy { it.code }
        .joinToString("\n") { listOf(it.code, it.state, it.date, it.ref.orEmpty()).joinToString("|") }

    fun decode(text: String): List<StepMark> = text.lines().mapNotNull { line ->
        val parts = line.trim().split("|")
        val code = parts.getOrNull(0).orEmpty().takeIf { CODE.matches(it) && it in byCode } ?: return@mapNotNull null
        val state = parts.getOrNull(1).orEmpty().takeIf { it == DONE || it == SKIPPED }.orEmpty()
        val date = parts.getOrNull(2).orEmpty().takeIf { d -> runCatching { LocalDate.parse(d) }.isSuccess }.orEmpty()
        val ref = parts.getOrNull(3).orEmpty().takeIf { REF.matches(it) }
        StepMark(code, state, date, ref).takeIf { it.state.isNotEmpty() || it.ref != null }
    }.distinctBy { it.code }

    /** [marks] with the mark of [mark]'s step replaced; an empty mark removes it. */
    fun with(marks: List<StepMark>, mark: StepMark): List<StepMark> =
        marks.filterNot { it.code == mark.code } + listOfNotNull(mark.takeIf { it.state.isNotEmpty() || it.ref != null })

    /** The extension written into a Condition for the pregnancy details of an input; null when it has none. */
    /**
     * [resource] with each step's reference naming its record's current type (a PDF report linked to a step becomes a
     * « DiagnosticReport » once results are entered, and keeps its id), [byId] holding this vault's records: what an export
     * writes, as [Appointments.withCurrentRefs] does for an appointment's list. Unchanged when all are current.
     */
    internal fun withCurrentRefs(resource: JsonObject, byId: Map<String, Entry>): JsonObject {
        if (resource.text("resourceType") != "Condition") return resource
        var changed = false
        val extensions = resource.array("extension").map { ext ->
            val o = ext as? JsonObject
            if (o == null || o.text("url") != EXTENSION) return@map ext
            JsonObject(o + ("extension" to JsonArray(o.array("extension").map { step ->
                val s = step as? JsonObject
                if (s == null || s.text("url") != "step") return@map step
                JsonObject(s + ("extension" to JsonArray(s.array("extension").map { part ->
                    val p = part as? JsonObject
                    val ref = p?.takeIf { it.text("url") == "entry" }?.obj("valueReference")?.text("reference")
                    val current = ref?.let { byId[it.substringAfterLast('/')] }?.let(Appointments::refOf)
                    if (p == null || ref == null || current == null || current == ref) part
                    else { changed = true; JsonObject(p + ("valueReference" to buildJsonObject { put("reference", current) })) }
                })))
            })))
        }
        return if (changed) JsonObject(resource + ("extension" to JsonArray(extensions))) else resource
    }

    internal fun extension(start: String, basis: String, babies: String, steps: String, outcome: String): JsonObject? {
        if (start.isBlank()) return null
        val day = runCatching { LocalDate.parse(start.trim()) }.getOrNull() ?: throw IllegalArgumentException("Début de grossesse : date invalide.")
        val count = babies.trim().ifEmpty { "1" }.toIntOrNull()?.takeIf { it in 1..9 } ?: throw IllegalArgumentException("Nombre de bébés invalide.")
        val base = PregnancyBasis.entries.firstOrNull { it.code == basis.trim() } ?: PregnancyBasis.LMP
        return buildJsonObject {
            put("url", EXTENSION)
            putJsonArray("extension") {
                add(buildJsonObject { put("url", "start"); put("valueDate", day.toString()) })
                add(buildJsonObject { put("url", "basis"); put("valueCode", base.code) })
                add(buildJsonObject { put("url", "babies"); put("valueInteger", count) })
                if (outcome.trim() == BIRTH) add(buildJsonObject { put("url", "outcome"); put("valueCode", BIRTH) })
                decode(steps).forEach { mark ->
                    add(buildJsonObject {
                        put("url", "step")
                        putJsonArray("extension") {
                            add(buildJsonObject { put("url", "code"); put("valueCode", mark.code) })
                            if (mark.state.isNotEmpty()) add(buildJsonObject { put("url", "state"); put("valueCode", mark.state) })
                            if (mark.date.isNotEmpty()) add(buildJsonObject { put("url", "date"); put("valueDate", mark.date) })
                            mark.ref?.let { r -> add(buildJsonObject { put("url", "entry"); putJsonObject("valueReference") { put("reference", r) } }) }
                        }
                    })
                }
            }
        }
    }

    /** The pregnancy details written in a Condition, under their [ClinicalInput.details] keys; empty when it has none. */
    internal fun details(resource: JsonObject): Map<String, String> {
        val ext = resource.array("extension").mapNotNull { it as? JsonObject }.firstOrNull { it.text("url") == EXTENSION } ?: return emptyMap()
        val parts = ext.array("extension").mapNotNull { it as? JsonObject }
        fun part(url: String) = parts.firstOrNull { it.text("url") == url }
        val start = part("start")?.text("valueDate").orEmpty()
        if (runCatching { LocalDate.parse(start) }.isFailure) return emptyMap()
        val marks = parts.filter { it.text("url") == "step" }.map { step ->
            val sub = step.array("extension").mapNotNull { it as? JsonObject }
            fun value(url: String, key: String) = sub.firstOrNull { it.text("url") == url }?.text(key).orEmpty()
            StepMark(value("code", "valueCode"), value("state", "valueCode"), value("date", "valueDate"),
                sub.firstOrNull { it.text("url") == "entry" }?.obj("valueReference")?.text("reference")?.takeIf { it.isNotBlank() })
        }
        return mapOf(
            START to start, BASIS to (part("basis")?.text("valueCode").orEmpty().ifEmpty { PregnancyBasis.LMP.code }),
            BABIES to (part("babies")?.get("valueInteger")?.jsonPrimitive?.intOrNull ?: 1).toString(),
            // Written by this app or not, the marks go through the same reading as the form's text.
            STEPS to encode(decode(marks.joinToString("\n") { listOf(it.code, it.state, it.date, it.ref.orEmpty()).joinToString("|") })),
            OUTCOME to part("outcome")?.text("valueCode").orEmpty(),
        )
    }

    /** What [entry] holds as a followed pregnancy; null for anything else, a plain « Grossesse » antecedent included. */
    fun data(entry: Entry): PregnancyData? {
        if (entry.category != Category.CONDITION || entry.resource.text("resourceType") != "Condition") return null
        val d = details(entry.resource)
        val start = d[START]?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val end = entry.resource.text("abatementDateTime").take(10).let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return PregnancyData(start, PregnancyBasis.entries.firstOrNull { it.code == d[BASIS] } ?: PregnancyBasis.LMP,
            d[BABIES]?.toIntOrNull() ?: 1, decode(d[STEPS].orEmpty()), d[OUTCOME].orEmpty(), end)
    }

    /** Whether [entry] is a followed pregnancy still going on. */
    fun ongoing(entry: Entry): Boolean = entry.active && data(entry) != null &&
        (entry.resource.obj("clinicalStatus").array("coding").firstOrNull() as? JsonObject)?.text("code") == "active"

    /** The ongoing pregnancy of [profileId], if any. */
    fun current(snapshot: Snapshot, profileId: String): Entry? = snapshot.entries.firstOrNull { it.profileId == profileId && ongoing(it) }

    /** Whether a pregnancy can be added to [profile]: a person, not registered as male, without one going on. */
    fun offered(snapshot: Snapshot, profile: Profile): Boolean = !profile.animal && profile.gender != "male" && current(snapshot, profile.id) == null

    /** What the health summary says beside « Grossesse »: « En cours · terme prévu le 14 avr. 2027 (22 SA + 1 j au 2 déc. 2026) ». */
    fun summaryDetail(entry: Entry, today: LocalDate): String? {
        val data = data(entry)?.takeIf { ongoing(entry) } ?: return null
        return "En cours · terme prévu le ${due(data.start).format(dayMonthYear)} (${weeksText(data.start, today)} au ${today.format(dayMonthYear)})"
    }
    /** The same in one line: « Grossesse en cours · terme prévu le 14 avr. 2027 (22 SA + 1 j au 2 déc. 2026) ». */
    fun summaryLine(entry: Entry, today: LocalDate): String? = summaryDetail(entry, today)?.let { "Grossesse e" + it.drop(1) }

    /** The input that creates a followed pregnancy, or revises [prior], from its form. */
    fun input(start: LocalDate, basis: PregnancyBasis, babies: Int, practitioner: String, notes: String, prior: Entry? = null): ClinicalInput = ClinicalInput(
        Category.CONDITION, prior?.title ?: "Grossesse", start.toString(), notes.trim(), practitioner.trim(),
        details = (prior?.let { Clinical.details(it) } ?: mapOf("conditionKind" to KIND, "clinicalStatus" to "active")) +
            mapOf(START to start.toString(), BASIS to basis.code, BABIES to babies.toString()),
    )

    /** Whether [input] is a followed pregnancy (and not a plain antecedent of that nature). */
    fun isInput(input: ClinicalInput): Boolean = input.category == Category.CONDITION && input.details["conditionKind"] == KIND && !input.details[START].isNullOrBlank()

    /** The details of [entry] with [changes] applied, to save as a revision. */
    fun revised(entry: Entry, changes: Map<String, String>, notes: String = entry.notes): ClinicalInput =
        ClinicalInput(Category.CONDITION, entry.title, entry.date, notes, entry.practitioner, details = Clinical.details(entry) + changes)

    /** [entry] with the mark of one step replaced (an empty mark clears it), to save as a revision. */
    fun withMark(entry: Entry, mark: StepMark): ClinicalInput = revised(entry, mapOf(STEPS to encode(with(data(entry)?.marks.orEmpty(), mark))))

    /** [entry] closed on [end]: it becomes a past antecedent that keeps its steps. [birth] keeps the steps after the birth, counted from [end]. */
    fun closed(entry: Entry, end: LocalDate, birth: Boolean, notes: String): ClinicalInput =
        revised(entry, mapOf("clinicalStatus" to "resolved", "endDate" to end.toString(), OUTCOME to if (birth) BIRTH else ""), notes.trim())

    /** Why a pregnancy started on [start] cannot end on [end], or null. */
    fun endError(start: LocalDate, end: LocalDate, today: LocalDate): String? = when {
        end.isBefore(start) -> "La date de fin précède le début de la grossesse."
        end.isAfter(today) -> "La date de fin est dans le futur."
        else -> null
    }

    /** One followed pregnancy at most goes on per profile, and never on an animal's. */
    fun validate(snapshot: Snapshot) {
        val going = snapshot.entries.filter { ongoing(it) }
        require(going.groupBy { it.profileId }.all { it.value.size == 1 }) { "Une grossesse est déjà en cours pour ce profil." }
        require(going.none { snapshot.isAnimal(it.profileId) }) { "Le suivi de grossesse ne concerne pas le carnet d'un animal." }
    }
}
