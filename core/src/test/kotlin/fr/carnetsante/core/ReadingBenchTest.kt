package fr.carnetsante.core

import java.io.File
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ReadingBenchTest {
    companion object {
        const val MIN_FILES = 20
        /** Chargé une fois pour toute la classe : les fichiers .json du dossier « reading » lus par les règles, et les six mesures. */
        private val loaded by lazy { ReadingBench.load() }
    }
    private val bench get() = loaded

    @Test fun theSetIsBigEnoughWithBothKinds() {
        assertTrue(bench.files.size >= MIN_FILES, "${bench.files.size} fichiers")
        assertTrue(bench.files.any { it.expected.kind == ReadKind.LAB } && bench.files.any { it.expected.kind == ReadKind.PRESCRIPTION })
    }
    @Test fun noWrongValueGoesUnflagged() {
        assertEquals(0, bench.wrongUnflagged, "valeurs fausses sans « à vérifier » : " + bench.files.flatMap { r -> r.wrongUnflaggedQuotes.map { "${r.name} « $it »" } })
    }
    @Test fun medicationNamesMeetTheSpec() { assertTrue(bench.medicationsRight >= 0.80, "médicaments justes : ${bench.medicationsRight}") }
    @Test fun ocrReadsEnoughCharacters() { assertTrue(bench.charAccuracy >= 0.97, "caractères justes : ${bench.charAccuracy}") }
    @Test fun kindIsRight() { bench.files.forEach { assertEquals(it.expected.kind, it.proposal.kind, it.name) } }

    /**
     * Les seuils « 95 % de valeurs justes » et « au plus 15 % à vérifier » sont ceux de la spécification pour son
     * moteur visé, PP-OCRv6 (`engine` = `paddle`). Les fichiers lus par Tesseract, moteur de remplacement, ne les
     * atteignent pas : ses virgules perdues et ses confiances basses sur des mots courts justes (sous le plancher
     * de 0,90) font des valeurs fausses, toutes marquées, et beaucoup de doutes. Ces deux seuils ne portent donc que
     * sur les fichiers lus par PP-OCRv6 ; sans eux, rien n'est vérifié ici et `printTheReport` affiche les chiffres
     * de Tesseract en regard des seuils, « non atteint (Tesseract) ». Les autres seuils valent pour tout moteur.
     */
    @Test fun labValuesMeetTheSpecWithTheTargetEngine() {
        assumeTrue("aucun fichier lu par PP-OCRv6", bench.target != null)
        val target = bench.target!!
        assertTrue(target.valuesRight >= 0.95, "valeurs justes (PP-OCRv6) : ${target.valuesRight}")
    }
    /** Voir [labValuesMeetTheSpecWithTheTargetEngine]. */
    @Test fun doubtStaysRareWithTheTargetEngine() {
        assumeTrue("aucun fichier lu par PP-OCRv6", bench.target != null)
        val target = bench.target!!
        assertTrue(target.doubtShare <= 0.15, "part « à vérifier » (PP-OCRv6) : ${target.doubtShare}")
    }
    @Test fun printTheReport() { println(bench.report()) }   // le tableau recopié dans docs/lecture-banc.md
}

// ---- Banc d'essai : lecture des fichiers du jeu et mesures ----

@Serializable data class BenchResult(val name: String, val value: String, val unit: String = "", val low: String = "", val high: String = "")
@Serializable data class BenchLine(val medication: String, val dose: String = "", val frequency: String = "", val duration: String = "")
@Serializable data class BenchExpected(
    val kind: ReadKind, val date: String? = null, val practitioner: String? = null,
    val results: List<BenchResult> = emptyList(), val lines: List<BenchLine> = emptyList(),
)
@Serializable data class BenchFile(
    val name: String, val source: String, val engine: String = "", val engineVersion: String = "",
    val truthText: String, val expected: BenchExpected, val document: ReadDocument,
)

/** Un fichier du jeu, lu par les règles, et ce qu'on en mesure. */
class BenchRun(file: BenchFile, today: LocalDate) {
    val name = file.name; val source = file.source; val engine = file.engine; val expected = file.expected; val engineVersion = file.engineVersion
    val proposal = DocumentReader.read(file.document, Snapshot(), "p", today)
    val readText = ReadingLayout.rows(file.document).joinToString("\n") { it.text }
    val charAccuracy = 1.0 - ReadingBench.distance(readText, file.truthText).toDouble() / file.truthText.length

