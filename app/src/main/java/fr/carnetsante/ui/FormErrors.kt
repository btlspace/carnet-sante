package fr.carnetsante.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
 * The error of a field, under it (rule 48): an alert glyph and one sentence that says what to type, in the error colour,
 * never a banner at the top of the form. Read out as soon as it appears.
 */
@Composable fun FieldError(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
    }
}
