package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.records.ExerciseSessionRecord as E
import fr.carnetsante.core.Entry
import fr.carnetsante.core.Exercise
import fr.carnetsante.health.ExerciseTypes

/** Small Material icon of a Health Connect exercise type; a missing or unknown type gets a generic sports icon. */
fun exerciseIcon(type: Int?): ImageVector = when (type) {
    E.EXERCISE_TYPE_RUNNING, E.EXERCISE_TYPE_RUNNING_TREADMILL -> Icons.AutoMirrored.Outlined.DirectionsRun
    E.EXERCISE_TYPE_WALKING -> Icons.AutoMirrored.Outlined.DirectionsWalk
    E.EXERCISE_TYPE_BIKING, E.EXERCISE_TYPE_BIKING_STATIONARY -> Icons.AutoMirrored.Outlined.DirectionsBike
    E.EXERCISE_TYPE_SWIMMING_POOL, E.EXERCISE_TYPE_SWIMMING_OPEN_WATER, E.EXERCISE_TYPE_WATER_POLO -> Icons.Outlined.Pool
    E.EXERCISE_TYPE_STRENGTH_TRAINING, E.EXERCISE_TYPE_WEIGHTLIFTING, E.EXERCISE_TYPE_CALISTHENICS,
    E.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING, E.EXERCISE_TYPE_BOOT_CAMP, E.EXERCISE_TYPE_ELLIPTICAL,
    E.EXERCISE_TYPE_EXERCISE_CLASS -> Icons.Outlined.FitnessCenter
    E.EXERCISE_TYPE_YOGA, E.EXERCISE_TYPE_PILATES, E.EXERCISE_TYPE_STRETCHING, E.EXERCISE_TYPE_GUIDED_BREATHING -> Icons.Outlined.SelfImprovement
    E.EXERCISE_TYPE_HIKING -> Icons.Outlined.Hiking
    E.EXERCISE_TYPE_TENNIS, E.EXERCISE_TYPE_BADMINTON, E.EXERCISE_TYPE_SQUASH, E.EXERCISE_TYPE_TABLE_TENNIS, E.EXERCISE_TYPE_RACQUETBALL -> Icons.Outlined.SportsTennis
    E.EXERCISE_TYPE_SOCCER -> Icons.Outlined.SportsSoccer
    E.EXERCISE_TYPE_BASKETBALL -> Icons.Outlined.SportsBasketball
    E.EXERCISE_TYPE_SKIING -> Icons.Outlined.DownhillSkiing
    E.EXERCISE_TYPE_SNOWBOARDING -> Icons.Outlined.Snowboarding
    E.EXERCISE_TYPE_SNOWSHOEING -> Icons.Outlined.Snowshoeing
    E.EXERCISE_TYPE_PADDLING -> Icons.Outlined.Kayaking
    E.EXERCISE_TYPE_ROWING, E.EXERCISE_TYPE_ROWING_MACHINE -> Icons.Outlined.Rowing
    E.EXERCISE_TYPE_MARTIAL_ARTS, E.EXERCISE_TYPE_FENCING -> Icons.Outlined.SportsMartialArts
    E.EXERCISE_TYPE_BOXING -> Icons.Outlined.SportsMma
    E.EXERCISE_TYPE_SURFING -> Icons.Outlined.Surfing
    E.EXERCISE_TYPE_ICE_SKATING -> Icons.Outlined.IceSkating
    E.EXERCISE_TYPE_SKATING -> Icons.Outlined.RollerSkating
    E.EXERCISE_TYPE_GOLF -> Icons.Outlined.SportsGolf
    E.EXERCISE_TYPE_HANDBALL -> Icons.Outlined.SportsHandball
    E.EXERCISE_TYPE_VOLLEYBALL -> Icons.Outlined.SportsVolleyball
    E.EXERCISE_TYPE_SAILING -> Icons.Outlined.Sailing
    E.EXERCISE_TYPE_SCUBA_DIVING -> Icons.Outlined.ScubaDiving
    E.EXERCISE_TYPE_WHEELCHAIR -> Icons.Outlined.Accessible
    E.EXERCISE_TYPE_STAIR_CLIMBING, E.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> Icons.Outlined.Stairs
    E.EXERCISE_TYPE_GYMNASTICS -> Icons.Outlined.SportsGymnastics
    E.EXERCISE_TYPE_PARAGLIDING -> Icons.Outlined.Paragliding
    E.EXERCISE_TYPE_CRICKET -> Icons.Outlined.SportsCricket
    E.EXERCISE_TYPE_RUGBY -> Icons.Outlined.SportsRugby
    E.EXERCISE_TYPE_ICE_HOCKEY, E.EXERCISE_TYPE_ROLLER_HOCKEY -> Icons.Outlined.SportsHockey
    E.EXERCISE_TYPE_BASEBALL, E.EXERCISE_TYPE_SOFTBALL -> Icons.Outlined.SportsBaseball
    E.EXERCISE_TYPE_FOOTBALL_AMERICAN, E.EXERCISE_TYPE_FOOTBALL_AUSTRALIAN -> Icons.Outlined.SportsFootball
    else -> Icons.Outlined.Sports
}

/** One session in the history: icon of its type, its name, « date · source » and « 45 min · 312 kcal · 5,2 km ». */
@Composable fun ExerciseRow(entry: Entry, onClick: () -> Unit) {
    val details = Exercise.details(entry)
    val origin = entry.sourceLabel.ifBlank { entry.source.label }
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest), border = cardBorder(), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(exerciseIcon(details.type), measureTone("ExerciseSession"), 36.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(HealthData.exerciseName(entry), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(Dates.display(entry.date, short = true), origin).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(HealthData.summary(entry), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 140.dp))
        }
    }
}

/** Statistics of the sessions of a period: count, total time, calories, sessions per week, then time by type of activity. */
@Composable fun ExerciseStatsCard(stats: Exercise.Stats) {
    val tone = measureTone("ExerciseSession")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val tiles = listOfNotNull(
            "Séances" to stats.sessions.toString(),
            "Durée totale" to HealthData.display("ExerciseSession", stats.minutes.toDouble()),
            stats.calories?.let { "Calories" to HealthData.kcal(it) },
            "Par semaine" to HealthData.number(stats.perWeek, 1),
        )
        tiles.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (label, value) -> StatTile(label, value, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (stats.byType.isNotEmpty()) {
            SectionLabel("Par activité")
            CarnetCard {
                stats.byType.forEachIndexed { index, share ->
                    if (index > 0) RowDivider()
                    ListRow(
                        ExerciseTypes.label(share.type), strong = false,
                        supporting = "${share.sessions} séance${if (share.sessions > 1) "s" else ""} · ${HealthData.display("ExerciseSession", share.minutes.toDouble())}",
                        leading = { IconBadge(exerciseIcon(share.type), tone, 36.dp) },
                    )
                }
            }
        }
    }
}