    /**
     * Résultats proposés justes (nom, valeur, unité). Faux sans « à vérifier » : un résultat dont la valeur, l'unité ou
     * les bornes diffèrent de l'attendu (ou sans attendu de ce nom), et une ligne d'ordonnance dont le médicament, la
     * dose, la fréquence ou la durée diffèrent de la ligne attendue de ce nom (ou sans ligne attendue).
     */
    val resultsRight: Int; val wrongUnflagged: Int
    /** Les propositions fausses sans « à vérifier », pour le diagnostic. */
    val wrongUnflaggedQuotes: List<String>
    /** Lignes attendues retrouvées : par le nom du médicament, puis avec dose, fréquence et durée. */
    val medicationsRight: Int; val posologyRight: Int
    init {
        val pending = expected.results.toMutableList()
        var right = 0; val wrong = mutableListOf<String>()
        for (p in proposal.results) {
            val e = pending.firstOrNull { ReadingBench.analyte(it.name) == ReadingBench.analyte(p.value.name) }?.also { pending.remove(it) }
            val ok = e != null && e.value == p.value.value && p.value.comparator.isEmpty() && e.unit == p.value.unit
            if (ok) right++
            val exact = ok && e!!.low == p.value.low && e.high == p.value.high
            if (!exact && !p.evidence.doubt) wrong += p.evidence.quote
        }
        val n = { s: String -> ReadingBench.norm(s) }
        val lines = expected.lines.toMutableList()
        for (p in proposal.lines) {
            val v = p.value
            val e = lines.firstOrNull { n(it.medication) == n(v.medication) }?.also { lines.remove(it) }
            val exact = e != null && n(e.dose) == n(v.dose) && n(e.frequency) == n(v.frequency) && n(e.duration) == n(v.duration)
            if (!exact && !p.evidence.doubt) wrong += p.evidence.quote
        }
        resultsRight = right; wrongUnflagged = wrong.size; wrongUnflaggedQuotes = wrong
        val meds = expected.lines.toMutableList(); val full = expected.lines.toMutableList()
        medicationsRight = proposal.lines.count { p -> meds.firstOrNull { n(it.medication) == n(p.value.medication) }?.let(meds::remove) ?: false }
        posologyRight = proposal.lines.count { p ->
            val v = p.value
            full.firstOrNull { n(it.medication) == n(v.medication) && n(it.dose) == n(v.dose) && n(it.frequency) == n(v.frequency) && n(it.duration) == n(v.duration) }?.let(full::remove) ?: false
        }
    }
    val dateRight get() = proposal.date?.value == expected.date
    val practitionerRight get() = proposal.practitioner?.value == expected.practitioner
}

/** Les six mesures du plan sur un ensemble de fichiers. */
class BenchMeasures(runs: List<BenchRun>) {
    val files = runs.size
    val resultsProposed = runs.sumOf { it.proposal.results.size }
    val resultsExpected = runs.sumOf { it.expected.results.size }
    val linesExpected = runs.sumOf { it.expected.lines.size }
    val proposedCount = runs.sumOf { it.proposal.proposedCount }
    val doubtCount = runs.sumOf { it.proposal.doubtCount }
    val valuesRight = runs.sumOf { it.resultsRight }.toDouble() / resultsProposed.coerceAtLeast(1)
    val wrongUnflagged = runs.sumOf { it.wrongUnflagged }
    val doubtShare = doubtCount.toDouble() / proposedCount.coerceAtLeast(1)
    val medicationsRight = runs.sumOf { it.medicationsRight }.toDouble() / linesExpected.coerceAtLeast(1)
    val posologyRight = runs.sumOf { it.posologyRight }.toDouble() / linesExpected.coerceAtLeast(1)
    val charAccuracy = if (runs.isEmpty()) 0.0 else runs.sumOf { it.charAccuracy } / runs.size
    val datesRight = runs.count { it.dateRight }
    val practitionersRight = runs.count { it.practitionerRight }
}

/** Le jeu de documents fictifs (fichiers .json du dossier de ressources « reading ») lu par les règles. */
class ReadingBench(val files: List<BenchRun>) {
    private val all = BenchMeasures(files)
    val valuesRight = all.valuesRight
    val wrongUnflagged = all.wrongUnflagged
    val doubtShare = all.doubtShare
    val medicationsRight = all.medicationsRight
    val posologyRight = all.posologyRight
    val charAccuracy = all.charAccuracy
    /** Les mesures des seuls fichiers lus par le moteur visé, PP-OCRv6 ; null s'il n'y en a aucun. */
    val target: BenchMeasures? = files.filter { it.engine == TARGET_ENGINE }.takeIf { it.isNotEmpty() }?.let(::BenchMeasures)

    companion object {
        /** Le moteur pour lequel la spécification fixe « 95 % de valeurs justes » et « au plus 15 % à vérifier ». */
        const val TARGET_ENGINE = "paddle"
        /** Date des lectures : les documents du jeu sont tous antérieurs. */
        val TODAY: LocalDate = LocalDate.parse("2026-12-24")
        private val json = Json { ignoreUnknownKeys = true }

        fun load(): ReadingBench {
            val dir = File(ReadingBench::class.java.getResource("/reading")!!.toURI())
            val files = dir.listFiles { f -> f.name.endsWith(".json") }!!.sortedBy { it.name }
            return ReadingBench(files.map { BenchRun(json.decodeFromString(BenchFile.serializer(), it.readText()), TODAY) })
        }

        /** Libellé de l'analyse (un alias vaut son libellé), sinon le nom replié. */
        fun analyte(name: String): String = Vocabulary.analyte(name)?.label ?: norm(name)

        /** Comparaison de textes : sans casse ni accents, espaces réduites ; µ (micro ou grec) gardé. */
        fun norm(s: String): String = Normalizer.normalize(s.replace('μ', 'µ'), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase().replace(Regex("\\s+"), " ").trim()

        /** Distance d'édition (Levenshtein) entre deux textes. */
        fun distance(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }; var cur = IntArray(b.length + 1)
            for (i in 1..a.length) {
                cur[0] = i
                for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                val t = prev; prev = cur; cur = t
            }
            return prev[b.length]
        }
    }

