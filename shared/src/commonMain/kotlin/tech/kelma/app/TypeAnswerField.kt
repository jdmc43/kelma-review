package tech.kelma.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The answer box of the card on screen: owned by the reviewer, which gives it the keyboard on the question. */
@Stable
internal class TypeAnswerInput {
    var text by mutableStateOf("")
    val focusRequester = FocusRequester()
}

/**
 * The box for a `{{type:…}}` card's answer, below the card. Enter shows the answer; autocorrect stays off so
 * foreign words are not "fixed".
 */
@Composable
internal fun TypeAnswerField(
    input: TypeAnswerInput,
    enabled: Boolean,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The card's question is on screen: the keyboard goes to the box (on phones this opens it).
    LaunchedEffect(input) {
        delay(1L)
        input.focusRequester.requestFocus()
    }
    OutlinedTextField(
        value = input.text,
        onValueChange = { input.text = it },
        enabled = enabled,
        singleLine = true,
        label = { Text("Type the answer") },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        modifier = modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .focusRequester(input.focusRequester)
            .onPreviewKeyEvent { event ->
                val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                if (enter && event.type == KeyEventType.KeyDown) onSubmit()
                enter
            }
            .testTag("type-answer-field"),
    )
}
