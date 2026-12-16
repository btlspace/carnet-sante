package fr.carnetsante

import fr.carnetsante.core.*
import fr.carnetsante.ui.BabyPagesData
import fr.carnetsante.ui.BabyStatsText
import fr.carnetsante.ui.gapBands
import fr.carnetsante.ui.markLanes
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

class BabyStatsTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val today = LocalDate.parse("2026-12-16")

    @Test fun wordsOfTheFacts() {
        assertEquals("7,6", BabyStatsText.number(7.6))
        assertEquals("7", BabyStatsText.number(7.0))
        assertEquals("1 h 07", BabyStatsText.duration(67))
        assertEquals("45 min", BabyStatsText.duration(45))
        assertEquals("3 h", BabyStatsText.duration(180))
        assertEquals("Du lun. 7 au dim. 13 déc.", BabyStatsText.periodTitle(StatsPeriod.WEEK, LocalDate.parse("2026-12-10")))
        assertEquals("Du lun. 30 nov. au dim. 6 déc.", BabyStatsText.periodTitle(StatsPeriod.WEEK, LocalDate.parse("2026-12-02")))
        assertEquals("Décembre 2026", BabyStatsText.periodTitle(StatsPeriod.MONTH, today))
        assertEquals("1 selle, 1 couleur notée", BabyStatsText.colorsLine(1, 1))
    }

    @Test fun marksTooCloseGoOnStackedLanes() {
        // A grid row 250 dp wide: one hour is about 10 dp, so two bottles 10 minutes apart would overlap.
        val marks = listOf(DayMark(20, "bottle"), DayMark(7 * 60 + 28, "bottle"), DayMark(7 * 60 + 38, "bottle"), DayMark(10 * 60, "bottle"), DayMark(7 * 60 + 33, "breast"))
        assertEquals(listOf(0, 0, 2, 0, 1), markLanes(marks, 250f))
        assertEquals(listOf(0, 0), markLanes(listOf(DayMark(0, "bottle"), DayMark(3 * 60, "bottle")), 250f))
        assertEquals(emptyList<Int>(), markLanes(emptyList(), 250f))
    }

    @Test fun aGapOverMidnightIsCutIntoTwoBands() {
        val gap = FeedingGap(OffsetDateTime.parse("2026-12-14T22:00+01:00"), OffsetDateTime.parse("2026-12-15T04:30+01:00"))
        val bands = gapBands(gap, paris)
        assertEquals(2, bands.size)
        assertEquals(22 * 60 to 24 * 60, bands[0].from to bands[0].to)
        assertEquals(0 to 4 * 60 + 30, bands[1].from to bands[1].to)
        assertEquals(listOf(null, "6 h 30"), bands.map { it.label })
    }

    @Test fun theDemoBabyWeekHasFactsAndOneRowPerDay() {
        val snapshot = DemoData.snapshot(today, paris)
        val zoe = snapshot.profiles.first { it.name == DemoData.ZOE }.id
        val last = today.minusDays(1)
        val meals = BabyPagesData.stats(snapshot, zoe, true, StatsPeriod.WEEK, last, today, paris)
        assertEquals(listOf("Repas", "Bu au biberon", "Temps au sein", "Entre deux repas"), meals.facts.map { it.label })
        assertEquals(StatsPeriod.WEEK.first(last), meals.rows.first().date)
        assertTrue("the grid stops at today", meals.rows.none { it.date.isAfter(today) })
        assertTrue(meals.bands.isNotEmpty())
        val diapers = BabyPagesData.stats(snapshot, zoe, false, StatsPeriod.MONTH, last, today, paris)
        assertEquals(listOf("Couches", "Avec pipi", "Avec selles"), diapers.facts.map { it.label })
        assertTrue(diapers.stools > 0)
        val empty = BabyPagesData.stats(snapshot, zoe, true, StatsPeriod.DAY, today.minusYears(1), today, paris)
        assertTrue(empty.facts.isEmpty())
    }
}
