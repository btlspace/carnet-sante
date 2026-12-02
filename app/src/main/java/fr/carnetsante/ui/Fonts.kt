package fr.carnetsante.ui

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import fr.carnetsante.R

/**
 * Figtree, a variable font under the SIL Open Font License (see docs/licenses/Figtree-OFL.txt).
 * Kept in its own file: it is the only UI source that needs Android resources.
 */
@OptIn(ExperimentalTextApi::class)
val CarnetFont = FontFamily(listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
    Font(R.font.figtree, weight = w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
})
