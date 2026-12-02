package fr.carnetsante.ui

/** The three places of the shell and what the system back button does on a tab home. Pure. */
object ShellTabs {
    const val HOME = 0; const val TRACKING = 1; const val RECORD = 2
    val titles = listOf("Accueil", "Suivi", "Carnet")
    /** The tab to show after back on the home of [tab], or null to leave the app. */
    fun back(tab: Int): Int? = if (tab == HOME) null else HOME
    /** Any stored index outside the tabs falls back to Accueil. */
    fun valid(tab: Int): Int = if (tab in titles.indices) tab else HOME
}
