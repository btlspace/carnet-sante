package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.core.*
import fr.carnetsante.nursing.RunningNursing
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * What Accueil shows of a baby's day (mockup board AccueilBebe, rule 40): the last meal and the last diaper, today's counts,
 * and the breast to offer on the « Tétée » button.
 */
data class BabyHome(
    val lastFeeding: BabyLog.Feeding?, val lastDiaper: BabyLog.Diaper?, val meals: Int, val bottles: Int, val volume: Int,
    val diapers: Int, val withStool: Int, val breastToOffer: String?,
)

/** The callbacks of a baby's Accueil; all of them do nothing by default, for a page without baby tracking. */
class BabyActions(
    val onBreastfeeding: () -> Unit = {}, val onBottle: () -> Unit = {}, val onDiaper: () -> Unit = {},
    val onMeals: () -> Unit = {}, val onDiapers: () -> Unit = {}, val onOpenNursing: () -> Unit = {},
    val nursing: NursingActions = NursingActions({}, {}, {}, {}, {}),
    val onPaleBook: (Entry) -> Unit = {}, val onPaleSeen: (Entry) -> Unit = {},
)

object BabyHomeData {
    /** The baby part of Accueil for [profileId], or null when its baby tracking is off. */
    fun of(snapshot: Snapshot, profileId: String, today: LocalDate, zone: ZoneId): BabyHome? {
        val profile = snapshot.profiles.find { it.id == profileId } ?: return null
        if (!BabyLog.enabled(snapshot, profile, today)) return null
        val meals = BabyLog.feedings(snapshot, profileId).map { it.second }
        val diapers = BabyLog.diapers(snapshot, profileId).map { it.second }
        val todayMeals = meals.filter { it.start.atZoneSameInstant(zone).toLocalDate() == today }
        val todayDiapers = diapers.filter { it.at.atZoneSameInstant(zone).toLocalDate() == today }
        return BabyHome(
            meals.lastOrNull(), diapers.lastOrNull(), todayMeals.size, todayMeals.count { !it.breast }, todayMeals.sumOf { it.volumeMl ?: 0 },
            todayDiapers.size, todayDiapers.count { it.hasStool }, BabyLog.breastToOffer(snapshot, profileId),
        )
    }

    /** « Carnet de Zoé »: a baby's Accueil names whose carnet it is rather than greeting them. */
    fun title(name: String): String = name.trim().split(Regex("\\s+")).firstOrNull { it.isNotEmpty() }?.let { "Carnet de $it" } ?: "Carnet"

    /** « tétée », « biberon », « tétée en cours », « biberon en cours »: the kind of the last meal, in the overline of its row. */
    fun mealKind(f: BabyLog.Feeding?, running: Boolean, bottle: Boolean = false): String = when {
        running -> if (bottle) "biberon en cours" else "tétée en cours"
        f == null -> ""
        f.breast -> "tétée"
        else -> "biberon"
    }

    /** « 7 repas, dont 2 biberons (240 mL) », « Aucun repas aujourd'hui ». */
    fun mealsToday(b: BabyHome): String = when {
        b.meals == 0 -> "Aucun repas aujourd'hui"
        b.bottles == 0 -> "${b.meals} repas aujourd'hui"
        else -> "${b.meals} repas, dont ${b.bottles} biberon${if (b.bottles > 1) "s" else ""} (${b.volume} mL)"
    }

    /** « 5 couches, dont 2 avec selles ». */
    fun diapersToday(b: BabyHome): String = when {
        b.diapers == 0 -> "Aucune couche aujourd'hui"
        b.withStool == 0 -> "${b.diapers} couche${if (b.diapers > 1) "s" else ""} aujourd'hui"
        else -> "${b.diapers} couche${if (b.diapers > 1) "s" else ""}, dont ${b.withStool} avec selles"
    }

    fun diaperKind(d: BabyLog.Diaper?): String = when (d?.content) { null -> ""; "pee" -> "pipi"; "stool" -> "selles"; "both" -> "pipi et selles"; else -> "sèche" }
}

/** The two rows of « Aujourd'hui » for a baby: the time since the start of the last meal and since the last diaper, today's counts under each. */
@Composable internal fun BabyTodayRows(baby: BabyHome, running: RunningNursing?, now: ZonedDateTime, actions: BabyActions) {
    val zone = now.zone
    val startOfRun = running?.let { java.time.Instant.ofEpochMilli(it.timer.startedAt).atZone(zone).toOffsetDateTime() }
    val mealStart = startOfRun ?: baby.lastFeeding?.start
    ListRow(mealStart?.let { BabyUi.since(it, now) } ?: "Aucun repas noté", overline = listOf("Dernier repas", BabyHomeData.mealKind(baby.lastFeeding, running != null, running?.timer?.bottle == true)).filter { it.isNotEmpty() }.joinToString(" · "),
        supporting = BabyHomeData.mealsToday(baby), onClick = actions.onMeals, leading = { IconBadge(BabyGlyphs.Drop, Category.FEEDING.tone()) })
    RowDivider()
    ListRow(baby.lastDiaper?.let { BabyUi.since(it.at, now) } ?: "Aucune couche notée", overline = listOf("Dernière couche", BabyHomeData.diaperKind(baby.lastDiaper)).filter { it.isNotEmpty() }.joinToString(" · "),
        supporting = BabyHomeData.diapersToday(baby), onClick = actions.onDiapers, leading = { IconBadge(BabyGlyphs.Diaper, Category.DIAPER.tone()) })
}
