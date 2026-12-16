package fr.carnetsante.ui

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.carnetsante.CarnetViewModel

/** Where an export started from a page stands (B21, rule 48). */
enum class ExportOutcome { RUNNING, DONE, FAILED }

object ExportProgress {
    /** Said on the export page when its file could not be made: what happened, what became of the data, the way out. */
    const val FAILED = "L'export n'a pas pu être préparé. Votre carnet est intact et vos choix sont gardés : touchez « Réessayer »."
    const val RETRY = "Réessayer"
    /**
     * An export started when [launchedAtStart] files had been handed to the file picker: done once its file is ready or
     * handed over ([ready], [launched]), failed if the task ended ([busy] false) without one, running otherwise.
     */
    fun outcome(launchedAtStart: Int, launched: Int, ready: Boolean, busy: Boolean): ExportOutcome = when {
        ready || launched > launchedAtStart -> ExportOutcome.DONE
        !busy -> ExportOutcome.FAILED
        else -> ExportOutcome.RUNNING
    }
}

/** One export page's attempts: [start] runs an export; the page is left by [onDone] once the file is handed over, never before. */
class ExportRun internal constructor(private val vm: CarnetViewModel) {
    internal var startedAt by mutableStateOf<Int?>(null)
    /** True after an attempt that failed, until the next one: the page says so and offers « Réessayer ». */
    var failed by mutableStateOf(false)
        internal set
    fun start(export: () -> Unit) {
        val before = vm.outputsLaunched.value
        failed = false
        export()
        startedAt = before
    }
}

/** An [ExportRun] for a page shown with [busy]; [onDone] leaves the page once the file is handed to the file picker. */
@Composable fun rememberExportRun(vm: CarnetViewModel, busy: Boolean, onDone: () -> Unit): ExportRun {
    // Kept like the page's choices (rotation): an export started before still closes the page once its file is handed over.
    val run = rememberDraft(vm) { ExportRun(vm) }
    // Read to recompose when they change; the outcome itself reads the view model at once (a collected value may lag).
    val launched by vm.outputsLaunched.collectAsStateWithLifecycle()
    val ready by vm.output.collectAsStateWithLifecycle()
    val done by rememberUpdatedState(onDone)
    val start = run.startedAt ?: return run
    fun outcome() = ExportProgress.outcome(start, maxOf(launched, vm.outputsLaunched.value), ready != null || vm.output.value != null, busy || vm.ui.value.busy)
    if (outcome() != ExportOutcome.RUNNING) LaunchedEffect(start, launched, ready, busy) {
        // Checked again once composed: the view model is the truth, not the values of this composition.
        when (outcome()) {
            ExportOutcome.DONE -> { run.startedAt = null; done() }
            ExportOutcome.FAILED -> { run.startedAt = null; run.failed = true }
            ExportOutcome.RUNNING -> {}
        }
    }
    return run
}
