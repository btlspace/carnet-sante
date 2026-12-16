package fr.carnetsante.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

/** What an opened page shows in the top bar. */
sealed interface BarPage { val onBack: () -> Unit }
class TitledPage(val title: String, val subtitle: String?, override val onBack: () -> Unit, val actions: @Composable RowScope.() -> Unit) : BarPage
class SearchPage(val query: String, val onQueryChange: (String) -> Unit, val placeholder: String, override val onBack: () -> Unit) : BarPage

/** The pages registered in the shell's top bar; the bar shows the last one, or the tab's home when there is none. */
@Stable class ShellBarState {
    var pages by mutableStateOf(BarStack<BarPage>())
    val page: BarPage? get() = pages.top
    /** The icons a tab's home adds to the bar, between the search and the lock (the export of Suivi or Carnet). */
    var tabActions by mutableStateOf<(@Composable RowScope.() -> Unit)?>(null)
}

val LocalShellBar = staticCompositionLocalOf<ShellBarState?> { null }

private val NoActions: @Composable RowScope.() -> Unit = {}
private val NoQueryChange: (String) -> Unit = {}

/** Whether [this] and [other] show the same thing in the bar; callbacks and actions are not compared. */
private fun BarPage.sameDisplay(other: BarPage): Boolean = when (this) {
    is TitledPage -> other is TitledPage && title == other.title && subtitle == other.subtitle
    is SearchPage -> other is SearchPage && query == other.query && placeholder == other.placeholder
}

/**
 * Registers [page] in the shell bar while the caller is in the composition. Returns false when there is no shell.
 * Must not be called inside a `Dialog` or bottom sheet opened from the shell: it would register in the bar behind it.
 */
@Composable fun rememberBarPage(page: BarPage): Boolean {
    val state = LocalShellBar.current ?: return false
    val owner = remember { Any() }
    // The registered page calls the latest callbacks and actions, so it is republished only when what the bar shows changes.
    val onBack = rememberUpdatedState(page.onBack)
    val actions = rememberUpdatedState((page as? TitledPage)?.actions ?: NoActions)
    val onQueryChange = rememberUpdatedState((page as? SearchPage)?.onQueryChange ?: NoQueryChange)
    // Typing republishes at once, so the field never recomposes for a frame with the previous query (which would move the cursor).
    fun search(query: String, placeholder: String): SearchPage = SearchPage(query, { q ->
        onQueryChange.value(q)
        if (state.pages.entries.any { it.first === owner }) state.pages = state.pages.put(owner, search(q, placeholder))
    }, placeholder, { onBack.value() })
    SideEffect {
        val shown = state.pages.entries.firstOrNull { it.first === owner }?.second
        if (shown == null || !shown.sameDisplay(page)) state.pages = state.pages.put(owner, when (page) {
            is TitledPage -> TitledPage(page.title, page.subtitle, { onBack.value() }, { actions.value(this) })
            is SearchPage -> search(page.query, page.placeholder)
        })
    }
    DisposableEffect(state) { onDispose { state.pages = state.pages.remove(owner) } }
    return true
}

/**
 * Shows [actions] in the bar of a tab's home while the caller is in the composition, so that no row of icons repeats
 * the bar under it. Nothing is drawn without a shell.
 */
@Composable fun TabBarActions(actions: @Composable RowScope.() -> Unit) {
    val state = LocalShellBar.current ?: return
    val latest = rememberUpdatedState(actions)
    val content: @Composable RowScope.() -> Unit = remember { { latest.value(this) } }
    DisposableEffect(state) {
        state.tabActions = content
        onDispose { if (state.tabActions === content) state.tabActions = null }
    }
}

/** Turns the top bar into a search field. Draws an inline field when there is no shell. */
@Composable fun SearchHeader(query: String, onQueryChange: (String) -> Unit, onBack: () -> Unit, placeholder: String = "Titre, note, médecin…") {
    if (rememberBarPage(SearchPage(query, onQueryChange, placeholder, onBack))) return
    OutlinedTextField(query, onQueryChange, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true, shape = RoundedCornerShape(28.dp),
        trailingIcon = if (query.isNotEmpty()) { { IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Outlined.Close, "Effacer la recherche") } } } else null)
}

/**
 * The one top bar of the shell. [home] is the title area of a tab's home, [homeActions] its icons. With [band], the home
 * of a tab wears the green band of rule 43: white text and icons on [tabBandColor], whatever the scroll.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ShellTopBar(state: ShellBarState, band: Boolean = false, home: @Composable () -> Unit, homeActions: @Composable RowScope.() -> Unit) {
    // A page registers one frame after it appears: a short fade between the home, a titled page and the search hides that frame.
    // Keyed by kind, so another titled page, a new subtitle or a typed letter updates the bar in place (the field keeps its focus).
    AnimatedContent(
        targetState = state.page,
        contentKey = { page -> when (page) { null -> "home"; is TitledPage -> "page"; is SearchPage -> "search" } },
        transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(90)) },
        label = "ShellTopBar",
    ) { page ->
        when (page) {
            null -> if (band) CompositionLocalProvider(LocalOnBand provides true) {
                TopAppBar(title = home, actions = homeActions, colors = tabBandColor().let { green ->
                    TopAppBarDefaults.topAppBarColors(containerColor = green, scrolledContainerColor = green, titleContentColor = Color.White, actionIconContentColor = Color.White)
                })
            } else TopAppBar(title = home, actions = homeActions)
            is TitledPage -> TopAppBar(
                title = {
                    Column {
                        MiddleText(page.title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        page.subtitle?.let { MiddleText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                    }
                },
                navigationIcon = { BarBack(page.onBack) },
                actions = page.actions,
            )
            is SearchPage -> TopAppBar(title = { BarSearchField(page) }, navigationIcon = { BarBack(page.onBack) })
        }
    }
}

@Composable private fun BarBack(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Retour") }
}

@Composable private fun BarSearchField(page: SearchPage) {
    val focus = remember { FocusRequester() }
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        value = page.query, onValueChange = page.onQueryChange, modifier = Modifier.fillMaxWidth().padding(end = 8.dp).focusRequester(focus),
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { MiddleText(page.placeholder, style = MaterialTheme.typography.bodyLarge, maxLines = 1) }, singleLine = true, shape = RoundedCornerShape(28.dp),
        colors = TextFieldDefaults.colors(focusedContainerColor = container, unfocusedContainerColor = container, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // Results are live: the keyboard's search key only gets the keyboard out of their way.
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        trailingIcon = if (page.query.isNotEmpty()) { { IconButton(onClick = { page.onQueryChange("") }) { Icon(Icons.Outlined.Close, "Effacer la recherche") } } } else null,
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}
