package fr.carnetsante.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import fr.carnetsante.core.*
import java.time.LocalDate

/**
 * The medications of a profile whose stock runs out soon, for the alert of the home page: the empty ones first, then the
 * fewest days left. Kept apart from the screens so that the alert can move with the home page.
 */
object StockAlert {
    fun of(snapshot: Snapshot, profileId: String, today: LocalDate = LocalDate.now()): List<Pair<DirectoryCard, StockStatus>> =
        lowStocks(snapshot, profileId, today).sortedWith(
            compareBy<Pair<DirectoryCard, StockStatus>>({ it.second.remaining > 0.0 }, { it.second.daysLeft ?: Int.MAX_VALUE }, { Vocabulary.key(it.first.name) }))

    /** « 1 traitement bientôt épuisé », « 2 traitements épuisés »… */
    fun title(low: List<Pair<DirectoryCard, StockStatus>>): String {
        val n = low.size
        val empty = low.all { it.second.remaining <= 0.0 }
        return "$n traitement${if (n > 1) "s" else ""} ${if (empty) "épuisé" else "bientôt épuisé"}${if (n > 1) "s" else ""}"
    }

    const val ADVICE = "Pensez à renouveler l'ordonnance, puis ajoutez la boîte depuis la fiche."
}

/**
 * The home page's alert for [low] (from [StockAlert.of]): one row per medication with what is left, each opening its card.
 * Shows nothing when the list is empty.
 */
@Composable fun LowStockAlertCard(low: List<Pair<DirectoryCard, StockStatus>>, onOpen: (DirectoryCard) -> Unit, modifier: Modifier = Modifier) {
    if (low.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    CarnetCard(modifier, color = scheme.errorContainer, border = false) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Inventory2, null, Modifier.size(18.dp), tint = scheme.error)
            Text(StockAlert.title(low).uppercase(), style = MaterialTheme.typography.labelMedium, color = scheme.onErrorContainer)
        }
        Text(StockAlert.ADVICE, style = MaterialTheme.typography.bodySmall, color = scheme.onErrorContainer,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp))
        low.forEach { (card, stock) ->
            ListRow(card.name, supporting = stockLine(card, stock), onClick = { onOpen(card) },
                leading = {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(scheme.surfaceContainerLowest), contentAlignment = Alignment.Center) {
                        Icon(DirectoryKind.MEDICATION.icon, null, Modifier.size(22.dp), tint = scheme.error)
                    }
                })
        }
        Spacer(Modifier.height(4.dp))
    }
}
