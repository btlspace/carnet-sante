package fr.carnetsante.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/** Back on the home of Suivi or Carnet shows Accueil ([onTab]); on Accueil, or when not [enabled], back is left to the handlers below (the app leaves). */
@Composable internal fun TabHomeBack(tab: Int, enabled: Boolean, onTab: (Int) -> Unit) {
    val target = ShellTabs.back(ShellTabs.valid(tab))
    BackHandler(enabled = enabled && target != null) { target?.let(onTab) }
}
