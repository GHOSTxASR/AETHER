package app.aether.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.component.GlassButton
import app.aether.core.designsystem.component.Strapline
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Type

/**
 * Asks for a name in a pane of glass: the field is the serif, centred on its line, ready to type, with
 * [hint] standing in it while it's empty. An empty name is no answer, and Done waits for one, unless
 * [mayBeEmpty] (the listener's own name: emptied, it's the account's again). An [address] gets the
 * keyboard for one.
 */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
    hint: String,
    mayBeEmpty: Boolean = false,
    address: Boolean = false,
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    Dialog(onDismiss) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val ready = mayBeEmpty || value.text.isNotBlank()
        val finish = { if (ready) onDone(value.text) }
        Strapline(title)
        Spacer(Modifier.height(20.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (value.text.isEmpty()) Txt(hint, Type.Display, color = Ink.Dim, align = TextAlign.Center, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                textStyle = Type.Display.copy(color = Ink.White, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(Ink.White),
                keyboardOptions = KeyboardOptions(
                    capitalization = if (address) KeyboardCapitalization.None else KeyboardCapitalization.Words,
                    autoCorrectEnabled = !address,
                    keyboardType = if (address) KeyboardType.Uri else KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { finish() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = title }.focusRequester(focus),
            )
        }
        Spacer(Modifier.height(12.dp))
        PaneRule()
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassButton("Cancel", onDismiss, Modifier.weight(1f))
            GlassButton("Done", finish, Modifier.weight(1f), lit = ready)
        }
    }
}