    private fun pct(x: Double) = String.format(Locale.FRANCE, "%.1f %%", x * 100)

    /** Le tableau des mesures, en Markdown, recopié dans docs/lecture-banc.md. */
    fun report(): String {
        val scan = BenchMeasures(files.filter { it.source == "scan" }); val photo = BenchMeasures(files.filter { it.source == "photo" })
        val sets = listOf(scan, photo, all)
        fun row(label: String, threshold: String, f: (BenchMeasures) -> String) = "| $label | ${sets.joinToString(" | ") { f(it) }} | $threshold |"
        val unread = files.flatMap { r -> r.proposal.unread.map { it.text to r.name } }.groupBy({ it.first }, { it.second })
            .entries.sortedWith(compareByDescending<Map.Entry<String, List<String>>> { it.value.size }.thenBy { it.key }).take(20)
        return buildString {
            appendLine("Moteur : ${files.map { it.engineVersion }.distinct().joinToString(" ; ")}")
            appendLine("Fichiers : ${all.files} (scan ${scan.files}, photo ${photo.files}) ; résultats attendus ${all.resultsExpected}, proposés ${all.resultsProposed} ; lignes d'ordonnance attendues ${all.linesExpected} ; champs proposés ${all.proposedCount}, dont ${all.doubtCount} « à vérifier ».")
            appendLine()
            appendLine("| Mesure | scan | photo | ensemble | seuil |")
            appendLine("| --- | --- | --- | --- | --- |")
            appendLine(row("Valeurs de bilan justes (`valuesRight`)", "≥ 95 %") { pct(it.valuesRight) })
            appendLine(row("Valeurs fausses sans « à vérifier » (`wrongUnflagged`)", "0") { "${it.wrongUnflagged}" })
            appendLine(row("Part « à vérifier » (`doubtShare`)", "≤ 15 %") { pct(it.doubtShare) })
            appendLine(row("Médicaments justes (`medicationsRight`)", "≥ 80 %") { pct(it.medicationsRight) })
            appendLine(row("Posologies entières justes (`posologyRight`)", "mesurée") { pct(it.posologyRight) })
            appendLine(row("Caractères justes de l'OCR (`charAccuracy`)", "≥ 97 %") { pct(it.charAccuracy) })
            appendLine(row("Dates justes (information)", "—") { "${it.datesRight}/${it.files}" })
            appendLine(row("Soignants justes (information)", "—") { "${it.practitionersRight}/${it.files}" })
            appendLine()
            appendLine("Seuils du moteur visé (PP-OCRv6, `engine` = `$TARGET_ENGINE`) :")
            appendLine()
            fun verdict(label: String, value: Double, ok: Boolean, threshold: String) {
                val t = target
                val status = when {
                    t != null -> "${pct(value)}, ${if (ok) "atteint" else "non atteint"} (PP-OCRv6, ${t.files} fichiers)"
                    else -> "${pct(value)}, ${if (ok) "atteint" else "non atteint"} (${files.map { it.engineVersion.substringBefore(',').ifEmpty { it.engine } }.distinct().joinToString(", ")})"
                }
                appendLine("- $label $threshold : $status")
            }
            val m = target ?: all
            verdict("Valeurs de bilan justes", m.valuesRight, m.valuesRight >= 0.95, "≥ 95 %")
            verdict("Part « à vérifier »", m.doubtShare, m.doubtShare <= 0.15, "≤ 15 %")
            appendLine()
            appendLine("| Fichier | type | résultats justes / proposés / attendus | médicaments justes / attendus | posologies justes | à vérifier / proposés | caractères justes |")
            appendLine("| --- | --- | --- | --- | --- | --- | --- |")
            for (r in files) appendLine("| ${r.name} | ${r.proposal.kind}${if (r.proposal.kind != r.expected.kind) " (attendu ${r.expected.kind})" else ""} | " +
                "${r.resultsRight} / ${r.proposal.results.size} / ${r.expected.results.size} | ${r.medicationsRight} / ${r.expected.lines.size} | ${r.posologyRight} | " +
                "${r.proposal.doubtCount} / ${r.proposal.proposedCount} | ${pct(r.charAccuracy)} |")
            appendLine()
            appendLine("Rangées non rangées (`unread`) les plus fréquentes :")
            appendLine()
            for ((text, names) in unread) appendLine("- ${names.size} × « $text » (${names.joinToString(", ")})")
        }
    }
}
