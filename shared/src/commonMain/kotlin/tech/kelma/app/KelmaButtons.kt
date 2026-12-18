package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight

/*
 * The app's Material buttons, themed: Classic and Kelma olive get Material's own, unchanged; the Kelma scheme gets
 * the restyled sites' buttons (KelmaBevel.kt). Its green buttons become the green bevel, outlined ones the paper
 * bevel, and every corner is 5 dp. A button given its own colours or border keeps them, with the small corners.
 * Files in this package use these by not importing Material's.
 */

@Composable
internal fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape? = null,
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val green = colors == null || colors.containerColor.isKelmaGreen()
    if (kelmaLook && green && border == null) {
        BevelButton(onClick, modifier, enabled, shape ?: KelmaButtonShape, KelmaBevels::primary, contentPadding, interactionSource, content)
    } else {
        androidx.compose.material3.Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape ?: if (kelmaLook) KelmaButtonShape else ButtonDefaults.shape,
            colors = colors ?: ButtonDefaults.buttonColors(),
            border = border,
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

@Composable
internal fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape? = null,
    colors: ButtonColors? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    if (kelmaLook && colors == null && border == null) {
        BevelButton(onClick, modifier, enabled, shape ?: KelmaButtonShape, KelmaBevels::secondary, contentPadding, interactionSource, content)
    } else {
        androidx.compose.material3.OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = shape ?: if (kelmaLook) KelmaButtonShape else ButtonDefaults.outlinedShape,
            colors = colors ?: ButtonDefaults.outlinedButtonColors(),
            border = border ?: ButtonDefaults.outlinedButtonBorder(enabled),
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

@Composable
internal fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape? = null,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    androidx.compose.material3.TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape ?: if (kelmaLook) KelmaButtonShape else ButtonDefaults.textShape,
        colors = colors,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content,
    )
}

/** A button drawn as a bevel: the lip goes when it is pressed; disabled, it is dimmed in place. */
@Composable
private fun BevelButton(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    shape: Shape,
    bevelFor: (hovered: Boolean) -> Bevel,
    contentPadding: PaddingValues,
    interactionSource: MutableInteractionSource?,
    content: @Composable RowScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val bevel = bevelFor(hovered && enabled)
    Row(
        modifier
            .minimumInteractiveComponentSize()
            .alpha(if (enabled) 1f else DisabledBevelAlpha)
            .bevel(bevel, shape, pressed = pressed && enabled)
            .clip(shape)
            .clickable(source, ripple(color = bevel.text), enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(ButtonDefaults.MinWidth, ButtonDefaults.MinHeight)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides bevel.text,
            LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        ) { content() }
    }
}

private const val DisabledBevelAlpha = 0.5f

/** The Kelma greens (and any other clearly green fill) take the green bevel. */
private fun Color.isKelmaGreen(): Boolean = alpha > 0.9f && green > red + 0.15f && green > blue + 0.05f
