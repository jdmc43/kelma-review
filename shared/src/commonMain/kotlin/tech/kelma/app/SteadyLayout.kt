package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.delay

/**
 * True once [busy] has lasted [afterMillis]. Saving an answer usually takes a frame or two: showing that would only
 * make the controls flicker, so they change only when the wait is long enough to notice (a sync, a slow disk).
 */
@Composable
internal fun rememberLingeringBusy(busy: Boolean, afterMillis: Long = LingeringBusyMillis): Boolean {
    var lingering by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        lingering = false
        if (busy) {
            delay(afterMillis)
            lingering = true
        }
    }
    return busy && lingering
}

/**
 * Measures the content but places it only when [shown]. A slot that holds alternative states (Show answer, the four
 * ratings) keeps the size of every state it reserves, so switching between them never resizes what is around it.
 * Hidden content is neither drawn, nor reachable by pointer, nor announced by screen readers.
 */
internal fun Modifier.reserveSpace(shown: Boolean): Modifier = this
    .then(if (shown) Modifier else Modifier.clearAndSetSemantics {})
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            if (shown) placeable.place(0, 0)
        }
    }

internal const val LingeringBusyMillis = 300L
