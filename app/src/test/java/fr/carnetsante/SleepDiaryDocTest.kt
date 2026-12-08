package fr.carnetsante

import fr.carnetsante.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class SleepDiaryDocTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2026, 12, 6)
    private val camille = Profile("a", "Camille Martin", birthDate = "1987-03-14")
    private fun t(s: String) = LocalTime.parse(s)
    private fun night(day: LocalDate, clocks: DiaryClocks, quality: String = "3", notes: String = "") =
        Clinical.create("a", ClinicalInput(Category.SLEEP, "Nuit", day.toString(), notes, value = quality, details = SleepDiaries.details(SleepDiaries.resolve(day, clocks, zone), zone)))
    private val full = DiaryClocks(t("23:10"), t("23:30"), t("23:50"), listOf(t("03:10") to t("03:40"), t("05:40") to null), t("07:05"), t("07:20"),
        listOf(Triple(t("14:00"), t("14:30"), false), Triple(t("16:00"), t("16:45"), true)))
    private val state = Snapshot(profiles = listOf(camille), entries = listOf(night(today, full, notes = "Réveillée deux fois."), night(today.minusDays(1), DiaryClocks(wake = t("08:00")), quality = "")))
    private fun blocks(s: Snapshot = state, from: LocalDate = today.minusDays(2)) = SleepDiaryDoc.blocks(s, "a", from, today, zone, today)
    private fun tables(blocks: List<PdfBlock>) = blocks.filterIsInstance<PdfBlock.Table>()

    /** Records what a figure draws, to check the agenda without a canvas. */
    private class Recorder(override val width: Float = PdfStyle.WIDTH) : PdfFigure {
        val rects = mutableListOf<List<Float>>(); val texts = mutableListOf<String>(); val colors = mutableListOf<Int>()
        override fun rect(x: Float, y: Float, w: Float, h: Float, color: Int, radius: Float) { rects += listOf(x, y, w, h); colors += color }
        override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, stroke: Float) {}
        override fun text(text: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, align: PdfAlign) { texts += text }
    }

    @Test fun headerNamesThePersonAndThePeriod() {
        assertEquals(PdfBlock.Header("Carnet du sommeil", "Camille Martin", listOf("Né(e) le 14/03/1987 · 39 ans", "Du 04/12/2026 au 06/12/2026 · 3 nuits"), "Édité le 06/12/2026"), blocks().first())
    }
    @Test fun aNoteWithOnlyQualityAndCommentStillReachesTheReport() {
        val old = Snapshot(profiles = listOf(camille), entries = listOf(night(today, DiaryClocks(), quality = "4", notes = "Bien dormi.")))
        val out = blocks(old)
        assertEquals(listOf("dim. 06/12", "–", "–", "–", "–", "–", "–", "–", "–", "4/5"), tables(out)[1].rows.single())
        assertEquals(listOf("dim. 06/12", "–", "Bien dormi."), tables(out)[2].rows.single())
    }
    @Test fun anHourSitsUnderItsLabelOnTheNightTheClocksChange() {
        fun wakeX(day: LocalDate): Float {
            val s = Snapshot(profiles = listOf(camille), entries = listOf(night(day, DiaryClocks(onset = t("23:00"), wake = t("08:00")))))
            val r = Recorder(); SleepDiaryDoc.drawAgenda(r, SleepDiaryReport.nights(s, "a", day, day, zone), zone, SleepDiaryDoc.pdfPalette, 0f, 58f, 19f, 8f, 6f to 2.5f, columns = true)
            return r.rects.first().let { it[0] + it[2] }
        }
        assertEquals(wakeX(LocalDate.of(2026, 3, 28)), wakeX(LocalDate.of(2026, 3, 29)), 0.01f)
    }
    @Test fun sectionsFollowTheMockup() {
        assertEquals(listOf("En moyenne", "Agenda du sommeil", "Nuit par nuit", "Journée et notes"), blocks().filterIsInstance<PdfBlock.Heading>().map { it.text })
    }
    @Test fun averagesSetNotedBesideMeasured() {
        val table = tables(blocks()).first()
        assertEquals("Noté dans le carnet · 2 nuits sur 3", table.columns[1].title)
        assertEquals(listOf("Coucher", "23:10", "–"), table.rows[0])
        assertEquals(listOf("Temps de sommeil", "6 h 45", "–"), table.rows.single { it[0] == "Temps de sommeil" })
        assertEquals(listOf("Efficacité du sommeil", "83 %", "–"), table.rows.single { it[0] == "Efficacité du sommeil" })
        assertEquals("2,0 par nuit · 30 min d'éveil", table.rows.single { it[0] == "Réveils dans la nuit" }[1])
        assertEquals("somnolence 1 jour sur 2 · sieste 1 jour", table.rows.single { it[0] == "Dans la journée" }[1])
    }
    @Test fun nightByNightSkipsEmptyNightsAndKeepsPartialOnes() {
        val rows = tables(blocks())[1].rows
        assertEquals(listOf("sam. 05/12", "dim. 06/12"), rows.map { it[0] })
        assertEquals(listOf("sam. 05/12", "–", "–", "–", "–", "08:00", "–", "–", "–", "–"), rows[0])
        assertEquals(listOf("dim. 06/12", "23:10", "23:30", "23:50", "03:10 (30 min), 05:40", "07:05", "07:20", "6 h 45", "–", "3/5"), rows[1])
    }
    @Test fun daytimeAndNotesAreListedTogether() {
        assertEquals(listOf(listOf("dim. 06/12", "14:00–14:30, sieste 16:00–16:45", "Réveillée deux fois.")), tables(blocks())[2].rows)
    }
    @Test fun aPeriodWithoutAnythingSaysSo() {
        val empty = blocks(Snapshot(profiles = listOf(camille)))
        assertEquals(2, empty.size); assertEquals(PdfBlock.Text("Aucune nuit notée ni mesurée sur cette période.", muted = true), empty[1])
    }
    @Test fun aLongPeriodIsDrawnInSeveralFigures() {
        assertEquals(3, blocks(from = today.minusDays(89)).filterIsInstance<PdfBlock.Figure>().size)
    }
    @Test fun agendaDrawsBedSleepAndDaytimeInsideTheChart() {
        val figure = blocks().filterIsInstance<PdfBlock.Figure>().single()
        val r = Recorder(); figure.draw(r)
        assertTrue(r.rects.all { it[0] >= 0f && it[0] + it[2] <= PdfStyle.WIDTH + 0.01f && it[1] >= 0f && it[1] + it[3] <= figure.height })
        assertTrue(listOf("20 h", "0 h", "12 h", "Noté", "Mesuré", "Qualité", "ven. 04/12", "dim. 06/12", "6 h 45", "3/5").all { it in r.texts })
        // The night of the 6th: its time in bed, three stretches of sleep cut by two awakenings, a nap and a sleepiness.
        val p = SleepDiaryDoc.pdfPalette
        assertEquals(1, r.colors.count { it == p.bed } - 1)            // one in the legend
        assertEquals(4, r.colors.count { it == p.sleep } - 1)
        assertEquals(1, r.colors.count { it == p.warn } - 1)
    }
    @Test fun factsOfANightForItsPage() {
        val d = SleepDiaries.of(state.entries[0])!!
        assertEquals(listOf("Coucher" to "23:10", "Extinction des lumières" to "23:30", "Endormissement" to "23:50", "Réveils dans la nuit" to "03:10 (30 min), 05:40",
            "Réveil" to "07:05", "Lever" to "07:20", "Temps au lit" to "8 h 10", "Délai d'endormissement" to "20 min", "Sommeil estimé" to "6 h 45",
            "Dans la journée" to "14:00–14:30, sieste 16:00–16:45"), SleepDiaryDoc.facts(d, zone))
        assertEquals("Au lit 8 h 10 · endormissement en 20 min · sommeil estimé 6 h 45", SleepDiaryDoc.summary(d))
        assertEquals("", SleepDiaryDoc.summary(SleepDiaries.of(state.entries[1])!!))
    }
}
