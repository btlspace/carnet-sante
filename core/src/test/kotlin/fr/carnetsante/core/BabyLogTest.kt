package fr.carnetsante.core

import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import org.junit.Test
import kotlin.test.*

class BabyLogTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val baby = Profile("b1", "Zoé", "2026-08-12")
    private fun feed(at: String, details: Map<String, String>, notes: String = "") =
        Clinical.create(baby.id, ClinicalInput(Category.FEEDING, BabyLog.title(Category.FEEDING, details), at, notes, details = details))
    private fun diaper(at: String, details: Map<String, String>) =
        Clinical.create(baby.id, ClinicalInput(Category.DIAPER, "Couche", at, details = details))
    private fun breast(at: String, left: Int?, right: Int?, side: String? = null) = feed(at, buildMap {
        put("kind", "breast"); side?.let { put("side", it) }; left?.let { put("left", "$it") }; right?.let { put("right", "$it") }
    })

    @Test fun breastfeedingIsAFeedingObservation() {
        val e = feed("2026-12-15T11:58+01:00", mapOf("kind" to "breast", "left" to "10", "right" to "8", "end" to "2026-12-15T12:16:00+01:00"), "Endormi au sein")
        assertEquals(Category.FEEDING, e.category)
        assertEquals("Tétée", e.title)
        assertEquals("feeding", Journal.code(e.resource))
        assertEquals("2026-12-15T11:58:00+01:00", e.date)
        assertEquals("2026-12-15T12:16:00+01:00", e.resource.obj("effectivePeriod").text("end"))
        val f = BabyLog.feeding(e)!!
        assertEquals("both", f.side, "both breasts with minutes means both")
        assertEquals(18, f.breastMinutes)
        assertNull(f.volumeMl)
        assertEquals("Gauche 10 min, droit 8 min", Clinical.summary(e))
        assertEquals(Category.FEEDING, Fhir.category(e.resource), "an import finds the category back")
        assertEquals(mapOf("kind" to "breast", "side" to "both", "left" to "10", "right" to "8", "end" to "2026-12-15T12:16:00+01:00"), Clinical.details(e))
    }

    @Test fun bottlesCarryTheirVolume() {
        val mother = feed("2026-12-15T14:12+01:00", mapOf("kind" to "bottle-breast-milk", "volume" to "90"))
        assertEquals("Biberon de lait maternel", mother.title)
        assertEquals(90, BabyLog.feeding(mother)!!.volumeMl)
        assertEquals("mL", mother.resource.obj("valueQuantity").text("code"))
        val formula = feed("2026-12-15T17:24+01:00", mapOf("kind" to "bottle-other", "milkName" to "Lait 1er âge", "volume" to "120", "prepared" to "150"))
        assertEquals("Biberon · Lait 1er âge", formula.title)
        val f = BabyLog.feeding(formula)!!
        assertEquals("formula", f.milk, "a bottle of something else is formula unless told otherwise")
        assertEquals(30, f.leftoverMl)
        assertEquals("120 mL · reste 30 mL", Clinical.summary(formula))
        assertEquals("Biberon · eau", BabyLog.title(Category.FEEDING, mapOf("kind" to "bottle-other", "milk" to "water")))
    }

    @Test fun invalidMealsAreRejected() {
        assertFailsWith<IllegalArgumentException> { feed("2026-12-15T14:00+01:00", mapOf("kind" to "bottle-other")) }
        assertFailsWith<IllegalArgumentException> { feed("2026-12-15T14:00+01:00", mapOf("kind" to "breast")) }
        assertFailsWith<IllegalArgumentException> { feed("2026-12-15T14:00+01:00", mapOf("kind" to "breast", "left" to "500")) }
        assertFailsWith<IllegalArgumentException> { feed("2026-12-15T14:00+01:00", mapOf("kind" to "bottle-breast-milk", "volume" to "0")) }
        assertFailsWith<IllegalArgumentException> { feed("2026-12-15T14:00+01:00", mapOf("kind" to "bottle-breast-milk", "volume" to "120", "prepared" to "100")) }
        assertFailsWith<IllegalArgumentException> { feed("2026-12-15T14:00+01:00", mapOf("kind" to "soupe", "volume" to "100")) }
        assertFailsWith<IllegalArgumentException> { feed("2026-12-15", mapOf("kind" to "bottle-breast-milk", "volume" to "100")) }
        assertFailsWith<IllegalArgumentException> { feed("2026-12-15T14:00+01:00", mapOf("kind" to "breast", "side" to "left", "end" to "2026-12-15T13:00:00+01:00")) }
    }

    @Test fun diapersKeepOnlyWhatTheyHeld() {
        val pee = diaper("2026-12-15T12:10+01:00", mapOf("content" to "pee", "pee" to "lot", "color" to "green"))
        val d = BabyLog.diaper(pee)!!
        assertNull(d.color, "a pee-only diaper has no stool colour")
        assertEquals("Pipi · beaucoup", Clinical.summary(pee))
        val both = diaper("2026-12-15T21:05+01:00", mapOf("content" to "both", "color" to "mustard", "consistency" to "soft"))
        assertEquals("Pipi et selles · jaune moutarde, molles", Clinical.summary(both))
        assertEquals(Category.DIAPER, Fhir.category(both.resource))
        assertFailsWith<IllegalArgumentException> { diaper("2026-12-15T12:10+01:00", emptyMap()) }
        assertFailsWith<IllegalArgumentException> { diaper("2026-12-15T12:10+01:00", mapOf("content" to "stool", "color" to "violet")) }
    }

    @Test fun aDiaperSummarySaysAllThatWasNoted() {
        // Rule 59: the stool's amount and the pee beside stool are read too, in the Historique and in the search.
        val full = diaper("2026-12-13T21:05+01:00", mapOf("content" to "both", "pee" to "little", "color" to "mustard", "consistency" to "soft", "stoolAmount" to "lot"))
        assertEquals("Pipi et selles · jaune moutarde, molles, beaucoup · pipi : un peu", Clinical.summary(full))
        val normal = diaper("2026-12-13T15:42+01:00", mapOf("content" to "stool", "stoolAmount" to "normal"))
        assertEquals("Selles · quantité normale", Clinical.summary(normal))
        assertEquals("Sèche", Clinical.summary(diaper("2026-12-13T04:15+01:00", mapOf("content" to "dry"))))
        assertTrue("beaucoup" in Clinical.searchText(full))
        assertTrue("jaune moutarde" in Clinical.searchText(full))
    }

    @Test fun paleStoolRaisesAnAlertUntilSeen() {
        val pale = diaper("2026-12-15T14:20+01:00", mapOf("content" to "stool", "color" to "beige"))
        val normal = diaper("2026-12-15T16:00+01:00", mapOf("content" to "stool", "color" to "mustard"))
        var s = Snapshot(profiles = listOf(baby), entries = listOf(pale, normal))
        assertEquals(listOf(pale.id), BabyLog.paleAlerts(s, baby.id).map { it.first.id })
        val seen = BabyLog.markSeen(pale, OffsetDateTime.parse("2026-12-15T18:00:00+01:00"))
        assertEquals(pale.version + 1, seen.version)
        s = s.copy(entries = listOf(seen, normal))
        assertTrue(BabyLog.paleAlerts(s, baby.id).isEmpty())
        assertEquals("2026-12-15T18:00:00+01:00", Clinical.details(seen)["seen"], "an edit keeps « C'est vu »")
        val edited = Clinical.create(baby.id, ClinicalInput(Category.DIAPER, "Couche", "2026-12-15T14:20+01:00", details = Clinical.details(seen)), id = pale.id)
        assertNotNull(BabyLog.diaper(edited)!!.seen)
        val recoloured = Clinical.create(baby.id, ClinicalInput(Category.DIAPER, "Couche", "2026-12-15T14:20+01:00", details = Clinical.details(seen) + ("color" to "golden")), id = pale.id)
        assertNull(BabyLog.diaper(recoloured)!!.seen, "the mark only stays on a pale stool")
        val again = diaper("2026-12-16T09:00+01:00", mapOf("content" to "both", "color" to "white-grey"))
        assertEquals(listOf(again.id), BabyLog.paleAlerts(s.copy(entries = s.entries + again), baby.id).map { it.first.id }, "a new pale stool brings the alert back")
    }

    @Test fun breastToOfferIsTheOneNotFinished() {
        fun offer(vararg e: Entry) = BabyLog.breastToOffer(Snapshot(profiles = listOf(baby), entries = e.toList()), baby.id)
        assertNull(offer())
        assertEquals("left", offer(breast("2026-12-15T08:00+01:00", null, 12)))
        assertEquals("right", offer(breast("2026-12-15T08:00+01:00", 12, null), feed("2026-12-15T10:00+01:00", mapOf("kind" to "bottle-breast-milk", "volume" to "60"))),
            "a bottle does not change the breast to offer")
        assertEquals("right", offer(breast("2026-12-15T08:00+01:00", 10, 4)), "both used: the shorter one was not finished")
        assertEquals("left", offer(breast("2026-12-15T05:00+01:00", 10, 4), breast("2026-12-15T08:00+01:00", null, null, side = "right")))
    }

    @Test fun trackingIsOnForYoungBabiesOrWhenSwitched() {
        val today = LocalDate.parse("2026-12-15")
        val empty = Snapshot(profiles = listOf(baby))
        assertTrue(BabyLog.enabled(empty, baby, today))
        val older = Profile("k", "Léo", "2018-06-01")
        assertFalse(BabyLog.enabled(empty, older, today))
        assertFalse(BabyLog.offered(empty, older, today))
        val toddler = Profile("t", "Lina", "2024-08-01")
        assertFalse(BabyLog.enabled(empty, toddler, today))
        assertTrue(BabyLog.offered(empty, toddler, today))
        assertTrue(BabyLog.enabled(empty, toddler.copy(babyTracking = true), today))
        assertFalse(BabyLog.enabled(empty, baby.copy(babyTracking = false), today))
        val logged = Snapshot(profiles = listOf(toddler), entries = listOf(Clinical.create("t", ClinicalInput(Category.DIAPER, "Couche", "2026-12-15T08:00+01:00", details = mapOf("content" to "pee")))))
        assertTrue(BabyLog.enabled(logged, toddler, today))
        assertFalse(BabyLog.enabled(empty, Profile("a", "Filou", "2026-10-01", kind = ProfileKind.ANIMAL), today))
    }

    @Test fun statisticsAreFactsPerDay() {
        val entries = listOf(
            breast("2026-12-14T23:50+01:00", 10, 8),
            feed("2026-12-15T03:00+01:00", mapOf("kind" to "bottle-breast-milk", "volume" to "90")),
            breast("2026-12-15T06:00+01:00", 12, null),
            feed("2026-12-15T09:30+01:00", mapOf("kind" to "bottle-other", "volume" to "120")),
        )
        val s = Snapshot(profiles = listOf(baby), entries = entries)
        val feedings = BabyLog.feedings(s, baby.id).map { it.second }
        val days = BabyStats.feedingDays(feedings, LocalDate.parse("2026-12-14"), LocalDate.parse("2026-12-16"), zone)
        assertEquals(listOf(1, 3, 0), days.map { it.count })
        assertEquals(210, days[1].volumeMl)
        assertEquals(12, days[1].leftMinutes)
        val sum = BabyStats.feedingSummary(feedings, LocalDate.parse("2026-12-14"), LocalDate.parse("2026-12-16"), zone)!!
        assertEquals(2, sum.days, "averages count the days with meals only")
        assertEquals(2.0, sum.perDay)
        assertEquals(210L, sum.longestIntervalMinutes, "from 06:00 to 09:30")
        assertEquals((190L + 180 + 210) / 3, sum.meanIntervalMinutes)
        assertEquals(22.0 / 30, sum.leftShare!!, 1e-9)
        assertNull(BabyStats.feedingSummary(feedings, LocalDate.parse("2026-12-20"), LocalDate.parse("2026-12-21"), zone))
        val marks = BabyStats.timeline(feedings, LocalDate.parse("2026-12-15"), zone)
        assertEquals(listOf(TimelineMark(180, 0, "bottle-breast-milk"), TimelineMark(360, 12, "breast"), TimelineMark(570, 0, "bottle-other")), marks)
        assertEquals(10, BabyStats.timeline(feedings, LocalDate.parse("2026-12-14"), zone).single().minutes, "cut at midnight")
    }

    @Test fun gridGapAndVolumesOfAPeriod() {
        val entries = listOf(
            breast("2026-12-14T23:50+01:00", 10, 8),
            feed("2026-12-15T03:00+01:00", mapOf("kind" to "bottle-breast-milk", "volume" to "90")),
            breast("2026-12-15T06:00+01:00", 12, null),
            feed("2026-12-15T09:30+01:00", mapOf("kind" to "bottle-other", "milk" to "formula", "volume" to "120")),
            feed("2026-12-15T11:00+01:00", mapOf("kind" to "bottle-other", "milk" to "water", "volume" to "20")),
        )
        val feedings = BabyLog.feedings(Snapshot(profiles = listOf(baby), entries = entries), baby.id).map { it.second }
        val d14 = LocalDate.parse("2026-12-14"); val d15 = LocalDate.parse("2026-12-15")
        val gap = BabyStats.longestGap(feedings, d14, d15, zone)!!
        assertEquals(OffsetDateTime.parse("2026-12-15T06:00+01:00"), gap.from)
        assertEquals(210L, gap.minutes)
        assertEquals(BabyStats.feedingSummary(feedings, d14, d15, zone)!!.longestIntervalMinutes, gap.minutes, "the same gap as the summary")
        assertNull(BabyStats.longestGap(feedings, d14, d14, zone), "one meal has no gap")
        assertEquals(listOf("breast-milk" to 90, "formula" to 120, "water" to 20), BabyStats.volumes(feedings, d14, d15, zone))
        assertEquals(listOf(DayMark(180, "bottle"), DayMark(360, "breast"), DayMark(570, "bottle"), DayMark(660, "bottle")), BabyStats.mealMarks(feedings, d15, zone))
        val diapers = listOf(diaper("2026-12-15T04:00+01:00", mapOf("content" to "both", "color" to "mustard")), diaper("2026-12-15T01:00+01:00", mapOf("content" to "pee")),
            diaper("2026-12-15T08:00+01:00", mapOf("content" to "dry"))).map { BabyLog.diaper(it)!! }
        assertEquals(listOf(DayMark(60, "pee"), DayMark(240, "stool"), DayMark(480, "dry")), BabyStats.diaperMarks(diapers, d15, zone))
    }

    @Test fun periodsRunFromMondayAndFromTheFirst() {
        val wed = LocalDate.parse("2026-12-16")
        assertEquals(LocalDate.parse("2026-12-14"), StatsPeriod.WEEK.first(wed))
        assertEquals(LocalDate.parse("2026-12-20"), StatsPeriod.WEEK.last(wed))
        assertEquals(LocalDate.parse("2026-12-31"), StatsPeriod.MONTH.last(wed))
        assertEquals(LocalDate.parse("2026-11-16"), StatsPeriod.MONTH.shift(wed, -1))
        assertEquals(wed, StatsPeriod.DAY.first(wed))
    }

    @Test fun diaperStatisticsCountColours() {
        val list = listOf(
            diaper("2026-12-15T08:00+01:00", mapOf("content" to "pee")),
            diaper("2026-12-15T11:00+01:00", mapOf("content" to "both", "color" to "mustard")),
            diaper("2026-12-15T15:00+01:00", mapOf("content" to "stool", "color" to "mustard")),
            diaper("2026-12-15T19:00+01:00", mapOf("content" to "stool", "color" to "beige")),
            diaper("2026-12-15T22:00+01:00", mapOf("content" to "dry")),
        )
        val diapers = BabyLog.diapers(Snapshot(profiles = listOf(baby), entries = list), baby.id).map { it.second }
        val day = BabyStats.diaperDays(diapers, LocalDate.parse("2026-12-15"), LocalDate.parse("2026-12-15"), zone).single()
        assertEquals(Triple(1, 3, 1), Triple(day.peeOnly, day.withStool, day.dry))
        val sum = BabyStats.diaperSummary(diapers, LocalDate.parse("2026-12-15"), LocalDate.parse("2026-12-15"), zone)!!
        assertEquals(listOf("mustard" to 2, "beige" to 1), sum.colors)
        assertEquals(2.0, sum.peePerDay)
        assertEquals(3, sum.stools)
    }

    @Test fun nursingTimerCountsEachBreast() {
        val t0 = 1_800_000_000_000L
        var t = NursingTimer.begin("left", t0)
        assertEquals(60_000L, t.left(t0 + 60_000))
        t = t.switch(t0 + 7 * 60_000)
        assertEquals("right", t.side)
        t = t.pause(t0 + 10 * 60_000)
        assertTrue(t.paused)
        assertEquals(3 * 60_000L, t.right(t0 + 20 * 60_000), "paused time does not count")
        t = t.resume(t0 + 20 * 60_000)
        val d = t.details(t0 + 25 * 60_000, zone)
        assertEquals(mapOf("kind" to "breast", "side" to "both", "left" to "7", "right" to "8"), d - "end")
        assertEquals(t, NursingTimer.decode(t.encode()))
        assertNull(NursingTimer.decode("rubbish"))
        assertFalse(t.expired(t0 + 25 * 60_000))
        val short = NursingTimer.begin("right", t0).details(t0 + 20_000, zone) - "end"
        assertEquals(mapOf("kind" to "breast", "side" to "right", "right" to "0"), short, "under 30 s keeps the timer's breast")
        assertTrue(t.expired(t0 + 4 * 3_600_000L))
        val meal = Clinical.create(baby.id, ClinicalInput(Category.FEEDING, "Tétée", t.start(zone), details = d))
        assertEquals(15, BabyLog.feeding(meal)!!.breastMinutes)
    }

    @Test fun bottleTimerKeepsOneCountAndGivesTheEnd() {
        val t0 = 1_800_000_000_000L
        var t = NursingTimer.begin(NursingTimer.BOTTLE, t0)
        assertTrue(t.bottle)
        assertEquals(t, t.switch(t0 + 60_000), "a bottle has no other side")
        t = t.pause(t0 + 5 * 60_000).resume(t0 + 8 * 60_000)
        assertEquals(9 * 60_000L, t.total(t0 + 12 * 60_000), "paused time does not count")
        assertEquals(t, NursingTimer.decode(t.encode()))
        val d = t.bottleDetails(t0 + 12 * 60_000, zone, "formula")
        assertEquals(mapOf("kind" to "bottle-other", "milk" to "formula"), d - "end")
        assertEquals(mapOf("kind" to "bottle-breast-milk"), t.bottleDetails(t0 + 12 * 60_000, zone, "breast-milk") - "end")
        val meal = Clinical.create(baby.id, ClinicalInput(Category.FEEDING, "", t.start(zone), details = d + ("volume" to "120")))
        val f = BabyLog.feeding(meal)!!
        assertEquals(12, f.bottleMinutes, "start to end, pauses included")
        assertEquals(120, f.volumeMl)
        assertNull(BabyLog.feeding(Clinical.create(baby.id, ClinicalInput(Category.FEEDING, "", t.start(zone), details = mapOf("kind" to "bottle-breast-milk", "volume" to "90"))))!!.bottleMinutes)
    }

    @Test fun forgottenTimerStopsAtTheLimit() {
        val t0 = 1_800_000_000_000L
        val t = NursingTimer.begin("left", t0)
        val later = t0 + 7 * 3_600_000L
        assertEquals(180 * 60_000L, t.total(later), "the count stops at 3 h")
        assertEquals(t0 + 180 * 60_000L, t.endedAt(later), "the meal ends when the limit was reached")
        val d = t.details(later, zone)
        assertEquals("180", d["left"])
        val meal = Clinical.create(baby.id, ClinicalInput(Category.FEEDING, "", t.start(zone), details = d))
        assertEquals(180, BabyLog.feeding(meal)!!.breastMinutes)
        val paused = NursingTimer.begin("right", t0).pause(t0 + 10 * 60_000)
        assertEquals(t0 + 360 * 60_000L, paused.endedAt(t0 + 24 * 3_600_000L), "a timer left paused ends at most 6 h after its start")
        Clinical.create(baby.id, ClinicalInput(Category.FEEDING, "", paused.start(zone), details = paused.details(t0 + 24 * 3_600_000L, zone)))
    }

    @Test fun recentVolumesAndMilkName() {
        val baby = Profile(name = "Zoé", birthDate = "2026-08-15")
        fun bottle(at: String, kind: String, volume: Int, milk: String? = null, name: String = "") = BabyLog.create(baby.id, ClinicalInput(Category.FEEDING, "", at,
            details = buildMap { put("kind", kind); put("volume", volume.toString()); milk?.let { put("milk", it) }; if (name.isNotEmpty()) put("milkName", name) }), "b$at")
        val s = Snapshot(profiles = listOf(baby), entries = listOf(
            bottle("2026-12-15T08:00+01:00", "bottle-other", 120, "formula", "Lait 1er âge"),
            bottle("2026-12-15T11:00+01:00", "bottle-breast-milk", 90),
            bottle("2026-12-15T14:00+01:00", "bottle-other", 150, "formula"),
            bottle("2026-12-15T17:00+01:00", "bottle-other", 120, "formula"),
            bottle("2026-12-15T18:00+01:00", "bottle-other", 60, "water"),
        ))
        assertEquals(listOf(120, 150), BabyLog.recentVolumes(s, baby.id, "bottle-other", "formula"))
        assertEquals(listOf(90), BabyLog.recentVolumes(s, baby.id, "bottle-breast-milk", null))
        assertEquals("Lait 1er âge", BabyLog.lastMilkName(s, baby.id, "formula"))
        assertEquals("", BabyLog.lastMilkName(s, baby.id, "water"))
        assertEquals(60, BabyLog.lastFeeding(s, baby.id)?.second?.volumeMl)
        assertEquals("water", BabyLog.lastBottleContent(s, baby.id))
    }

    @Test fun lastBottleContentSkipsBreastfeedings() {
        val baby = Profile(name = "Zoé", birthDate = "2026-08-15")
        fun meal(at: String, details: Map<String, String>) = BabyLog.create(baby.id, ClinicalInput(Category.FEEDING, "", at, details = details), "m$at")
        assertNull(BabyLog.lastBottleContent(Snapshot(profiles = listOf(baby)), baby.id))
        val s = Snapshot(profiles = listOf(baby), entries = listOf(
            meal("2026-12-15T08:00+01:00", mapOf("kind" to "bottle-other", "volume" to "120")),
            meal("2026-12-15T11:00+01:00", mapOf("kind" to "bottle-breast-milk", "volume" to "90")),
            meal("2026-12-15T14:00+01:00", mapOf("kind" to "breast", "side" to "left", "left" to "10")),
        ))
        assertEquals("breast-milk", BabyLog.lastBottleContent(s, baby.id))
        assertEquals("formula", BabyLog.lastBottleContent(Snapshot(profiles = listOf(baby), entries = s.entries.take(1)), baby.id))
    }
}
