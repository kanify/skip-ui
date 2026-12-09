// Copyright 2026 SHVR - an iOS-layout alert for the skip-ui fork
// SPDX-License-Identifier: MPL-2.0

package skip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** One button of [SkipIOSAlertDialog], in the order it is drawn. */
class SkipAlertAction(
    val label: String,
    val color: Color,
    val isBold: Boolean,
    val onClick: () -> Unit,
)

/**
 * An alert laid out as iOS draws one: a 270dp card with 14dp corners, a centred 17sp semibold title over a centred
 * 13sp message, then full-width 44dp buttons separated by hairlines. Two buttons sit side by side; one, or three and
 * more, stack. The caller orders the buttons (iOS puts Cancel on the leading side of a pair and last in a stack).
 *
 * The buttons scroll with the text, so an alert with many actions keeps every one reachable on a short screen
 * instead of pushing the last ones off the card. A pair whose labels do not both fit on one line in half the card
 * stacks, as iOS does, with Cancel (the only bold action the caller gives a pair) moved to the bottom; a label that
 * still does not fit ends in an ellipsis.
 */
@Composable
fun SkipIOSAlertDialog(
    onDismissRequest: () -> Unit,
    actions: kotlin.collections.List<SkipAlertAction>,
    containerColor: Color,
    titleColor: Color,
    messageColor: Color,
    separatorColor: Color,
    pressedColor: Color,
    modifier: Modifier = Modifier,
    title: String? = null,
    message: String? = null,
    textFields: @Composable (() -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = modifier.width(AlertWidth).semantics { paneTitle = title ?: "Alert" },
            shape = RoundedCornerShape(AlertCornerRadius),
            color = containerColor,
        ) {
            val hairline: Dp = with(LocalDensity.current) { 1f.toDp() }
            val sideBySide = actions.size == 2 && pairLabelsFit(actions, hairline)
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 19.dp, bottom = if (textFields != null) 16.dp else 19.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (title != null) {
                        Text(title, color = titleColor, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.43).sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    }
                    if (message != null) {
                        if (title != null) {
                            Spacer(Modifier.height(2.dp))
                        }
                        Text(message, color = messageColor, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = (-0.08).sp, textAlign = TextAlign.Center)
                    }
                    if (textFields != null) {
                        Column(modifier = Modifier.fillMaxWidth()) { textFields() }
                    }
                }
                if (sideBySide) {
                    Box(Modifier.fillMaxWidth().height(hairline).background(separatorColor))
                    Row(modifier = Modifier.fillMaxWidth().height(ButtonHeight)) {
                        AlertActionButton(actions[0], pressedColor, Modifier.weight(1f).fillMaxHeight())
                        Box(Modifier.width(hairline).fillMaxHeight().background(separatorColor))
                        AlertActionButton(actions[1], pressedColor, Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    // A stacked pair puts Cancel last, as iOS's stack does; the caller led the pair with it.
                    val stacked = if (actions.size == 2 && actions[0].isBold && !actions[1].isBold) listOf(actions[1], actions[0]) else actions
                    for (action in stacked) {
                        Box(Modifier.fillMaxWidth().height(hairline).background(separatorColor))
                        AlertActionButton(action, pressedColor, Modifier.fillMaxWidth().height(ButtonHeight))
                    }
                }
            }
        }
    }
}

/** Whether both labels of a pair fit on one line in half the card, measured in the style the button draws them in. */
@OptIn(ExperimentalTextApi::class)
@Composable
private fun pairLabelsFit(actions: kotlin.collections.List<SkipAlertAction>, hairline: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current
    val available = with(LocalDensity.current) { ((AlertWidth - hairline) / 2 - ButtonLabelPadding * 2).toPx() }
    return actions.all { action ->
        val width = measurer.measure(text = AnnotatedString(action.label), style = labelStyle(base, action), softWrap = false, maxLines = 1).size.width
        width <= available
    }
}

private fun labelStyle(base: TextStyle, action: SkipAlertAction): TextStyle =
    base.merge(TextStyle(fontSize = 17.sp, letterSpacing = (-0.43).sp, fontWeight = if (action.isBold) FontWeight.SemiBold else FontWeight.Normal))

@Composable
private fun AlertActionButton(action: SkipAlertAction, pressedColor: Color, modifier: Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    Box(
        modifier = modifier
            .background(if (isPressed) pressedColor else Color.Transparent)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = action.onClick)
            .padding(horizontal = ButtonLabelPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            action.label,
            color = action.color,
            style = labelStyle(LocalTextStyle.current, action),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val AlertWidth = 270.dp
private val AlertCornerRadius = 14.dp
private val ButtonHeight = 44.dp
private val ButtonLabelPadding = 8.dp
