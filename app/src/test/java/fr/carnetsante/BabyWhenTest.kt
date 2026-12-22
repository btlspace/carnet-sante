package fr.carnetsante

import fr.carnetsante.ui.BabyUi
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Board SaisieRepasPlusTot (B18): the « Plus tôt » tile and the sentence that says where a meal or a diaper is filed. */
class BabyWhenTest {
    private val today = LocalDate.of(2026, 12, 16)

    @Test fun theTileSaysTheDayOnlyWhenItIsNotToday() {
        assertEquals("08:10", BabyUi.earlier(LocalDateTime.of(2026, 12, 16, 8, 10), today))
        assertEquals("hier, 08:10", BabyUi.earlier(LocalDateTime.of(2026, 12, 15, 8, 10), today))
        assertEquals("lun. 14 déc., 08:10", BabyUi.earlier(LocalDateTime.of(2026, 12, 14, 8, 10), today))
    }

    @Test fun theSentenceNamesTheDayInFull() {
        assertEquals("lundi 14 décembre, à 08:10", BabyUi.filedOn(LocalDateTime.of(2026, 12, 14, 8, 10), today))
        assertEquals("mardi 1er décembre, à 23:05", BabyUi.filedOn(LocalDateTime.of(2026, 12, 1, 23, 5), today))
        assertEquals("mercredi 31 décembre 2025, à 07:00", BabyUi.filedOn(LocalDateTime.of(2025, 12, 31, 7, 0), today))
    }

    @Test fun aBottleEndsTheSameDayOrPastMidnight() {
        val start = LocalDateTime.of(2026, 12, 16, 14, 35)
        assertEquals(LocalDateTime.of(2026, 12, 16, 14, 47), BabyUi.bottleEnd(start, LocalTime.of(14, 47)))
        assertEquals(LocalDateTime.of(2026, 12, 17, 0, 10), BabyUi.bottleEnd(LocalDateTime.of(2026, 12, 16, 23, 50), LocalTime.of(0, 10)))
        assertEquals("12 min, de 14:35 à 14:47.", BabyUi.bottleSpan(start, LocalTime.of(14, 47)))
        assertEquals("20 min, de 23:50 à 00:10.", BabyUi.bottleSpan(LocalDateTime.of(2026, 12, 16, 23, 50), LocalTime.of(0, 10)))
    }
}
