package fr.carnetsante.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * What the open forms hold, kept in memory by the view model while the screen is rebuilt (rotation, theme, font size) or the
 * carnet is locked, then given back (B1). Never written to disk nor to the activity's saved state: a process that dies loses it.
 * [open] counts the forms changed and not saved yet: while one is open, a reminder or a widget does not change the tab under it,
 * and a lock keeps the screen as it was, to find the form again after unlocking.
 */
class DraftStore {
    internal var saved: Map<String, List<Any?>> = emptyMap()
    internal val open = mutableIntStateOf(0)
    /** True while the screen that just left is kept, to be given back: what it holds outside the store (PDFs) stays too. */
    var keeping = false
        internal set
    /** A changed form was open when the screen last left (rebuilt in the background, then locked before coming back). */
    private var savedChanged = false
    /** True while a changed form is open. */
    val changed: Boolean get() = open.intValue > 0
    internal fun take(): Map<String, List<Any?>> = saved.also { saved = emptyMap(); keeping = false; savedChanged = false }
    internal fun left(state: Map<String, List<Any?>>, keep: Boolean) { keeping = keep; savedChanged = changed; saved = if (keep) state else emptyMap() }
    /**
     * Called by the lock: true if a changed form is open, or was when the screen last left; its state is then kept for the
     * unlock. Otherwise what the screen held is dropped, and the carnet opens afresh on Accueil (rule 5).
     */
    fun onLock(): Boolean {
        val keep = changed || savedChanged
        if (!keep) { saved = emptyMap(); keeping = false }
        return keep
    }
}

/** The store of the carnet shown, provided by [KeepDrafts]; null outside it (previews, tests of a lone form). */
val LocalDrafts = staticCompositionLocalOf<DraftStore?> { null }

/**
 * Gives [content] a state registry held in [store] instead of the activity's: every [rememberDraft] under it lives as long as
 * the view model. When [content] leaves (lock, rebuilt screen), its state is saved into [store] if [keepAll] says so, or if a
 * changed form is open; otherwise it starts afresh, on Accueil (rule 5).
 */
@Composable fun KeepDrafts(store: DraftStore, keepAll: () -> Boolean, content: @Composable () -> Unit) {
    // Kept in memory only: any value can be held, an entry being edited as well as a date.
    val registry = remember(store) { SaveableStateRegistry(store.take()) { true } }
    val latestKeepAll by rememberUpdatedState(keepAll)
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, LocalDrafts provides store, content = content)
    // After the content, so disposed before it: its states are all still registered when saved.
    DisposableEffect(registry) { onDispose {
        val keep = latestKeepAll() || store.changed
        store.left(if (keep) registry.performSave() else emptyMap(), keep)
    } }
}

/**
 * [remember], kept across a lock or a rebuilt screen under [KeepDrafts] (what a form holds and which form is open). Outside it,
 * a plain [remember]: the activity's registry would refuse values it cannot put in a bundle.
 */
@Composable fun <T : Any> rememberDraft(vararg inputs: Any?, init: () -> T): T =
    if (LocalDrafts.current != null && keepsAnything(LocalSaveableStateRegistry.current)) rememberSaveable(*inputs, init = init) else remember(*inputs) { init() }

/** Any object fits in the registry of [KeepDrafts] and the ones nested in it, never in the activity's (a bundle). */
private object Probe
private fun keepsAnything(registry: SaveableStateRegistry?) = registry?.canBeSaved(Probe) == true

/**
 * Inside a window of its own (dialog, bottom sheet), Compose gives a registry of the activity: [content] gets the one of the
 * screen that opened it again, so what it holds is kept with the rest. [outer] is read where the window is opened.
 */
@Composable fun KeepDraftsInWindow(outer: SaveableStateRegistry?, content: @Composable () -> Unit) {
    if (outer != null && keepsAnything(outer)) CompositionLocalProvider(LocalSaveableStateRegistry provides outer, content = content) else content()
}

/** Counts a form as changed in the [DraftStore] while [changed] is true. */
@Composable internal fun CountChangedForm(changed: Boolean) {
    val store = LocalDrafts.current ?: return
    DisposableEffect(store, changed) {
        if (changed) store.open.intValue++
        onDispose { if (changed) store.open.intValue-- }
    }
}
