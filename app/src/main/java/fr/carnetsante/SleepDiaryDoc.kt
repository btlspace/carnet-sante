package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.Dates
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Colours of the sleep agenda (ARGB): the PDF and the Sommeil screen draw the same figure, each with its own. */
data class AgendaPalette(val ink: Int, val muted: Int, val rule: Int, val bed: Int, val sleep: Int, val warn: Int, val warnSoft: Int, val measured: Int)

/**
 * The sleep diary PDF for a sleep consultation (mockup « Carnet du sommeil (PDF) »): the averages noted and measured
 * side by side, the agenda with one line per night, then the hours night by night and the notes. Pure: unit tested on
 * the JVM; the agenda is also drawn on the Sommeil screen.
 */
object SleepDiaryDoc {
    private val numeric = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val weekDay = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.FRENCH)
    val pdfPalette = AgendaPalette(PdfStyle.INK, PdfStyle.MUTED, PdfStyle.RULE, 0xFFD6EEE7.toInt(), PdfStyle.ACCENT, PdfStyle.WARN, 0xFFFCEBE1.toInt(), PdfStyle.INK)
    /** Nights drawn in one figure: more would not fit on a page. */
    private const val NIGHTS_PER_FIGURE = 31
    /** Longest period of one export, in nights. */
    const val MAX_NIGHTS = 366L
    private const val ROW = 19f
    private const val AXIS = 14f
    private const val LEGEND = 16f
    private const val COLUMNS = 118f

    /** "lun. 23/11": the wake-up date of a night in a table or beside its line of the agenda. */
    fun dayLabel(day: LocalDate): String = day.format(weekDay)
    private fun decimal(x: Double): String = String.format(Locale.FRENCH, "%.1f", x)
    private fun clock(minute: Int?): String = minute?.let(Sleep::clock) ?: "–"
    private fun minutes(x: Long?): String = x?.let(Sleep::duration) ?: "–"
    private fun days(n: Int): String = if (n > 1) "$n jours" else "$n jour"

    /** "03:10 (30 min), 05:40": the awakenings of a night, each with its length when its end was noted. */
    fun awakenings(diary: SleepDiary, zone: ZoneId): String = diary.awakenings.joinToString(", ") { a ->
        Sleep.clock(a.start, zone) + (if (a.end != null) " (${Sleep.duration(a.minutes)})" else "")
    }
    /** "14:00–14:30, sieste 16:00–16:45": the sleepiness and naps of the day, in the order of the clock. */
    fun daytime(diary: SleepDiary, zone: ZoneId): String = (diary.sleepiness.map { it to false } + diary.naps.map { it to true }).sortedBy { it.first.start }
        .joinToString(", ") { (s, nap) -> (if (nap) "sieste " else "") + Sleep.clock(s.start, zone) + (s.end?.let { "–" + Sleep.clock(it, zone) }.orEmpty()) }

    /** The hours of one night as label and value, for its page in the app: only what was noted, then what follows from it. */
    fun facts(diary: SleepDiary, zone: ZoneId): List<Pair<String, String>> = listOfNotNull(
        diary.bed?.let { "Coucher" to Sleep.clock(it, zone) }, diary.lightsOff?.let { "Extinction des lumières" to Sleep.clock(it, zone) },
        diary.onset?.let { "Endormissement" to Sleep.clock(it, zone) },
        if (diary.awakenings.isNotEmpty()) "Réveils dans la nuit" to awakenings(diary, zone) else null,
        diary.wake?.let { "Réveil" to Sleep.clock(it, zone) }, diary.rise?.let { "Lever" to Sleep.clock(it, zone) },
        diary.inBedMinutes?.let { "Temps au lit" to Sleep.duration(it) }, diary.latencyMinutes?.let { "Délai d'endormissement" to Sleep.duration(it) },
        diary.asleepMinutes?.let { "Sommeil estimé" to Sleep.duration(it) },
        if (diary.sleepiness.isNotEmpty() || diary.naps.isNotEmpty()) "Dans la journée" to daytime(diary, zone).replaceFirstChar { it.uppercase() } else null,
    )

    /** "Au lit 8 h 10 · endormissement en 20 min · sommeil estimé 6 h 35", with what can be worked out; empty when nothing can. */
    fun summary(diary: SleepDiary): String = listOfNotNull(diary.inBedMinutes?.let { "Au lit ${Sleep.duration(it)}" },
        diary.latencyMinutes?.let { "endormissement en ${Sleep.duration(it)}" }, diary.asleepMinutes?.let { "sommeil estimé ${Sleep.duration(it)}" }).joinToString(" · ")

    fun blocks(state: Snapshot, profileId: String, from: LocalDate, to: LocalDate, zone: ZoneId, today: LocalDate): List<PdfBlock> {
        val profile = state.profiles.single { it.id == profileId }
        val nights = SleepDiaryReport.nights(state, profileId, from, to, zone)
        val a = SleepDiaryReport.averages(nights, zone)
        val identity = listOfNotNull(
            Dates.parseDay(profile.birthDate)?.let { birth -> listOf("Né(e) le ${birth.format(numeric)}", Dates.age(profile.birthDate, today)).filter { it.isNotBlank() }.joinToString(" · ") },
            "Du ${from.format(numeric)} au ${to.format(numeric)} · ${nights.size} ${if (nights.size > 1) "nuits" else "nuit"}")
        val out = mutableListOf<PdfBlock>(PdfBlock.Header("Carnet du sommeil", profile.name, identity, "Édité le ${today.format(numeric)}"))
        if (a.noted == 0 && a.measured == 0 && nights.none { it.quality != null || it.notes.isNotEmpty() }) {
            out += PdfBlock.Text("Aucune nuit notée ni mesurée sur cette période.", muted = true)
            return out
        }
        out += PdfBlock.Heading("En moyenne")
        out += PdfBlock.Table(
            listOf(PdfColumn("", 32f), PdfColumn("Noté dans le carnet · ${a.noted} ${if (a.noted > 1) "nuits" else "nuit"} sur ${a.nights}", 38f),
                PdfColumn("Mesuré par le téléphone · ${a.measured} ${if (a.measured > 1) "nuits" else "nuit"}", 30f)),
            listOf(
                listOf("Coucher", clock(a.bed), "–"), listOf("Extinction des lumières", clock(a.lightsOff), "–"),
                listOf("Endormissement", clock(a.onset), clock(a.measuredOnset)), listOf("Réveil", clock(a.wake), clock(a.measuredWake)), listOf("Lever", clock(a.rise), "–"),
                listOf("Délai d'endormissement", minutes(a.latency), "–"), listOf("Temps au lit", minutes(a.inBed), "–"),
                listOf("Temps de sommeil", minutes(a.asleep), minutes(a.measuredAsleep)), listOf("Efficacité du sommeil", a.efficiency?.let { "$it %" } ?: "–", "–"),
                listOf("Réveils dans la nuit", a.awakenings?.let { n -> "${decimal(n)} par nuit" + (a.awake?.takeIf { it > 0 }?.let { " · ${Sleep.duration(it)} d'éveil" }.orEmpty()) } ?: "–",
                    a.measuredAwake?.let { "${Sleep.duration(it)} d'éveil" } ?: "–"),
                listOf("Qualité ressentie", a.quality?.let { "${decimal(it)} / 5" } ?: "–", "–"),
                listOf("Dans la journée", if (a.noted == 0) "–" else "somnolence ${days(a.sleepyDays)} sur ${a.noted} · sieste ${days(a.napDays)}", "–"),
            ))
        out += PdfBlock.Heading("Agenda du sommeil")
        out += PdfBlock.Text("Une ligne par nuit, de 20 h la veille à 20 h le jour du réveil.", muted = true)
        nights.chunked(NIGHTS_PER_FIGURE).forEach { chunk ->
            out += PdfBlock.Figure(LEGEND + AXIS + ROW * chunk.size + 4f) { f ->
                drawLegend(f, pdfPalette)
                drawAgenda(f, chunk, zone, pdfPalette, top = LEGEND, labelWidth = 58f, rowHeight = ROW, size = 8f, lanes = 6f to 2.5f, columns = true)
            }
        }
        val detailed = nights.filter { it.diary != null || it.measured != null || it.quality != null }
        out += PdfBlock.Heading("Nuit par nuit")
        out += PdfBlock.Table(
            listOf(PdfColumn("Réveil le", 15f), PdfColumn("Coucher", 10f), PdfColumn("Lumières éteintes", 11f), PdfColumn("Endormi", 10f), PdfColumn("Réveils dans la nuit", 21f),
                PdfColumn("Réveil", 9f), PdfColumn("Lever", 9f), PdfColumn("Sommeil noté", 10f, end = true), PdfColumn("Sommeil mesuré", 11f, end = true), PdfColumn("Qualité", 9f, end = true)),
            detailed.map { n ->
                val d = n.diary
                fun at(i: Instant?) = i?.let { Sleep.clock(it, zone) } ?: "–"
                listOf(dayLabel(n.wakeDate), at(d?.bed), at(d?.lightsOff), at(d?.onset), d?.let { if (it.awakenings.isEmpty()) (if (it.onset != null && it.wake != null) "aucun" else "–") else awakenings(it, zone) } ?: "–",
                    at(d?.wake), at(d?.rise), minutes(d?.asleepMinutes), minutes(n.measured?.asleepMinutes), n.quality?.let { "$it/5" } ?: "–")
            })
        val remarks = nights.mapNotNull { n ->
            val day = n.diary?.let { daytime(it, zone) }.orEmpty()
            if (day.isEmpty() && n.notes.isEmpty()) null else listOf(dayLabel(n.wakeDate), day.ifEmpty { "–" }, n.notes.ifEmpty { "–" })
        }
        if (remarks.isNotEmpty()) {
            out += PdfBlock.Heading("Journée et notes")
            out += PdfBlock.Table(listOf(PdfColumn("Réveil le", 15f), PdfColumn("Somnolence et siestes", 35f), PdfColumn("Notes", 50f)), remarks)
        }
        val sources = nights.flatMap { it.measured?.sources.orEmpty() }.distinct()
        out += PdfBlock.Space
        out += PdfBlock.Note("Les heures notées sont déclarées par la personne, de mémoire." +
            (if (sources.isEmpty()) "" else " Le sommeil mesuré vient de Health Connect (${sources.joinToString(", ")}) et dépend de l'appareil.") +
            " Sommeil noté : de l'endormissement au réveil, moins les réveils dans la nuit. Efficacité : temps de sommeil divisé par le temps au lit.")
        return out
    }

    /** The key of the agenda on one line, at the top of a figure of the PDF. */
    private fun drawLegend(f: PdfFigure, p: AgendaPalette) {
        var x = 0f
        fun item(width: Float, text: String, swatch: (Float) -> Unit) { swatch(x); f.text(text, x + 20f, 8f, 8f, p.muted); x += width }
        item(54f, "Au lit") { f.rect(it, 2f, 16f, 6f, p.bed, 1.5f) }
        item(110f, "Sommeil ou sieste notés") { f.rect(it, 2f, 16f, 6f, p.sleep, 1.5f) }
        item(104f, "Extinction des lumières") { f.line(it + 8f, 0f, it + 8f, 10f, p.ink, 1f) }
        item(72f, "Somnolence") { f.rect(it, 2f, 16f, 6f, p.warn, 1.5f); f.rect(it + 0.75f, 2.75f, 14.5f, 4.5f, p.warnSoft, 1f) }
        item(150f, "Sommeil mesuré par le téléphone") { f.rect(it, 3.75f, 16f, 2.5f, p.measured) }
    }

    /**
     * The agenda: under an axis of 24 hours from 20:00 the evening before, one line per night. The upper lane shows what
     * was noted (time in bed, sleep cut by the awakenings, lights off as a tick, sleepiness and naps of the day), the lower
     * lane the sleep measured by the phone. With [columns], the time asleep noted and measured and the quality close each line.
     */
    fun drawAgenda(f: PdfFigure, nights: List<DiaryNight>, zone: ZoneId, p: AgendaPalette, top: Float, labelWidth: Float, rowHeight: Float, size: Float,
                   lanes: Pair<Float, Float>, columns: Boolean, label: (LocalDate) -> String = ::dayLabel) {
        val chart = f.width - labelWidth - (if (columns) COLUMNS else 0f)
        val right = labelWidth + chart
        val bottom = top + AXIS + rowHeight * nights.size
        for (hour in 0..24 step 2) {
            val x = labelWidth + chart * hour / 24f
            f.line(x, top + AXIS - 3f, x, bottom, p.rule, if (hour % 6 == 2) 1f else 0.5f)
            if (hour % 4 == 0) f.text("${(20 + hour) % 24} h", x, top + size, size, p.muted, align = if (hour == 24 && !columns) PdfAlign.END else PdfAlign.CENTER)
        }
        if (columns) {
            f.text("Noté", right + 44f, top + size, size, p.muted, bold = true, align = PdfAlign.END)
            f.text("Mesuré", right + 88f, top + size, size, p.muted, bold = true, align = PdfAlign.END)
            f.text("Qualité", right + COLUMNS, top + size, size, p.muted, bold = true, align = PdfAlign.END)
        }
        nights.forEachIndexed { index, night ->
            val y = top + AXIS + index * rowHeight
            val base = y + rowHeight / 2 + size * 0.35f
            // By the local clock, so that an hour sits under its label even on a night when the clocks change.
            val start = night.wakeDate.minusDays(1).atTime(20, 0)
            fun x(i: Instant) = labelWidth + chart * (Duration.between(start, i.atZone(zone).toLocalDateTime()).toMillis() / 86_400_000f).coerceIn(0f, 1f)
            fun bar(from: Instant, to: Instant, at: Float, height: Float, color: Int, radius: Float = 1.5f) { val w = x(to) - x(from); if (w >= 0.3f) f.rect(x(from), at, w, height, color, radius) }
            f.text(label(night.wakeDate), 0f, base, size, p.ink)
            val a = y + (rowHeight - lanes.first - lanes.second - 2f) / 2
            night.diary?.let { d ->
                val inBed = d.bed ?: d.lightsOff; val up = d.rise ?: d.wake
                if (inBed != null && up != null && up > inBed) bar(inBed, up, a, lanes.first, p.bed)
                val onset = d.onset; val wake = d.wake
                if (onset != null && wake != null && wake > onset) {
                    // An awakening whose end was not noted still cuts the bar, as five minutes.
                    var from: Instant = onset
                    d.awakenings.forEach { w -> if (w.start > from) bar(from, w.start, a, lanes.first, p.sleep); from = maxOf(from, w.end ?: w.start.plusSeconds(300)) }
                    if (wake > from) bar(from, wake, a, lanes.first, p.sleep)
                }
                d.lightsOff?.let { f.line(x(it), a - 2f, x(it), a + lanes.first + 2f, p.ink, 1f) }
                d.naps.forEach { s -> s.end?.let { bar(s.start, it, a, lanes.first, p.sleep) } }
                d.sleepiness.forEach { s ->
                    val end = s.end ?: return@forEach
                    bar(s.start, end, a, lanes.first, p.warn)
                    val w = x(end) - x(s.start) - 1.5f
                    if (w > 0f) f.rect(x(s.start) + 0.75f, a + 0.75f, w, lanes.first - 1.5f, p.warnSoft, 1f)
                }
            }
            night.measured?.asleep?.forEach { s -> s.end?.let { bar(s.start, it, a + lanes.first + 2f, lanes.second, p.measured, 0f) } }
            if (columns) {
                f.text(minutes(night.diary?.asleepMinutes), right + 44f, base, size, p.ink, bold = true, align = PdfAlign.END)
                f.text(minutes(night.measured?.asleepMinutes), right + 88f, base, size, p.ink, align = PdfAlign.END)
                f.text(night.quality?.let { "$it/5" } ?: "–", right + COLUMNS, base, size, p.ink, align = PdfAlign.END)
            }
            f.line(0f, y + rowHeight, f.width, y + rowHeight, p.rule, 0.5f)
        }
    }

    /** Height of [drawAgenda] for [count] nights of [rowHeight], without anything above it. */
    fun agendaHeight(count: Int, rowHeight: Float): Float = AXIS + rowHeight * count + 2f

    /** What the agenda shows, in words, for a screen reader. */
    fun describe(nights: List<DiaryNight>, zone: ZoneId): String = nights.joinToString(" ; ") { n ->
        val onset = n.diary?.onset; val wake = n.diary?.wake; val count = n.diary?.awakenings?.size ?: 0
        val noted = if (onset != null && wake != null) "endormissement à ${Sleep.clock(onset, zone)}, réveil à ${Sleep.clock(wake, zone)}" +
            (if (count > 0) ", $count ${if (count > 1) "réveils" else "réveil"} dans la nuit" else "") else "carnet non rempli"
        val measured = n.measured?.let { ", ${Sleep.duration(it.asleepMinutes)} mesurées" }.orEmpty()
        "${dayLabel(n.wakeDate)} : $noted$measured"
    }
}
