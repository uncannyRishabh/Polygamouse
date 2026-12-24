package com.uncanny.polygamouse.ui.keyboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardReturn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.uncanny.polygamouse.data.bluetooth.HidKeys
import com.uncanny.polygamouse.data.bluetooth.HidReportEncoder

private const val SENTINEL = "\u200B" // Zero-width space so IME Backspace is always detectable

/**
 * Native Android IME-to-HID bridge overlay.
 * Allows users to type with Gboard / SwiftKey / any Android IME from any mode while
 * streaming committed characters, deletions, and Enter directly as USB HID reports.
 */
@Composable
fun ImeHidBridgeStrip(
    visible: Boolean,
    onSendKey: (modifiers: Int, keyCode: Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(text = SENTINEL, selection = TextRange(SENTINEL.length)))
    }
    var lastPreviewText by remember { mutableStateOf("") }

    LaunchedEffect(visible) {
        if (visible) {
            fieldValue = TextFieldValue(text = SENTINEL, selection = TextRange(SENTINEL.length))
            lastPreviewText = ""
            focusRequester.requestFocus()
            keyboardController?.show()
        } else {
            keyboardController?.hide()
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            tonalElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Keyboard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )

                BasicTextField(
                    value = fieldValue,
                    onValueChange = { incoming ->
                        val newText = incoming.text
                        if (newText.length < SENTINEL.length) {
                            // User pressed Backspace when at sentinel
                            onSendKey(0, HidKeys.BACKSPACE)
                            if (lastPreviewText.isNotEmpty()) {
                                lastPreviewText = lastPreviewText.dropLast(1)
                            }
                        } else if (newText.length > SENTINEL.length) {
                            val committed = newText.removePrefix(SENTINEL)
                            for (ch in committed) {
                                val mapped = HidReportEncoder.charToHidKey(ch)
                                if (mapped != null) {
                                    onSendKey(mapped.first, mapped.second)
                                }
                            }
                            lastPreviewText = (lastPreviewText + committed).takeLast(28)
                        }
                        fieldValue = TextFieldValue(
                            text = SENTINEL,
                            selection = TextRange(SENTINEL.length)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                when (event.key) {
                                    Key.Backspace -> {
                                        onSendKey(0, HidKeys.BACKSPACE)
                                        if (lastPreviewText.isNotEmpty()) {
                                            lastPreviewText = lastPreviewText.dropLast(1)
                                        }
                                        true
                                    }
                                    Key.Enter -> {
                                        onSendKey(0, HidKeys.ENTER)
                                        lastPreviewText = ""
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Send
                    ),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            onSendKey(0, HidKeys.ENTER)
                            lastPreviewText = ""
                        }
                    ),
                    decorationBox = { innerTextField ->
                        if (lastPreviewText.isEmpty()) {
                            Text(
                                text = "Type via Android keyboard…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        } else {
                            Text(
                                text = lastPreviewText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                        innerTextField()
                    }
                )

                IconButton(
                    onClick = { onSendKey(0, HidKeys.BACKSPACE) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Backspace,
                        contentDescription = "Backspace",
                        modifier = Modifier.size(18.dp)
                    )
                }
                FilledTonalIconButton(
                    onClick = { onSendKey(0, HidKeys.ENTER) },
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardReturn,
                        contentDescription = "Enter",
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Hide keyboard bridge",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
