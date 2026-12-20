package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * A text field that can be outlined as wrong (rule 48, board SaisieMesureErreur): the same field as [Field], with the
 * error colour on its outline while [wrong]. The words of the error go under the fields with [FieldError].
 */
@Composable fun CheckedField(
    label: String, value: String, onChange: (String) -> Unit, wrong: Boolean, modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text, supporting: String? = null,
) {
    val changed = LocalFormChanged.current
    OutlinedTextField(
        value = value, onValueChange = { changed(); onChange(it) }, label = { Text(label) }, singleLine = true, isError = wrong,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), supportingText = supporting?.let { { Text(it) } },
        shape = MaterialTheme.shapes.small, modifier = modifier.fillMaxWidth(),
    )
}

/**
 * A text field with its error under it (rule 48): outlined in the error colour while [error] is not empty, the sentence
 * under it in place of [supporting].
 */
@Composable fun ErrorField(
    label: String, value: String, onChange: (String) -> Unit, error: String, modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text, supporting: String? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CheckedField(label, value, onChange, error.isNotEmpty(), keyboard = keyboard, supporting = supporting.takeIf { error.isEmpty() })
        if (error.isNotEmpty()) FieldError(error)
    }
}

/**
 * The error of a field, under it (rule 48): an alert glyph and one sentence that says what to type, in the error colour,
 * never a banner at the top of the form. Read out as soon as it appears.
 */
@Composable fun FieldError(text: String) {
    // Scrolled into view when it appears and at each new press on « Enregistrer »: the button leads to the field to correct.
    val bringer = remember { BringIntoViewRequester() }
    val tick = LocalConfirmTick.current
    LaunchedEffect(text, tick) { withFrameNanos { }; bringer.bringIntoView() }
    Row(Modifier.fillMaxWidth().bringIntoViewRequester(bringer).padding(horizontal = 4.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
    }
}

/**
 * A failure said in place (rule 48, boards VerrouillageEchec and ReglagesSauvegardeErreur): a white card framed in rust, the
 * alert mark, what did not happen in bold, why and what stays safe; [actions] below, when the page has a way out.
 */
@Composable fun ErrorPanel(
    title: String, text: String, modifier: Modifier = Modifier, note: String? = null,
    /** Shown between [text] and [note]: what the failure is about (the document of board ReglagesSauvegardeDocument). */
    subject: (@Composable () -> Unit)? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val alert = alertTone()
    Surface(
        modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest, border = androidx.compose.foundation.BorderStroke(1.5.dp, alert.vivid),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.ErrorOutline, null, tint = alert.vivid)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                subject?.let { Box(Modifier.padding(vertical = 4.dp)) { it() } }
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                actions?.let { Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { it() } }
            }
        }
    }
}
